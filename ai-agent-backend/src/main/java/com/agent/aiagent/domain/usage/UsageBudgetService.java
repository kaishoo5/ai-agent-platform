package com.agent.aiagent.domain.usage;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

@Slf4j
@Service
public class UsageBudgetService {
    static final String KEY = "AI_USAGE_BUDGET_POLICY";
    static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    public record Admission(String id, LocalDateTime createdAt) {}
    public record Period(BigDecimal usedUsd, BigDecimal reservedUsd, BigDecimal limitUsd,
                         BigDecimal remainingUsd, BigDecimal usedPercent,
                         long unknownCount, long pendingCount, String nextReset, String state) {}
    public record Status(UsageBudgetPolicy policy, Period daily, Period monthly,
                         boolean blocked, String reason, BigDecimal usdKrwRate) {}

    private record Totals(BigDecimal used, BigDecimal reserved, long unknown, long pending) {}
    private record Windows(LocalDateTime now, LocalDateTime dayStart, LocalDateTime monthStart,
                           LocalDateTime nextDay, LocalDateTime nextMonth) {}

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final UsagePricingService pricing;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private volatile UsageBudgetPolicy lastPolicy;
    private final Map<String, LocalDateTime> failedSettlements = new ConcurrentHashMap<>();

    @Autowired
    public UsageBudgetService(JdbcTemplate jdbc, ObjectMapper mapper, UsagePricingService pricing,
                              PlatformTransactionManager manager) {
        this(jdbc, mapper, pricing, manager, Clock.systemUTC());
    }

    UsageBudgetService(JdbcTemplate jdbc, ObjectMapper mapper, UsagePricingService pricing,
                       PlatformTransactionManager manager, Clock clock) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.pricing = pricing;
        this.clock = clock;
        transaction = new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void initialize() {
        try {
            tx(() -> lockPolicy());
        } catch (Exception failure) {
            log.warn("AI budget policy unavailable at startup.");
        }
    }

    public Status status() {
        Status value = tx(() -> {
            UsageBudgetPolicy policy = lockPolicy();
            return status(policy, windows());
        });
        BigDecimal fx = null;
        try { fx = pricing.fxRate(); } catch (Exception ignored) { /* not part of enforcement */ }
        return new Status(value.policy(), value.daily(), value.monthly(), value.blocked(), value.reason(), fx);
    }

    public synchronized Status save(UsageBudgetPolicy policy) {
        if (policy == null) throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST, "비용 설정이 필요합니다.");
        policy.validate();
        tx(() -> {
            lockPolicy();
            jdbc.update("update app_setting set SETTING_VALUE=? where SETTING_KEY=?", mapper.writeValueAsString(policy), KEY);
            // On an uncertain commit of an enabling change, fail closed rather
            // than falling back to the old disabled setting in this process.
            if (policy.enforcing()) lastPolicy = policy;
            return null;
        });
        lastPolicy = policy;
        return status();
    }

    public Admission admit(String id, String provider, String model, UsagePricingService.Price price, UsageBudgetEstimate estimate) {
        if (!UsageBudgetEstimate.paid(provider, model)) return null;
        BigDecimal provisional;
        try {
            provisional = estimate == null ? null : estimate.reserve(provider, price);
        } catch (RuntimeException invalidPrice) {
            provisional = null;
        }
        final BigDecimal reserve = provisional;
        try {
            return tx(() -> {
                UsageBudgetPolicy policy = lockPolicy();
                Windows w = windows();
                if (Boolean.TRUE.equals(policy.enabled())) {
                    Status current = status(policy, w);
                    if (current.blocked()) throw blocked(current.reason());
                    if (reserve == null && Boolean.TRUE.equals(policy.blockUnknown())) {
                        throw blocked("모델 단가, 캐시 단가 또는 미디어 과금 정보가 불충분하여 예상 비용을 산정할 수 없습니다.");
                    }
                    if (reserve != null && Boolean.TRUE.equals(policy.autoBlock())) {
                        verifyReservation(current.daily(), reserve, "일간");
                        verifyReservation(current.monthly(), reserve, "월간");
                    }
                }
                jdbc.update("""
                        insert into ai_usage_budget_reservation(id,created_at,reserved_cost_usd,final_cost_usd,state)
                        values(?,?,?,null,'PENDING')
                        """, id, w.now(), reserve);
                return new Admission(id, w.now());
            });
        } catch (BudgetBlockedException denied) {
            throw denied;
        } catch (RuntimeException failure) {
            UsageBudgetPolicy known = lastPolicy;
            if (known == null || known.enforcing()) {
                throw blocked("DB 장애로 안전한 비용 한도 판단을 할 수 없습니다.");
            }
            log.warn("AI budget admission unavailable while enforcement disabled.");
            return null;
        }
    }

    public void settle(Admission admission, BigDecimal actualCost) {
        if (admission == null) return;
        try {
            tx(() -> {
                lockPolicy(); // serialize admission and settlement across server instances
                jdbc.update("""
                        update ai_usage_budget_reservation set state='SETTLED',final_cost_usd=?
                        where id=? and state='PENDING'
                        """, actualCost, admission.id());
                return null;
            });
            failedSettlements.remove(admission.id());
        } catch (RuntimeException failure) {
            failedSettlements.put(admission.id(), admission.createdAt());
            log.warn("AI budget settlement unavailable; reservation retained.");
        }
    }

    // Only after the usage log insert has committed. Even if DELETE fails, the
    // anti-join in totals excludes a matching usage log by the same ID.
    public void logged(Admission admission) {
        if (admission == null) return;
        failedSettlements.remove(admission.id());
        try {
            jdbc.update("delete from ai_usage_budget_reservation where id=?", admission.id());
        } catch (RuntimeException failure) {
            log.warn("AI budget reservation cleanup unavailable; matched log excluded from totals.");
        }
    }

    private Status status(UsageBudgetPolicy policy, Windows w) {
        Totals day = totals(w.dayStart(), w.nextDay(), w.now().minusMinutes(15));
        Totals month = totals(w.monthStart(), w.nextMonth(), w.now().minusMinutes(15));
        failedSettlements.entrySet().removeIf(e -> e.getValue().isBefore(w.monthStart()));
        Period daily = period(policy, day, policy.dailyLimitUsd(), w.nextDay());
        Period monthly = period(policy, month, policy.monthlyLimitUsd(), w.nextMonth());
        String reason = null;
        if (Boolean.TRUE.equals(policy.enabled())) {
            if (Boolean.TRUE.equals(policy.autoBlock())) {
                if (reached(daily)) reason = reachedMessage(daily, "일간");
                else if (reached(monthly)) reason = reachedMessage(monthly, "월간");
            }
            if (reason == null && policy.enforcing() && failedSettlements.values().stream().anyMatch(time ->
                    !time.isBefore(policy.monthlyLimitUsd() != null || policy.dailyLimitUsd() == null ? w.monthStart() : w.dayStart()))) {
                reason = "이전 호출의 비용 정산 DB 기록을 확인하지 못했습니다.";
            }
            if (reason == null && Boolean.TRUE.equals(policy.blockUnknown())) {
                // Daily-only budgets recover at the daily boundary. Otherwise
                // monthly or unbounded unknown protection covers this month.
                long unknown = policy.monthlyLimitUsd() != null || policy.dailyLimitUsd() == null
                        ? monthly.unknownCount() : daily.unknownCount();
                if (unknown > 0) reason = "현재 보호 기간에 미산정 비용 기록 또는 미확인 예약이 " + unknown + "건 있습니다.";
            }
        }
        return new Status(policy, daily, monthly, reason != null, reason, null);
    }

    private Period period(UsageBudgetPolicy p, Totals t, BigDecimal limit, LocalDateTime nextUtc) {
        BigDecimal amount = t.used().add(t.reserved());
        BigDecimal percent = limit == null ? null : limit.signum() == 0
                ? BigDecimal.valueOf(100) : amount.multiply(BigDecimal.valueOf(100)).divide(limit, 2, RoundingMode.DOWN);
        String state = "NORMAL";
        if (!Boolean.TRUE.equals(p.enabled()) || limit == null) state = "OFF";
        else if (amount.compareTo(limit) >= 0) state = Boolean.TRUE.equals(p.autoBlock()) ? "BLOCKED" : "WARNING";
        else if (percent.compareTo(BigDecimal.valueOf(p.criticalPercent())) >= 0) state = "WARNING";
        else if (percent.compareTo(BigDecimal.valueOf(p.warningPercent())) >= 0) state = "CAUTION";
        BigDecimal remaining = limit == null || t.unknown() > 0 ? null : limit.subtract(amount).max(BigDecimal.ZERO);
        return new Period(t.used(), t.reserved(), limit, remaining, percent, t.unknown(), t.pending(),
                nextUtc.atOffset(ZoneOffset.UTC).atZoneSameInstant(SEOUL).toOffsetDateTime().toString(), state);
    }

    private boolean reached(Period p) {
        return p.limitUsd() != null && p.usedUsd().add(p.reservedUsd()).compareTo(p.limitUsd()) >= 0;
    }

    private void verifyReservation(Period p, BigDecimal reserve, String label) {
        if (p.limitUsd() != null && p.usedUsd().add(p.reservedUsd()).add(reserve).compareTo(p.limitUsd()) > 0) {
            throw blocked(label + " 예상 비용과 신규 호출 예약액의 합계가 한도를 초과합니다. "
                    + amountMessage(p) + "\n신규 예상 예약액: $" + money(reserve));
        }
    }

    private String reachedMessage(Period p, String label) {
        return label + " Gemini/유료 모델 예상 비용이 설정한 한도에 도달했습니다. " + amountMessage(p);
    }

    private String amountMessage(Period p) {
        return "\n확정 예상 비용: $" + money(p.usedUsd()) + "\n진행 중 예약액: $" + money(p.reservedUsd())
                + "\n한도: $" + money(p.limitUsd()) + "\n다음 초기화: " + p.nextReset();
    }

    private String money(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    private BudgetBlockedException blocked(String reason) {
        return new BudgetBlockedException("AI 비용 한도 차단: " + reason
                + "\nAI 사용량 설정을 확인하거나 사용 가능한 로컬 Ollama 모델을 직접 선택해 주세요.");
    }

    private Totals totals(LocalDateTime start, LocalDateTime end, LocalDateTime staleBefore) {
        // One consistent SQL statement. A settled reservation without a durable log
        // contributes its final value; an existing log always wins, never both.
        return jdbc.queryForObject("""
                select coalesce(sum(case when stage='SETTLED' then amount else 0 end),0) used,
                       coalesce(sum(case when stage='PENDING' then amount else 0 end),0) reserved,
                       coalesce(sum(amount is null or (stage='PENDING' and created_at<?)),0) unknown_count,
                       coalesce(sum(stage='PENDING'),0) pending_count
                from (
                    select 'SETTLED' stage, estimated_cost_usd amount, created_at
                    from ai_usage_log
                    where created_at>=? and created_at<?
                    and (provider='GEMINI' or (provider='OLLAMA' and (model like '%:cloud' or model like '%-cloud')))
                    union all
                    select r.state stage, case when r.state='PENDING' then r.reserved_cost_usd else r.final_cost_usd end amount, r.created_at
                    from ai_usage_budget_reservation r
                    where r.created_at>=? and r.created_at<?
                    and not exists(select 1 from ai_usage_log l where l.id=r.id)
                ) ledger
                """, (rs, n) -> new Totals(rs.getBigDecimal("used"), rs.getBigDecimal("reserved"),
                rs.getLong("unknown_count"), rs.getLong("pending_count")), staleBefore, start, end, start, end);
    }

    Windows windows() {
        Instant instant = clock.instant();
        ZonedDateTime now = instant.atZone(SEOUL);
        LocalDate day = now.toLocalDate();
        LocalDate month = day.withDayOfMonth(1);
        return new Windows(LocalDateTime.ofInstant(instant, ZoneOffset.UTC), utc(day), utc(month),
                utc(day.plusDays(1)), utc(month.plusMonths(1)));
    }

    private LocalDateTime utc(LocalDate date) {
        return date.atStartOfDay(SEOUL).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }

    private UsageBudgetPolicy lockPolicy() {
        // A single existing settings row is a durable transactional mutex. Upsert
        // obtains an exclusive record lock even when the row is first created.
        jdbc.update("""
                insert into app_setting(SETTING_KEY,SETTING_VALUE) values(?,?)
                on duplicate key update SETTING_VALUE=SETTING_VALUE
                """, KEY, mapper.writeValueAsString(UsageBudgetPolicy.defaults()));
        String json = jdbc.queryForObject("select SETTING_VALUE from app_setting where SETTING_KEY=? for update", String.class, KEY);
        UsageBudgetPolicy policy = mapper.readValue(json, UsageBudgetPolicy.class);
        policy.validate();
        lastPolicy = policy;
        return policy;
    }

    private <T> T tx(Supplier<T> task) {
        return transaction.execute(status -> task.get());
    }
}

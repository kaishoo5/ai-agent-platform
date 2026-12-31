package com.agent.aiagent.domain.usage;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.*;

@Service
public class UsageDashboardService {

    public static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final int PAGE_SIZE = 20;
    private static final String METRICS = """
            count(*) as calls, sum(input_tokens) as input_tokens, sum(output_tokens) as output_tokens,
            sum(total_tokens) as total_tokens, count(total_tokens) as known_tokens,
            sum(estimated_cost_usd) as cost, count(estimated_cost_usd) as known_cost,
            avg(duration_ms) as avg_ms,
            coalesce(sum(status='SUCCESS'),0) as succeeded,
            coalesce(sum(status='FAILED'),0) as failed,
            coalesce(sum(status='CANCELLED'),0) as cancelled
            """;
    private final NamedParameterJdbcTemplate jdbc;
    private final UsagePricingService pricing;

    public UsageDashboardService(NamedParameterJdbcTemplate jdbc, UsagePricingService pricing) {
        this.jdbc = jdbc;
        this.pricing = pricing;
    }

    public record Summary(long calls, Long inputTokens, Long outputTokens, Long totalTokens,
                          long knownTokens, BigDecimal estimatedCostUsd, long knownCost,
                          BigDecimal avgDurationMs, long succeeded, long failed, long cancelled) {}
    public record Group(String key, String label, Summary summary) {}
    public record Detail(String id, String requestId, String roomId, String roomTitle, String provider, String model,
                         String usageType, Long inputTokens, Long outputTokens, Long totalTokens, Long thoughtTokens,
                         Long cachedTokens, Long toolTokens, long durationMs, Long providerDurationNs,
                         Long loadDurationNs, Long promptDurationNs, Long evalDurationNs, BigDecimal tokensPerSecond,
                         BigDecimal estimatedCostUsd, String costNote, String status, String createdAt) {}
    public record Dashboard(String timezone, Summary today, Summary month, Summary selected,
                            List<Group> daily, List<Group> providers, List<Group> models, List<Group> purposes,
                            List<Group> rooms, List<String> modelOptions, List<Detail> history,
                            int page, int pageSize, long totalElements, BigDecimal usdKrwRate) {}
    private record Filter(String where, Map<String, Object> args) {}

    @Transactional(readOnly = true)
    public Dashboard dashboard(LocalDate from, LocalDate to, String provider, String model, String purpose, String requestId, int page) {
        LocalDate today = LocalDate.now(SEOUL);
        if (from == null) from = today.minusDays(6);
        if (to == null) to = today;
        if (to.isBefore(from) || from.isBefore(LocalDate.of(2000, 1, 1))
                || to.isAfter(today.plusDays(1)) || from.plusDays(366).isBefore(to) || page < 0 || page > 1000000
                || (provider != null && !provider.isBlank() && !Set.of("OLLAMA", "GEMINI").contains(provider))
                || (model != null && model.length() > 500)
                || (requestId != null && requestId.length() > 36)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "조회 기간 또는 조건을 확인해 주세요 (최대 367일).");
        }
        if (purpose != null && !purpose.isBlank()) {
            try { UsageType.valueOf(purpose); }
            catch (IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "호출 목적을 확인해 주세요."); }
        }
        Filter range = filter(from, to, provider, model, purpose, requestId);
        Summary selected = summary(range);
        Summary todaySummary = summary(filter(today, today, provider, model, purpose, requestId));
        Summary month = summary(filter(today.withDayOfMonth(1), today, provider, model, purpose, requestId));
        List<Group> daily = groups(range, "date(date_add(u.created_at,interval 9 hour))",
                "date(date_add(u.created_at,interval 9 hour))", "", " order by grp asc");
        List<Group> providers = groups(range, "u.provider", "u.provider", "", " order by calls desc");
        List<Group> models = groups(range, "concat(u.provider,':',u.model)", "concat(u.provider,' · ',u.model)", "", " order by calls desc");
        List<Group> purposes = groups(range, "u.usage_type", "u.usage_type", "", " order by calls desc");
        List<Group> rooms = groups(range, "coalesce(u.room_id,'(none)')",
                "case when u.room_id is null then '내부 작업' else coalesce(r.TITLE,concat('삭제된 채팅방 ',u.room_id)) end",
                " left join chat_room r on r.ID=u.room_id", " order by calls desc limit 100");
        List<String> options = jdbc.queryForList("select distinct model from ai_usage_log order by model limit 1000", Map.of(), String.class);
        Map<String, Object> args = new HashMap<>(range.args());
        args.put("limit", PAGE_SIZE);
        args.put("offset", (long) page * PAGE_SIZE);
        List<Detail> history = jdbc.query("""
                select u.*, r.TITLE as room_title from ai_usage_log u left join chat_room r on r.ID=u.room_id
                """ + range.where() + " order by u.created_at desc,u.id desc limit :limit offset :offset", args, (rs, n) ->
                new Detail(rs.getString("id"), rs.getString("request_id"), rs.getString("room_id"), rs.getString("room_title"),
                        rs.getString("provider"), rs.getString("model"), rs.getString("usage_type"),
                        nullableLong(rs,"input_tokens"), nullableLong(rs,"output_tokens"), nullableLong(rs,"total_tokens"),
                        nullableLong(rs,"thought_tokens"), nullableLong(rs,"cached_tokens"), nullableLong(rs,"tool_tokens"),
                        rs.getLong("duration_ms"), nullableLong(rs,"provider_duration_ns"), nullableLong(rs,"load_duration_ns"),
                        nullableLong(rs,"prompt_duration_ns"), nullableLong(rs,"eval_duration_ns"), rs.getBigDecimal("tokens_per_second"),
                        rs.getBigDecimal("estimated_cost_usd"), rs.getString("cost_note"), rs.getString("status"),
                        rs.getObject("created_at", LocalDateTime.class).atOffset(ZoneOffset.UTC).toString()));
        return new Dashboard(SEOUL.getId(), todaySummary, month, selected, daily, providers, models, purposes, rooms,
                options, history, page, PAGE_SIZE, selected.calls(), pricing.fxRate());
    }

    private Filter filter(LocalDate from, LocalDate to, String provider, String model, String purpose, String requestId) {
        Map<String, Object> params = new HashMap<>();
        params.put("from", utc(from));
        params.put("until", utc(to.plusDays(1)));
        StringBuilder where = new StringBuilder(" where u.created_at >= :from and u.created_at < :until");
        if (provider != null && !provider.isBlank()) { where.append(" and u.provider=:provider"); params.put("provider",provider); }
        if (model != null && !model.isBlank()) { where.append(" and u.model=:model"); params.put("model",model); }
        if (purpose != null && !purpose.isBlank()) { where.append(" and u.usage_type=:purpose"); params.put("purpose",purpose); }
        if (requestId != null && !requestId.isBlank()) { where.append(" and u.request_id=:requestId"); params.put("requestId",requestId); }
        return new Filter(where.toString(), params);
    }

    static LocalDateTime utc(LocalDate date) {
        return date.atStartOfDay(SEOUL).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }

    private Summary summary(Filter f) {
        return jdbc.queryForObject("select " + METRICS + " from ai_usage_log u" + f.where(), f.args(), (rs,n) -> readSummary(rs));
    }

    private List<Group> groups(Filter f, String key, String name, String join, String order) {
        // All SQL expressions are fixed by the caller in this class; filter values are bound parameters.
        return jdbc.query("select " + key + " as grp," + name + " as label," + METRICS
                + " from ai_usage_log u" + join + f.where() + " group by grp,label" + order, f.args(),
                (rs,n) -> new Group(rs.getString("grp"), rs.getString("label"), readSummary(rs)));
    }

    private Summary readSummary(ResultSet rs) throws SQLException {
        return new Summary(rs.getLong("calls"), nullableLong(rs,"input_tokens"), nullableLong(rs,"output_tokens"),
                nullableLong(rs,"total_tokens"), rs.getLong("known_tokens"), rs.getBigDecimal("cost"),
                rs.getLong("known_cost"), rs.getBigDecimal("avg_ms"), rs.getLong("succeeded"),
                rs.getLong("failed"), rs.getLong("cancelled"));
    }

    private static Long nullableLong(ResultSet rs, String name) throws SQLException {
        long value = rs.getLong(name);
        return rs.wasNull() ? null : value;
    }
}

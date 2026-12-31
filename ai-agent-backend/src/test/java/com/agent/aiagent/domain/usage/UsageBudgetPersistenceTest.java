package com.agent.aiagent.domain.usage;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

@SpringBootTest
class UsageBudgetPersistenceTest {
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager manager;
    @Autowired private ObjectMapper mapper;

    private static final UsagePricingService.Price PRICE = new UsagePricingService.Price("fixture",
            BigDecimal.ONE, BigDecimal.ONE, new BigDecimal("0.1"), null, null, null, null, false);
    private static final UsageBudgetEstimate ONE = new UsageBudgetEstimate(1_000_000, 0, false);
    private static final Instant FIRST = Instant.parse("2030-12-31T15:00:00Z"); // 2031-01-01 00:00 KST

    private UsageBudgetService service(Instant time) {
        return new UsageBudgetService(jdbc, mapper, mock(UsagePricingService.class), manager, Clock.fixed(time, ZoneOffset.UTC));
    }

    private UsageBudgetPolicy policy(boolean enabled, String day, String month, boolean auto, boolean unknown) {
        return new UsageBudgetPolicy(enabled, day == null ? null : new BigDecimal(day),
                month == null ? null : new BigDecimal(month), 80, 90, auto, unknown);
    }

    @Test
    void concurrentAdmissionExactBoundaryDelayedLogSettlementAndRestart() throws Exception {
        String original = original();
        var ids = new ArrayList<String>();
        var service = service(FIRST);
        try {
            service.save(policy(true, "3", "10", true, true));
            for (int i=0;i<12;i++) ids.add(UUID.randomUUID().toString());
            List<UsageBudgetService.Admission> accepted = new ArrayList<>();
            var start = new CountDownLatch(1);
            try (var pool = Executors.newFixedThreadPool(12)) {
                List<Future<UsageBudgetService.Admission>> futures = ids.stream().map(id -> pool.submit(() -> {
                    start.await();
                    try { return service.admit(id,"GEMINI","fixture",PRICE,ONE); }
                    catch (BudgetBlockedException denied) { return null; }
                })).toList();
                start.countDown();
                for (var future : futures) {
                    var result = future.get(15, TimeUnit.SECONDS);
                    if (result != null) accepted.add(result);
                }
            }
            assertThat(accepted).hasSize(3);
            assertThat(service.status().daily().reservedUsd()).isEqualByComparingTo("3");
            assertThat(service.status().blocked()).isTrue();
            assertThat(service.status().daily().usedUsd()).isEqualByComparingTo("0");
            assertThat(service(FIRST).status().daily().pendingCount()).isEqualTo(3); // persisted across a service restart
            var first = accepted.getFirst();
            service.settle(first,new BigDecimal("0.75"));
            assertThat(service.status().daily().usedUsd()).isEqualByComparingTo("0.75");
            assertThat(service.status().daily().reservedUsd()).isEqualByComparingTo("2");
            // No async usage log yet; the final amount is already visible.
            String next = UUID.randomUUID().toString();
            ids.add(next);
            var quarter = service.admit(next,"GEMINI","fixture",PRICE,new UsageBudgetEstimate(250_000,0,false));
            assertThat(quarter).isNotNull();
            assertThat(service.status().daily().reservedUsd()).isEqualByComparingTo("2.25");
            assertThat(service.status().blocked()).isTrue();

            jdbc.update("""
                    insert into ai_usage_log(id,request_id,provider,model,usage_type,duration_ms,estimated_cost_usd,cost_note,status,created_at)
                    values(?,?,?,?,?,0,?,'STANDARD_ESTIMATE','SUCCESS',?)
                    """, first.id(), UUID.randomUUID().toString(),"GEMINI","fixture","CHAT",new BigDecimal("0.75"), first.createdAt());
            // Durable log exists but reservation deletion has not happened yet.
            assertThat(service.status().daily().usedUsd()).isEqualByComparingTo("0.75");
            service.logged(first);
            assertThat(service.status().daily().usedUsd()).isEqualByComparingTo("0.75");
            assertThatThrownBy(() -> service.admit(UUID.randomUUID().toString(),"GEMINI","fixture",PRICE,ONE))
                    .isInstanceOf(BudgetBlockedException.class);
            assertThat(service.admit(UUID.randomUUID().toString(),"OLLAMA","local:latest",null,null)).isNull();
        } finally { cleanup(ids,original); }
    }

    @Test
    void dayMonthAndYearBoundaryIndependenceWarningOnlyAndUnknownCosts() {
        String original = original();
        List<String> ids = new ArrayList<>();
        var december = service(FIRST.minusSeconds(1));
        var january = service(FIRST);
        try {
            december.save(policy(true,null,"1",true,true));
            String decId = UUID.randomUUID().toString(); ids.add(decId);
            december.settle(december.admit(decId,"GEMINI","fixture",PRICE,ONE), BigDecimal.ONE);
            assertThat(december.status().blocked()).isTrue();
            assertThat(january.status().monthly().usedUsd()).isEqualByComparingTo("0");
            assertThat(january.status().monthly().nextReset()).startsWith("2031-02-01T00:00");
            String janId = UUID.randomUUID().toString(); ids.add(janId);
            january.settle(january.admit(janId,"GEMINI","fixture",PRICE,ONE), BigDecimal.ONE);
            var nextDay = service(FIRST.plusSeconds(86400));
            assertThat(nextDay.status().daily().usedUsd()).isEqualByComparingTo("0");
            assertThat(nextDay.status().monthly().usedUsd()).isEqualByComparingTo("1");
            assertThat(nextDay.status().blocked()).isTrue();

            january.save(policy(true,"1",null,false,false)); // warning only
            assertThat(january.status().daily().state()).isEqualTo("WARNING");
            assertThat(january.status().blocked()).isFalse();
            String unknown = UUID.randomUUID().toString(); ids.add(unknown);
            var admission = january.admit(unknown,"GEMINI","unknown",null,ONE);
            january.settle(admission,null);
            assertThat(january.status().daily().unknownCount()).isEqualTo(1);
            assertThat(january.status().daily().remainingUsd()).isNull();
            january.save(policy(true,"10",null,false,true));
            assertThat(january.status().blocked()).isTrue();
            assertThatThrownBy(() -> january.admit(UUID.randomUUID().toString(),"GEMINI","fixture",PRICE,ONE))
                    .isInstanceOf(BudgetBlockedException.class);
            assertThat(nextDay.status().blocked()).isFalse(); // daily-only unknown window reset
            assertThatThrownBy(() -> nextDay.admit(UUID.randomUUID().toString(),"OLLAMA","remote:cloud",null,null))
                    .isInstanceOf(BudgetBlockedException.class);

            january.save(policy(false,"0","0",true,true));
            String off = UUID.randomUUID().toString(); ids.add(off);
            assertThat(january.admit(off,"GEMINI","unknown",null,null)).isNotNull();
            assertThat(january.status().blocked()).isFalse();
        } finally { cleanup(ids,original); }
    }

    @Test
    void exactWarningsAndProvisionalRequestThatWouldExceedAreDistinguished() {
        String original = original();
        List<String> ids = new ArrayList<>();
        var service = service(FIRST.plusSeconds(3600));
        try {
            service.save(policy(true,"10",null,true,true));
            String id = UUID.randomUUID().toString(); ids.add(id);
            service.settle(service.admit(id,"GEMINI","fixture",PRICE,ONE),new BigDecimal("8"));
            assertThat(service.status().daily().state()).isEqualTo("CAUTION");
            assertThat(service.status().daily().usedPercent()).isEqualByComparingTo("80");
            String id2 = UUID.randomUUID().toString(); ids.add(id2);
            var second = service.admit(id2,"GEMINI","fixture",PRICE,ONE);
            assertThat(service.status().daily().state()).isEqualTo("WARNING");
            assertThat(service.status().daily().usedPercent()).isEqualByComparingTo("90");
            assertThatThrownBy(() -> service.admit(UUID.randomUUID().toString(),"GEMINI","fixture",PRICE,new UsageBudgetEstimate(1_000_001,0,false)))
                    .isInstanceOf(BudgetBlockedException.class).hasMessageContaining("예약액");
            service.settle(second,new BigDecimal("2.15")); // actual can exceed provisional estimate
            assertThat(service.status().daily().usedUsd()).isEqualByComparingTo("10.15");
            assertThat(service.status().blocked()).isTrue();
        } finally { cleanup(ids,original); }
    }

    private String original() {
        List<String> rows = jdbc.queryForList("select SETTING_VALUE from app_setting where SETTING_KEY=?",String.class,UsageBudgetService.KEY);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private void cleanup(List<String> ids, String original) {
        for (String id : ids) {
            jdbc.update("delete from ai_usage_log where id=?",id);
            jdbc.update("delete from ai_usage_budget_reservation where id=?",id);
        }
        if(original == null) jdbc.update("delete from app_setting where SETTING_KEY=?",UsageBudgetService.KEY);
        else jdbc.update("update app_setting set SETTING_VALUE=? where SETTING_KEY=?",original,UsageBudgetService.KEY);
    }
}

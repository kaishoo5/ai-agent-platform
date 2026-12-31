package com.agent.aiagent.domain.usage;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class UsageBudgetGuardTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final Clock clock = Clock.fixed(Instant.parse("2030-12-31T15:00:00Z"), ZoneOffset.UTC);

    @Test
    void databaseOutageFailsClosedForEnforcementButLocalAndKnownOffContinue() {
        var enabled = fixture(new UsageBudgetPolicy(true, BigDecimal.TEN, null,80,90,true,true));
        assertThatThrownBy(() -> enabled.admit("id","GEMINI","model",null,null)).isInstanceOf(BudgetBlockedException.class).hasMessageContaining("DB 장애");
        assertThat(enabled.admit("local","OLLAMA","local:latest",null,null)).isNull();
        var disabled = fixture(UsageBudgetPolicy.defaults());
        assertThat(disabled.admit("id","GEMINI","model",null,null)).isNull();
        var unknown = fixture(null);
        assertThatThrownBy(() -> unknown.admit("id","GEMINI","model",null,null)).isInstanceOf(BudgetBlockedException.class);
    }

    @Test
    void estimateIsConservativeAndNeverInventsZeroForMissingPrice() {
        var estimate = UsageBudgetEstimate.gemini(Map.of("contents",ListSupport.content(),
                "generationConfig",Map.of("maxOutputTokens",32)),false);
        assertThat(estimate.inputUnits()).isPositive();
        assertThat(estimate.outputUnits()).isEqualTo(1088);
        var price = new UsagePricingService.Price("model",BigDecimal.ONE,BigDecimal.TEN,new BigDecimal("0.1"),
                100L,new BigDecimal("2"),new BigDecimal("20"),new BigDecimal("0.2"),false);
        assertThat(estimate.reserve("GEMINI",price)).isPositive();
        assertThat(estimate.reserve("GEMINI",null)).isNull();
        assertThat(new UsageBudgetEstimate(10,10,true).reserve("GEMINI",price)).isNull();
        assertThat(estimate.reserve("OLLAMA",price)).isNull();
        assertThatThrownBy(() -> new UsageBudgetPolicy(true,new BigDecimal("-1"),null,90,80,true,true).validate())
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }

    private UsageBudgetService fixture(UsageBudgetPolicy policy) {
        var jdbc = mock(JdbcTemplate.class);
        var manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        var service = new UsageBudgetService(jdbc,mapper,mock(UsagePricingService.class),manager,clock);
        if(policy != null) {
            when(jdbc.queryForObject(anyString(),eq(String.class),anyString())).thenReturn(mapper.writeValueAsString(policy));
            service.initialize();
        }
        when(jdbc.update(anyString(),any(Object[].class))).thenThrow(new DataAccessResourceFailureException("fixture"));
        return service;
    }

    private static class ListSupport {
        static java.util.List<String> content() { return java.util.List.of("fixture"); }
    }
}

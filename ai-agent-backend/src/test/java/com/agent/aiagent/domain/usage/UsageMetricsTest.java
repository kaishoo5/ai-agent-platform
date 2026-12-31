package com.agent.aiagent.domain.usage;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class UsageMetricsTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void geminiUsesExactFieldsAndDoesNotDoubleCountCacheOrThoughts() {
        var metrics = UsageMetrics.gemini(mapper.readTree("""
                {"usageMetadata":{"promptTokenCount":1000,"candidatesTokenCount":100,"totalTokenCount":1150,
                "thoughtsTokenCount":50,"cachedContentTokenCount":200,"toolUsePromptTokenCount":0}}
                """));
        assertThat(metrics.inputTokens()).isEqualTo(1000);
        assertThat(metrics.outputTokens()).isEqualTo(100);
        assertThat(metrics.totalTokens()).isEqualTo(1150);
        assertThat(metrics.thoughtTokens()).isEqualTo(50);
        assertThat(metrics.cachedTokens()).isEqualTo(200);
        var price = new UsagePricingService.Price("gemini-test", new BigDecimal("1"), new BigDecimal("2"),
                new BigDecimal("0.1"), 900L, new BigDecimal("3"), new BigDecimal("4"), new BigDecimal("0.3"), false);
        var result = UsagePricingService.estimate("GEMINI","gemini-test",price,metrics,false,"SUCCESS");
        // high tier: (800 * 3 + 200 * .3 + 150 * 4) / 1M
        assertThat(result.usd()).isEqualByComparingTo("0.00306");
        assertThat(UsagePricingService.estimate("GEMINI","gemini-test",null,metrics,false,"SUCCESS").usd()).isNull();
        assertThat(UsagePricingService.estimate("GEMINI","gemini-test",price,metrics,false,"CANCELLED").usd()).isNull();
    }

    @Test
    void missingCountsStayNullAndUnreportedCacheDoesNotClaimDiscount() {
        assertThat(UsageMetrics.gemini(mapper.readTree("{\"usageMetadata\":{}}"))).isNull();
        var missing = UsageMetrics.gemini(mapper.readTree("{\"usageMetadata\":{\"promptTokenCount\":10}}"));
        assertThat(missing.outputTokens()).isNull();
        assertThat(missing.cachedTokens()).isNull();
        assertThat(missing.totalTokens()).isNull();
        var complete = UsageMetrics.gemini(mapper.readTree("""
                {"usageMetadata":{"promptTokenCount":10,"candidatesTokenCount":5,"totalTokenCount":15}}
                """));
        var price = new UsagePricingService.Price("test", BigDecimal.ONE, BigDecimal.valueOf(2),
                new BigDecimal("0.1"), null,null,null,null,false);
        assertThat(UsagePricingService.estimate("GEMINI","test",price,missing,false,"SUCCESS").usd()).isNull();
        var cost = UsagePricingService.estimate("GEMINI","test",price,complete,false,"SUCCESS");
        assertThat(cost.usd()).isEqualByComparingTo("0.00002");
        assertThat(cost.note()).isEqualTo("NO_CACHE_DISCOUNT_REPORTED");
        assertThat(complete.thoughtTokens()).isNull();
        assertThat(complete.cachedTokens()).isNull();
        var unsupported = UsageMetrics.gemini(mapper.readTree("""
                {"usageMetadata":{"promptTokenCount":10,"candidatesTokenCount":5,"totalTokenCount":15,"serviceTier":"flex"}}
                """));
        assertThat(UsagePricingService.estimate("GEMINI","test",price,unsupported,false,"SUCCESS").usd()).isNull();
    }

    @Test
    void ollamaOnlySumsKnownFieldsAndUsesEvaluationNanosecondsForSpeed() {
        var m = UsageMetrics.ollama(30L, 20L, null, 3000000000L, 100L, 200L, 500000000L);
        assertThat(m.totalTokens()).isEqualTo(50L);
        assertThat(m.tokensPerSecond()).isEqualByComparingTo("40");
        assertThat(m.thoughtTokens()).isNull();
        assertThat(UsageMetrics.ollama(30L,null,null,null,null,null,null).totalTokens()).isNull();
        assertThat(UsagePricingService.estimate("OLLAMA","local",null,m,false,"FAILED").usd()).isEqualByComparingTo("0");
        assertThat(UsagePricingService.estimate("OLLAMA","model:cloud",null,m,false,"SUCCESS").usd()).isNull();
    }
}

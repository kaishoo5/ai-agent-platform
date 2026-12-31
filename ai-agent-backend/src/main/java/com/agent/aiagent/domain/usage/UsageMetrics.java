package com.agent.aiagent.domain.usage;

import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.math.RoundingMode;

public record UsageMetrics(
        Long inputTokens, Long outputTokens, Long totalTokens, Long thoughtTokens, Long cachedTokens,
        Long toolTokens, Long providerDurationNs, Long loadDurationNs, Long promptDurationNs,
        Long evalDurationNs, BigDecimal tokensPerSecond, boolean nonText, boolean unsupportedBilling
) {
    public static final UsageMetrics EMPTY = new UsageMetrics(null, null, null, null, null, null,
            null, null, null, null, null, false, false);

    public static UsageMetrics gemini(JsonNode root) {
        JsonNode usage = root.path("usageMetadata");
        if (!usage.isObject()) return null;
        boolean valid = false;
        for (String field : new String[]{"promptTokenCount", "candidatesTokenCount", "totalTokenCount",
                "thoughtsTokenCount", "cachedContentTokenCount", "toolUsePromptTokenCount"}) {
            if (number(usage, field) != null) valid = true;
        }
        if (!valid) return null;
        boolean media = false;
        boolean unsupported = false;
        for (String field : new String[]{"promptTokensDetails", "cacheTokensDetails", "candidatesTokensDetails"}) {
            for (JsonNode detail : usage.path(field)) {
                String modality = detail.path("modality").asText("");
                if (!modality.isBlank() && !"TEXT".equalsIgnoreCase(modality)) {
                    if ("candidatesTokensDetails".equals(field)) unsupported = true;
                    else media = true;
                }
            }
        }
        String tier = usage.path("serviceTier").asText(root.path("serviceTier").asText(""));
        if (!tier.isBlank() && !"standard".equalsIgnoreCase(tier) && !"unspecified".equalsIgnoreCase(tier)) unsupported = true;
        Long tool = number(usage, "toolUsePromptTokenCount");
        if (tool != null && tool > 0) unsupported = true;
        return new UsageMetrics(number(usage, "promptTokenCount"), number(usage, "candidatesTokenCount"),
                number(usage, "totalTokenCount"), number(usage, "thoughtsTokenCount"),
                number(usage, "cachedContentTokenCount"), tool, null, null, null, null, null, media, unsupported);
    }

    public static UsageMetrics ollama(Long input, Long output, Long cached, Long totalNs,
                                      Long loadNs, Long promptNs, Long evalNs) {
        input = nonnegative(input);
        output = nonnegative(output);
        cached = nonnegative(cached);
        totalNs = nonnegative(totalNs);
        loadNs = nonnegative(loadNs);
        promptNs = nonnegative(promptNs);
        evalNs = nonnegative(evalNs);
        Long total = null;
        if (input != null && output != null && input >= 0 && output >= 0 && input <= Long.MAX_VALUE - output) {
            total = input + output;
        }
        BigDecimal speed = output != null && evalNs != null && evalNs > 0
                ? BigDecimal.valueOf(output).multiply(BigDecimal.valueOf(1_000_000_000L))
                    .divide(BigDecimal.valueOf(evalNs), 4, RoundingMode.HALF_UP) : null;
        return new UsageMetrics(input, output, total, null, cached, null, totalNs, loadNs, promptNs, evalNs, speed, false, false);
    }

    private static Long nonnegative(Long value) {
        return value != null && value >= 0 ? value : null;
    }

    private static Long number(JsonNode node, String key) {
        JsonNode value = node.path(key);
        return value.isIntegralNumber() && value.canConvertToLong() && value.asLong() >= 0 ? value.asLong() : null;
    }
}

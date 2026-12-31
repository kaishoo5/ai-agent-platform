package com.agent.aiagent.domain.usage;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.Map;

/** A provisional reservation, not a provider token count or guaranteed ceiling. */
public record UsageBudgetEstimate(long inputUnits, long outputUnits, boolean media) {

    public static UsageBudgetEstimate gemini(Map<String, Object> body, boolean media) {
        // Approximate a conservative size from the actual serialized payload structure without
        // allocating a second copy of potentially very large base64 images or calling countTokens.
        long input = Math.max(media ? 65_536 : 1, size(body));
        Object config = body.get("generationConfig");
        long max = config instanceof Map<?, ?> map && map.get("maxOutputTokens") instanceof Number n
                ? Math.max(1, n.longValue()) : 8192;
        // Include a buffer for reasoning tokens; the provider can exceed this estimate.
        long output = Math.min(max, 1_000_000_000L) * 2 + 1024;
        return new UsageBudgetEstimate(input, output, media);
    }

    public static boolean paid(String provider, String model) {
        String name = model == null ? "" : model.toLowerCase(java.util.Locale.ROOT);
        return "GEMINI".equals(provider) || ("OLLAMA".equals(provider)
                && (name.endsWith(":cloud") || name.endsWith("-cloud")));
    }

    public BigDecimal reserve(String provider, UsagePricingService.Price price) {
        if (!"GEMINI".equals(provider) || price == null || (media && !price.multimodalSameRate())
                || price.inputRate() == null || price.outputRate() == null
                || price.cacheRate() == null
                || (price.longThreshold() != null && (price.longInputRate() == null
                    || price.longOutputRate() == null || price.longCacheRate() == null))) {
            return null; // unknown price/possible cache or media billing
        }
        // No speculative cache discount and use the highest known rate across tiers.
        BigDecimal in = price.inputRate().max(price.cacheRate());
        BigDecimal out = price.outputRate();
        if (price.longThreshold() != null) {
            in = in.max(price.longInputRate()).max(price.longCacheRate());
            out = out.max(price.longOutputRate());
        }
        return in.multiply(BigDecimal.valueOf(inputUnits)).add(out.multiply(BigDecimal.valueOf(outputUnits)))
                .divide(BigDecimal.valueOf(1_000_000), 12, RoundingMode.CEILING);
    }

    private static long size(Object value) {
        if (value instanceof String text) return Math.min(1_000_000_000L, (long) text.length() * 3 + 2);
        if (value instanceof Map<?, ?> map) {
            long sum = 2;
            for (var entry : map.entrySet()) {
                sum = Math.min(1_000_000_000L, sum + size(entry.getKey()) + size(entry.getValue()) + 2);
            }
            return sum;
        }
        if (value instanceof Collection<?> list) {
            long sum = 2;
            for (Object item : list) sum = Math.min(1_000_000_000L, sum + size(item) + 1);
            return sum;
        }
        return 32;
    }
}

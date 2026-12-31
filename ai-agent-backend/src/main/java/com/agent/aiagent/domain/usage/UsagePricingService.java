package com.agent.aiagent.domain.usage;

import com.agent.aiagent.settings.entity.AppSetting;
import com.agent.aiagent.settings.repository.AppSettingRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class UsagePricingService {
    public static final String FX_KEY = "AI_USAGE_USD_KRW_RATE";
    public static final String PRICING_SOURCE = "https://ai.google.dev/gemini-api/docs/pricing";

    public record Price(String model, BigDecimal inputRate, BigDecimal outputRate, BigDecimal cacheRate,
                        Long longThreshold, BigDecimal longInputRate, BigDecimal longOutputRate,
                        BigDecimal longCacheRate, boolean multimodalSameRate) {}
    public record Estimate(BigDecimal usd, String note) {}

    private final JdbcTemplate jdbc;
    private final AppSettingRepository settings;
    private volatile Map<String, Price> prices = Map.of();

    public UsagePricingService(JdbcTemplate jdbc, AppSettingRepository settings) {
        this.jdbc = jdbc;
        this.settings = settings;
    }

    @EventListener(ApplicationReadyEvent.class)
    public synchronized void load() {
        try {
            Map<String, Price> loaded = new LinkedHashMap<>();
            jdbc.query("select * from ai_usage_price", rs -> {
                var p = new Price(rs.getString("model"), rs.getBigDecimal("input_rate"), rs.getBigDecimal("output_rate"),
                        rs.getBigDecimal("cache_rate"), rs.getObject("long_threshold", Long.class),
                        rs.getBigDecimal("long_input_rate"), rs.getBigDecimal("long_output_rate"),
                        rs.getBigDecimal("long_cache_rate"), rs.getBoolean("multimodal_same_rate"));
                loaded.put(p.model(), p);
            });
            prices = Map.copyOf(loaded);
        } catch (Exception failure) {
            log.warn("AI usage price load failed; estimates unavailable.");
        }
    }

    public Price snapshot(String model) {
        return prices.get(model);
    }

    public List<Price> list() {
        return prices.values().stream().sorted(java.util.Comparator.comparing(Price::model)).toList();
    }

    public synchronized Price save(Price p) {
        if (p == null || p.model() == null || !p.model().matches("[A-Za-z0-9._:-]{1,191}")
                || !rate(p.inputRate(), false) || !rate(p.outputRate(), false) || !rate(p.cacheRate(), true)
                || !rate(p.longInputRate(), true) || !rate(p.longOutputRate(), true) || !rate(p.longCacheRate(), true)
                || (p.longThreshold() != null && (p.longThreshold() <= 0 || p.longInputRate() == null || p.longOutputRate() == null))
                || (p.longThreshold() == null && (p.longInputRate() != null || p.longOutputRate() != null || p.longCacheRate() != null))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "모델 및 단가 입력값을 확인해 주세요.");
        }
        jdbc.update("""
                insert into ai_usage_price(model,input_rate,output_rate,cache_rate,long_threshold,long_input_rate,long_output_rate,long_cache_rate,multimodal_same_rate)
                values(?,?,?,?,?,?,?,?,?) on duplicate key update
                input_rate=values(input_rate),output_rate=values(output_rate),cache_rate=values(cache_rate),
                long_threshold=values(long_threshold),long_input_rate=values(long_input_rate),
                long_output_rate=values(long_output_rate),long_cache_rate=values(long_cache_rate),
                multimodal_same_rate=values(multimodal_same_rate)
                """, p.model(), p.inputRate(), p.outputRate(), p.cacheRate(), p.longThreshold(),
                p.longInputRate(), p.longOutputRate(), p.longCacheRate(), p.multimodalSameRate());
        Map<String, Price> copy = new LinkedHashMap<>(prices);
        copy.put(p.model(), p);
        prices = Map.copyOf(copy);
        return p;
    }

    public synchronized void delete(String model) {
        jdbc.update("delete from ai_usage_price where model=?", model);
        Map<String, Price> copy = new LinkedHashMap<>(prices);
        copy.remove(model);
        prices = Map.copyOf(copy);
    }

    public BigDecimal fxRate() {
        return settings.findById(FX_KEY).map(AppSetting::getValue).filter(v -> !v.isBlank())
                .map(BigDecimal::new).orElse(null);
    }

    public BigDecimal saveFx(BigDecimal rate) {
        if (rate != null && (!rate(rate, false) || rate.signum() == 0)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "환율은 양수여야 합니다.");
        }
        AppSetting setting = settings.findById(FX_KEY).orElseGet(() -> new AppSetting(FX_KEY, ""));
        setting.updateValue(rate == null ? "" : rate.toPlainString());
        settings.save(setting);
        return rate;
    }

    private boolean rate(BigDecimal value, boolean optional) {
        return value == null ? optional : value.signum() >= 0 && value.scale() <= 8
                && value.compareTo(new BigDecimal("1000000000")) < 0;
    }

    public static Estimate estimate(String provider, String model, Price price, UsageMetrics m, boolean mediaInput, String status) {
        if ("OLLAMA".equals(provider)) {
            // Explicit cloud tags cannot be treated as free local inference.
            if (model.endsWith(":cloud") || model.endsWith("-cloud")) return new Estimate(null, "UNSUPPORTED_BILLING");
            return new Estimate(BigDecimal.ZERO, "LOCAL_NO_API_COST");
        }
        if (price == null) return new Estimate(null, "NO_PRICE");
        if (!"SUCCESS".equals(status)) return new Estimate(null, "INCOMPLETE_CALL");
        if (m.unsupportedBilling() || ((mediaInput || m.nonText()) && !price.multimodalSameRate())) {
            return new Estimate(null, "UNSUPPORTED_BILLING");
        }
        if (m.toolTokens() != null && m.toolTokens() > 0) return new Estimate(null, "UNSUPPORTED_BILLING");
        if (m.inputTokens() == null || m.outputTokens() == null || m.totalTokens() == null) return new Estimate(null, "MISSING_TOKENS");
        long input = m.inputTokens(), output = m.outputTokens();
        long thought;
        if (m.thoughtTokens() != null) thought = m.thoughtTokens();
        else if (m.totalTokens() != null && BigDecimal.valueOf(input).add(BigDecimal.valueOf(output)).compareTo(BigDecimal.valueOf(m.totalTokens())) == 0) thought = 0;
        else return new Estimate(null, "MISSING_TOKENS");
        if (m.totalTokens() != null && BigDecimal.valueOf(input).add(BigDecimal.valueOf(output))
                .add(BigDecimal.valueOf(thought)).compareTo(BigDecimal.valueOf(m.totalTokens())) != 0) {
            return new Estimate(null, "UNSUPPORTED_BILLING");
        }
        boolean high = price.longThreshold() != null && input > price.longThreshold();
        BigDecimal inRate = high ? price.longInputRate() : price.inputRate();
        BigDecimal outRate = high ? price.longOutputRate() : price.outputRate();
        BigDecimal cacheRate = high ? price.longCacheRate() : price.cacheRate();
        // Unreported cache data remains NULL in the log. Estimate full input rate
        // without assuming a cache discount; clearly identify this upper estimate.
        long cached = m.cachedTokens() == null ? 0 : m.cachedTokens();
        if (cached > input || (cached > 0 && cacheRate == null)) return new Estimate(null, "CACHE_PRICE_MISSING");
        BigDecimal cost = BigDecimal.valueOf(input - cached).multiply(inRate)
                .add(BigDecimal.valueOf(output).add(BigDecimal.valueOf(thought)).multiply(outRate));
        if (cached > 0) cost = cost.add(BigDecimal.valueOf(cached).multiply(cacheRate));
        return new Estimate(cost.divide(BigDecimal.valueOf(1_000_000), 12, RoundingMode.HALF_UP),
                m.cachedTokens() == null ? "NO_CACHE_DISCOUNT_REPORTED" : "STANDARD_ESTIMATE");
    }
}

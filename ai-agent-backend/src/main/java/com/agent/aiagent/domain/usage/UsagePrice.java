package com.agent.aiagent.domain.usage;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;

@Entity
@Table(name = "ai_usage_price")
public class UsagePrice {
    @Id
    @Column(name = "model", length = 191)
    String model;
    @Column(name = "input_rate", precision = 18, scale = 8, nullable = false)
    BigDecimal inputRate;
    @Column(name = "output_rate", precision = 18, scale = 8, nullable = false)
    BigDecimal outputRate;
    @Column(name = "cache_rate", precision = 18, scale = 8)
    BigDecimal cacheRate;
    @Column(name = "long_threshold")
    Long longThreshold;
    @Column(name = "long_input_rate", precision = 18, scale = 8)
    BigDecimal longInputRate;
    @Column(name = "long_output_rate", precision = 18, scale = 8)
    BigDecimal longOutputRate;
    @Column(name = "long_cache_rate", precision = 18, scale = 8)
    BigDecimal longCacheRate;
    @Column(name = "multimodal_same_rate", nullable = false)
    boolean multimodalSameRate;
}

package com.agent.aiagent.domain.usage;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "ai_usage_log", indexes = {
        @Index(name = "idx_usage_created", columnList = "created_at"),
        @Index(name = "idx_usage_model", columnList = "provider,model,created_at"),
        @Index(name = "idx_usage_room", columnList = "room_id,created_at"),
        @Index(name = "idx_usage_type", columnList = "usage_type,created_at"),
        @Index(name = "idx_usage_request", columnList = "request_id")
})
public class UsageLog {
    @Id @Column(length = 36)
    String id;
    @Column(name = "request_id", length = 36, nullable = false)
    String requestId;
    @Column(name = "room_id", length = 36)
    String roomId;
    @Column(length = 16, nullable = false)
    String provider;
    @Column(length = 500, nullable = false)
    String model;
    @Column(name = "usage_type", length = 30, nullable = false)
    String usageType;
    @Column(name = "input_tokens") Long inputTokens;
    @Column(name = "output_tokens") Long outputTokens;
    @Column(name = "total_tokens") Long totalTokens;
    @Column(name = "thought_tokens") Long thoughtTokens;
    @Column(name = "cached_tokens") Long cachedTokens;
    @Column(name = "tool_tokens") Long toolTokens;
    @Column(name = "duration_ms", nullable = false) long durationMs;
    @Column(name = "provider_duration_ns") Long providerDurationNs;
    @Column(name = "load_duration_ns") Long loadDurationNs;
    @Column(name = "prompt_duration_ns") Long promptDurationNs;
    @Column(name = "eval_duration_ns") Long evalDurationNs;
    @Column(name = "tokens_per_second", precision = 24, scale = 4) BigDecimal tokensPerSecond;
    @Column(name = "estimated_cost_usd", precision = 24, scale = 12) BigDecimal estimatedCostUsd;
    @Column(name = "cost_note", length = 40, nullable = false) String costNote;
    @Column(length = 16, nullable = false) String status;
    @Column(name = "created_at", nullable = false) LocalDateTime createdAt;
}

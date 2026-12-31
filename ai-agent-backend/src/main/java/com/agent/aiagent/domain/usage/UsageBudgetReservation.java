package com.agent.aiagent.domain.usage;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "ai_usage_budget_reservation", indexes = @Index(name = "idx_budget_reservation_created", columnList = "created_at"))
public class UsageBudgetReservation {
    @Id @Column(length = 36)
    String id;
    @Column(name = "created_at", nullable = false)
    LocalDateTime createdAt;
    @Column(name = "reserved_cost_usd", precision = 24, scale = 12)
    BigDecimal reservedCostUsd;
    @Column(name = "final_cost_usd", precision = 24, scale = 12)
    BigDecimal finalCostUsd;
    @Column(name = "state", length = 16, nullable = false)
    String state;
}

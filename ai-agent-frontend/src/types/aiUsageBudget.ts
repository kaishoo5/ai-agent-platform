export interface UsageBudgetPolicy {
    enabled: boolean;
    dailyLimitUsd: number | null;
    monthlyLimitUsd: number | null;
    warningPercent: number;
    criticalPercent: number;
    autoBlock: boolean;
    blockUnknown: boolean;
}

export interface UsageBudgetPeriod {
    usedUsd: number;
    reservedUsd: number;
    limitUsd: number | null;
    remainingUsd: number | null;
    usedPercent: number | null;
    unknownCount: number;
    pendingCount: number;
    nextReset: string;
    state: "NORMAL" | "CAUTION" | "WARNING" | "BLOCKED" | "OFF";
}

export interface UsageBudgetStatus {
    policy: UsageBudgetPolicy;
    daily: UsageBudgetPeriod;
    monthly: UsageBudgetPeriod;
    blocked: boolean;
    reason: string | null;
    usdKrwRate: number | null;
}

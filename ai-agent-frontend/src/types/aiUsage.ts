export interface UsageSummary {
    calls: number;
    inputTokens: number | null;
    outputTokens: number | null;
    totalTokens: number | null;
    knownTokens: number;
    estimatedCostUsd: number | null;
    knownCost: number;
    avgDurationMs: number | null;
    succeeded: number;
    failed: number;
    cancelled: number;
}

export interface UsageGroup {
    key: string;
    label: string;
    summary: UsageSummary;
}

export interface UsageDetail {
    id: string;
    requestId: string;
    roomId: string | null;
    roomTitle: string | null;
    provider: string;
    model: string;
    usageType: string;
    inputTokens: number | null;
    outputTokens: number | null;
    totalTokens: number | null;
    thoughtTokens: number | null;
    cachedTokens: number | null;
    toolTokens: number | null;
    durationMs: number;
    providerDurationNs: number | null;
    loadDurationNs: number | null;
    promptDurationNs: number | null;
    evalDurationNs: number | null;
    tokensPerSecond: number | null;
    estimatedCostUsd: number | null;
    costNote: string;
    status: string;
    createdAt: string;
}

export interface UsageDashboard {
    timezone: string;
    today: UsageSummary;
    month: UsageSummary;
    selected: UsageSummary;
    daily: UsageGroup[];
    providers: UsageGroup[];
    models: UsageGroup[];
    purposes: UsageGroup[];
    rooms: UsageGroup[];
    modelOptions: string[];
    history: UsageDetail[];
    page: number;
    pageSize: number;
    totalElements: number;
    usdKrwRate: number | null;
}

export interface UsageFilter {
    from: string;
    to: string;
    provider: string;
    model: string;
    purpose: string;
    requestId: string;
}

export interface UsagePrice {
    model: string;
    inputRate: number;
    outputRate: number;
    cacheRate: number | null;
    longThreshold: number | null;
    longInputRate: number | null;
    longOutputRate: number | null;
    longCacheRate: number | null;
    multimodalSameRate: boolean;
}

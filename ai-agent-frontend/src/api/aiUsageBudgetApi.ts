import api from "./api";
import type {UsageBudgetPolicy, UsageBudgetStatus} from "../types/aiUsageBudget";

export async function getUsageBudget(signal?: AbortSignal) {
    return (await api.get<UsageBudgetStatus>("/api/usage/budget", {signal})).data;
}

export async function saveUsageBudget(policy: UsageBudgetPolicy) {
    return (await api.put<UsageBudgetStatus>("/api/usage/budget", policy)).data;
}

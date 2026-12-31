import api from "./api";
import type {UsageDashboard, UsageFilter, UsagePrice} from "../types/aiUsage";

export async function getUsageDashboard(filter: UsageFilter, page: number, signal: AbortSignal) {
    return (await api.get<UsageDashboard>("/api/usage/dashboard", {params: {...filter, page}, signal})).data;
}

export async function getUsagePrices(signal?: AbortSignal) {
    return (await api.get<UsagePrice[]>("/api/usage/prices", {signal})).data;
}

export async function saveUsagePrice(price: UsagePrice) {
    return (await api.put<UsagePrice>("/api/usage/prices", price)).data;
}

export async function deleteUsagePrice(model: string) {
    await api.delete(`/api/usage/prices/${encodeURIComponent(model)}`);
}

export async function saveUsageFx(rate: number | null) {
    return (await api.put<{rate: number | null}>("/api/usage/fx", {rate})).data.rate;
}

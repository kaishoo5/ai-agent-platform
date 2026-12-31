import api from "./api";
import type {RagSearchComparisonResponse, RagSearchInspectorRequest, RagSearchInspectorResponse} from "../types/ragSearch";

export async function inspectRagSearch(request: RagSearchInspectorRequest, signal: AbortSignal): Promise<RagSearchInspectorResponse> {
    const response = await api.post<RagSearchInspectorResponse>("/api/rag/inspect", request, {
        signal,
        timeout: 120000,
    });
    return response.data;
}


export async function compareRagSearch(request: Omit<RagSearchInspectorRequest, "mode">, signal: AbortSignal): Promise<RagSearchComparisonResponse> {
    const response = await api.post<RagSearchComparisonResponse>("/api/rag/compare", request, {
        signal,
        timeout: 120000,
    });
    return response.data;
}

export interface RagProjectFileOption {
    id: string;
    originalName: string;
    extension: string;
    size: number;
    status: string;
}

export const getRagProjectFiles = async (roomId: string, signal: AbortSignal) =>
    (await api.get<RagProjectFileOption[]>(`/api/rag/rooms/${encodeURIComponent(roomId)}/project-files`, {signal})).data;

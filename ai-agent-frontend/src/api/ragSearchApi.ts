import api from "./api";
import type {RagSearchInspectorRequest, RagSearchInspectorResponse} from "../types/ragSearch";

export async function inspectRagSearch(request: RagSearchInspectorRequest, signal: AbortSignal): Promise<RagSearchInspectorResponse> {
    const response = await api.post<RagSearchInspectorResponse>("/api/rag/inspect", request, {
        signal,
        timeout: 120000,
    });
    return response.data;
}

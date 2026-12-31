export type ModelProvider = "OLLAMA" | "GEMINI";

export interface ChatRoomModelSelection {
    textProvider: ModelProvider | null;
    textModel: string | null;
    visionProvider: ModelProvider | null;
    visionModel: string | null;
}

export const inheritedModels: ChatRoomModelSelection = {
    textProvider: null,
    textModel: null,
    visionProvider: null,
    visionModel: null,
};

export function modelId(provider: ModelProvider | null, model: string | null): string {
    return provider && model ? `${provider.toLowerCase()}:${model}` : "";
}

export function splitModelId(id: string): [ModelProvider | null, string | null] {
    if (!id) return [null, null];
    if (id.startsWith("gemini:")) return ["GEMINI", id.slice(7)];
    return ["OLLAMA", id.startsWith("ollama:") ? id.slice(7) : id];
}

export function displayModel(id: string): string {
    const [provider, model] = splitModelId(id);
    return provider && model ? `${provider === "GEMINI" ? "Gemini" : "Ollama"} · ${model}` : "전역 설정";
}

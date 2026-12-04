export interface RuntimeSettings {
    backendStatus: "UP" | "DOWN";
    ollamaStatus: "UP" | "DOWN";
    ollamaEndpoint: string;
    textModel: string;
    visionModel: string;
    embeddingModel: string;
    installedModels: string[];
    geminiModels: string[];
    titleFont: string;
    subtitleFont: string;
}

export interface ModelSettingsUpdateRequest {
    textModel: string;
    visionModel: string;
    embeddingModel: string;
}

export interface VideoSettingsUpdateRequest {
    titleFont: string;
    subtitleFont: string;
}

export interface VideoFont {
    id: string;
    family: string;
    fullName: string;
    postScriptName: string;
    fileName: string;
}

export interface AgentMemory {
    id: string;
    category: string;
    content: string;
    createdAt: string;
    updatedAt: string;
}

export interface AgentMemoryUpdateRequest {
    category: string;
    content: string;
}

export interface AgentMemoryEnabledResponse {
    enabled: boolean;
}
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
    titleStyle: VideoTitleStyle;
    defaultTitleStyle: VideoTitleStyle;
    subtitleStyle: VideoSubtitleStyle;
    defaultSubtitleStyle: VideoSubtitleStyle;
}

export interface ModelSettingsUpdateRequest {
    textModel: string;
    visionModel: string;
    embeddingModel: string;
}

export interface VideoTitleStyle {
    fontSize: number;
    color: string;
    outlineColor: string;
    outlineWidth: number;
    outlineOpacity: number;
    positionY: number;
    backgroundColor: string;
    backgroundOpacity: number;
}

export type VideoSubtitleStyle = VideoTitleStyle;

export interface VideoSettingsUpdateRequest {
    titleFont: string;
    subtitleFont: string;
    titleStyle?: VideoTitleStyle;
    subtitleStyle?: VideoSubtitleStyle;
}

export interface VideoStylePresetValues {
    titleFont: string;
    subtitleFont: string;
    titleStyle: VideoTitleStyle;
    subtitleStyle: VideoSubtitleStyle;
}

export interface VideoStylePreset extends VideoStylePresetValues {
    id: string;
    name: string;
    createdAt: string;
    updatedAt: string;
}

export interface VideoStylePresetCreateRequest extends VideoStylePresetValues {
    name: string;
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
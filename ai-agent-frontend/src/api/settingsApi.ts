import api from "./api";
import type {
    AgentMemory,
    AgentMemoryEnabledResponse,
    AgentMemoryUpdateRequest,
    ModelSettingsUpdateRequest,
    RuntimeSettings,
    VideoFont,
    VideoSettingsUpdateRequest,
    VideoStylePreset,
    VideoStylePresetCreateRequest,
    VideoStylePresetValues,
} from "../types/settings";

export async function getRuntimeSettings(): Promise<RuntimeSettings> {
    const response = await api.get<RuntimeSettings>(
        "/api/settings/runtime",
    );

    return response.data;
}

export async function updateModelSettings(
    request: ModelSettingsUpdateRequest,
): Promise<RuntimeSettings> {
    const response = await api.put<RuntimeSettings>(
        "/api/settings/models",
        request,
    );

    return response.data;
}

export async function getVideoFonts(): Promise<VideoFont[]> {
    const response = await api.get<VideoFont[]>(
        "/api/settings/video/fonts",
    );

    return response.data;
}

export async function getVideoFontFile(
    fontId: string,
): Promise<ArrayBuffer> {
    const response = await api.get<ArrayBuffer>(
        `/api/settings/video/fonts/${encodeURIComponent(fontId)}/file`,
        {responseType: "arraybuffer"},
    );

    return response.data;
}

export async function updateVideoSettings(
    request: VideoSettingsUpdateRequest,
): Promise<RuntimeSettings> {
    const response = await api.put<RuntimeSettings>(
        "/api/settings/video",
        request,
    );

    return response.data;
}

export async function getVideoStylePresets(): Promise<VideoStylePreset[]> {
    const response = await api.get<VideoStylePreset[]>(
        "/api/settings/video/presets",
    );

    return response.data;
}

export async function createVideoStylePreset(
    request: VideoStylePresetCreateRequest,
): Promise<VideoStylePreset> {
    const response = await api.post<VideoStylePreset>(
        "/api/settings/video/presets",
        request,
    );

    return response.data;
}

export async function overwriteVideoStylePreset(
    id: string,
    request: VideoStylePresetValues,
): Promise<VideoStylePreset> {
    const response = await api.put<VideoStylePreset>(
        `/api/settings/video/presets/${encodeURIComponent(id)}`,
        request,
    );

    return response.data;
}

export async function renameVideoStylePreset(
    id: string,
    name: string,
): Promise<VideoStylePreset> {
    const response = await api.patch<VideoStylePreset>(
        `/api/settings/video/presets/${encodeURIComponent(id)}/name`,
        {name},
    );

    return response.data;
}

export async function deleteVideoStylePreset(
    id: string,
): Promise<void> {
    await api.delete(
        `/api/settings/video/presets/${encodeURIComponent(id)}`,
    );
}

export async function getAgentMemories(): Promise<AgentMemory[]> {
    const response = await api.get<AgentMemory[]>(
        "/api/settings/memory",
    );

    return response.data;
}

export async function getAgentMemoryEnabled(): Promise<boolean> {
    const response = await api.get<AgentMemoryEnabledResponse>(
        "/api/settings/memory/enabled",
    );

    return response.data.enabled;
}

export async function updateAgentMemoryEnabled(
    enabled: boolean,
): Promise<boolean> {
    const response = await api.put<AgentMemoryEnabledResponse>(
        "/api/settings/memory/enabled",
        {
            enabled,
        },
    );

    return response.data.enabled;
}

export async function updateAgentMemory(
    memoryId: string,
    request: AgentMemoryUpdateRequest,
): Promise<AgentMemory> {
    const response = await api.put<AgentMemory>(
        `/api/settings/memory/${memoryId}`,
        request,
    );

    return response.data;
}

export async function deleteAgentMemory(
    memoryId: string,
): Promise<void> {
    await api.delete(
        `/api/settings/memory/${memoryId}`,
    );
}

export async function deleteAllAgentMemories(): Promise<void> {
    await api.delete(
        "/api/settings/memory",
    );
}

export async function getChatAutoTitleEnabled(): Promise<boolean> {
    const response = await api.get<{enabled: boolean}>("/api/settings/chat-title");
    return response.data.enabled;
}

export async function updateChatAutoTitleEnabled(enabled: boolean): Promise<boolean> {
    const response = await api.put<{enabled: boolean}>("/api/settings/chat-title", {enabled});
    return response.data.enabled;
}

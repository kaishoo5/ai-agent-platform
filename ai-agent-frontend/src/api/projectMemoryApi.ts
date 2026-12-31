import api from "./api";

export const memoryCategories = {
    OVERVIEW: "프로젝트 개요", TECH_STACK: "기술 스택", RULE: "개발 규칙", DECISION: "결정 사항",
    PROGRESS: "진행 상황", PREFERENCE: "사용자 선호사항", CAUTION: "주의 사항", OTHER: "기타",
} as const;
export type MemoryCategory = keyof typeof memoryCategories;

export interface ProjectMemorySettings {
    enabled: boolean;
    automatic: boolean;
    consent: boolean;
    globalEnabled: boolean;
    revision: number;
}
export interface ProjectMemoryDraft {
    category: MemoryCategory;
    topic: string;
    content: string;
    pinned: boolean;
    expectedUpdatedAt?: string;
}
export interface ProjectMemoryItem extends ProjectMemoryDraft {
    id: string;
    projectId: string;
    sourceType: "MANUAL" | "AUTO";
    sourceRoomId: string | null;
    sourceRoomTitle: string | null;
    sourceRoomStatus: "NONE" | "AVAILABLE" | "MOVED" | "DELETED";
    createdAt: string;
    updatedAt: string;
}
export interface ProjectMemoryState {
    settings: ProjectMemorySettings;
    count: number;
    items: ProjectMemoryItem[];
}
export interface ProjectMemoryReference {
    id: string;
    projectId: string;
    available: boolean;
    topic: string | null;
    content: string | null;
}

const path = (projectId: string) => `/api/chat/projects/${encodeURIComponent(projectId)}/memory`;
const itemPath = (projectId: string, id: string) => `${path(projectId)}/${encodeURIComponent(id)}`;

export const getProjectMemory = async (projectId: string, signal?: AbortSignal) =>
    (await api.get<ProjectMemoryState>(path(projectId), {signal})).data;
export const setProjectMemorySettings = async (projectId: string, value: Pick<ProjectMemorySettings, "enabled" | "automatic" | "consent"> & {expectedRevision: number}) =>
    (await api.put<ProjectMemorySettings>(path(projectId) + "/settings", value)).data;
export const createProjectMemory = async (projectId: string, value: ProjectMemoryDraft) =>
    (await api.post<{item: ProjectMemoryItem; duplicate: boolean}>(path(projectId), value)).data;
export const updateProjectMemory = async (projectId: string, id: string, value: ProjectMemoryDraft) =>
    (await api.put<ProjectMemoryItem>(itemPath(projectId, id), value)).data;
export const pinProjectMemory = async (projectId: string, id: string, pinned: boolean) =>
    (await api.patch<ProjectMemoryItem>(itemPath(projectId, id) + "/pin", {pinned})).data;
export const deleteProjectMemory = async (projectId: string, id: string) => api.delete(itemPath(projectId, id));
export const deleteAllProjectMemory = async (projectId: string) => api.delete(path(projectId));
export const getProjectMemoryReferences = async (roomId: string, messageId: string, signal?: AbortSignal) =>
    (await api.get<ProjectMemoryReference[]>(`/api/chat/rooms/${encodeURIComponent(roomId)}/messages/${encodeURIComponent(messageId)}/project-memory-references`, {signal})).data;

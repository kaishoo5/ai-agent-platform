import api from "./api";
import type {ChatRoomResponse} from "../types/chat";

export interface ProjectRagState {
    projectId: string | null;
    enabled: boolean;
    externalConsent: boolean;
    searchableFiles: number;
}
const path = (roomId: string) => `/api/chat/rooms/${encodeURIComponent(roomId)}/project-rag`;

export const getProjectRag = async (roomId: string, signal?: AbortSignal) =>
    (await api.get<ProjectRagState>(path(roomId), {signal})).data;

export const updateProjectRag = async (roomId: string, projectId: string, enabled: boolean, externalConsent: boolean) =>
    (await api.patch<ChatRoomResponse>(path(roomId), {projectId, enabled, externalConsent})).data;

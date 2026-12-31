import api from "./api";
import type {ChatRoomResponse} from "../types/chat";

export type RagConsentMode = "INHERIT" | "ALLOW" | "DENY";

export interface ProjectRagState {
    projectId: string | null;
    enabled: boolean;
    externalConsent: boolean;
    searchableFiles: number;
    consentMode: RagConsentMode;
    projectExternalConsent: boolean;
}
const path = (roomId: string) => `/api/chat/rooms/${encodeURIComponent(roomId)}/project-rag`;

export const getProjectRag = async (roomId: string, signal?: AbortSignal) =>
    (await api.get<ProjectRagState>(path(roomId), {signal})).data;

export const updateProjectRag = async (roomId: string, projectId: string, settings: {enabled?: boolean; consentMode?: RagConsentMode}) =>
    (await api.patch<ChatRoomResponse>(path(roomId), {projectId, ...settings})).data;

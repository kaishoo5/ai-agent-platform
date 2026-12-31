import axios from "axios";
import API_BASE_URL from "../config/api";
import type {ChatProject, ChatProjectDraft, ChatProjectAiSettings} from "../types/chatProject";
import type {ChatRoomResponse} from "../types/chat";

const api = axios.create({baseURL: `${API_BASE_URL}/api/chat`});

export const getChatProjects = async () => (await api.get<ChatProject[]>("/projects")).data;
export const createChatProject = async (value: ChatProjectDraft) => (await api.post<ChatProject>("/projects", value)).data;
export const updateChatProject = async (id: string, value: ChatProjectDraft) =>
    (await api.put<ChatProject>(`/projects/${encodeURIComponent(id)}`, value)).data;
export const favoriteChatProject = async (id: string, favorite: boolean) =>
    (await api.patch<ChatProject>(`/projects/${encodeURIComponent(id)}/favorite`, {favorite})).data;
export const deleteChatProject = async (id: string) => {await api.delete(`/projects/${encodeURIComponent(id)}`);};
export const moveChatRoom = async (id: string, projectId: string | null) =>
    (await api.patch<ChatRoomResponse>(`/rooms/${encodeURIComponent(id)}/project`, {projectId})).data;


export const getProjectAiSettings = async (id: string, signal?: AbortSignal) =>
    (await api.get<ChatProjectAiSettings>(`/projects/${encodeURIComponent(id)}/ai-settings`, {signal})).data;

export const saveProjectAiSettings = async (id: string, value: ChatProjectAiSettings) =>
    (await api.put<ChatProjectAiSettings>(`/projects/${encodeURIComponent(id)}/ai-settings`, value)).data;

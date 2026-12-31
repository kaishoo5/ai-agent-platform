import api from "./api";
import type {ChatPersona, ChatPersonaDraft, ChatPersonaMode} from "../types/chatPersona";
import type {ChatRoomResponse} from "../types/chat";

const path = "/api/settings/chat-personas";

export async function listChatPersonas(signal?: AbortSignal) {
    return (await api.get<ChatPersona[]>(path, {signal})).data;
}

export async function getChatPersona(id: string) {
    return (await api.get<ChatPersona>(`${path}/${encodeURIComponent(id)}`)).data;
}

export async function saveChatPersona(draft: ChatPersonaDraft, id?: string) {
    return (id
        ? await api.put<ChatPersona>(`${path}/${encodeURIComponent(id)}`, draft)
        : await api.post<ChatPersona>(path, draft)).data;
}

export async function duplicateChatPersona(id: string) {
    return (await api.post<ChatPersona>(`${path}/${encodeURIComponent(id)}/duplicate`)).data;
}

export async function setDefaultChatPersona(id: string, defaultRole: boolean) {
    return (await api.patch<ChatPersona>(`${path}/${encodeURIComponent(id)}/default`, {defaultRole})).data;
}

export async function deleteChatPersona(id: string) {
    await api.delete(`${path}/${encodeURIComponent(id)}`);
}

export async function assignChatPersona(roomId: string, personaId: string | null, mode?: ChatPersonaMode) {
    return (await api.patch<ChatRoomResponse>(`/api/chat/rooms/${encodeURIComponent(roomId)}/persona`, {personaId, ...(mode ? {mode} : {})})).data;
}

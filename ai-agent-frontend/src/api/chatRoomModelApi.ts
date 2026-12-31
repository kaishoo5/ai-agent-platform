import api from "./api";
import type {ChatRoomResponse} from "../types/chat";
import type {ChatRoomModelSelection} from "../types/chatRoomModel";

export async function updateChatRoomModels(roomId: string, selection: ChatRoomModelSelection) {
    return (await api.put<ChatRoomResponse>(`/api/chat/rooms/${encodeURIComponent(roomId)}/models`, selection)).data;
}

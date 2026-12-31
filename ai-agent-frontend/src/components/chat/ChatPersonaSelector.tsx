import {useEffect, useState} from "react";
import axios from "axios";
import {listChatPersonas} from "../../api/chatPersonaApi";
import type {ChatPersona} from "../../types/chatPersona";
import {useChatStore} from "../../store/chatStore";
import "../../styles/chatPersona.css";

export default function ChatPersonaSelector({roomId, personaId}: {roomId: string; personaId?: string | null}) {
    const [roles, setRoles] = useState<ChatPersona[]>([]);
    const [loading, setLoading] = useState(true);
    const [error, setError] = useState("");
    const [revision, setRevision] = useState(0);
    const updating = useChatStore(state => state.personaUpdatingRoomId);
    const generating = useChatStore(state => state.isGenerating && state.generatingRoomId === roomId);
    const update = useChatStore(state => state.updateRoomPersona);

    useEffect(() => {
        const controller = new AbortController();
        listChatPersonas(controller.signal).then((data) => {
            if (!controller.signal.aborted) {
                setRoles(data);
                setLoading(false);
            }
        }).catch(() => {
            if (!controller.signal.aborted) {
                setError("역할 목록 조회 실패");
                setLoading(false);
            }
        });
        return () => controller.abort();
    }, [roomId, revision]);

    async function change(id: string) {
        setError("");
        try {
            await update(roomId, id || null);
        } catch (failure) {
            setError(axios.isAxiosError(failure) && failure.response?.status === 409
                ? "응답 생성 완료 후 변경하세요."
                : "역할을 변경하지 못했습니다.");
        }
    }

    const unavailable = !!personaId && !roles.some(role => role.id === personaId);
    return (
        <div className="chat-persona-selector">
            <label>
                <span>AI 역할</span>
                <select aria-label="채팅방 AI 역할" value={personaId ?? ""} disabled={generating || !!updating || loading}
                    onChange={(event) => void change(event.target.value)}>
                    <option value="">역할 없음</option>
                    {unavailable && <option value={personaId!} disabled>{loading ? "확인 중..." : "선택된 역할 확인 필요"}</option>}
                    {roles.map(role => <option value={role.id} key={role.id}>{role.icon} {role.name}</option>)}
                </select>
            </label>
            {error && <span role="alert" className="chat-persona-error">{error}</span>}
            <button type="button" disabled={loading || !!updating || generating} aria-label="AI 역할 목록 새로고침"
                onClick={() => {setError(""); setLoading(true); setRevision(value => value + 1); void useChatStore.getState().refreshRooms();}}>↻</button>
        </div>
    );
}

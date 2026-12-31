import {useEffect, useState} from "react";
import axios from "axios";
import {listChatPersonas} from "../../api/chatPersonaApi";
import type {ChatPersona, ChatPersonaMode} from "../../types/chatPersona";
import {useChatStore} from "../../store/chatStore";
import "../../styles/chatPersona.css";

export default function ChatPersonaSelector({roomId, personaId, personaMode, projectId, projectPersonaId}: {roomId: string; personaId?: string | null; personaMode?: ChatPersonaMode; projectId?: string | null; projectPersonaId?: string | null}) {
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
            await update(roomId, id === "__inherit" ? null : id || null, id === "__inherit" ? "INHERIT" : id ? "DIRECT" : "NONE");
        } catch (failure) {
            setError(axios.isAxiosError(failure) && failure.response?.status === 409
                ? "응답 생성 완료 후 변경하세요."
                : "역할을 변경하지 못했습니다.");
        }
    }

    const mode = personaMode ?? (personaId ? "DIRECT" : "NONE");
    const inherited = mode === "INHERIT";
    const inheritedRole = projectPersonaId ? roles.find(role => role.id === projectPersonaId) : roles.find(role => role.defaultRole);
    const roleLabel = inheritedRole?.name ?? (projectPersonaId ? "역할 확인 필요" : "역할 없음");
    const inheritedLabel = `${roleLabel} (${projectPersonaId ? "프로젝트 기본" : "전역 기본"})`;
    const unavailable = mode === "DIRECT" && !!personaId && !roles.some(role => role.id === personaId);
    return (
        <div className="chat-persona-selector">
            <label>
                <span>AI 역할</span>
                <select aria-label="채팅방 AI 역할" value={inherited ? "__inherit" : personaId ?? ""} title={inherited ? inheritedLabel : mode === "DIRECT" ? "채팅방 직접 지정" : "명시적 역할 없음"} disabled={generating || !!updating || loading}
                    onChange={(event) => void change(event.target.value)}>
                    {(projectId || inherited) && <option value="__inherit">상속: {inheritedLabel}</option>}
                    <option value="">역할 없음{projectId ? " (명시적)" : ""}</option>
                    {unavailable && <option value={personaId!} disabled>{loading ? "확인 중..." : "선택된 역할 확인 필요"}</option>}
                    {roles.map(role => <option value={role.id} key={role.id}>{role.icon} {role.name} (채팅방 지정)</option>)}
                </select>
            </label>
            {error && <span role="alert" className="chat-persona-error">{error}</span>}
            <button type="button" disabled={loading || !!updating || generating} aria-label="AI 역할 목록 새로고침"
                onClick={() => {setError(""); setLoading(true); setRevision(value => value + 1); void useChatStore.getState().refreshRooms();}}>↻</button>
        </div>
    );
}

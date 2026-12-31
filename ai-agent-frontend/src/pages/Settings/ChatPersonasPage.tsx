import {useEffect, useRef, useState, type FormEvent} from "react";
import {Link} from "react-router-dom";
import axios from "axios";
import {
    deleteChatPersona, duplicateChatPersona, getChatPersona, listChatPersonas,
    saveChatPersona, setDefaultChatPersona,
} from "../../api/chatPersonaApi";
import type {ChatPersona, ChatPersonaDraft} from "../../types/chatPersona";
import {useChatStore} from "../../store/chatStore";
import {chatPersonaExamples} from "./chatPersonaExamples";
import "../../styles/promptTemplates.css";

const emptyDraft: ChatPersonaDraft = {name: "", description: "", icon: "🤖", instructions: "", defaultRole: false};

function PersonaEditor({draft, edit, busy, error, change, save, close}: {
    draft: ChatPersonaDraft;
    edit: boolean;
    busy: boolean;
    error: string;
    change: (draft: ChatPersonaDraft) => void;
    save: (event: FormEvent) => void;
    close: () => void;
}) {
    const dialog = useRef<HTMLDialogElement>(null);
    useEffect(() => {
        const element = dialog.current;
        element?.showModal();
        return () => element?.close();
    }, []);

    return (
        <dialog ref={dialog} className="prompt-dialog" onCancel={(event) => {event.preventDefault(); if (!busy) close();}}>
            <form onSubmit={save} className="prompt-form">
                <h3>{edit ? "AI 역할 수정" : "신규 AI 역할"}</h3>
                <label>역할 이름<input autoFocus required maxLength={100} value={draft.name} disabled={busy}
                    onChange={(event) => change({...draft, name: event.target.value})}/></label>
                <label>설명<input maxLength={500} value={draft.description} disabled={busy}
                    onChange={(event) => change({...draft, description: event.target.value})}/></label>
                <label>아이콘 (이모지)<input required maxLength={32} value={draft.icon} disabled={busy}
                    onChange={(event) => change({...draft, icon: event.target.value})}/></label>
                <label>사용자 지정 지침<textarea required rows={12} maxLength={8000} value={draft.instructions} disabled={busy}
                    onChange={(event) => change({...draft, instructions: event.target.value})}/></label>
                <small>{draft.instructions.length}/8000자 · 기존 시스템 및 도구 정책이 우선합니다.</small>
                <label className="prompt-checkbox"><input type="checkbox" checked={draft.defaultRole} disabled={busy}
                    onChange={(event) => change({...draft, defaultRole: event.target.checked})}/> 신규 채팅방 기본 역할</label>
                {error && <p role="alert" className="prompt-error">{error}</p>}
                <div className="prompt-actions">
                    <button type="submit" disabled={busy || !draft.name.trim() || !draft.icon.trim() || !draft.instructions.trim()}>저장</button>
                    <button type="button" disabled={busy} onClick={close}>취소</button>
                </div>
            </form>
        </dialog>
    );
}

export default function ChatPersonasPage() {
    const [items, setItems] = useState<ChatPersona[]>([]);
    const [query, setQuery] = useState("");
    const [loading, setLoading] = useState(true);
    const [busy, setBusy] = useState(false);
    const pending = useRef(false);
    const [notice, setNotice] = useState("");
    const [error, setError] = useState("");
    const [editor, setEditor] = useState<{id?: string; draft: ChatPersonaDraft} | null>(null);
    const [revision, setRevision] = useState(0);

    useEffect(() => {
        const controller = new AbortController();
        listChatPersonas(controller.signal).then((data) => {
            if (!controller.signal.aborted) {
                setItems(data);
                setLoading(false);
            }
        }).catch(() => {
            if (!controller.signal.aborted) {
                setError("역할 목록을 불러오지 못했습니다.");
                setLoading(false);
            }
        });
        return () => controller.abort();
    }, [revision]);

    const term = query.trim().toLowerCase();
    const filtered = items.filter((p) => [p.name, p.description, p.instructions].some((v) => v.toLowerCase().includes(term)));

    async function run(action: () => Promise<void>, message = "") {
        if (pending.current) return;
        pending.current = true;
        setBusy(true);
        setError("");
        setNotice("");
        try {
            await action();
            if (message) setNotice(message);
        } catch (failure) {
            setError(axios.isAxiosError(failure) && failure.response?.status === 409
                ? "연결된 채팅방에서 응답 생성 중입니다. 완료 후 다시 시도하세요."
                : "역할 처리에 실패했습니다. 입력값 및 서버 상태를 확인해 주세요.");
        } finally {
            pending.current = false;
            setBusy(false);
        }
    }

    function reload() {
        setLoading(true);
        setRevision((previous) => previous + 1);
    }

    function save(event: FormEvent) {
        event.preventDefault();
        if (!editor) return;
        void run(async () => {
            await saveChatPersona(editor.draft, editor.id);
            setEditor(null);
            reload();
        }, "역할을 저장했습니다.");
    }

    return (
        <section className="settings-page prompt-page">
            <header className="settings-header">
                <div><h2>AI 역할 관리</h2><p>채팅방마다 사용자 지정 지침을 선택하세요. 기본 역할은 신규 채팅방에만 적용됩니다.</p></div>
                <Link to="/settings" className="settings-refresh-button">Settings ←</Link>
            </header>
            <div className="prompt-panel">
                <div className="prompt-actions">
                    <button type="button" disabled={busy} onClick={() => {setError(""); setEditor({draft: {...emptyDraft}});}}>+ 신규 등록</button>
                    <button type="button" disabled={loading || busy} onClick={() => {setError(""); reload();}}>새로고침</button>
                </div>
                <div className="prompt-filters">
                    <label>역할 검색<input value={query} onChange={(event) => setQuery(event.target.value)} maxLength={200}/></label>
                </div>
                {notice && <p role="status">{notice}</p>}
                {error && <p role="alert" className="prompt-error">{error}</p>}
                {loading ? <p>불러오는 중...</p> : filtered.length === 0 ? <p>표시할 역할이 없습니다.</p> :
                    <div className="prompt-grid">{filtered.map((item) => (
                        <article className="prompt-card" key={item.id}>
                            <strong>{item.icon} {item.name}{item.defaultRole ? " · 기본 역할" : ""}</strong>
                            <small>{item.description} · 연결된 채팅방 {item.linkedRoomCount}개 · 프로젝트 {item.linkedProjectCount ?? 0}개</small>
                            <pre>{item.instructions}</pre>
                            <div className="prompt-actions">
                                <button disabled={busy || loading} onClick={() => void run(async () => {
                                    const detail = await getChatPersona(item.id);
                                    setEditor({id: item.id, draft: {
                                        name: detail.name, description: detail.description, icon: detail.icon,
                                        instructions: detail.instructions, defaultRole: detail.defaultRole,
                                    }});
                                })}>상세 / 수정</button>
                                <button disabled={busy || loading} onClick={() => void run(async () => {
                                    await setDefaultChatPersona(item.id, !item.defaultRole); reload();
                                }, "기본 역할을 변경했습니다.")}>{item.defaultRole ? "기본 역할 해제" : "기본 역할 지정"}</button>
                                <button disabled={busy || loading} onClick={() => void run(async () => {
                                    await duplicateChatPersona(item.id); reload();
                                }, "역할을 복제했습니다.")}>복제</button>
                                <button disabled={busy || loading} onClick={() => void run(async () => {
                                    const latest = await getChatPersona(item.id);
                                    if (!window.confirm(`"${latest.name}" 역할을 삭제할까요? 직접 연결된 채팅방 ${latest.linkedRoomCount}개는 역할 없음으로 변경되고, 프로젝트 ${latest.linkedProjectCount ?? 0}개의 기본 역할은 해제됩니다. 상속 채팅방은 남은 기본 설정을 따릅니다. 기존 메시지는 유지됩니다.`)) return;
                                    await deleteChatPersona(item.id);
                                    useChatStore.getState().clearDeletedProjectPersona(item.id);
                                    await useChatStore.getState().refreshRooms();
                                    reload();
                                    setNotice("역할을 삭제했습니다.");
                                })}>삭제</button>
                            </div>
                        </article>
                    ))}</div>}
            </div>
            <div className="prompt-panel">
                <h3>기본 역할 예제</h3>
                <p>예제는 자동 등록되지 않습니다. 필요한 역할을 복사하여 저장하세요.</p>
                <div className="prompt-grid">{chatPersonaExamples.map((example) => (
                    <article className="prompt-card" key={example.name}>
                        <strong>{example.icon} {example.name}</strong><small>{example.description}</small>
                        <pre>{example.instructions}</pre>
                        <div className="prompt-actions"><button disabled={busy} onClick={() => {setError(""); setEditor({draft: {...example}});}}>내 역할로 복사</button></div>
                    </article>
                ))}</div>
            </div>
            {editor && <PersonaEditor draft={editor.draft} edit={!!editor.id} busy={busy} error={error}
                change={(draft) => setEditor({...editor, draft})} save={save} close={() => setEditor(null)}/>}
        </section>
    );
}

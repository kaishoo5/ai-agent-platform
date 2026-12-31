import {useEffect, useRef, useState, type FormEvent} from "react";
import axios from "axios";
import {useChatStore} from "../../store/chatStore";
import type {ChatProject, ChatProjectDraft} from "../../types/chatProject";
import type {ChatRoom} from "../../types/chat";
import "../../styles/chatProject.css";

export type ProjectDialogMode =
    | {kind: "create"}
    | {kind: "edit" | "delete"; project: ChatProject}
    | {kind: "move"; room: ChatRoom};

const blank: ChatProjectDraft = {name: "", description: "", icon: "📁", color: "#64748B", favorite: false};
const icons = ["📁", "💼", "💻", "🎬", "📚", "📝", "🔬", "⭐", "🎯", "🎨"];
const colors = ["#64748B", "#3B82F6", "#8B5CF6", "#EC4899", "#16A34A", "#F59E0B", "#EF4444", "#06B6D4"];

export default function ChatProjectDialog({mode, onClose}: {mode: ProjectDialogMode; onClose: () => void}) {
    const dialog = useRef<HTMLDialogElement>(null);
    const pending = useRef(false);
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState("");
    const [query, setQuery] = useState("");
    const [createForMove, setCreateForMove] = useState(false);
    const [createdTarget, setCreatedTarget] = useState<string | null>(null);
    const [draft, setDraft] = useState<ChatProjectDraft>(mode.kind === "edit" ? mode.project : blank);
    const projects = useChatStore(state => state.projects);
    const rooms = useChatStore(state => state.rooms);
    const generatingRoom = useChatStore(state => state.generatingRoomId);
    const initialized = useChatStore(state => state.isInitialized);

    useEffect(() => {
        const element = dialog.current;
        const previous = document.activeElement;
        element?.showModal();
        return () => {
            element?.close();
            if (previous instanceof HTMLElement && previous.isConnected) previous.focus();
        };
    }, []);

    async function perform(action: () => Promise<void>) {
        if (pending.current) return;
        pending.current = true;
        setBusy(true);
        setError("");
        try {
            await action();
            onClose();
        } catch (err) {
            const message = axios.isAxiosError(err) ? err.response?.data?.message : err instanceof Error ? err.message : null;
            setError(typeof message === "string" ? message : err && axios.isAxiosError(err) && err.response?.status === 409
                ? "프로젝트 이름이 중복되었거나 응답 생성 중입니다." : "프로젝트 요청을 처리하지 못했습니다. 다시 시도해 주세요.");
        } finally {
            pending.current = false;
            setBusy(false);
        }
    }

    function move(projectId: string | null) {
        if (mode.kind !== "move") return;
        void perform(() => useChatStore.getState().moveRoom(mode.room.id, projectId));
    }

    function submit(event: FormEvent) {
        event.preventDefault();
        if (!draft.name.trim()) {setError("프로젝트 이름을 입력해 주세요.");return;}
        void perform(async () => {
            const store = useChatStore.getState();
            if (mode.kind === "move") {
                const projectId = createdTarget ?? (await store.saveProject(draft)).id;
                setCreatedTarget(projectId);
                await store.moveRoom(mode.room.id, projectId);
            } else {
                await store.saveProject(draft, mode.kind === "edit" ? mode.project.id : undefined);
            }
        });
    }

    const count = mode.kind === "delete" ? (initialized ? rooms.filter(r => r.projectId === mode.project.id).length : mode.project.roomCount) : 0;
    const sharedCount = mode.kind === "delete" ? (projects.find(p => p.id === mode.project.id)?.sharedFileCount ?? mode.project.sharedFileCount ?? 0) : 0;
    const memoryCount = mode.kind === "delete" ? (projects.find(p => p.id === mode.project.id)?.memoryCount ?? mode.project.memoryCount ?? 0) : 0;
    const active = mode.kind === "delete" && rooms.some(r => r.projectId === mode.project.id && r.id === generatingRoom);
    const editing = mode.kind === "create" || mode.kind === "edit" || createForMove;
    const title = mode.kind === "delete" ? "프로젝트 삭제" : mode.kind === "edit" ? "프로젝트 수정"
        : mode.kind === "move" ? "프로젝트로 이동" : "프로젝트 생성";

    return <dialog ref={dialog} className="chat-project-dialog" aria-label={title} onCancel={e => {e.preventDefault(); if (!busy) onClose();}}>
        <header><h2>{title}</h2><button type="button" aria-label="닫기" onClick={onClose} disabled={busy}>×</button></header>
        {mode.kind === "delete" ? <>
            <p><strong>{mode.project.name}</strong> 프로젝트를 삭제하시겠습니까?</p>
            <p>소속된 채팅방 {count}개는 일반 채팅으로 이동하며 대화 내용은 삭제되지 않습니다.</p>
            {sharedCount > 0 && <p role="alert">공용 파일 {sharedCount}개를 먼저 삭제해 주세요.</p>}
            {memoryCount > 0 && <p role="alert">프로젝트 기억 {memoryCount}개를 먼저 삭제해 주세요.</p>}
            {active && <p role="alert">응답 생성 중인 채팅방이 있어 지금은 삭제할 수 없습니다.</p>}
            <footer><button type="button" disabled={busy} onClick={onClose}>취소</button>
                <button type="button" className="project-danger" disabled={busy || active || sharedCount > 0 || memoryCount > 0} onClick={() => void perform(() => useChatStore.getState().deleteProject(mode.project.id))}>삭제</button></footer>
        </> : mode.kind === "move" && !createForMove ? <>
            <p>현재 소속: {projects.find(p => p.id === mode.room.projectId)?.name ?? "일반 채팅"}</p>
            <input type="search" autoFocus placeholder="프로젝트 검색" aria-label="프로젝트 검색" value={query} onChange={e => setQuery(e.target.value)} disabled={busy}/>
            <div className="project-targets">
                <button type="button" disabled={busy || !mode.room.projectId} onClick={() => move(null)}>◇ 일반 채팅 {!mode.room.projectId && "✓"}</button>
                {projects.filter(p => p.name.toLowerCase().includes(query.trim().toLowerCase())).map(p =>
                    <button type="button" key={p.id} disabled={busy || mode.room.projectId === p.id} onClick={() => move(p.id)}>
                        {p.icon} {p.name} {p.id === mode.room.projectId && "✓"}
                    </button>)}
                <button type="button" disabled={busy} onClick={() => setCreateForMove(true)}>＋ 새 프로젝트 생성 후 이동</button>
            </div>
        </> : editing && <form onSubmit={submit}>
            {createdTarget ? <p>프로젝트가 생성되었습니다. 이동을 다시 시도할 수 있습니다.</p> : <>
                <label>프로젝트 이름<input autoFocus required maxLength={100} value={draft.name} disabled={busy}
                    onChange={e => setDraft({...draft, name: e.target.value})}/></label>
                <label>설명<textarea maxLength={500} rows={3} value={draft.description} disabled={busy}
                    onChange={e => setDraft({...draft, description: e.target.value})}/></label>
                <label>아이콘<input maxLength={32} required value={draft.icon} disabled={busy} onChange={e => setDraft({...draft, icon: e.target.value})}/></label>
                <div className="project-choices">{icons.map(icon => <button type="button" key={icon} aria-label={"아이콘 " + icon}
                    aria-pressed={draft.icon === icon} disabled={busy} onClick={() => setDraft({...draft, icon})}>{icon}</button>)}</div>
                <label>색상<input type="color" value={draft.color} disabled={busy} onChange={e => setDraft({...draft, color: e.target.value})}/></label>
                <div className="project-choices">{colors.map(color => <button type="button" key={color} aria-label={"색상 " + color}
                    aria-pressed={draft.color.toUpperCase() === color} style={{backgroundColor: color}} disabled={busy} onClick={() => setDraft({...draft, color})}/>)}</div>
                <label className="project-checkbox"><input type="checkbox" checked={draft.favorite} disabled={busy}
                    onChange={e => setDraft({...draft, favorite: e.target.checked})}/> 즐겨찾기</label>
            </>}
            <footer><button type="button" disabled={busy} onClick={onClose}>취소</button>
                <button type="submit" className="project-primary" disabled={busy}>{mode.kind === "move" ? "생성 및 이동" : "저장"}</button></footer>
        </form>}
        {error && <p role="alert" className="project-error">{error}</p>}
        {busy && <p role="status">처리 중...</p>}
    </dialog>;
}

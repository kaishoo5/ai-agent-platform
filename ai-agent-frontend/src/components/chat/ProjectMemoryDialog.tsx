import {useEffect, useRef, useState, type FormEvent} from "react";
import {createPortal} from "react-dom";
import {useNavigate} from "react-router-dom";
import axios from "axios";
import {
    createProjectMemory, deleteAllProjectMemory, deleteProjectMemory, getProjectMemory, memoryCategories,
    pinProjectMemory, setProjectMemorySettings, updateProjectMemory, type MemoryCategory,
    type ProjectMemoryDraft, type ProjectMemoryItem, type ProjectMemorySettings, type ProjectMemoryState,
} from "../../api/projectMemoryApi";
import type {ChatProject} from "../../types/chatProject";
import {useChatStore} from "../../store/chatStore";
import "../../styles/chatProject.css";

const blank = (): ProjectMemoryDraft => ({category: "OTHER", topic: "", content: "", pinned: false});
const errorMessage = (error: unknown) => {
    const message = axios.isAxiosError(error) ? error.response?.data?.message : null;
    return typeof message === "string" ? message : "기억 요청을 처리하지 못했습니다.";
};

export default function ProjectMemoryDialog({project, onClose}: {project: ChatProject; onClose: () => void}) {
    const navigate = useNavigate();
    const dialog = useRef<HTMLDialogElement>(null);
    const pending = useRef(false);
    const formRef = useRef<HTMLFormElement>(null);
    const [data, setData] = useState<ProjectMemoryState | null>(null);
    const [revision, setRevision] = useState(0);
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState("");
    const [notice, setNotice] = useState("");
    const [query, setQuery] = useState("");
    const [filter, setFilter] = useState("");
    const [editing, setEditing] = useState<string | null>(null);
    const [draft, setDraft] = useState<ProjectMemoryDraft>(blank);

    useEffect(() => {
        const element = dialog.current;
        const previous = document.activeElement;
        element?.showModal();
        return () => {
            element?.close();
            if (previous instanceof HTMLElement && previous.isConnected) previous.focus();
        };
    }, []);

    useEffect(() => {
        const controller = new AbortController();
        getProjectMemory(project.id, controller.signal).then(value => {
            if (!controller.signal.aborted) {
                setData(value);
                useChatStore.getState().setProjectMemoryCount(project.id, value.count);
            }
        }).catch(() => {
            if (!controller.signal.aborted) setError("프로젝트 기억을 불러오지 못했습니다.");
        });
        return () => controller.abort();
    }, [project.id, revision]);

    async function perform(action: () => Promise<void>) {
        if (pending.current) return;
        pending.current = true;
        setBusy(true);
        setNotice("");
        setError("");
        try {await action();}
        catch (failure) {setError(errorMessage(failure));}
        finally {pending.current = false;setBusy(false);setRevision(r => r + 1);}
    }

    function settings(change: Partial<ProjectMemorySettings>) {
        if (!data) return;
        const next = {...data.settings, ...change};
        if (change.consent && !window.confirm("Gemini 등 외부 AI 모델에 이 프로젝트 기억과 자동 추출 문맥을 전달할 수 있습니다. 비용이 발생할 수 있습니다. 동의하시겠습니까?")) return;
        void perform(async () => {
            const saved = await setProjectMemorySettings(project.id, {enabled: next.enabled, automatic: next.automatic,
                consent: next.consent, expectedRevision: data.settings.revision});
            setData(current => current ? {...current, settings: saved} : current);
            setNotice("기억 설정을 저장했습니다.");
        });
    }
    function edit(item: ProjectMemoryItem) {
        setEditing(item.id);
        setDraft({category: item.category, topic: item.topic, content: item.content, pinned: item.pinned, expectedUpdatedAt: item.updatedAt});
        formRef.current?.scrollIntoView({block: "nearest"});
        formRef.current?.querySelector<HTMLInputElement>("input[type=text], input:not([type])")?.focus();
    }
    function save(event: FormEvent) {
        event.preventDefault();
        void perform(async () => {
            if (editing) {
                await updateProjectMemory(project.id, editing, draft);
                setNotice("기억을 수정했습니다.");
            } else {
                const result = await createProjectMemory(project.id, draft);
                setNotice(result.duplicate ? "동일한 기억이 이미 있습니다." : "기억을 등록했습니다.");
            }
            setEditing(null);setDraft(blank());
        });
    }
    function remove(item: ProjectMemoryItem) {
        if (!window.confirm(`"${item.topic}" 기억을 삭제하시겠습니까?`)) return;
        void perform(async () => {
            await deleteProjectMemory(project.id, item.id);
            if (editing === item.id) {setEditing(null);setDraft(blank());}
            setNotice("기억을 삭제했습니다.");
        });
    }
    function clear() {
        if (!data || !window.confirm(`이 프로젝트 기억 ${data.count}개를 모두 삭제하시겠습니까? 전역 Memory와 대화 내용은 유지됩니다.`)) return;
        void perform(async () => {
            await deleteAllProjectMemory(project.id);
            setEditing(null);setDraft(blank());setNotice("프로젝트 기억을 모두 삭제했습니다.");
        });
    }

    async function openSource(item: ProjectMemoryItem) {
        if (!item.sourceRoomId || pending.current) return;
        await perform(async () => {
            const current = (await getProjectMemory(project.id)).items.find(m => m.id === item.id);
            if (current?.sourceRoomStatus !== "AVAILABLE" || !current.sourceRoomId) {
                setError("출처 채팅방이 삭제되었거나 다른 프로젝트로 이동했습니다.");
                return;
            }
            await useChatStore.getState().setActiveRoom(current.sourceRoomId);
            navigate("/");
            onClose();
        });
    }

    const displayed = (data?.items ?? []).filter(item => (!filter || item.category === filter)
        && (item.topic + " " + item.content).toLowerCase().includes(query.trim().toLowerCase()));

    return createPortal(<dialog ref={dialog} className="chat-project-dialog project-memory-dialog" aria-label="프로젝트 기억 관리"
        onCancel={event => {event.preventDefault();if (!busy) onClose();}}>
        <header><h2>프로젝트 기억 관리</h2><button type="button" aria-label="닫기" disabled={busy} onClick={onClose}>×</button></header>
        <p><strong>{project.icon} {project.name}</strong> · {data?.count ?? 0}개 기억</p>
        {notice && <p role="status">{notice}</p>}
        {error && <p role="alert" className="project-error">{error}</p>}
        {busy && <p role="status">기억 요청 처리 중...</p>}
        <p>같은 프로젝트의 채팅방만 기억을 참고합니다. 전역 Memory는 별도로 유지됩니다.</p>
        {data ? <>
            {!data.settings.globalEnabled && <p role="status">전역 Memory가 OFF이므로 자동 추출 및 주입은 중단됩니다. 등록된 기억은 보존됩니다.</p>}
            <div className="project-memory-settings">
                <label className="project-checkbox"><input type="checkbox" checked={data.settings.enabled} disabled={busy}
                    onChange={e => settings({enabled: e.target.checked})}/> 프로젝트 Memory 사용</label>
                <label className="project-checkbox"><input type="checkbox" checked={data.settings.automatic} disabled={busy}
                    onChange={e => settings({automatic: e.target.checked})}/> 자동 기억 추출</label>
                <label className="project-checkbox"><input type="checkbox" checked={data.settings.consent} disabled={busy}
                    onChange={e => settings({consent: e.target.checked})}/> 외부 모델 전송 동의 (Gemini · Cloud)</label>
            </div>
            <small>외부 전송 미동의 상태에서는 로컬 Ollama 모델만 프로젝트 기억을 사용할 수 있습니다.</small>
            <form ref={formRef} onSubmit={save}>
                <strong>{editing ? "기억 수정" : "기억 직접 등록"}</strong>
                <label>카테고리<select value={draft.category} disabled={busy} onChange={e => setDraft({...draft, category: e.target.value as MemoryCategory})}>
                    {Object.entries(memoryCategories).map(([key, title]) => <option key={key} value={key}>{title}</option>)}
                </select></label>
                <label>주제<input required maxLength={120} value={draft.topic} disabled={busy} placeholder="예: 백엔드 Java 버전"
                    onChange={e => setDraft({...draft, topic:e.target.value})}/></label>
                <label>기억 내용<textarea required rows={3} maxLength={1000} value={draft.content} disabled={busy} placeholder="예: 백엔드는 Java 25를 사용한다."
                    onChange={e => setDraft({...draft, content:e.target.value})}/></label>
                <label className="project-checkbox"><input type="checkbox" checked={draft.pinned} disabled={busy}
                    onChange={e => setDraft({...draft, pinned:e.target.checked})}/> 중요 기억 고정</label>
                <div className="shared-file-actions">
                    <button className="project-primary" type="submit" disabled={busy || !draft.topic.trim() || !draft.content.trim()}>{editing ? "수정 저장" : "등록"}</button>
                    {editing && <button type="button" disabled={busy} onClick={() => {setEditing(null);setDraft(blank());}}>수정 취소</button>}
                </div>
            </form>
            <div className="shared-file-filters">
                <input aria-label="기억 검색" type="search" placeholder="기억 내용·주제 검색" value={query} onChange={e => setQuery(e.target.value)}/>
                <select aria-label="기억 카테고리 필터" value={filter} onChange={e => setFilter(e.target.value)}>
                    <option value="">모든 카테고리</option>
                    {Object.entries(memoryCategories).map(([key, title]) => <option key={key} value={key}>{title}</option>)}
                </select>
                <button type="button" disabled={busy} onClick={() => {setError("");setRevision(r => r + 1);}}>새로고침</button>
                <button type="button" className="project-danger" disabled={busy || !data.count} onClick={clear}>전체 삭제</button>
            </div>
            {!displayed.length && <p>표시할 기억이 없습니다.</p>}
            <div className="shared-file-list">{displayed.map(item => <article key={item.id} className="shared-file-row">
                <strong>{item.pinned ? "📌 " : ""}{item.topic}</strong>
                <small>{memoryCategories[item.category]} · {item.sourceType === "AUTO" ? "자동 추출" : "수동 등록"}</small>
                <div className="project-memory-content">{item.content}</div>
                <small>등록 {new Date(item.createdAt).toLocaleString()} · 수정 {new Date(item.updatedAt).toLocaleString()}</small>
                {item.sourceRoomStatus === "AVAILABLE" ? <button type="button" disabled={busy} onClick={() => void openSource(item)}>출처: {item.sourceRoomTitle}</button>
                    : item.sourceRoomStatus !== "NONE" && <small>출처 채팅방 {item.sourceRoomStatus === "DELETED" ? "삭제됨" : "다른 프로젝트로 이동됨"}</small>}
                <div className="shared-file-actions">
                    <button type="button" disabled={busy} onClick={() => void perform(async () => {await pinProjectMemory(project.id,item.id,!item.pinned);})}>{item.pinned ? "고정 해제" : "고정"}</button>
                    <button type="button" disabled={busy} onClick={() => edit(item)}>수정</button>
                    <button type="button" className="project-danger" disabled={busy} onClick={() => remove(item)}>삭제</button>
                </div>
            </article>)}</div>
        </> : !error && <p role="status">기억 조회 중...</p>}
    </dialog>, document.body);
}

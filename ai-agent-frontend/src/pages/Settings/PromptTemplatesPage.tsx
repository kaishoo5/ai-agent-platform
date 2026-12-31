import {useEffect, useRef, useState, type FormEvent} from "react";
import {Link} from "react-router-dom";
import {
    deletePromptTemplate, duplicatePromptTemplate, favoritePromptTemplate,
    getPromptTemplate, listPromptTemplates, savePromptTemplate,
} from "../../api/promptTemplateApi";
import {promptCategories, type PromptCategory, type PromptTemplate, type PromptTemplateDraft} from "../../types/promptTemplate";
import {promptTemplateExamples} from "./promptTemplateExamples";
import "../../styles/promptTemplates.css";

const emptyDraft: PromptTemplateDraft = {name: "", description: "", category: "GENERAL", content: "", favorite: false};

function TemplateEditor({draft, busy, onChange, onSave, onClose, editing, error}: {
    draft: PromptTemplateDraft;
    busy: boolean;
    onChange: (draft: PromptTemplateDraft) => void;
    onSave: (event: FormEvent) => void;
    onClose: () => void;
    editing: boolean;
    error: string;
}) {
    const dialog = useRef<HTMLDialogElement>(null);
    useEffect(() => {
        const element = dialog.current;
        element?.showModal();
        return () => element?.close();
    }, []);
    return (
        <dialog ref={dialog} className="prompt-dialog" onCancel={(event) => {event.preventDefault(); if (!busy) onClose();}}>
            <form onSubmit={onSave} className="prompt-form">
                <h3>{editing ? "템플릿 수정" : "신규 템플릿"}</h3>
                <label>템플릿 이름<input autoFocus required maxLength={100} value={draft.name} disabled={busy}
                    onChange={(e) => onChange({...draft, name: e.target.value})}/></label>
                <label>설명<input maxLength={500} value={draft.description} disabled={busy}
                    onChange={(e) => onChange({...draft, description: e.target.value})}/></label>
                <label>카테고리<select value={draft.category} disabled={busy}
                    onChange={(e) => onChange({...draft, category: e.target.value as PromptCategory})}>
                    {Object.entries(promptCategories).map(([value, name]) => <option key={value} value={value}>{name}</option>)}
                </select></label>
                <label>프롬프트 본문<textarea required rows={9} maxLength={12000} value={draft.content} disabled={busy}
                    onChange={(e) => onChange({...draft, content: e.target.value})}/></label>
                <small>변수는 {"{{변수명}}"} 형식으로 작성하세요. {draft.content.length}/12000</small>
                <label className="prompt-checkbox"><input type="checkbox" checked={draft.favorite} disabled={busy}
                    onChange={(e) => onChange({...draft, favorite: e.target.checked})}/> 즐겨찾기</label>
                {error && <p role="alert" className="prompt-error">{error}</p>}
                <div className="prompt-actions">
                    <button type="submit" disabled={busy || !draft.name.trim() || !draft.content.trim()}>저장</button>
                    <button type="button" disabled={busy} onClick={onClose}>취소</button>
                </div>
            </form>
        </dialog>
    );
}

export default function PromptTemplatesPage() {
    const [items, setItems] = useState<PromptTemplate[]>([]);
    const [query, setQuery] = useState("");
    const [category, setCategory] = useState<PromptCategory | "">("");
    const [loading, setLoading] = useState(true);
    const [busy, setBusy] = useState(false);
    const pending = useRef(false);
    const [notice, setNotice] = useState("");
    const [error, setError] = useState("");
    const [editor, setEditor] = useState<{id?: string; draft: PromptTemplateDraft} | null>(null);
    const [revision, setRevision] = useState(0);

    useEffect(() => {
        const controller = new AbortController();
        listPromptTemplates(controller.signal).then((data) => {
            if (!controller.signal.aborted) {
                setItems(data);
                setLoading(false);
            }
        }).catch(() => {
            if (!controller.signal.aborted) {
                setError("템플릿 목록을 불러오지 못했습니다.");
                setLoading(false);
            }
        });
        return () => controller.abort();
    }, [revision]);

    const filtered = items.filter((item) => (!category || item.category === category)
        && (item.name.toLowerCase().includes(query.trim().toLowerCase())
            || item.content.toLowerCase().includes(query.trim().toLowerCase())));

    async function run(action: () => Promise<void>, message = "") {
        if (pending.current) return;
        pending.current = true;
        setBusy(true);
        setError("");
        setNotice("");
        try {
            await action();
            setNotice(message);
        } catch {
            setError("템플릿 처리에 실패했습니다. 입력값 및 서버 상태를 확인해 주세요.");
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
            await savePromptTemplate(editor.draft, editor.id);
            setEditor(null);
            reload();
        }, "템플릿을 저장했습니다.");
    }

    return (
        <section className="settings-page prompt-page">
            <header className="settings-header">
                <div><h2>프롬프트 템플릿</h2><p>자주 사용하는 사용자 프롬프트를 저장하고 채팅에서 불러오세요.</p></div>
                <Link to="/settings" className="settings-refresh-button">Settings ←</Link>
            </header>
            <div className="prompt-panel">
                <div className="prompt-actions">
                    <button type="button" disabled={busy} onClick={() => setEditor({draft: {...emptyDraft}})}>+ 신규 등록</button>
                    <button type="button" disabled={loading || busy} onClick={() => {setError(""); reload();}}>새로고침</button>
                </div>
                <div className="prompt-filters">
                    <label>이름 및 본문 검색<input value={query} onChange={(e) => setQuery(e.target.value)} maxLength={200}/></label>
                    <label>카테고리<select value={category} onChange={(e) => setCategory(e.target.value as PromptCategory | "")}>
                        <option value="">전체</option>
                        {Object.entries(promptCategories).map(([value, name]) => <option key={value} value={value}>{name}</option>)}
                    </select></label>
                </div>
                {notice && <p role="status">{notice}</p>}
                {error && <p role="alert" className="prompt-error">{error}</p>}
                {loading ? <p>불러오는 중...</p> : filtered.length === 0 ? <p>표시할 템플릿이 없습니다.</p> :
                    <div className="prompt-grid">{filtered.map((item) => (
                        <article className="prompt-card" key={item.id}>
                            <strong>{item.favorite && "★ "}{item.name}</strong>
                            <small>{promptCategories[item.category]} · {item.description}</small>
                            <pre>{item.content}</pre>
                            <div className="prompt-actions">
                                <button disabled={busy || loading} onClick={() => void run(async () => {
                                    const detail = await getPromptTemplate(item.id);
                                    setEditor({id: item.id, draft: {
                                        name: detail.name, description: detail.description, category: detail.category,
                                        content: detail.content, favorite: detail.favorite,
                                    }});
                                })}>상세 / 수정</button>
                                <button disabled={busy || loading} onClick={() => void run(async () => {
                                    await favoritePromptTemplate(item.id, !item.favorite); reload();
                                }, "즐겨찾기를 변경했습니다.")}>{item.favorite ? "★ 해제" : "☆ 즐겨찾기"}</button>
                                <button disabled={busy || loading} onClick={() => void run(async () => {
                                    await duplicatePromptTemplate(item.id); reload();
                                }, "템플릿을 복제했습니다.")}>복제</button>
                                <button disabled={busy || loading} onClick={() => {
                                    if (window.confirm(`"${item.name}" 템플릿을 삭제할까요?`)) {
                                        void run(async () => {await deletePromptTemplate(item.id); reload();}, "템플릿을 삭제했습니다.");
                                    }
                                }}>삭제</button>
                            </div>
                        </article>
                    ))}</div>}
            </div>
            <div className="prompt-panel">
                <h3>기본 예제 템플릿</h3>
                <p>예제는 자동 등록되지 않습니다. 필요한 예제를 복사하여 저장하세요.</p>
                <div className="prompt-grid">{promptTemplateExamples.map((example) => (
                    <article className="prompt-card" key={example.name}>
                        <strong>{example.name}</strong>
                        <small>{promptCategories[example.category]} · {example.description}</small>
                        <pre>{example.content}</pre>
                        <div className="prompt-actions"><button disabled={busy} onClick={() => setEditor({draft: {...example}})}>내 템플릿으로 복사</button></div>
                    </article>
                ))}</div>
            </div>
            {editor && <TemplateEditor draft={editor.draft} busy={busy} editing={!!editor.id} error={error}
                onChange={(draft) => setEditor({...editor, draft})} onSave={save} onClose={() => setEditor(null)}/>}
        </section>
    );
}

import {useEffect, useRef, useState, type KeyboardEvent} from "react";
import {listPromptTemplates} from "../../api/promptTemplateApi";
import {promptCategories, type PromptTemplate} from "../../types/promptTemplate";
import {slashQuery, templateVariables} from "./promptTemplateUtils";
import "../../styles/promptTemplates.css";
import VariableDialog from "./PromptTemplateVariableDialog";

type Mode = "slash" | "button" | null;

export function usePromptTemplatePicker(roomId: string | null, disabled: boolean, input: string,
                                        insert: (text: string) => void, focus: () => void) {
    const [scope, setScope] = useState(roomId);
    const [mode, setMode] = useState<Mode>(null);
    const [query, setQuery] = useState("");
    const [items, setItems] = useState<PromptTemplate[]>([]);
    const [loading, setLoading] = useState(false);
    const [error, setError] = useState(false);
    const [index, setIndex] = useState(0);
    const [selection, setSelection] = useState<{template: PromptTemplate; mode: Mode; input: string} | null>(null);
    const list = useRef<HTMLDivElement>(null);

    function reset() {
        setMode(null);
        setSelection(null);
        setIndex(0);
        setQuery("");
    }

    if (scope !== roomId || (disabled && (mode || selection))) {
        setScope(roomId);
        reset();
    }

    useEffect(() => {
        const clear = () => {
            setMode(null);
            setSelection(null);
            setIndex(0);
            setQuery("");
        };
        window.addEventListener("chat:new-room", clear);
        window.addEventListener("chat:prompt-suggestion", clear);
        return () => {
            window.removeEventListener("chat:new-room", clear);
            window.removeEventListener("chat:prompt-suggestion", clear);
        };
    }, []);

    const open = mode !== null;
    useEffect(() => {
        if (!open) return;
        const controller = new AbortController();
        listPromptTemplates(controller.signal).then((data) => {
            if (!controller.signal.aborted) {
                setItems([...data].sort((a, b) => Number(b.favorite) - Number(a.favorite)));
                setLoading(false);
            }
        }).catch(() => {
            if (!controller.signal.aborted) {
                setError(true);
                setLoading(false);
            }
        });
        return () => controller.abort();
    }, [open, roomId]);

    const term = (mode === "slash" ? slashQuery(input) ?? "" : query).trim().toLowerCase();
    const filtered = items.filter((template) => template.name.toLowerCase().includes(term)
        || (mode === "button" && template.content.toLowerCase().includes(term)));
    const activeIndex = Math.min(index, Math.max(0, filtered.length - 1));

    function show(next: Mode) {
        if (!mode) {
            setLoading(true);
            setError(false);
            setItems([]);
        }
        setMode(next);
        setIndex(0);
        setQuery("");
    }

    function onInputChange(value: string, composing: boolean) {
        if (composing) return;
        if (slashQuery(value) !== null) {
            show("slash");
        } else {
            setMode(null);
        }
    }

    function apply(text: string, source: Mode, snapshot: string) {
        insert(source === "slash" ? text : snapshot + (snapshot && !snapshot.endsWith("\n") ? "\n" : "") + text);
        reset();
        focus();
    }

    function select(template: PromptTemplate) {
        if (templateVariables(template.content).length > 0) {
            setSelection({template, mode, input});
            setMode(null);
        } else {
            apply(template.content, mode, input);
        }
    }

    function keyDown(event: KeyboardEvent<HTMLElement>): boolean {
        if (!mode || event.nativeEvent.isComposing || event.keyCode === 229) return false;
        if (event.key === "Escape") {
            event.preventDefault();
            reset();
            focus();
            return true;
        }
        if (event.key === "ArrowDown" || event.key === "ArrowUp") {
            if (loading || filtered.length === 0) return false;
            event.preventDefault();
            const next = (activeIndex + (event.key === "ArrowDown" ? 1 : -1) + filtered.length) % filtered.length;
            setIndex(next);
            list.current?.children[next]?.scrollIntoView({block: "nearest"});
            return true;
        }
        if (event.key === "Enter" && !event.shiftKey) {
            if (mode === "slash" && !loading && (error || filtered.length === 0) && term) {
                reset();
                return false;
            }
            event.preventDefault();
            if (!loading && !error && filtered[activeIndex]) select(filtered[activeIndex]);
            return true;
        }
        return false;
    }

    return {
        open, reset, onInputChange, keyDown,
        toggle: () => mode ? reset() : show("button"),
        panel: open && (
            <section className="prompt-picker" aria-label="프롬프트 템플릿 목록">
                <header><strong>프롬프트 템플릿</strong><button type="button" onClick={() => {reset(); focus();}} aria-label="템플릿 목록 닫기">×</button></header>
                {mode === "button" && <input autoFocus placeholder="템플릿 검색" aria-label="템플릿 검색" value={query}
                    onChange={(event) => {setQuery(event.target.value); setIndex(0);}}
                    onKeyDown={keyDown}/>}
                {loading ? <p>불러오는 중...</p> : error ? <p role="alert">템플릿 목록을 불러오지 못했습니다.</p> :
                    filtered.length === 0 ? <p>일치하는 템플릿이 없습니다. Settings에서 등록할 수 있습니다.</p> :
                        <div className="prompt-picker-list" ref={list}>
                            {filtered.map((template, position) => (
                                <button type="button" key={template.id} className={position === activeIndex ? "selected" : ""}
                                    onMouseDown={(event) => event.preventDefault()}
                                    onClick={() => select(template)}>
                                    <strong>{template.favorite && "★ "}{template.name}</strong>
                                    <small>{promptCategories[template.category]} · {template.description || template.content}</small>
                                </button>
                            ))}
                        </div>}
                <small>↑ ↓ 선택 · Enter 삽입 · ESC 닫기 (자동 전송하지 않음)</small>
            </section>
        ),
        modal: selection && <VariableDialog key={selection.template.id} template={selection.template}
            onApply={(text) => apply(text, selection.mode, selection.input)}
            onCancel={() => {reset(); focus();}}/>,
    };
}

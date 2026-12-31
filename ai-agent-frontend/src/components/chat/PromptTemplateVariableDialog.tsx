import {useEffect, useRef, useState, type FormEvent} from "react";
import type {PromptTemplate} from "../../types/promptTemplate";
import {substituteVariables, templateVariables} from "./promptTemplateUtils";

export default function VariableDialog({template, onApply, onCancel}: {
    template: PromptTemplate;
    onApply: (text: string) => void;
    onCancel: () => void;
}) {
    const dialog = useRef<HTMLDialogElement>(null);
    const variables = templateVariables(template.content);
    const [values, setValues] = useState(new Map<string, string>());
    useEffect(() => {
        const element = dialog.current;
        element?.showModal();
        return () => element?.close();
    }, []);

    function submit(event: FormEvent) {
        event.preventDefault();
        if (variables.some((key) => !values.get(key)?.trim())) return;
        onApply(substituteVariables(template.content, values));
    }

    return (
        <dialog className="prompt-dialog" ref={dialog} onCancel={(event) => {event.preventDefault(); onCancel();}}>
            <form className="prompt-form" onSubmit={submit}>
                <h3>{template.name} · 변수 입력</h3>
                {variables.map((key, index) => (
                    <label key={key}>{key}
                        <textarea autoFocus={index === 0} required maxLength={12000} rows={2}
                            value={values.get(key) ?? ""}
                            onChange={(event) => setValues((previous) => new Map(previous).set(key, event.target.value))}
                            onKeyDown={(event) => {
                                if (event.key === "Enter" && event.nativeEvent.isComposing) event.stopPropagation();
                            }}/>
                    </label>
                ))}
                <div className="prompt-actions">
                    <button type="submit" disabled={variables.some((key) => !values.get(key)?.trim())}>입력창에 삽입</button>
                    <button type="button" onClick={onCancel}>취소</button>
                </div>
            </form>
        </dialog>
    );
}

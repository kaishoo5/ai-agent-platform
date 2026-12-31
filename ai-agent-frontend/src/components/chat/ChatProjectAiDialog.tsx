import {useEffect, useRef, useState, type FormEvent} from "react";
import axios from "axios";
import {getProjectAiSettings} from "../../api/chatProjectApi";
import {listChatPersonas} from "../../api/chatPersonaApi";
import {getRuntimeSettings} from "../../api/settingsApi";
import type {ChatPersona} from "../../types/chatPersona";
import type {ChatProject, ChatProjectAiSettings} from "../../types/chatProject";
import type {RuntimeSettings} from "../../types/settings";
import {inheritedModels, modelId, splitModelId} from "../../types/chatRoomModel";
import {useChatStore} from "../../store/chatStore";
import ChatModelOptions from "./ChatModelOptions";
import "../../styles/chatProject.css";

const empty = (): ChatProjectAiSettings => ({
    instructions: "", defaultPersonaId: null, modelSelection: {...inheritedModels}, ragExternalConsent: false,
});

export default function ChatProjectAiDialog({project, onClose}: {project: ChatProject; onClose: () => void}) {
    const dialog = useRef<HTMLDialogElement>(null);
    const pending = useRef(false);
    const [draft, setDraft] = useState<ChatProjectAiSettings | null>(null);
    const [originalConsent, setOriginalConsent] = useState(false);
    const [roles, setRoles] = useState<ChatPersona[]>([]);
    const [runtime, setRuntime] = useState<RuntimeSettings | null>(null);
    const [busy, setBusy] = useState(false);
    const [loading, setLoading] = useState(true);
    const [catalogError, setCatalogError] = useState("");
    const [error, setError] = useState("");
    const [revision, setRevision] = useState(0);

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
        getProjectAiSettings(project.id, controller.signal).then(value => {
            if (!controller.signal.aborted) {
                setDraft(value);
                setOriginalConsent(value.ragExternalConsent === true);
                setLoading(false);
                setError("");
            }
        }).catch(() => {
            if (!controller.signal.aborted) {
                setError("프로젝트 AI 설정을 불러오지 못했습니다.");
                setLoading(false);
            }
        });
        return () => controller.abort();
    }, [project.id]);

    useEffect(() => {
        const controller = new AbortController();
        Promise.allSettled([listChatPersonas(controller.signal), getRuntimeSettings()]).then(([roleResult, models]) => {
            if (controller.signal.aborted) return;
            if (roleResult.status === "fulfilled") setRoles(roleResult.value);
            if (models.status === "fulfilled") setRuntime(models.value);
            setCatalogError(roleResult.status === "rejected" || models.status === "rejected"
                ? "일부 역할 또는 모델 목록을 불러오지 못했습니다. 새로고침하거나 상속 설정을 선택해 주세요." : "");
        });
        return () => controller.abort();
    }, [revision]);

    async function save(event: FormEvent) {
        event.preventDefault();
        if (!draft || pending.current) return;
        if (draft.ragExternalConsent && !originalConsent && !window.confirm(
            "이 프로젝트에서 상속 중인 모든 채팅방(기존 및 신규)의 관련 공용 파일 원문과 검색 후보가 Gemini 등 외부 모델 및 외부 재순위 모델에 전송될 수 있습니다. 비용이 발생할 수 있으며, 채팅방의 개별 차단이 우선합니다. 프로젝트 기억 동의와는 별개입니다. 동의하시겠습니까?"
        )) return;
        setError("");
        setBusy(true);
        pending.current = true;
        try {
            await useChatStore.getState().saveProjectAi(project.id, {
                ...draft,
                ragExternalConsent: Boolean(draft.ragExternalConsent) === originalConsent ? undefined : draft.ragExternalConsent,
            });
            onClose();
        } catch (failure) {
            const message = axios.isAxiosError(failure) ? failure.response?.data?.message : null;
            setError(typeof message === "string" ? message : "AI 설정을 저장하지 못했습니다. 역할 또는 모델 상태를 확인해 주세요.");
        } finally {
            pending.current = false;
            setBusy(false);
        }
    }

    return <dialog ref={dialog} className="chat-project-dialog project-ai-dialog" aria-label="프로젝트 AI 설정"
        onCancel={event => {event.preventDefault(); if (!busy) onClose();}}>
        <header><h2>프로젝트 AI 설정</h2><button type="button" aria-label="닫기" onClick={onClose} disabled={busy}>×</button></header>
        <p title={project.name}>{project.icon} {project.name}</p>
        <small>직접 지정한 채팅방 모델과 역할은 유지됩니다. 공통 지침 및 기본값의 변경은 다음 요청부터 적용됩니다.</small>
        {loading && <p role="status">설정 확인 중...</p>}
        {draft && <form onSubmit={save}>
            <label>프로젝트 공통 지침
                <textarea autoFocus rows={7} maxLength={12000} value={draft.instructions} disabled={busy}
                    onChange={event => setDraft({...draft, instructions: event.target.value})}
                    placeholder="프로젝트 기술 스택, 코드 스타일, 응답 선호사항 등"/>
                <small>{draft.instructions.length.toLocaleString()} / 12,000자</small>
            </label>
            <label>프로젝트 기본 AI 역할
                <select aria-label="프로젝트 기본 AI 역할" value={draft.defaultPersonaId ?? ""} disabled={busy}
                    onChange={event => setDraft({...draft, defaultPersonaId: event.target.value || null})}>
                    <option value="">미지정 (상속 채팅방은 전역 기본 역할)</option>
                    {draft.defaultPersonaId && !roles.some(role => role.id === draft.defaultPersonaId) &&
                        <option value={draft.defaultPersonaId}>현재 역할 (목록 확인 필요)</option>}
                    {roles.map(role => <option key={role.id} value={role.id}>{role.icon} {role.name}</option>)}
                </select>
            </label>
            <label>Text 모델
                <select aria-label="프로젝트 Text 모델" value={modelId(draft.modelSelection.textProvider, draft.modelSelection.textModel)} disabled={busy}
                    onChange={event => {
                        const [textProvider, textModel] = splitModelId(event.target.value);
                        setDraft({...draft, modelSelection: {...draft.modelSelection, textProvider, textModel}});
                    }}>
                    <ChatModelOptions settings={runtime} current={modelId(draft.modelSelection.textProvider, draft.modelSelection.textModel)} globalId={runtime?.textModel ?? ""}/>
                </select>
            </label>
            <label>Vision 모델
                <select aria-label="프로젝트 Vision 모델" value={modelId(draft.modelSelection.visionProvider, draft.modelSelection.visionModel)} disabled={busy}
                    onChange={event => {
                        const [visionProvider, visionModel] = splitModelId(event.target.value);
                        setDraft({...draft, modelSelection: {...draft.modelSelection, visionProvider, visionModel}});
                    }}>
                    <ChatModelOptions settings={runtime} current={modelId(draft.modelSelection.visionProvider, draft.modelSelection.visionModel)} globalId={runtime?.visionModel ?? ""}/>
                </select>
            </label>
            <label className="project-rag-consent-setting">
                <span>공용 파일 외부 전송 동의</span>
                <select aria-label="공용 파일 외부 전송 동의" value={draft.ragExternalConsent ? "allow" : "deny"} disabled={busy}
                    onChange={event => setDraft({...draft, ragExternalConsent: event.target.value === "allow"})}>
                    <option value="deny">OFF (동의 없음)</option>
                    <option value="allow">ON (채팅방에 상속)</option>
                </select>
                <small>상속 방의 관련 공용 파일 원문과 검색 후보를 외부 AI에 전송할 수 있습니다. 방별 허용/차단이 우선하며 프로젝트 기억과 별개입니다.</small>
            </label>
            <small>Gemini는 외부 API 비용이 발생할 수 있습니다. Vision 지원 여부는 기존 서버 검증을 따르며 다른 Provider로 자동 전환하지 않습니다. 내부 작업과 파일 접근 범위는 변경하지 않습니다.</small>
            {catalogError && <p role="alert" className="project-error">{catalogError}</p>}
            <footer>
                <button type="button" disabled={busy} onClick={() => setDraft(empty())}>기본 설정으로 초기화</button>
                <button type="button" disabled={busy} onClick={() => setRevision(value => value + 1)}>목록 새로고침</button>
                <button type="submit" disabled={busy} className="project-primary">저장</button>
            </footer>
        </form>}
        {error && <p role="alert" className="project-error">{error}</p>}
        {busy && <p role="status">저장 중...</p>}
    </dialog>;
}

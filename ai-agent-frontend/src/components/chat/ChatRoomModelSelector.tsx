import {useEffect, useRef, useState} from "react";
import axios from "axios";
import {getRuntimeSettings} from "../../api/settingsApi";
import {useChatStore} from "../../store/chatStore";
import type {RuntimeSettings} from "../../types/settings";
import {displayModel, inheritedModels, modelId, splitModelId, type ChatRoomModelSelection} from "../../types/chatRoomModel";
import "../../styles/chatRoomModel.css";

function ModelOptions({settings, current, globalId}: {settings: RuntimeSettings | null; current: string; globalId: string}) {
    const ollama = settings?.installedModels.map(model => modelId("OLLAMA", model)) ?? [];
    const gemini = settings?.geminiModels ?? [];
    const missing = current && !ollama.includes(current) && !gemini.includes(current);
    return (
        <>
            <option value="">전역 설정 상속 ({displayModel(globalId)})</option>
            {missing && <option value={current} disabled>{displayModel(current)} (목록 확인 필요)</option>}
            {ollama.length > 0 && <optgroup label="Ollama (로컬)">
                {ollama.map(id => <option key={id} value={id}>{displayModel(id)}{id === current ? " ✓" : ""}</option>)}
            </optgroup>}
            {gemini.length > 0 && <optgroup label="Gemini (외부 API · 비용 발생 가능)">
                {gemini.map(id => <option key={id} value={id}>{displayModel(id)}{id === current ? " ✓" : ""}</option>)}
            </optgroup>}
        </>
    );
}

export default function ChatRoomModelSelector({roomId, selection}: {roomId: string; selection?: ChatRoomModelSelection}) {
    const [settings, setSettings] = useState<RuntimeSettings | null>(null);
    const [loading, setLoading] = useState(true);
    const [catalogError, setCatalogError] = useState("");
    const [saveError, setSaveError] = useState("");
    const [revision, setRevision] = useState(0);
    const [draft, setDraft] = useState<ChatRoomModelSelection | null>(null);
    const dialog = useRef<HTMLDialogElement>(null);
    const generating = useChatStore(state => state.isGenerating && state.generatingRoomId === roomId);
    const updating = useChatStore(state => state.modelUpdatingRoomId);
    const update = useChatStore(state => state.updateRoomModels);

    useEffect(() => {
        let active = true;
        getRuntimeSettings().then(result => {
            if (active) {
                setSettings(result);
                setLoading(false);
                setCatalogError("");
            }
        }).catch(() => {
            if (active) {
                setLoading(false);
                setCatalogError("모델 목록을 불러오지 못했습니다.");
            }
        });
        return () => {active = false;};
    }, [revision]);

    useEffect(() => {
        if (draft && !dialog.current?.open) dialog.current?.showModal();
    }, [draft]);

    const current = selection ?? inheritedModels;
    const text = modelId(current.textProvider, current.textModel);
    const vision = modelId(current.visionProvider, current.visionModel);
    const textLabel = displayModel(text || settings?.textModel || "");
    const visionLabel = displayModel(vision || settings?.visionModel || "");
    const busy = !!updating || generating;

    function refresh() {
        setLoading(true);
        setCatalogError("");
        setRevision(value => value + 1);
    }

    function close() {
        dialog.current?.close();
        setDraft(null);
        setSaveError("");
    }

    async function save() {
        if (!draft || busy) return;
        setSaveError("");
        try {
            await update(roomId, draft);
            close();
        } catch (error) {
            const message = axios.isAxiosError(error) ? error.response?.data?.message : null;
            setSaveError(typeof message === "string" ? message : "모델 설정을 저장하지 못했습니다. 연결 상태를 확인해 주세요.");
        }
    }

    return (
        <div className="chat-room-model">
            <button type="button" className="chat-room-model-trigger"
                aria-label="채팅방 AI 모델 선택" disabled={busy}
                title={`Text: ${textLabel}${text ? "" : " (상속)"}\nVision: ${visionLabel}${vision ? "" : " (상속)"}`}
                onClick={() => {setDraft({...current}); setSaveError(""); refresh();}}>
                <span>AI 모델</span>
                <strong>T: {textLabel}</strong>
                <small>V: {visionLabel}</small>
                {(textLabel.startsWith("Gemini") || visionLabel.startsWith("Gemini")) && <span className="chat-room-model-cost">외부 API</span>}
            </button>
            {draft && <dialog ref={dialog} className="prompt-dialog chat-room-model-dialog"
                onCancel={event => {event.preventDefault(); if (!updating) close();}}>
                <div className="prompt-form">
                    <h3>채팅방 AI 모델 선택</h3>
                    <p>Text와 Vision을 별도로 선택합니다. 전역 설정을 상속하면 이후 전역 변경이 반영됩니다.</p>
                    <label>Text 모델<select aria-label="Text 모델" title={displayModel(modelId(draft.textProvider, draft.textModel) || settings?.textModel || "")}
                        value={modelId(draft.textProvider, draft.textModel)} disabled={busy || loading}
                        onChange={event => {const [textProvider, textModel] = splitModelId(event.target.value); setDraft({...draft, textProvider, textModel});}}>
                        <ModelOptions settings={settings} current={modelId(draft.textProvider, draft.textModel)} globalId={settings?.textModel ?? ""}/>
                    </select></label>
                    <label>Vision 모델<select aria-label="Vision 모델" title={displayModel(modelId(draft.visionProvider, draft.visionModel) || settings?.visionModel || "")}
                        value={modelId(draft.visionProvider, draft.visionModel)} disabled={busy || loading}
                        onChange={event => {const [visionProvider, visionModel] = splitModelId(event.target.value); setDraft({...draft, visionProvider, visionModel});}}>
                        <ModelOptions settings={settings} current={modelId(draft.visionProvider, draft.visionModel)} globalId={settings?.visionModel ?? ""}/>
                    </select></label>
                    <small>Ollama Vision 지원 여부는 저장 시 서버의 모델 정보로 확인합니다. Gemini 모델 목록에는 Vision 지원 정보가 없으므로 미확인 상태입니다. 다른 Provider로 자동 전환하지 않습니다.</small>
                    <small>Gemini는 외부 API 호출로 비용이 발생할 수 있습니다. 내부 RAG·Memory·영상 작업 모델은 전역 설정을 유지합니다.</small>
                    {loading && <p role="status">모델 목록 확인 중...</p>}
                    {catalogError && <p role="alert" className="prompt-error">{catalogError}</p>}
                    {!loading && settings?.ollamaStatus === "DOWN" && <p role="alert" className="prompt-error">Ollama 서버에 연결할 수 없습니다.</p>}
                    {!loading && settings && settings.installedModels.length === 0 && settings.geminiModels.length === 0 && <p>사용 가능한 모델 목록이 없습니다.</p>}
                    {saveError && <p role="alert" className="prompt-error">{saveError}</p>}
                    {generating && <p>응답 생성 중입니다. 완료 후 변경할 수 있습니다.</p>}
                    <div className="prompt-actions">
                        <button type="button" disabled={busy} onClick={() => void save()}>저장</button>
                        <button type="button" disabled={busy} onClick={() => setDraft({...inheritedModels})}>전역 설정으로 초기화</button>
                        <button type="button" disabled={loading || busy} onClick={refresh}>모델 목록 새로고침</button>
                        <button type="button" disabled={!!updating} onClick={close}>닫기</button>
                    </div>
                </div>
            </dialog>}
        </div>
    );
}

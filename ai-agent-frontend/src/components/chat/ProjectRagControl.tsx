import {useEffect, useRef, useState} from "react";
import {getProjectRag, updateProjectRag, type ProjectRagState, type RagConsentMode} from "../../api/projectRagApi";

export default function ProjectRagControl({roomId, projectId, fileCount, blocked, projectConsent}: {
    roomId: string; projectId: string; fileCount: number; blocked: boolean; projectConsent: boolean;
}) {
    const [state, setState] = useState<ProjectRagState | null>(null);
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState("");
    const [revision, setRevision] = useState(0);
    const pending = useRef(false);
    useEffect(() => {
        const controller = new AbortController();
        getProjectRag(roomId, controller.signal).then(result => {
            if (!controller.signal.aborted && result.projectId === projectId && !pending.current) {
                setState(result);
                setError("");
            }
        }).catch(() => {if (!controller.signal.aborted) setError("프로젝트 검색 설정을 확인하지 못했습니다.");});
        return () => controller.abort();
    }, [roomId, projectId, fileCount, revision, projectConsent]);

    async function save(settings: {enabled?: boolean; consentMode?: RagConsentMode}) {
        if (pending.current || blocked || !state) return;
        pending.current = true;
        setBusy(true);
        setError("");
        try {
            const saved = await updateProjectRag(roomId, projectId, settings);
            setState({...state, enabled: saved.projectRagEnabled ?? state.enabled,
                consentMode: settings.consentMode ?? state.consentMode, externalConsent: saved.projectRagConsent ?? false});
            setRevision(r => r + 1);
        } catch {
            setError("설정을 저장하지 못했습니다. 채팅방 소속과 응답 상태를 확인해 주세요.");
            setRevision(r => r + 1);
        } finally {pending.current = false;setBusy(false);}
    }

    return <div className="project-rag-controls">
        <label title="기존 채팅방 첨부파일 검색과 독립적으로 동작합니다.">
            <input type="checkbox" checked={state?.enabled ?? false} disabled={!state || busy || blocked}
                onChange={event => void save({enabled: event.target.checked})}/>
            프로젝트 파일 참고 {state?.enabled ? "ON" : state ? "OFF" : "…"}
        </label>
        <span>{state ? `검색 가능 ${state.searchableFiles}개` : "설정 확인 중"}</span>
        <button type="button" disabled={busy} aria-label="프로젝트 검색 상태 새로고침" onClick={() => setRevision(r => r + 1)}>↻</button>
        <label title="Gemini 및 Cloud 모델에 질문과 관련된 프로젝트 원문을 전달하는 설정입니다.">
            외부 전송
            <select aria-label="채팅방 공용 파일 외부 전송" value={state?.consentMode ?? "INHERIT"} disabled={!state || busy || blocked}
                onChange={event => {
                    if (!state) return;
                    const mode = event.target.value as RagConsentMode;
                    const allows = mode === "ALLOW" || (mode === "INHERIT" && state.projectExternalConsent);
                    if (allows && mode !== state.consentMode && !window.confirm("이 채팅방에서 Gemini 등 외부 AI 모델 및 외부 재순위 모델로 관련 프로젝트 파일 원문과 검색 후보를 전송할 수 있습니다. 비용이 발생할 수 있습니다. 동의하시겠습니까?")) return;
                    void save({consentMode: mode});
                }}>
                <option value="INHERIT">프로젝트 상속 ({state?.projectExternalConsent ? "ON" : "OFF"})</option>
                <option value="ALLOW">개별 허용</option>
                <option value="DENY">개별 차단</option>
            </select>
        </label>
        {state && <span>외부 전송 {state.externalConsent ? "허용" : "차단"}</span>}
        {state && state.searchableFiles === 0 && <small>분석 완료된 공용 파일 없음</small>}
        {error && <small role="alert" className="project-error">{error}</small>}
    </div>;
}

import {useEffect, useState} from "react";
import {Link} from "react-router-dom";
import {getUsageBudget} from "../../api/aiUsageBudgetApi";
import type {UsageBudgetStatus} from "../../types/aiUsageBudget";
import "../../styles/aiUsageBudget.css";

export default function ChatBudgetBanner({generating}: {generating: boolean}) {
    const [status, setStatus] = useState<UsageBudgetStatus | null>(null);
    const [error, setError] = useState(false);
    const [revision, setRevision] = useState(0);

    useEffect(() => {
        const controller = new AbortController();
        getUsageBudget(controller.signal).then(result => {
            if (!controller.signal.aborted) {setStatus(result);setError(false);}
        }).catch(() => {if (!controller.signal.aborted) setError(true);});
        return () => controller.abort();
    }, [generating, revision]);

    if (!status && !error) return null;
    const warning = status && [status.daily.state,status.monthly.state].some(s=>s==="CAUTION"||s==="WARNING"||s==="BLOCKED");
    const critical = status && [status.daily.state,status.monthly.state].some(s=>s==="WARNING"||s==="BLOCKED");
    return <div className={`chat-budget-banner ${status?.blocked || error ? "budget-blocked" : warning ? "budget-warning" : ""}`}>
        <span role={status?.blocked || error ? "alert" : "status"}>{error ? "AI 비용 상태 확인 실패. 서버에서 유료 호출을 검사합니다."
            : status?.blocked ? status.reason : status?.policy.enabled
                ? `AI 비용 ${critical ? "경고" : warning ? "주의" : "보호 활성"} · 일간 ${status.daily.usedPercent ?? "미설정"}% / 월간 ${status.monthly.usedPercent ?? "미설정"}% (예상 비용)` : "AI 비용 한도 OFF"}</span>
        {status?.blocked && <span>사용 가능한 로컬 Ollama 모델을 직접 선택할 수 있습니다.</span>}
        <Link to="/settings/ai-usage">AI 사용량 설정 →</Link>
        <button type="button" onClick={()=>setRevision(x=>x+1)} aria-label="AI 비용 상태 새로고침">↻</button>
    </div>;
}

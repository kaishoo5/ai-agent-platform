import {useEffect, useRef, useState, type FormEvent} from "react";
import axios from "axios";
import {getUsageBudget, saveUsageBudget} from "../../api/aiUsageBudgetApi";
import type {UsageBudgetPeriod, UsageBudgetPolicy, UsageBudgetStatus} from "../../types/aiUsageBudget";
import "../../styles/aiUsageBudget.css";

const states: Record<UsageBudgetPeriod["state"], string> = {
    NORMAL: "정상", CAUTION: "주의", WARNING: "경고", BLOCKED: "차단", OFF: "한도 없음 / 비활성",
};

function budgetMoney(value: number | null | undefined, fx?: number | null) {
    if (value == null) return "미산정 / 미설정";
    return "$" + value.toLocaleString("en-US", {minimumFractionDigits: 2, maximumFractionDigits: 8})
        + (fx ? " (₩" + (value * fx).toLocaleString("ko-KR", {maximumFractionDigits: 2}) + ")" : "");
}

function PeriodCard({label, period, fx}: {label: string; period: UsageBudgetPeriod; fx?: number | null}) {
    return <article className={`usage-budget-card budget-${period.state.toLowerCase()}`}>
        <header><strong>{label}</strong><span>{states[period.state]}</span></header>
        <p>확정 예상 비용 <strong>{budgetMoney(period.usedUsd, fx)}</strong> / {period.limitUsd == null ? "한도 없음" : budgetMoney(period.limitUsd, fx)}</p>
        <p>진행 중 예약액 {budgetMoney(period.reservedUsd, fx)} · {period.pendingCount}개</p>
        <p>남은 금액: {period.limitUsd == null ? "제한 없음" : period.remainingUsd == null ? "미산정 비용 확인 필요" : budgetMoney(period.remainingUsd, fx)}</p>
        {period.usedPercent != null && <>
            <progress aria-label={label + " 사용률"} max={100} value={Math.min(100, period.usedPercent)}/>
            <small>사용률 {period.usedPercent.toLocaleString("ko-KR")}% (확정 + 예약 기준)</small>
        </>}
        <small>미산정 비용 {period.unknownCount}건</small>
        <small>다음 초기화: {new Date(period.nextReset).toLocaleString("ko-KR", {timeZone: "Asia/Seoul"})} (KST)</small>
    </article>;
}

export default function AiUsageBudgetPanel({fx}: {fx?: number | null}) {
    const [status, setStatus] = useState<UsageBudgetStatus | null>(null);
    const [draft, setDraft] = useState<UsageBudgetPolicy | null>(null);
    const [error, setError] = useState("");
    const [notice, setNotice] = useState("");
    const [loading, setLoading] = useState(true);
    const [revision, setRevision] = useState(0);
    const [saving, setSaving] = useState(false);
    const pending = useRef(false);

    useEffect(() => {
        const controller = new AbortController();
        getUsageBudget(controller.signal).then(result => {
            if (!controller.signal.aborted) {
                setStatus(result);
                setDraft(result.policy);
                setLoading(false);
                setError("");
            }
        }).catch(() => {
            if (!controller.signal.aborted) {
                setLoading(false);
                setError("비용 한도 상태를 확인할 수 없습니다.");
            }
        });
        return () => controller.abort();
    }, [revision]);

    async function save(event: FormEvent) {
        event.preventDefault();
        if (!draft || pending.current) return;
        pending.current = true;
        setSaving(true);
        setError("");
        setNotice("");
        try {
            const result = await saveUsageBudget(draft);
            setDraft(result.policy);
            setStatus(result);
            setNotice("비용 한도를 저장했습니다.");
        } catch (failure) {
            const message = axios.isAxiosError(failure) ? failure.response?.data?.message : null;
            setError(typeof message === "string" ? message : "비용 한도를 저장하지 못했습니다.");
        } finally {
            pending.current = false;
            setSaving(false);
        }
    }

    const conversion = fx ?? status?.usdKrwRate;
    return <section className="usage-panel usage-budget">
        <div className="usage-budget-title"><h3>AI API 비용 한도 관리</h3>
            <button type="button" disabled={loading || saving} onClick={() => {setLoading(true);setRevision(x=>x+1);}}>한도 상태 새로고침</button></div>
        <p>예상 비용 기준입니다. 유료 API 호출 전 확정 비용 및 진행 중 예약을 검사합니다. 실제 토큰·추론·미디어 비용은 호출 후 확정되므로 한도를 완전히 보장하지는 않습니다.</p>
        {loading && <p role="status">한도 상태 확인 중...</p>}
        {error && <p role="alert" className="usage-budget-error">{error}</p>}
        {notice && <p role="status">{notice}</p>}
        {status && <>
            <div className="usage-budget-grid"><PeriodCard label="일간 한도" period={status.daily} fx={conversion}/><PeriodCard label="월간 한도" period={status.monthly} fx={conversion}/></div>
            <p className={status.blocked ? "usage-budget-error" : ""} role={status.blocked ? "alert" : "status"}>{status.blocked
                ? status.reason ?? "유료 모델 호출 차단 중"
                : status.policy.enabled ? "비용 보호 활성 · 현재 한도 내 (신규 예약 별도 검사)" : "비용 한도 기능 OFF"}</p>
        </>}
        {draft && <form className="usage-filters" onSubmit={save}>
            <label className="usage-check"><input type="checkbox" checked={draft.enabled} disabled={saving}
                onChange={e=>setDraft({...draft,enabled:e.target.checked})}/> 비용 한도 기능 ON</label>
            <label>일간 비용 한도 (USD)<input type="number" disabled={saving || loading} min="0" max="1000000" step="0.000001" value={draft.dailyLimitUsd ?? ""}
                placeholder="제한 없음" onChange={e=>setDraft({...draft,dailyLimitUsd:e.target.value===""?null:Number(e.target.value)})}/></label>
            <label>월간 비용 한도 (USD)<input type="number" disabled={saving || loading} min="0" max="1000000" step="0.000001" value={draft.monthlyLimitUsd ?? ""}
                placeholder="제한 없음" onChange={e=>setDraft({...draft,monthlyLimitUsd:e.target.value===""?null:Number(e.target.value)})}/></label>
            <label>1차 경고 임계값 (%)<input type="number" disabled={saving || loading} required min="1" max="99" value={draft.warningPercent}
                onChange={e=>setDraft({...draft,warningPercent:Number(e.target.value)})}/></label>
            <label>2차 경고 임계값 (%)<input type="number" disabled={saving || loading} required min="2" max="100" value={draft.criticalPercent}
                onChange={e=>setDraft({...draft,criticalPercent:Number(e.target.value)})}/></label>
            <label className="usage-check"><input type="checkbox" checked={draft.autoBlock} disabled={saving || loading} onChange={e=>setDraft({...draft,autoBlock:e.target.checked})}/> 한도 초과 자동 차단</label>
            <label className="usage-check"><input type="checkbox" checked={draft.blockUnknown} disabled={saving || loading} onChange={e=>setDraft({...draft,blockUnknown:e.target.checked})}/> 비용 미산정 호출 차단</label>
            <div className="usage-buttons"><button type="submit" disabled={saving || loading || draft.warningPercent >= draft.criticalPercent}>한도 저장</button></div>
        </form>}
        <small>빈 한도는 제한 없음, 0 USD는 신규 유료 호출 차단입니다. 자동 차단 OFF는 한도 경고만 표시하며, 미산정 차단은 독립 옵션입니다. 미산정 옵션 ON이면 보호 기간의 미산정 기록이 남아 있는 동안 후속 유료 호출을 차단합니다. 기능 OFF 또는 로컬 Ollama는 한도 검사 대상이 아닙니다.</small>
    </section>;
}

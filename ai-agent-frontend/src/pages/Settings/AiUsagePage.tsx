import {useEffect, useRef, useState, type FormEvent} from "react";
import {Link} from "react-router-dom";
import {deleteUsagePrice, getUsageDashboard, getUsagePrices, saveUsageFx, saveUsagePrice} from "../../api/aiUsageApi";
import type {UsageDashboard, UsageFilter, UsageGroup, UsagePrice, UsageSummary} from "../../types/aiUsage";
import "../../styles/aiUsage.css";
import AiUsageBudgetPanel from "./AiUsageBudgetPanel";

const purposes: Record<string, string> = {
    CHAT: "일반 채팅", VISION: "Vision", TOOL_CALLING: "Tool Calling", AUTO_TITLE: "채팅 제목",
    QUERY_REWRITE: "Query Rewrite", MULTI_QUERY: "Multi Query", RERANKING: "Reranking",
    EMBEDDING: "Embedding", MEMORY: "Memory", VIDEO_ANALYSIS: "영상 분석", OTHER: "기타",
};

const costNotes: Record<string, string> = {
    LOCAL_NO_API_COST: "로컬 API 비용 없음", GEMINI_CONFIRMED_NONBILLABLE: "Gemini 확인된 비과금 응답", NO_PRICE: "단가 미등록", INCOMPLETE_CALL: "미완료 호출",
    UNSUPPORTED_BILLING: "지원하지 않는 과금 유형", MISSING_TOKENS: "토큰 정보 누락",
    CACHE_PRICE_MISSING: "캐시 단가/정보 누락", NO_CACHE_DISCOUNT_REPORTED: "캐시 미보고 · 할인 미적용",
    STANDARD_ESTIMATE: "표준 단가 예상 비용",
};

function seoulToday() {
    return new Intl.DateTimeFormat("sv-SE", {timeZone: "Asia/Seoul", year: "numeric", month: "2-digit", day: "2-digit"}).format(new Date());
}

function shiftDate(date: string, days: number) {
    const value = new Date(date + "T00:00:00Z");
    value.setUTCDate(value.getUTCDate() + days);
    return value.toISOString().slice(0, 10);
}

function number(value: number | null | undefined) {
    return value == null ? "미집계" : value.toLocaleString("ko-KR", {maximumFractionDigits: 2});
}

function cost(value: number | null | undefined, fx?: number | null) {
    if (value == null) return "미산정";
    return "$" + value.toLocaleString("en-US", {minimumFractionDigits: 2, maximumFractionDigits: 8})
        + (fx ? " (₩" + (value * fx).toLocaleString("ko-KR", {maximumFractionDigits: 2}) + ")" : "");
}

function SummaryCard({title, summary, fx}: {title: string; summary: UsageSummary; fx?: number | null}) {
    return (
        <article className="usage-summary">
            <h3>{title}</h3>
            <div><span>API 호출</span><strong>{number(summary.calls)}</strong></div>
            <div><span>총 토큰 (확인)</span><strong>{number(summary.totalTokens)}</strong></div>
            <small>토큰 미집계 {summary.calls - summary.knownTokens}건</small>
            <div><span>예상 비용</span><strong>{cost(summary.estimatedCostUsd, fx)}</strong></div>
            <small>비용 미산정 {summary.calls - summary.knownCost}건</small>
        </article>
    );
}

function UsageBars({title, data, mode}: {title: string; data: UsageGroup[]; mode: "tokens" | "cost" | "calls"}) {
    const value = (item: UsageGroup) => mode === "tokens" ? item.summary.totalTokens
        : mode === "cost" ? item.summary.estimatedCostUsd : item.summary.calls;
    const max = Math.max(0, ...data.map(item => value(item) ?? 0));
    return (
        <section className="usage-panel">
            <h3>{title}</h3>
            {data.length === 0 ? <p>조회된 사용량이 없습니다.</p> :
                <div className="usage-bars">{data.map(item => {
                    const v = value(item);
                    const display = mode === "cost" ? cost(v) : number(v);
                    return <div key={item.key} className="usage-bar-row">
                        <span title={item.label}>{item.label}</span>
                        <div className="usage-bar-track" aria-label={item.label + " " + display}>
                            {v != null && <div className="usage-bar-fill" style={{width: max ? `${v / max * 100}%` : "0%"}}/>}
                        </div>
                        <strong>{display}{mode === "tokens" && item.summary.calls !== item.summary.knownTokens ? "*" : mode === "cost" && item.summary.calls !== item.summary.knownCost ? "*" : ""}</strong>
                    </div>;
                })}</div>}
        </section>
    );
}

function GroupTable({title, groups, purpose = false, fx}: {title: string; groups: UsageGroup[]; purpose?: boolean; fx?: number | null}) {
    return <section className="usage-panel">
        <h3>{title}</h3>
        <div className="usage-table-wrap"><table>
            <thead><tr><th>항목</th><th>호출</th><th>총 토큰</th><th>예상 비용</th><th>평균 ms</th><th>성공/실패/취소</th></tr></thead>
            <tbody>{groups.map(g => <tr key={g.key}>
                <td title={g.label}>{purpose ? purposes[g.label] || g.label : g.label}</td>
                <td>{number(g.summary.calls)}</td><td>{number(g.summary.totalTokens)}{g.summary.knownTokens !== g.summary.calls ? "*" : ""}</td>
                <td>{cost(g.summary.estimatedCostUsd, fx)}{g.summary.knownCost !== g.summary.calls ? "*" : ""}</td>
                <td>{number(g.summary.avgDurationMs)}</td>
                <td>{g.summary.succeeded}/{g.summary.failed}/{g.summary.cancelled}</td>
            </tr>)}</tbody>
        </table>{groups.length === 0 && <p>조회된 사용량이 없습니다.</p>}</div>
    </section>;
}

const emptyPrice: UsagePrice = {model: "", inputRate: Number.NaN, outputRate: Number.NaN, cacheRate: null, longThreshold: null,
    longInputRate: null, longOutputRate: null, longCacheRate: null, multimodalSameRate: false};

function PricingPanel({fx, refresh}: {fx: number | null; refresh: () => void}) {
    const [prices, setPrices] = useState<UsagePrice[]>([]);
    const [price, setPrice] = useState<UsagePrice>({...emptyPrice});
    const [rate, setRate] = useState(fx == null ? "" : String(fx));
    const [notice, setNotice] = useState("");
    const [busy, setBusy] = useState(false);
    const pending = useRef(false);
    const [revision, setRevision] = useState(0);

    useEffect(() => {
        const controller = new AbortController();
        getUsagePrices(controller.signal).then(rows => {
            if (!controller.signal.aborted) setPrices(rows);
        }).catch(() => {
            if (!controller.signal.aborted) setNotice("단가 목록을 불러오지 못했습니다.");
        });
        return () => controller.abort();
    }, [revision]);

    async function run(action: () => Promise<void>, success: string) {
        if (pending.current) return;
        pending.current = true;
        setBusy(true);
        setNotice("");
        try { await action(); setNotice(success); }
        catch { setNotice("설정에 실패했습니다. 입력값과 연결을 확인해 주세요."); }
        finally { pending.current = false; setBusy(false); }
    }

    function submit(event: FormEvent) {
        event.preventDefault();
        void run(async () => {await saveUsagePrice(price); setRevision(value => value + 1); setPrice({...emptyPrice});}, "단가를 저장했습니다. 이후 호출부터 적용됩니다.");
    }

    return <section className="usage-panel">
        <details>
            <summary>Gemini 예상 비용 단가 및 환율 설정</summary>
            <p>USD / 100만 토큰 · 표준 유료 단가 직접 입력. 과거 로그는 변경되지 않습니다.</p>
            <a href="https://ai.google.dev/gemini-api/docs/pricing" target="_blank" rel="noopener noreferrer">Gemini 공식 가격 정책 ↗</a>
            <p>예: 공식 2026-12-31 조회 기준 gemini-3.5-flash-lite 표준 입력 $0.30 / 출력 $2.50 / 캐시 $0.03. 적용 전 공식 페이지에서 재확인하세요.</p>
            <div className="usage-table-wrap"><table><thead><tr><th>모델</th><th>입력</th><th>출력</th><th>캐시</th><th>장문 기준</th><th>관리</th></tr></thead>
                <tbody>{prices.map(item => <tr key={item.model}><td>{item.model}</td><td>{item.inputRate}</td><td>{item.outputRate}</td><td>{item.cacheRate ?? "미등록"}</td><td>{item.longThreshold ?? "없음"}</td>
                    <td><button type="button" disabled={busy} onClick={() => setPrice({...item})}>수정</button> <button type="button" disabled={busy} onClick={() => {
                        if (window.confirm(`${item.model} 단가를 삭제할까요?`)) void run(async () => {await deleteUsagePrice(item.model); setRevision(v => v + 1);}, "단가를 삭제했습니다.");
                    }}>삭제</button></td></tr>)}</tbody></table></div>
            <form className="usage-filters" onSubmit={submit}>
                <label>Gemini 모델 ID (접두어 제외)<input required maxLength={191} value={price.model} onChange={e => setPrice({...price, model: e.target.value})}/></label>
                <label>입력 단가<input required type="number" min="0" step="0.00000001" value={Number.isFinite(price.inputRate) ? price.inputRate : ""} onChange={e => setPrice({...price, inputRate: e.target.value === "" ? Number.NaN : Number(e.target.value)})}/></label>
                <label>출력 단가 (추론 포함)<input required type="number" min="0" step="0.00000001" value={Number.isFinite(price.outputRate) ? price.outputRate : ""} onChange={e => setPrice({...price, outputRate: e.target.value === "" ? Number.NaN : Number(e.target.value)})}/></label>
                {([
                    ["cacheRate", "캐시 단가"], ["longThreshold", "장문 입력 기준 토큰"],
                    ["longInputRate", "장문 입력 단가"], ["longOutputRate", "장문 출력 단가"], ["longCacheRate", "장문 캐시 단가"],
                ] as const).map(([key, label]) => <label key={key}>{label}<input type="number" min={key === "longThreshold" ? 1 : 0} step={key === "longThreshold" ? 1 : "0.00000001"}
                    value={price[key] ?? ""} onChange={e => setPrice({...price, [key]: e.target.value === "" ? null : Number(e.target.value)})}/></label>)}
                <label className="usage-check"><input type="checkbox" checked={price.multimodalSameRate}
                    onChange={e => setPrice({...price, multimodalSameRate: e.target.checked})}/> 공식 가격상 이미지·영상·오디오 입력도 같은 단가</label>
                <div className="usage-buttons"><button disabled={busy} type="submit">단가 저장</button><button type="button" disabled={busy} onClick={() => setPrice({...emptyPrice})}>입력 초기화</button></div>
            </form>
            <form className="usage-filters" onSubmit={e => {e.preventDefault(); void run(async () => {await saveUsageFx(rate === "" ? null : Number(rate)); refresh();}, "환율을 저장했습니다.");}}>
                <label>사용자 지정 USD→KRW 환율 (빈 값은 해제)<input type="number" min="0.00000001" step="0.00000001" value={rate} onChange={e => setRate(e.target.value)}/></label>
                <div className="usage-buttons"><button type="submit" disabled={busy}>환율 저장</button></div>
            </form>
            {notice && <p role="status">{notice}</p>}
        </details>
    </section>;
}

export default function AiUsagePage() {
    const today = seoulToday();
    const initial: UsageFilter = {from: shiftDate(today, -6), to: today, provider: "", model: "", purpose: "", requestId: ""};
    const [filter, setFilter] = useState(initial);
    const [applied, setApplied] = useState(initial);
    const [page, setPage] = useState(0);
    const [data, setData] = useState<UsageDashboard | null>(null);
    const [loading, setLoading] = useState(true);
    const [error, setError] = useState("");
    const [revision, setRevision] = useState(0);

    useEffect(() => {
        const controller = new AbortController();
        getUsageDashboard(applied, page, controller.signal).then(result => {
            if (!controller.signal.aborted) {setData(result); setLoading(false); setError("");}
        }).catch(() => {
            if (!controller.signal.aborted) {setError("사용량 조회에 실패했습니다. 기간 및 DB 설정을 확인해 주세요."); setLoading(false);}
        });
        return () => controller.abort();
    }, [applied, page, revision]);

    function apply(next: UsageFilter) {
        setFilter(next);
        setApplied({...next});
        setPage(0);
        setLoading(true);
        setError("");
    }

    const fx = data?.usdKrwRate;
    return (
        <section className="settings-page usage-page">
            <header className="settings-header"><div><h2>AI 사용량</h2><p>실제 모델 API 호출별 사용량 · 예상 비용(USD) · Asia/Seoul 기준</p></div>
                <Link to="/settings" className="settings-refresh-button">Settings ←</Link></header>
            <AiUsageBudgetPanel fx={fx}/>
            <div className="usage-warning">예상 비용은 표준 유료 단가 기반으로 실제 청구액과 다릅니다. 무료 구간·세금·저장 비용은 제외하며, 로컬 Ollama는 API 비용만 $0입니다. * 일부 호출의 토큰/비용이 미집계 또는 미산정된 합계입니다.</div>
            <section className="usage-panel">
                <div className="usage-buttons">
                    <button onClick={() => apply({...filter, from: today, to: today})}>오늘</button>
                    <button onClick={() => apply({...filter, from: shiftDate(today,-6), to: today})}>최근 7일</button>
                    <button onClick={() => apply({...filter, from: shiftDate(today,-29), to: today})}>최근 30일</button>
                    <button onClick={() => apply({...filter, from: today.slice(0,7)+"-01", to: today})}>이번 달</button>
                </div>
                <form className="usage-filters" onSubmit={e => {e.preventDefault(); apply(filter);}}>
                    <label>시작일<input required type="date" value={filter.from} onChange={e => setFilter({...filter, from:e.target.value})}/></label>
                    <label>종료일<input required type="date" value={filter.to} onChange={e => setFilter({...filter, to:e.target.value})}/></label>
                    <label>Provider<select value={filter.provider} onChange={e => setFilter({...filter, provider:e.target.value})}>
                        <option value="">전체</option><option value="OLLAMA">Ollama</option><option value="GEMINI">Gemini</option>
                    </select></label>
                    <label>모델<input list="usage-models" maxLength={500} value={filter.model} onChange={e => setFilter({...filter, model:e.target.value})}/>
                        <datalist id="usage-models">{data?.modelOptions.map(model => <option key={model} value={model}/>)}</datalist></label>
                    <label>호출 목적<select value={filter.purpose} onChange={e => setFilter({...filter, purpose:e.target.value})}>
                        <option value="">전체</option>{Object.entries(purposes).map(([key,label]) => <option key={key} value={key}>{label}</option>)}</select></label>
                    <label>요청 ID<input maxLength={36} value={filter.requestId} onChange={e => setFilter({...filter, requestId:e.target.value})}/></label>
                    <div className="usage-buttons"><button type="submit">조회</button><button type="button" onClick={() => apply(initial)}>초기화</button></div>
                </form>
            </section>
            {loading && <p role="status">사용량을 불러오는 중...</p>}
            {error && <p role="alert" className="usage-warning">{error}</p>}
            {!loading && !error && data && <>
                <div className="usage-summary-grid"><SummaryCard title="오늘" summary={data.today} fx={fx}/><SummaryCard title="이번 달" summary={data.month} fx={fx}/>
                    <SummaryCard title="선택 기간" summary={data.selected} fx={fx}/></div>
                <section className="usage-panel"><h3>선택 기간 응답 통계</h3><p>평균 {number(data.selected.avgDurationMs)} ms · 성공 {data.selected.succeeded} · 실패 {data.selected.failed} · 취소 {data.selected.cancelled}</p></section>
                <div className="usage-chart-grid"><UsageBars title="일자별 총 토큰" data={data.daily} mode="tokens"/><UsageBars title="일자별 예상 비용" data={data.daily} mode="cost"/>
                    <section className="usage-panel"><h3>Provider별 호출 비율</h3>{data.providers.map(g => <p key={g.key}>{g.label}: {data.selected.calls ? (g.summary.calls / data.selected.calls * 100).toFixed(1) : 0}% ({g.summary.calls}건)</p>)}<UsageBars title="호출 수" data={data.providers} mode="calls"/></section></div>
                <GroupTable title="모델별 사용량" groups={data.models} fx={fx}/>
                <GroupTable title="호출 목적별 사용량" groups={data.purposes} purpose fx={fx}/>
                <GroupTable title="채팅방별 사용량 (상위 100개)" groups={data.rooms} fx={fx}/>
                <section className="usage-panel"><h3>상세 이력 ({number(data.totalElements)}건)</h3>
                    <div className="usage-table-wrap"><table>
                        <thead><tr><th>호출 시각 (KST)</th><th>채팅방 / 요청 ID</th><th>Provider / 모델</th><th>목적</th><th>입력 / 출력 / 전체</th><th>추론 / 캐시 / Tool</th><th>응답 / tok/s</th><th>예상 비용</th><th>상태</th></tr></thead>
                        <tbody>{data.history.map(row => <tr key={row.id}>
                            <td>{new Date(row.createdAt).toLocaleString("ko-KR",{timeZone:"Asia/Seoul"})}</td>
                            <td><span title={row.roomId ?? ""}>{row.roomTitle ?? (row.roomId ? "삭제된 채팅방" : "내부 작업")}</span>
                                <button className="usage-request-link" title={row.requestId} onClick={() => apply({...filter, requestId: row.requestId})}>{row.requestId.slice(0,8)}…</button></td>
                            <td>{row.provider}<br/>{row.model}</td><td>{purposes[row.usageType] ?? row.usageType}</td>
                            <td>{number(row.inputTokens)} / {number(row.outputTokens)} / {number(row.totalTokens)}</td>
                            <td>{number(row.thoughtTokens)} / {number(row.cachedTokens)} / {number(row.toolTokens)}</td>
                            <td title={`Provider ns: ${row.providerDurationNs ?? "미집계"} · load: ${row.loadDurationNs ?? "미집계"} · prompt: ${row.promptDurationNs ?? "미집계"} · eval: ${row.evalDurationNs ?? "미집계"}`}>{number(row.durationMs)} ms / {number(row.tokensPerSecond)}</td>
                            <td>{cost(row.estimatedCostUsd,fx)}<small>{costNotes[row.costNote] ?? row.costNote}</small></td>
                            <td>{({SUCCESS:"성공",FAILED:"실패",CANCELLED:"취소"} as Record<string,string>)[row.status] ?? row.status}</td>
                        </tr>)}</tbody>
                    </table>{data.history.length === 0 && <p>기록이 없습니다.</p>}</div>
                    <div className="usage-buttons"><button disabled={page===0} onClick={() => {setLoading(true); setPage(page-1);}}>이전</button>
                        <span>{page+1} / {Math.max(1, Math.ceil(data.totalElements/data.pageSize))}</span>
                        <button disabled={(page+1)*data.pageSize>=data.totalElements} onClick={() => {setLoading(true); setPage(page+1);}}>다음</button></div>
                </section>
            </>}
            {data && <PricingPanel key={String(fx)} fx={fx ?? null} refresh={() => {setLoading(true); setRevision(v=>v+1);}}/>}
        </section>
    );
}

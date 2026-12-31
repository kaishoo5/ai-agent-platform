import {useEffect, useRef, useState} from "react";
import {Link} from "react-router-dom";
import axios from "axios";
import {getChatFiles, getChatRooms, type ChatFileResponse} from "../../api/chatApi";
import {compareRagSearch, inspectRagSearch, getRagProjectFiles, type RagProjectFileOption} from "../../api/ragSearchApi";
import {formatSourceTime} from "../../components/chat/sourcePreviewUtils";
import type {ChatRoomResponse} from "../../types/chat";
import type {RagSearchComparisonResponse, RagSearchHit, RagSearchInspectorResponse, RagSearchMode} from "../../types/ragSearch";
import "../../styles/rag-inspector.css";

const hitKey = (hit: RagSearchHit) => `${hit.sourceScope ?? "ROOM"}:${hit.projectId ?? ""}:${hit.chunkId}`;
type FileScope = "ROOM" | "PROJECT" | "ALL";

type SearchSelection = RagSearchMode | "COMPARE";

const modes: {value: SearchSelection; label: string}[] = [
    {value: "HYBRID", label: "Hybrid Search"},
    {value: "VECTOR", label: "Vector Search Only"},
    {value: "KEYWORD", label: "Keyword Search Only"},
    {value: "COMPARE", label: "전체 비교 (3개 방식)"},
];

function decimal(value: number | null, digits = 4): string {
    return value == null ? "미계산" : value.toFixed(digits);
}

function channelRank(value: number | null, score: number | null): string {
    if (score == null) {
        return "미계산";
    }
    return value == null ? "후보 제외" : String(value);
}

function SearchHit({hit}: {hit: RagSearchHit}) {
    const [expanded, setExpanded] = useState(false);
    const [copyStatus, setCopyStatus] = useState("");
    const hasMore = hit.content.length > 300;
    const text = !hasMore || expanded ? hit.content : hit.content.slice(0, 300) + "…";

    async function copy() {
        try {
            await navigator.clipboard.writeText(hit.content);
            setCopyStatus("원문을 복사했습니다.");
        } catch {
            setCopyStatus("복사하지 못했습니다. 원문을 직접 선택해 복사해 주세요.");
        }
    }

    return (
        <article className="rag-hit">
            <header className="rag-hit-header">
                <div>
                    <span className="rag-hit-number">#{hit.rank}</span>
                    <strong className="rag-hit-name">{hit.fileName}</strong>
                    <span className="rag-hit-meta">{hit.sourceScope === "PROJECT" ? "📁 프로젝트" : "채팅방"} · {hit.extension?.toUpperCase() || "FILE"} · Chunk {hit.chunkIndex}</span>
                    {hit.startMillis != null && hit.endMillis != null && (
                        <span className="rag-hit-meta">{formatSourceTime(hit.startMillis)} ~ {formatSourceTime(hit.endMillis)}</span>
                    )}
                </div>
                <span className={`rag-hit-badge ${hit.selected ? "selected" : ""}`}>{hit.selected ? "최종 선택" : "후보"}</span>
            </header>
            <dl className="rag-metrics rag-hit-metrics">
                <div><dt>Vector 유사도</dt><dd>{decimal(hit.vectorSimilarity)}</dd></div>
                <div><dt>Keyword Coverage</dt><dd>{decimal(hit.keywordCoverage)}</dd></div>
                <div><dt>Keyword Score</dt><dd>{decimal(hit.keywordScore)}</dd></div>
                <div><dt>Vector 순위</dt><dd>{channelRank(hit.vectorRank, hit.vectorSimilarity)}</dd></div>
                <div><dt>Keyword 순위</dt><dd>{channelRank(hit.keywordRank, hit.keywordScore)}</dd></div>
                <div><dt>RRF 최종 점수</dt><dd>{decimal(hit.rrfScore, 6)}</dd></div>
            </dl>
            <pre className="rag-original">{text}</pre>
            <div className="rag-actions">
                {hasMore && (
                    <button type="button" aria-expanded={expanded} onClick={() => setExpanded(value => !value)}>
                        {expanded ? "원문 접기" : "원문 펼치기"}
                    </button>
                )}
                <button type="button" onClick={() => void copy()}>원문 복사</button>
                <span role="status">{copyStatus}</span>
            </div>
        </article>
    );
}

function Results({response}: {response: RagSearchInspectorResponse}) {
    const d = response.diagnostics;
    const p = response.parameters;

    return (
        <>
            <section className="settings-section rag-section" aria-label="검색 진단 정보">
                <div className="settings-section-heading">
                    <div>
                        <h3>검색 진단 정보</h3>
                        <p>{modes.find(mode => mode.value === response.mode)?.label} · Reranking 이전 결과</p>
                    </div>
                </div>
                {d.embeddingUnavailable && (
                    <p role="status" className="rag-notice">
                        질문 Embedding을 생성하지 못했습니다. {d.fallback ? "Keyword 검색으로 대체했습니다." : "Vector 검색 결과를 얻을 수 없습니다."}
                    </p>
                )}
                {!d.embeddingUnavailable && d.fallback && <p className="rag-notice">유효한 Vector 후보가 없어 Keyword 후보를 사용했습니다.</p>}
                <dl className="rag-metrics">
                    <div><dt>검색 대상 파일</dt><dd>{d.fileCount}</dd></div>
                    <div><dt>검색 대상 Chunk</dt><dd>{d.chunkCount}</dd></div>
                    <div><dt>Vector 후보</dt><dd>{response.mode === "KEYWORD" || d.embeddingUnavailable ? "미계산" : d.vectorCandidates}</dd></div>
                    <div><dt>Keyword 후보</dt><dd>{response.mode === "VECTOR" ? "미계산" : d.keywordCandidates}</dd></div>
                    <div><dt>결합 후 후보</dt><dd>{d.combinedCandidates}</dd></div>
                    <div><dt>중복 제거</dt><dd>{d.duplicatesRemoved}</dd></div>
                    <div><dt>최종 반환</dt><dd>{d.returnedCount}</dd></div>
                    <div><dt>Embedding 시간</dt><dd>{d.embeddingMillis == null ? "미계산" : `${decimal(d.embeddingMillis, 2)} ms`}</dd></div>
                    <div><dt>전체 검색 시간</dt><dd>{decimal(d.searchMillis, 2)} ms</dd></div>
                    <div><dt>Embedding fallback</dt><dd>{response.mode !== "HYBRID" ? "해당 없음" : d.fallback ? "발생" : "없음"}</dd></div>
                </dl>
                <details className="rag-parameters" open>
                    <summary>적용된 검색 파라미터</summary>
                    <dl className="rag-metrics">
                        <div><dt>Top K</dt><dd>{p.topK}</dd></div>
                        <div><dt>최소 Vector 유사도</dt><dd>{response.mode === "KEYWORD" ? "미사용" : p.minVectorScore}</dd></div>
                        <div><dt>최소 Keyword Coverage</dt><dd>{response.mode === "VECTOR" ? "미사용" : p.minKeywordCoverage}</dd></div>
                        <div><dt>RRF 상수</dt><dd>{p.rrfConstant}</dd></div>
                        <div><dt>채널별 후보 한도</dt><dd>{p.candidatesPerChannel}</dd></div>
                        <div><dt>파일별 선호 Chunk</dt><dd>{p.preferredChunksPerFile}</dd></div>
                        <div><dt>다양성 점수 비율</dt><dd>{p.diversityScoreRatio}</dd></div>
                    </dl>
                </details>
                <p className="rag-explanation">채널 후보 수는 임계값 통과 기준이며, 결합 수는 채널별 한도 적용 후 합집합입니다. RRF는 순위 기반 점수이며 정확도가 아닙니다. 단일 검색 모드에서는 해당 채널만 순위에 기여합니다.</p>
            </section>
            <section className="settings-section rag-section" aria-label="검색 결과">
                <div className="settings-section-heading">
                    <div>
                        <h3>검색 결과 · {response.hits.length}개</h3>
                        <p>실제 Top K 선택 결과를 먼저 표시한 다음 나머지 결합 후보를 표시합니다.</p>
                    </div>
                </div>
                {response.hits.length === 0 ? <p role="status" className="rag-empty">관련 검색 결과가 없습니다.</p> : (
                    <div className="rag-hit-list">
                        {response.hits.map(hit => <SearchHit key={hitKey(hit)} hit={hit} />)}
                    </div>
                )}
            </section>
        </>
    );
}

function ComparisonResults({comparison}: {comparison: RagSearchComparisonResponse}) {
    const membership = new Map<string, Set<RagSearchMode>>();
    for (const result of comparison.results) {
        for (const hit of result.hits.filter(hit => hit.selected)) {
            const known = membership.get(hitKey(hit)) ?? new Set<RagSearchMode>();
            known.add(result.mode);
            membership.set(hitKey(hit), known);
        }
    }
    const common = [...membership.values()].filter(value => value.size === 3).length;
    const sharedTwo = [...membership.values()].filter(value => value.size === 2).length;
    const unique = [...membership.values()].filter(value => value.size === 1).length;

    return (
        <>
            <section className="settings-section rag-section" aria-label="전체 비교 진단">
                <div className="settings-section-heading">
                    <div><h3>전체 비교 · Reranking 이전</h3><p>동일 Chunk와 질문 Embedding을 한 번 준비하고 세 가지 순위를 독립 계산했습니다. 공통 여부는 실제 Top K Chunk ID 기준입니다.</p></div>
                </div>
                <dl className="rag-metrics">
                    <div><dt>공유 준비 시간</dt><dd>{decimal(comparison.sharedMillis, 2)} ms</dd></div>
                    <div><dt>공유 Embedding 시간</dt><dd>{comparison.embeddingMillis == null ? "미계산" : `${decimal(comparison.embeddingMillis, 2)} ms`}</dd></div>
                    <div><dt>전체 검색 시간</dt><dd>{decimal(comparison.totalMillis, 2)} ms</dd></div>
                    <div><dt>3개 방식 공통</dt><dd>{common}</dd></div>
                    <div><dt>2개 방식 공통</dt><dd>{sharedTwo}</dd></div>
                    <div><dt>개별 방식 결과</dt><dd>{unique}</dd></div>
                </dl>
                <p className="rag-explanation">개별 계산 시간은 공유 준비 시간을 제외한 순위 계산 및 진단 구성 시간입니다. Vector Only는 순수 유사도, Keyword/Hybrid는 명시적인 단일 숫자/버전 근거도 확인합니다. 점수의 종류와 범위가 서로 다릅니다.</p>
            </section>
            <div className="rag-compare-grid">
                {comparison.results.map(result => (
                    <section className="settings-section rag-section rag-compare-column" key={result.mode} aria-label={modes.find(mode => mode.value === result.mode)?.label}>
                        <div className="settings-section-heading">
                            <div><h3>{modes.find(mode => mode.value === result.mode)?.label}</h3>
                                <p>최종 {result.diagnostics.returnedCount}개 · 개별 계산 {decimal(result.diagnostics.searchMillis, 2)} ms</p>
                            </div>
                        </div>
                        {result.diagnostics.embeddingUnavailable && (
                            <p className="rag-notice">{result.diagnostics.fallback ? "Embedding 장애 · Keyword fallback" : "Embedding 장애 · Vector 결과 없음"}</p>
                        )}
                        {result.diagnostics.returnedCount === 0 ? <p className="rag-empty">검색 결과 없음</p> : (
                            <div className="rag-hit-list">
                                {result.hits.filter(hit => hit.selected).map(hit => {
                                    const shared = membership.get(hitKey(hit))?.size ?? 1;
                                    return (
                                        <article key={hitKey(hit)} className="rag-compare-hit">
                                            <header className="rag-hit-header">
                                                <div><span className="rag-hit-number">#{hit.rank}</span><strong className="rag-hit-name">{hit.fileName}</strong>
                                                    <span className="rag-hit-meta">{hit.sourceScope === "PROJECT" ? "📁 프로젝트" : "채팅방"} · Chunk {hit.chunkIndex}</span></div>
                                            </header>
                                            <span className={`rag-hit-badge ${shared === 3 ? "selected" : ""}`}>{shared === 3 ? "전체 공통" : shared === 2 ? "2개 방식 공통" : "개별 결과"}</span>
                                            <p className="rag-compare-score">{result.mode === "HYBRID" ? `RRF ${decimal(hit.rrfScore, 6)}` : result.mode === "VECTOR" ? `Vector ${decimal(hit.vectorSimilarity)}` : `Keyword ${decimal(hit.keywordScore)}`}</p>
                                            {hit.startMillis != null && hit.endMillis != null && <span className="rag-hit-meta">{formatSourceTime(hit.startMillis)} ~ {formatSourceTime(hit.endMillis)}</span>}
                                            <pre className="rag-original">{hit.content.length > 300 ? hit.content.slice(0, 300) + "…" : hit.content}</pre>
                                        </article>
                                    );
                                })}
                            </div>
                        )}
                    </section>
                ))}
            </div>
        </>
    );
}

export default function RagSearchInspectorPage() {
    const [rooms, setRooms] = useState<ChatRoomResponse[]>([]);
    const [roomsLoading, setRoomsLoading] = useState(true);
    const [roomsError, setRoomsError] = useState("");
    const [roomId, setRoomId] = useState("");
    const [files, setFiles] = useState<ChatFileResponse[]>([]);
    const [projectFiles, setProjectFiles] = useState<RagProjectFileOption[]>([]);
    const [scope, setScope] = useState<FileScope>("ROOM");
    const [filesLoading, setFilesLoading] = useState(false);
    const [filesError, setFilesError] = useState("");
    const [selectedFiles, setSelectedFiles] = useState<string[]>([]);
    const [question, setQuestion] = useState("");
    const [topK, setTopK] = useState("5");
    const [mode, setMode] = useState<SearchSelection>("HYBRID");
    const [searchLoading, setSearchLoading] = useState(false);
    const [searchError, setSearchError] = useState("");
    const [response, setResponse] = useState<RagSearchInspectorResponse | RagSearchComparisonResponse | null>(null);
    const fileRequest = useRef<AbortController | null>(null);
    const searchRequest = useRef<AbortController | null>(null);

    useEffect(() => {
        let active = true;
        getChatRooms().then(result => {
            if (active) {
                setRooms(result);
                setRoomsLoading(false);
            }
        }).catch(() => {
            if (active) {
                setRoomsError("채팅방 목록을 불러오지 못했습니다.");
                setRoomsLoading(false);
            }
        });
        return () => {
            active = false;
            fileRequest.current?.abort();
            searchRequest.current?.abort();
        };
    }, []);

    function clearResult() {
        searchRequest.current?.abort();
        searchRequest.current = null;
        setSearchLoading(false);
        setSearchError("");
        setResponse(null);
    }

    async function chooseRoom(id: string) {
        fileRequest.current?.abort();
        clearResult();
        setRoomId(id);
        setFiles([]);
        setProjectFiles([]);
        setScope("ROOM");
        setSelectedFiles([]);
        setFilesError("");
        setFilesLoading(Boolean(id));
        if (!id) {
            return;
        }
        const controller = new AbortController();
        fileRequest.current = controller;
        try {
            const [roomResult, projectResult] = await Promise.allSettled([
                getChatFiles(id, controller.signal),
                rooms.find(room => room.id === id)?.projectId ? getRagProjectFiles(id, controller.signal) : Promise.resolve([]),
            ]);
            if (!controller.signal.aborted) {
                if (roomResult.status === "fulfilled") setFiles(roomResult.value.filter(file => file.roomId === id));
                if (projectResult.status === "fulfilled") setProjectFiles(projectResult.value);
                if (roomResult.status === "rejected" || projectResult.status === "rejected") setFilesError("일부 파일 목록을 불러오지 못했습니다.");
            }
        } catch {
            if (!controller.signal.aborted) {
                setFilesError("파일 목록을 불러오지 못했습니다.");
            }
        } finally {
            if (!controller.signal.aborted) {
                setFilesLoading(false);
            }
        }
    }

    function changeSelection(ids: string[]) {
        clearResult();
        setSelectedFiles(ids);
    }

    const validTopK = Number.isInteger(Number(topK)) && Number(topK) >= 1 && Number(topK) <= 20;
    const displayedFiles = [
        ...(scope === "PROJECT" ? [] : files.map(file => ({...file, scope: "ROOM", key: "ROOM:" + file.id}))),
        ...(scope === "ROOM" ? [] : projectFiles.map(file => ({...file, scope: "PROJECT", key: "PROJECT:" + file.id}))),
    ];
    const canSearch = Boolean(roomId && selectedFiles.length && question.trim() && validTopK && !searchLoading && !filesLoading);

    async function run() {
        if (!canSearch || searchRequest.current) {
            return;
        }
        const controller = new AbortController();
        searchRequest.current = controller;
        setResponse(null);
        setSearchError("");
        setSearchLoading(true);
        try {
            const request = {roomId, fileIds: selectedFiles.filter(id => id.startsWith("ROOM:")).map(id => id.slice(5)),
                projectFileIds: selectedFiles.filter(id => id.startsWith("PROJECT:")).map(id => id.slice(8)), question: question.trim(), topK: Number(topK)};
            const result = mode === "COMPARE"
                ? await compareRagSearch(request, controller.signal)
                : await inspectRagSearch({...request, mode}, controller.signal);
            if (!controller.signal.aborted) {
                setResponse(result);
            }
        } catch (error) {
            if (!controller.signal.aborted) {
                setSearchError(axios.isAxiosError(error) && error.response?.status === 404
                    ? "채팅방 또는 파일이 삭제되었거나 접근할 수 없습니다. 파일 목록을 다시 불러와 주세요."
                    : "검색 진단에 실패했습니다. 입력값과 백엔드 연결 상태를 확인해 주세요.");
            }
        } finally {
            if (searchRequest.current === controller) {
                searchRequest.current = null;
                setSearchLoading(false);
            }
        }
    }

    return (
        <section className="settings-page">
            <header className="settings-header">
                <div>
                    <h2>RAG 검색 테스트</h2>
                    <p>저장된 파일로 운영 검색과 같은 Reranking 이전 결과를 진단합니다. 채팅, Memory 및 저장 데이터를 변경하지 않습니다.</p>
                </div>
                <Link className="settings-refresh-button rag-back" to="/settings">설정으로</Link>
            </header>
            <div className="settings-content">
                <section className="settings-section rag-section">
                    <div className="settings-section-heading">
                        <div><h3>검색 조건</h3><p>Hybrid 및 Vector는 검색당 질문 Embedding 최대 1회, Keyword는 호출하지 않습니다. 답변 생성이나 LLM Reranking을 실행하지 않습니다.</p></div>
                    </div>
                    <form className="rag-form" onSubmit={event => {
                        event.preventDefault();
                        void run();
                    }}>
                        <label className="rag-field">채팅방
                            <select aria-label="채팅방" value={roomId} onChange={event => void chooseRoom(event.target.value)} disabled={roomsLoading}>
                                <option value="">{roomsLoading ? "불러오는 중..." : "채팅방 선택"}</option>
                                {rooms.map(room => <option key={room.id} value={room.id}>{room.title} · {new Date(room.updatedAt).toLocaleString()}</option>)}
                            </select>
                        </label>
                        {roomsError && <p role="alert" className="rag-error">{roomsError}</p>}
                        {roomId && (
                            <fieldset className="rag-files">
                                <legend>검색 대상 파일 · {selectedFiles.length}/{displayedFiles.length}</legend>
                                <label className="rag-field">검색 범위
                                    <select aria-label="검색 범위" value={scope} onChange={event => {
                                        changeSelection([]);setScope(event.target.value as FileScope);
                                    }}>
                                        <option value="ROOM">채팅방 파일</option>
                                        <option value="PROJECT" disabled={!rooms.find(room => room.id === roomId)?.projectId}>프로젝트 공용 파일</option>
                                        <option value="ALL" disabled={!rooms.find(room => room.id === roomId)?.projectId}>통합 검색</option>
                                    </select>
                                </label>
                                <div className="rag-actions">
                                    <button type="button" disabled={filesLoading || displayedFiles.length === 0} onClick={() => changeSelection(displayedFiles.map(file => file.key))}>전체 선택</button>
                                    <button type="button" disabled={selectedFiles.length === 0} onClick={() => changeSelection([])}>전체 해제</button>
                                    <button type="button" disabled={filesLoading} onClick={() => void chooseRoom(roomId)}>파일 새로고침</button>
                                </div>
                                {filesLoading ? <p role="status" className="rag-empty">파일 목록을 불러오는 중...</p>
                                    : filesError ? <p role="alert" className="rag-error">{filesError}</p>
                                        : displayedFiles.length === 0 ? <p className="rag-empty">허용된 파일이 없습니다.</p>
                                            : <div className="rag-file-list">
                                                {displayedFiles.map(file => (
                                                    <label key={file.key} className="rag-file">
                                                        <input type="checkbox" checked={selectedFiles.includes(file.key)} onChange={event => changeSelection(event.target.checked
                                                            ? [...selectedFiles, file.key] : selectedFiles.filter(id => id !== file.key))} />
                                                        <span>{file.originalName}</span>
                                                        <small>{file.scope === "PROJECT" ? "📁 프로젝트" : "채팅방"} · {file.extension?.toUpperCase()} · {file.status}</small>
                                                    </label>
                                                ))}
                                            </div>}
                            </fieldset>
                        )}
                        <label className="rag-field">검색 질문
                            <textarea aria-label="검색 질문" value={question} rows={3} maxLength={2000} onChange={event => { clearResult(); setQuestion(event.target.value); }} placeholder="검색할 질문 또는 키워드를 입력하세요." />
                        </label>
                        <div className="rag-mode-grid">
                            <label className="rag-field">검색 방식
                                <select aria-label="검색 방식" value={mode} onChange={event => { clearResult(); setMode(event.target.value as SearchSelection); }}>
                                    {modes.map(item => <option key={item.value} value={item.value}>{item.label}</option>)}
                                </select>
                            </label>
                            <label className="rag-field">Top K (1~20)
                                <input aria-label="Top K (1~20)" type="number" min={1} max={20} step={1} required value={topK} onChange={event => { clearResult(); setTopK(event.target.value); }} />
                            </label>
                        </div>
                        <div className="rag-actions">
                            <button type="submit" className="rag-primary" disabled={!canSearch}>{searchLoading ? "검색 중..." : "검색 실행"}</button>
                            <button type="button" disabled={!searchLoading && !response && !searchError} onClick={clearResult}>결과 초기화</button>
                        </div>
                        {searchLoading && <p role="status" className="rag-empty">검색 결과를 확인하는 중입니다.</p>}
                        {searchError && <p role="alert" className="rag-error">{searchError}</p>}
                    </form>
                </section>
                {response && ("results" in response ? <ComparisonResults comparison={response} /> : <Results response={response} />)}
            </div>
        </section>
    );
}

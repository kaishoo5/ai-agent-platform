import {useEffect, useRef, useState} from "react";
import axios from "axios";
import {searchChatRooms} from "../../api/chatApi";
import {useChatStore} from "../../store/chatStore";
import type {ChatSearchHit} from "../../types/chat";

interface ChatSearchDialogProps {
    onClose: () => void;
    onSelected: () => void;
}

function HighlightedText({text, query}: {text: string; query: string}) {
    const keyword = query.trim();
    if (!keyword) {
        return <>{text}</>;
    }

    // Escape regex metacharacters, and render all text as React nodes (no HTML injection).
    const escaped = keyword.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
    const parts = text.split(new RegExp(`(${escaped})`, "giu"));

    return <>{parts.map((part, index) =>
        index % 2 === 1 ? <mark key={index}>{part}</mark> : part,
    )}</>;
}

function formatDate(value: string): string {
    const date = new Date(value);
    if (Number.isNaN(date.getTime())) {
        return "";
    }
    return new Intl.DateTimeFormat("ko-KR", {
        year: "numeric", month: "short", day: "numeric", hour: "2-digit", minute: "2-digit",
    }).format(date);
}

export default function ChatSearchDialog({onClose, onSelected}: ChatSearchDialogProps) {
    const dialogRef = useRef<HTMLDialogElement>(null);
    const inputRef = useRef<HTMLInputElement>(null);
    const requestRef = useRef<AbortController | null>(null);
    const selectionRef = useRef<AbortController | null>(null);
    const version = useRef(0);
    const projects = useChatStore(state => state.projects);
    const [projectId, setProjectId] = useState("");
    const [query, setQuery] = useState("");
    const [page, setPage] = useState(0);
    const [retry, setRetry] = useState(0);
    const [items, setItems] = useState<ChatSearchHit[]>([]);
    const [hasMore, setHasMore] = useState(false);
    const [loading, setLoading] = useState(true);
    const [selecting, setSelecting] = useState(false);
    const [error, setError] = useState("");

    useEffect(() => {
        const dialog = dialogRef.current;
        const previousFocus = document.activeElement;
        dialog?.showModal();
        inputRef.current?.focus();
        return () => {
            dialog?.close();
            requestRef.current?.abort();
            selectionRef.current?.abort();
            if (previousFocus instanceof HTMLElement && previousFocus.isConnected) {
                previousFocus.focus();
            }
        };
    }, []);

    useEffect(() => {
        const controller = new AbortController();
        requestRef.current = controller;
        const currentVersion = version.current;

        const timer = window.setTimeout(() => {
            searchChatRooms(query, page, controller.signal, projectId).then(response => {
                if (controller.signal.aborted || version.current !== currentVersion) {
                    return;
                }
                setItems(previous => {
                    const byRoom = new Map((page === 0 ? [] : previous).map(item => [item.roomId, item]));
                    response.items.forEach(item => byRoom.set(item.roomId, item));
                    return [...byRoom.values()];
                });
                setHasMore(response.hasMore);
                setLoading(false);
            }).catch(() => {
                if (controller.signal.aborted || version.current !== currentVersion) {
                    return;
                }
                setError("검색 결과를 불러오지 못했습니다.");
                setLoading(false);
            });
        }, page === 0 ? 300 : 0);

        return () => {
            window.clearTimeout(timer);
            controller.abort();
        };
    }, [query, page, retry, projectId]);

    function changeQuery(value: string) {
        if (value === query) {
            return;
        }
        version.current++;
        requestRef.current?.abort();
        setQuery(value);
        setPage(0);
        setItems([]);
        setHasMore(false);
        setError("");
        setLoading(true);
    }

    function changeProject(value: string) {
        version.current++;
        requestRef.current?.abort();
        setProjectId(value);
        setPage(0);
        setItems([]);
        setHasMore(false);
        setError("");
        setLoading(true);
    }

    async function select(item: ChatSearchHit) {
        if (selectionRef.current || selecting) {
            return;
        }

        const controller = new AbortController();
        selectionRef.current = controller;
        setSelecting(true);
        setError("");
        try {
            const opened = await useChatStore.getState().openSearchResult(item, controller.signal);
            if (!controller.signal.aborted) {
                if (opened) {
                    onSelected();
                } else {
                    setItems(previous => previous.filter(hit => hit.roomId !== item.roomId));
                    setError("채팅방이 삭제되었습니다.");
                }
            }
        } catch (exception) {
            if (controller.signal.aborted) {
                return;
            }
            if (axios.isAxiosError(exception) && exception.response?.status === 404) {
                setItems(previous => previous.filter(hit => hit.roomId !== item.roomId));
                setError("채팅방이 삭제되었습니다. 다시 검색해 주세요.");
            } else {
                setError(!axios.isAxiosError(exception) && exception instanceof Error
                    ? exception.message
                    : "채팅방을 열지 못했습니다. 다시 시도해 주세요.");
            }
        } finally {
            selectionRef.current = null;
            if (!controller.signal.aborted) {
                setSelecting(false);
            }
        }
    }

    return (
        <dialog
            ref={dialogRef}
            className="chat-search-dialog"
            aria-labelledby="chat-search-title"
            onCancel={event => {
                event.preventDefault();
                onClose();
            }}
            onClick={event => {
                if (event.target === event.currentTarget) {
                    onClose();
                }
            }}
        >
            <div className="chat-search-content">
                <header className="chat-search-header">
                    <h2 id="chat-search-title">채팅 검색</h2>
                    <button type="button" onClick={onClose} aria-label="채팅 검색 닫기">×</button>
                </header>
                <div className="chat-search-field">
                    <span aria-hidden="true">⌕</span>
                    <input
                        ref={inputRef}
                        type="search"
                        aria-label="검색어"
                        placeholder="채팅 제목 또는 대화 내용 검색"
                        maxLength={200}
                        value={query}
                        disabled={selecting}
                        onChange={event => changeQuery(event.target.value)}
                    />
                    {query && (
                        <button type="button" disabled={selecting} aria-label="검색어 초기화" onClick={() => {
                            changeQuery("");
                            inputRef.current?.focus();
                        }}>×</button>
                    )}
                </div>
                <label className="chat-search-project-filter">프로젝트
                    <select aria-label="검색 프로젝트" value={projectId} disabled={selecting} onChange={e => changeProject(e.target.value)}>
                        <option value="">전체 채팅</option>
                        <option value="general">일반 채팅</option>
                        {projects.map(p => <option key={p.id} value={p.id}>{p.name}</option>)}
                    </select>
                </label>
                <div className="chat-search-label">{query.trim() ? "검색 결과" : "최근 채팅"}</div>
                <div className="chat-search-results" aria-busy={loading || selecting}>
                    {error && <div className="chat-search-status" role="alert">{error}</div>}
                    {items.map(item => (
                        <button
                            className="chat-search-result"
                            type="button"
                            key={item.roomId}
                            disabled={selecting}
                            onClick={() => void select(item)}
                        >
                            <div className="chat-search-result-title">
                                <strong><HighlightedText text={item.title} query={query} /></strong>
                                <time dateTime={item.lastConversationAt}>{formatDate(item.lastConversationAt)}</time>
                            </div>
                            <small className="chat-search-project-name">{item.projectName ?? "일반 채팅"}</small>
                            {item.preview && (
                                <p>
                                    {item.messageRole && <span className="chat-search-role">
                                        {item.messageRole.toLowerCase() === "user" ? "나" : "AI"}:{" "}
                                    </span>}
                                    <HighlightedText text={item.preview} query={query} />
                                </p>
                            )}
                        </button>
                    ))}
                    {loading && <div className="chat-search-status" role="status">검색 중...</div>}
                    {!loading && !error && items.length === 0 && (
                        <div className="chat-search-status">검색 결과가 없습니다.</div>
                    )}
                    {!loading && error && (
                        <button type="button" className="chat-search-more" disabled={selecting} onClick={() => {
                            setError("");
                            setLoading(true);
                            setRetry(value => value + 1);
                        }}>다시 시도</button>
                    )}
                    {!loading && !error && hasMore && (
                        <button type="button" className="chat-search-more" disabled={selecting} onClick={() => {
                            setLoading(true);
                            setPage(value => value + 1);
                        }}>더 불러오기</button>
                    )}
                </div>
            </div>
        </dialog>
    );
}

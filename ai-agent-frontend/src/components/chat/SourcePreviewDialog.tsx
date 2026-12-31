import {useEffect, useRef, useState} from "react";
import axios from "axios";
import {getSourcePreview} from "../../api/chatApi";
import API_BASE_URL from "../../config/api";
import type {ChatSource, SourcePreview} from "../../types/chat";
import {formatSourceTime} from "./sourcePreviewUtils";

interface SourcePreviewDialogProps {
    roomId: string;
    messageId: string;
    sourceIndex: number;
    source: ChatSource;
    onClose: () => void;
}

function SourceVideo({roomId, preview, projectUrl}: {roomId: string; preview: SourcePreview; projectUrl?: string}) {
    const videoRef = useRef<HTMLVideoElement>(null);
    const [hasError, setHasError] = useState(false);
    const url = projectUrl ?? `${API_BASE_URL}/api/files/${encodeURIComponent(preview.fileId)}/stream?roomId=${encodeURIComponent(roomId)}`;
    const start = (preview.startMillis ?? 0) / 1000;
    const end = (preview.endMillis ?? 0) / 1000;

    useEffect(() => {
        const video = videoRef.current;
        if (!video) {
            return;
        }
        video.src = url;
        return () => {
            video.pause();
            video.removeAttribute("src");
            video.load();
        };
    }, [url]);

    return (
        <div className="source-preview-video">
            <video
                ref={videoRef}
                controls
                playsInline
                preload="metadata"
                aria-label="참고 영상 구간"
                onLoadedMetadata={event => {
                    const video = event.currentTarget;
                    if (Number.isFinite(video.duration) && start >= video.duration) {
                        setHasError(true);
                        return;
                    }
                    try {
                        video.currentTime = start;
                    } catch {
                        setHasError(true);
                    }
                }}
                onPlay={event => {
                    const video = event.currentTarget;
                    if (hasError) {
                        video.pause();
                    } else if (video.currentTime < start || video.currentTime >= end) {
                        video.currentTime = start;
                    }
                }}
                onTimeUpdate={event => {
                    const video = event.currentTarget;
                    if (video.currentTime >= end) {
                        video.pause();
                        if (video.currentTime > end) {
                            video.currentTime = end;
                        }
                    }
                }}
                onError={() => setHasError(true)}
            />
            {hasError && <p className="source-preview-notice" role="status">영상을 재생할 수 없습니다. 저장된 참고 원문은 아래에서 확인할 수 있습니다.</p>}
        </div>
    );
}

export default function SourcePreviewDialog({roomId, messageId, sourceIndex, source, onClose}: SourcePreviewDialogProps) {
    const dialogRef = useRef<HTMLDialogElement>(null);
    const closeRef = useRef<HTMLButtonElement>(null);
    const [selectedChunk, setSelectedChunk] = useState<number | null>(null);
    const [preview, setPreview] = useState<SourcePreview | null>(null);
    const [loading, setLoading] = useState(true);
    const [error, setError] = useState("");
    const [retry, setRetry] = useState(0);
    const [copyMessage, setCopyMessage] = useState("");

    useEffect(() => {
        const dialog = dialogRef.current;
        const previousFocus = document.activeElement;
        dialog?.showModal();
        closeRef.current?.focus();

        return () => {
            dialog?.close();
            if (previousFocus instanceof HTMLElement && previousFocus.isConnected) {
                previousFocus.focus();
            }
        };
    }, []);

    useEffect(() => {
        const controller = new AbortController();

        getSourcePreview(roomId, messageId, sourceIndex, selectedChunk, controller.signal).then(result => {
            if (controller.signal.aborted) {
                return;
            }
            setPreview(result);
            setLoading(false);
        }).catch(exception => {
            if (controller.signal.aborted) {
                return;
            }
            setError(axios.isAxiosError(exception) && exception.response?.status === 404
                ? "출처 파일 또는 참고 원문이 삭제·변경되었거나 현재 채팅방에서 접근할 수 없습니다."
                : "원문을 불러오지 못했습니다. 다시 시도해 주세요.");
            setLoading(false);
        });

        return () => controller.abort();
    }, [roomId, messageId, sourceIndex, selectedChunk, retry]);

    function loadChunk(index: number | null) {
        setCopyMessage("");
        setError("");
        setLoading(true);
        setPreview(null);
        if (index === selectedChunk) {
            setRetry(value => value + 1);
        } else {
            setSelectedChunk(index);
        }
    }

    async function copy() {
        if (!preview) {
            return;
        }
        try {
            await navigator.clipboard.writeText(preview.content);
            setCopyMessage("원문을 복사했습니다.");
        } catch {
            setCopyMessage("복사할 수 없습니다. 원문을 선택하여 복사해 주세요.");
        }
    }

    const isOriginal = preview?.chunkIndex === preview?.originalChunkIndex;
    const hasTime = preview?.startMillis != null && preview.endMillis != null;
    const title = preview?.fileName ?? source.fileName;
    const extension = preview?.extension ?? source.extension;

    return (
        <dialog
            ref={dialogRef}
            className="source-preview-dialog"
            aria-label="출처 원문 미리보기"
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
            <div className="source-preview-layout">
                <header className="source-preview-header">
                    <div>
                        <span className="source-preview-label">{source.sourceScope === "PROJECT" ? "프로젝트 공용 파일" : "SOURCE PREVIEW"}</span>
                        <h2 title={title}>{title}</h2>
                        <p>{extension?.toUpperCase()} · Chunk {preview?.chunkIndex ?? source.chunkIndex}</p>
                    </div>
                    <button ref={closeRef} type="button" className="source-preview-close" onClick={onClose} aria-label="출처 미리보기 닫기">×</button>
                </header>

                <div className="source-preview-scroll" aria-busy={loading}>
                    {loading && <p className="source-preview-notice" role="status">원문을 불러오는 중...</p>}
                    {error && (
                        <div className="source-preview-notice" role="alert">
                            <p>{error}</p>
                            <button type="button" onClick={() => loadChunk(selectedChunk)}>다시 시도</button>
                        </div>
                    )}

                    {preview && !loading && (
                        <>
                            <div className="source-preview-location">
                                {isOriginal ? "답변에 참고한 청크" : "인접 청크 (참고 문맥)"}
                                {preview.pageNumber != null && <> · 페이지 {preview.pageNumber}</>}
                                {preview.video && (hasTime
                                    ? <> · {formatSourceTime(preview.startMillis!)}–{formatSourceTime(preview.endMillis!)}</>
                                    : <> · 저장된 구간 시간 없음</>)}
                            </div>

                            {preview.video && (
                                preview.videoPlayable
                                    ? <SourceVideo key={`${preview.fileId}-${preview.chunkIndex}`} roomId={roomId} preview={preview} projectUrl={source.sourceScope === "PROJECT" ? `${API_BASE_URL}/api/chat/rooms/${encodeURIComponent(roomId)}/messages/${encodeURIComponent(messageId)}/sources/${sourceIndex}/stream` : undefined} />
                                    : <p className="source-preview-notice">영상 구간을 재생할 수 없습니다. 저장된 분석 또는 자막 원문을 확인할 수 있습니다.</p>
                            )}

                            <pre className="source-preview-text">{preview.content}</pre>
                            <p className="source-preview-hint">저장된 청크 원문입니다. 답변 생성 시 입력 길이 제한이 적용될 수 있습니다.</p>
                        </>
                    )}
                </div>

                {preview && !loading && (
                    <footer className="source-preview-footer">
                        {!preview.video && (
                            <div className="source-preview-navigation">
                                <button type="button" disabled={preview.previousChunkIndex == null} onClick={() => loadChunk(preview.previousChunkIndex)}>← 이전</button>
                                <button type="button" disabled={isOriginal} onClick={() => loadChunk(null)}>참고 청크</button>
                                <button type="button" disabled={preview.nextChunkIndex == null} onClick={() => loadChunk(preview.nextChunkIndex)}>다음 →</button>
                            </div>
                        )}
                        <button type="button" className="source-preview-copy" onClick={() => void copy()}>원문 복사</button>
                        {copyMessage && <p role="status" className="source-preview-copy-status">{copyMessage}</p>}
                    </footer>
                )}
            </div>
        </dialog>
    );
}

import {useEffect, useRef, useState} from "react";
import {createPortal} from "react-dom";
import API_BASE_URL from "../../config/api";

type ChatVideoPlayerProps = {
    roomId: string;
    fileId: string;
    fileName: string;
    onClose: () => void;
};

function ChatVideoPlayer({
                             roomId,
                             fileId,
                             fileName,
                             onClose,
                         }: ChatVideoPlayerProps) {
    const videoRef =
        useRef<HTMLVideoElement | null>(null);

    const [hasError, setHasError] =
        useState(false);

    const videoUrl =
        `${API_BASE_URL}/api/files/`
        + `${encodeURIComponent(fileId)}/stream`
        + `?roomId=${encodeURIComponent(roomId)}`;

    useEffect(() => {
        const handleKeyDown = (
            event: KeyboardEvent,
        ) => {
            if (
                event.key === "Escape"
                && !document.fullscreenElement
            ) {
                onClose();
            }
        };

        document.addEventListener(
            "keydown",
            handleKeyDown,
        );

        return () => {
            document.removeEventListener(
                "keydown",
                handleKeyDown,
            );
        };
    }, [onClose]);

    const handleClose = () => {
        videoRef.current?.pause();

        onClose();
    };

    return createPortal(
        <div
            className="original-video-overlay"
            onClick={handleClose}
        >
            <div
                className="original-video-modal"
                role="dialog"
                aria-modal="true"
                aria-label="원본 영상 재생"
                onClick={(event) => {
                    event.stopPropagation();
                }}
            >
                <div className="original-video-header">
                    <div className="original-video-header-info">
                        <span className="original-video-label">
                            ORIGINAL VIDEO
                        </span>

                        <strong title={fileName}>
                            {fileName}
                        </strong>
                    </div>

                    <button
                        type="button"
                        className="original-video-close"
                        onClick={handleClose}
                        aria-label="영상 플레이어 닫기"
                    >
                        ×
                    </button>
                </div>

                <div className="original-video-body">
                    <video
                        ref={videoRef}
                        className="original-video-element"
                        src={videoUrl}
                        controls
                        autoPlay
                        playsInline
                        preload="metadata"
                        onError={() => {
                            setHasError(true);
                        }}
                    />

                    {hasError && (
                        <div className="original-video-error">
                            영상을 재생할 수 없습니다.
                            영상 형식 또는 서버 연결 상태를 확인해 주세요.
                        </div>
                    )}
                </div>

                <div className="original-video-footer">
                    <span>
                        원본 영상 · AI 분석 없이 재생
                    </span>

                    <a
                        href={videoUrl}
                        target="_blank"
                        rel="noopener noreferrer"
                    >
                        새 창에서 열기 ↗
                    </a>
                </div>
            </div>
        </div>,
        document.body,
    );
}

export default ChatVideoPlayer;
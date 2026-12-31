import {
    type ChangeEvent,
    type ClipboardEvent,
    type DragEvent,
    type KeyboardEvent,
    useEffect,
    useRef,
    useState,
} from "react";

import {cancelChatFileAnalysis, getChatFiles, streamFileAnalysisProgress, uploadChatFile,} from "../../api/chatApi";
import {streamChat, ChatModelStreamError, ChatBudgetBlockedError} from "../../services/chatStreamService";
import {useChatStore} from "../../store/chatStore";
import type {ChatMessage} from "../../types/chat";
import ChatVideoPlayer from "./ChatVideoPlayer";
import ChatVideoPresetSelector from "./ChatVideoPresetSelector";
import {usePromptTemplatePicker} from "./usePromptTemplatePicker";

const MAX_FILE_COUNT = 5;

const MAX_FILE_SIZE =
    500 * 1024 * 1024;

const MAX_VIDEO_FILE_SIZE =
    4 * 1024 * 1024 * 1024;

const VIDEO_EXTENSIONS = new Set([
    "mp4", "mkv",
]);

const IMAGE_EXTENSIONS = new Set([
    "png",
    "jpg",
    "jpeg",
    "gif",
    "webp",
]);

const ALLOWED_FILE_EXTENSIONS = new Set([
    "txt",
    "md",
    "java",
    "js",
    "ts",
    "tsx",
    "json",
    "sql",
    "xml",
    "yaml",
    "yml",
    "properties",
    "pdf",
    "docx",
    "xlsx",
    "png",
    "jpg",
    "jpeg",
    "gif",
    "webp",
    "mp4",
    "mkv",
    "zip",
]);

function getFileExtension(
    fileName: string,
): string {
    const extensionIndex =
        fileName.lastIndexOf(".");

    if (
        extensionIndex < 0
        || extensionIndex === fileName.length - 1
    ) {
        return "";
    }

    return fileName
        .substring(extensionIndex + 1)
        .toLowerCase();
}

function formatFileSize(
    size: number,
): string {
    if (size < 1024) {
        return `${size} B`;
    }

    if (size < 1024 * 1024) {
        return `${(
            size / 1024
        ).toFixed(1)} KB`;
    }

    if (size < 1024 * 1024 * 1024) {
        return `${(
            size
            / 1024
            / 1024
        ).toFixed(1)} MB`;
    }

    return `${(
        size
        / 1024
        / 1024
        / 1024
    ).toFixed(2)} GB`;
}

function isImageFile(
    fileName: string,
): boolean {
    return IMAGE_EXTENSIONS.has(
        getFileExtension(fileName),
    );
}

function getFileLabel(
    fileName: string,
): string {
    const extension =
        getFileExtension(fileName);

    if (!extension) {
        return "FILE";
    }

    return extension.toUpperCase();
}

type SelectedFilePreviewProps = {
    file: File;
};

function SelectedFilePreview({
                                 file,
                             }: SelectedFilePreviewProps) {
    const [previewUrl] =
        useState(() =>
            URL.createObjectURL(
                file,
            )
        );

    useEffect(() => {
        return () => {
            URL.revokeObjectURL(
                previewUrl,
            );
        };
    }, [
        previewUrl,
    ]);

    if (!previewUrl) {
        return null;
    }

    return (
        <img
            className="selected-file-preview"
            src={previewUrl}
            alt={file.name}
        />
    );
}

function createMessageId(): string {
    if (
        typeof crypto !== "undefined"
        && typeof crypto.randomUUID === "function"
    ) {
        return crypto.randomUUID();
    }

    return `temp-${Date.now()}-${Math.random()
        .toString(36)
        .slice(2, 11)}`;
}

function ChatInput() {
    const [input, setInput] =
        useState("");

    const [selectedFiles, setSelectedFiles] =
        useState<File[]>([]);

    const [fileError, setFileError] =
        useState<string | null>(null);

    const [isDraggingFile, setIsDraggingFile] =
        useState(false);

    const dragDepthRef =
        useRef(0);

    const [deletingFileIds, setDeletingFileIds] =
        useState<Set<string>>(
            new Set(),
        );

    const inputRef =
        useRef<HTMLTextAreaElement | null>(null);

    const fileInputRef =
        useRef<HTMLInputElement | null>(null);

    const activeAnalysisFileIdsRef =
        useRef<string[]>([]);

    const refreshRooms = useChatStore(
        (state) => state.refreshRooms,
    );

    const refreshMessages = useChatStore(
        (state) => state.refreshMessages,
    );

    const activeRoomId = useChatStore(
        (state) => state.activeRoomId,
    );

    const [selectedVideoStylePresetId, setSelectedVideoStylePresetId] =
        useState<string | null>(null);

    const [previousPresetRoomId, setPreviousPresetRoomId] =
        useState(activeRoomId);

    if (previousPresetRoomId !== activeRoomId) {
        setPreviousPresetRoomId(activeRoomId);
        setSelectedVideoStylePresetId(null);
    }

    const activeRoom = useChatStore(
        (state) => state.rooms.find(
            (room) =>
                room.id === state.activeRoomId,
        ),
    );

    const activeRoomFiles =
        activeRoom?.files ?? [];

    const createRoom = useChatStore(
        (state) => state.createRoom,
    );

    const addMessage = useChatStore(
        (state) => state.addMessage,
    );

    const appendMessageContent = useChatStore(
        (state) => state.appendMessageContent,
    );

    const updateMessageContent = useChatStore(
        (state) => state.updateMessageContent,
    );

    const setActiveRoom = useChatStore(
        (state) => state.setActiveRoom,
    );

    const personaUpdatingRoomId = useChatStore((state) => state.personaUpdatingRoomId);
    const modelUpdatingRoomId = useChatStore((state) => state.modelUpdatingRoomId);
    const isGenerating = useChatStore(
        (state) => state.isGenerating,
    );

    const generatingRoomId = useChatStore(
        (state) => state.generatingRoomId,
    );

    const focusInput = () => {
        requestAnimationFrame(() => inputRef.current?.focus());
    };

    const templatePicker = usePromptTemplatePicker(activeRoomId, isGenerating, input, (text) => {
        setInput(text);
        requestAnimationFrame(() => {
            const textarea = inputRef.current;
            if (textarea) {
                textarea.style.height = "auto";
                textarea.style.height = `${Math.min(textarea.scrollHeight, 180)}px`;
                textarea.setSelectionRange(text.length, text.length);
            }
        });
    }, focusInput);

    const composingRef = useRef(false);

    const isActiveRoomGenerating =
        isGenerating
        && generatingRoomId === activeRoomId;

    const startGenerating = useChatStore(
        (state) => state.startGenerating,
    );

    const finishGenerating = useChatStore(
        (state) => state.finishGenerating,
    );

    const stopGenerating = useChatStore(
        (state) => state.stopGenerating,
    );

    const deleteFile = useChatStore(
        (state) => state.deleteFile,
    );

    const updateMessageVideoResult = useChatStore(
        (state) => state.updateMessageVideoResult,
    );

    const updateMessageSources = useChatStore(
        (state) => state.updateMessageSources,
    );

    const updateMessageExecutionStep = useChatStore(
        (state) => state.updateMessageExecutionStep,
    );

    const clearMessageExecutionSteps = useChatStore(
        (state) => state.clearMessageExecutionSteps,
    );

    const [playingVideo, setPlayingVideo] =
        useState<{
            roomId: string;
            fileId: string;
            fileName: string;
        } | null>(null);

    const playbackFileInputRef =
        useRef<HTMLInputElement | null>(null);

    const [isPlaybackUploading, setIsPlaybackUploading] =
        useState(false);

    const playbackUploadingRef =
        useRef(false);

    useEffect(() => {
        if (isGenerating) {
            return;
        }

        requestAnimationFrame(() => {
            inputRef.current?.focus();
        });
    }, [
        isGenerating,
        activeRoomId,
    ]);

    useEffect(() => {
        const handlePromptSuggestion = (
            event: Event,
        ): void => {
            const customEvent =
                event as CustomEvent<string>;

            setInput(
                customEvent.detail,
            );

            requestAnimationFrame(() => {
                const textarea =
                    inputRef.current;

                if (!textarea) {
                    return;
                }

                textarea.style.height =
                    "auto";

                textarea.style.height =
                    `${Math.min(
                        textarea.scrollHeight,
                        180,
                    )}px`;

                textarea.focus();
            });
        };

        window.addEventListener(
            "chat:prompt-suggestion",
            handlePromptSuggestion,
        );

        return () => {
            window.removeEventListener(
                "chat:prompt-suggestion",
                handlePromptSuggestion,
            );
        };
    }, []);

    useEffect(() => {
        const handleNewChat = () => {
            setInput("");
            setSelectedFiles([]);
            setFileError(null);
            setIsDraggingFile(false);
            setDeletingFileIds(new Set());

            dragDepthRef.current = 0;

            if (fileInputRef.current) {
                fileInputRef.current.value = "";
            }

            if (inputRef.current) {
                inputRef.current.style.height = "auto";
            }
        };

        window.addEventListener("chat:new-room", handleNewChat);

        return () => {
            window.removeEventListener("chat:new-room", handleNewChat);
        };
    }, []);

    const handleChange = (
        event: ChangeEvent<HTMLTextAreaElement>,
    ): void => {
        setInput(
            event.target.value,
        );

        templatePicker.onInputChange(event.target.value, composingRef.current);

        const textarea =
            event.target;

        textarea.style.height =
            "auto";

        textarea.style.height =
            `${Math.min(
                textarea.scrollHeight,
                180,
            )}px`;
    };

    const addFiles = (
        files: File[],
    ): void => {
        if (
            files.length === 0
            || isGenerating
        ) {
            return;
        }

        setFileError(null);

        const remainingFileCount =
            MAX_FILE_COUNT
            - selectedFiles.length;

        if (remainingFileCount <= 0) {
            setFileError(
                "파일은 최대 5개까지 첨부할 수 있습니다.",
            );
            return;
        }

        const acceptedFiles: File[] = [];
        let errorMessage: string | null = null;

        for (const file of files) {
            if (
                acceptedFiles.length
                >= remainingFileCount
            ) {
                errorMessage =
                    "파일은 최대 5개까지 첨부할 수 있습니다.";
                break;
            }

            const extension =
                getFileExtension(
                    file.name,
                );

            if (
                !ALLOWED_FILE_EXTENSIONS.has(
                    extension,
                )
            ) {
                errorMessage =
                    `지원하지 않는 파일 형식입니다: ${file.name}`;
                continue;
            }

            const maxFileSize =
                VIDEO_EXTENSIONS.has(extension)
                    ? MAX_VIDEO_FILE_SIZE
                    : MAX_FILE_SIZE;

            if (file.size > maxFileSize) {
                errorMessage =
                    VIDEO_EXTENSIONS.has(extension)
                        ? `영상 파일 크기는 4GB를 초과할 수 없습니다: ${file.name}`
                        : `파일 크기는 500MB를 초과할 수 없습니다: ${file.name}`;
                continue;
            }

            const isDuplicated =
                selectedFiles.some(
                    (selectedFile) =>
                        selectedFile.name === file.name
                        && selectedFile.size === file.size
                        && selectedFile.lastModified
                        === file.lastModified,
                )
                || acceptedFiles.some(
                    (acceptedFile) =>
                        acceptedFile.name === file.name
                        && acceptedFile.size === file.size
                        && acceptedFile.lastModified
                        === file.lastModified,
                );

            if (isDuplicated) {
                errorMessage =
                    `이미 선택한 파일입니다: ${file.name}`;
                continue;
            }

            acceptedFiles.push(
                file,
            );
        }

        if (errorMessage) {
            setFileError(
                errorMessage,
            );
        }

        if (acceptedFiles.length === 0) {
            return;
        }

        setSelectedFiles(
            (currentFiles) => [
                ...currentFiles,
                ...acceptedFiles,
            ],
        );
    };

    const handleFileChange = (
        event: ChangeEvent<HTMLInputElement>,
    ): void => {
        addFiles(
            Array.from(
                event.currentTarget.files ?? [],
            ),
        );
    };

    const handlePlaybackFileChange = async (
        event: ChangeEvent<HTMLInputElement>,
    ): Promise<void> => {
        const file =
            event.currentTarget.files?.[0];

        event.currentTarget.value = "";

        if (
            !file
            || isGenerating
            || playbackUploadingRef.current
        ) {
            return;
        }

        const extension =
            file.name
                .split(".")
                .pop()
                ?.toLowerCase() ?? "";

        if (!VIDEO_EXTENSIONS.has(extension)) {
            setFileError(
                "MP4 또는 MKV 영상만 업로드할 수 있습니다.",
            );

            return;
        }

        if (file.size === 0) {
            setFileError(
                "비어 있는 영상 파일입니다.",
            );

            return;
        }

        if (file.size > MAX_VIDEO_FILE_SIZE) {
            setFileError(
                "영상 파일은 최대 4GB까지 업로드할 수 있습니다.",
            );

            return;
        }

        playbackUploadingRef.current = true;

        setFileError(null);
        setIsPlaybackUploading(true);

        try {
            const targetRoomId =
                activeRoomId
                ?? await createRoom();

            await uploadChatFile(
                targetRoomId,
                file,
                false,
            );

            const files =
                await getChatFiles(
                    targetRoomId,
                );

            useChatStore
                .getState()
                .replaceFiles(
                    targetRoomId,
                    files,
                );

        } catch (error) {
            console.error(
                "재생 전용 영상 업로드 실패",
                error,
            );

            setFileError(
                "영상 업로드에 실패했습니다.",
            );
        } finally {
            playbackUploadingRef.current = false;

            setIsPlaybackUploading(false);
        }
    };

    const handlePlaybackFileButtonClick = (): void => {
        if (
            isGenerating
            || playbackUploadingRef.current
        ) {
            return;
        }

        playbackFileInputRef.current?.click();
    };

    const handleFileButtonClick = (): void => {
        if (isGenerating) {
            return;
        }

        const fileInput =
            fileInputRef.current;

        if (!fileInput) {
            return;
        }

        fileInput.value = "";
        fileInput.click();
    };

    const handleDragEnter = (
        event: DragEvent<HTMLDivElement>,
    ): void => {
        event.preventDefault();

        if (isGenerating) {
            return;
        }

        dragDepthRef.current += 1;
        setIsDraggingFile(true);
    };

    const handleDragOver = (
        event: DragEvent<HTMLDivElement>,
    ): void => {
        event.preventDefault();

        if (isGenerating) {
            return;
        }

        event.dataTransfer.dropEffect =
            "copy";
    };

    const handleDragLeave = (
        event: DragEvent<HTMLDivElement>,
    ): void => {
        event.preventDefault();

        if (isGenerating) {
            return;
        }

        dragDepthRef.current =
            Math.max(
                0,
                dragDepthRef.current - 1,
            );

        if (dragDepthRef.current === 0) {
            setIsDraggingFile(false);
        }
    };

    const handleDrop = (
        event: DragEvent<HTMLDivElement>,
    ): void => {
        event.preventDefault();

        dragDepthRef.current = 0;
        setIsDraggingFile(false);

        if (isGenerating) {
            return;
        }

        addFiles(
            Array.from(
                event.dataTransfer.files ?? [],
            ),
        );
    };

    const handlePaste = (
        event: ClipboardEvent<HTMLTextAreaElement>,
    ): void => {
        if (isGenerating) {
            return;
        }

        const clipboardFiles =
            Array.from(
                event.clipboardData.files ?? [],
            );

        if (clipboardFiles.length > 0) {
            event.preventDefault();
            addFiles(clipboardFiles);
            return;
        }

        const pastedFiles: File[] = [];

        for (
            const item
            of Array.from(event.clipboardData.items)
            ) {
            if (
                item.kind !== "file"
                || !item.type.startsWith("image/")
            ) {
                continue;
            }

            const file =
                item.getAsFile();

            if (file) {
                pastedFiles.push(file);
            }
        }

        if (pastedFiles.length === 0) {
            return;
        }

        event.preventDefault();
        addFiles(pastedFiles);
    };

    const handleRemoveFile = (
        targetIndex: number,
    ): void => {
        if (isGenerating) {
            return;
        }

        setSelectedFiles(
            (currentFiles) =>
                currentFiles.filter(
                    (_, index) =>
                        index !== targetIndex,
                ),
        );

        setFileError(null);
    };

    const handleDeleteUploadedFile = async (
        fileId: string,
    ): Promise<void> => {
        if (
            !activeRoomId
            || isGenerating
            || deletingFileIds.has(fileId)
        ) {
            return;
        }

        setFileError(null);

        setDeletingFileIds(
            (currentIds) => {
                const nextIds =
                    new Set(
                        currentIds,
                    );

                nextIds.add(
                    fileId,
                );

                return nextIds;
            },
        );

        try {
            await deleteFile(
                activeRoomId,
                fileId,
            );
        } catch (error) {
            console.error(
                "업로드된 파일을 삭제하지 못했습니다.",
                error,
            );

            setFileError(
                "파일 삭제 중 오류가 발생했습니다.",
            );
        } finally {
            setDeletingFileIds(
                (currentIds) => {
                    const nextIds =
                        new Set(
                            currentIds,
                        );

                    nextIds.delete(
                        fileId,
                    );

                    return nextIds;
                },
            );
        }
    };

    const sendMessage = async (): Promise<void> => {
        const trimmedInput =
            input.trim();

        if (
            !trimmedInput
            || ((personaUpdatingRoomId !== null && personaUpdatingRoomId === activeRoomId)
                || (modelUpdatingRoomId !== null && modelUpdatingRoomId === activeRoomId))
            || isGenerating
            || playbackUploadingRef.current
        ) {
            return;
        }

        templatePicker.reset();

        // 현재 전송의 옵션을 먼저 확보한다. 채팅방 전환이나 파일 분석이
        // 진행되는 도중 선택값이 바뀌어도 다른 프리셋으로 전송하지 않는다.
        const requestVideoStylePresetId =
            selectedVideoStylePresetId ?? undefined;

        let targetRoomId =
            activeRoomId;

        if (!targetRoomId) {
            targetRoomId =
                await createRoom();
        }

        const targetRoom = useChatStore
            .getState()
            .rooms
            .find(
                (room) =>
                    room.id === targetRoomId,
            );

        const currentMessages =
            targetRoom?.messages ?? [];

        const userMessage: ChatMessage = {
            id: createMessageId(),
            roomId: targetRoomId,
            role: "USER",
            content: trimmedInput,
            videoResult: [],
            sources: [],
            generatedFiles: [],
            createdAt: new Date().toISOString(),
        };

        const assistantMessage: ChatMessage = {
            id: createMessageId(),
            roomId: targetRoomId,
            role: "ASSISTANT",
            content: "",
            videoResult: [],
            sources: [],
            generatedFiles: [],
            createdAt: new Date().toISOString(),
        };

        const requestMessages: ChatMessage[] = [
            ...currentMessages,
            userMessage,
        ];

        const filesToUpload = [
            ...selectedFiles,
        ];

        addMessage(
            targetRoomId,
            userMessage,
        );

        addMessage(
            targetRoomId,
            assistantMessage,
        );

        setInput("");

        if (inputRef.current) {
            inputRef.current.style.height =
                "auto";
        }

        const abortController =
            new AbortController();

        startGenerating(
            targetRoomId,
            abortController,
        );

        let analysisCompleted = false;
        try {
            const uploadedFiles =
                await Promise.all(
                    filesToUpload.map(
                        (file) =>
                            uploadChatFile(
                                targetRoomId,
                                file,
                            ),
                    ),
                );

            const fileIds =
                uploadedFiles.map(
                    (uploadedFile) =>
                        uploadedFile.id,
                );

            activeAnalysisFileIdsRef.current =
                [...fileIds];

            if (uploadedFiles.length > 0) {
                await Promise.all(
                    uploadedFiles.map(
                        (uploadedFile) =>
                            streamFileAnalysisProgress(
                                uploadedFile.id,
                                (step) => {
                                    updateMessageExecutionStep(
                                        assistantMessage.id,
                                        {
                                            id:
                                                `file:${uploadedFile.id}:${step.code}`,
                                            code: step.code,
                                            status: step.status,
                                            message: step.message,
                                        },
                                    );
                                },
                                abortController.signal,
                            ),
                    ),
                );
            }

            activeAnalysisFileIdsRef.current = [];
            analysisCompleted = true;

            let watchTitle = false;
            await streamChat(
                targetRoomId,
                requestMessages,
                {
                    onDone: (autoTitle) => {
                        watchTitle = autoTitle;
                    },
                    onChunk: (chunk) => {
                        clearMessageExecutionSteps(
                            assistantMessage.id,
                        );

                        appendMessageContent(
                            targetRoomId,
                            assistantMessage.id,
                            chunk,
                        );
                    },

                    onVideoResult: (videoResult) => {
                        updateMessageVideoResult(
                            targetRoomId,
                            assistantMessage.id,
                            videoResult,
                        );
                    },

                    onSources: (sources) => {
                        updateMessageSources(
                            targetRoomId,
                            assistantMessage.id,
                            sources,
                        );
                    },

                    onAgentStep: (step) => {
                        updateMessageExecutionStep(
                            assistantMessage.id,
                            {
                                id: `agent:${step.code}`,
                                code: step.code,
                                status: step.status,
                                message: step.message,
                            },
                        );
                    },
                },
                abortController.signal,
                false,
                fileIds,
                requestVideoStylePresetId,
            );

            await refreshMessages(
                targetRoomId,
            );

            setSelectedFiles([]);
            setFileError(null);

            await refreshRooms();

            if (watchTitle) {
                void useChatStore.getState().watchAutoTitle(targetRoomId);
            }
            if (useChatStore.getState().activeRoomId === targetRoomId) {
                await setActiveRoom(targetRoomId);
            }
        } catch (error) {
            if (
                error instanceof DOMException
                && error.name === "AbortError"
            ) {
                console.log(
                    "사용자가 AI 응답 생성을 중지했습니다.",
                );

                clearMessageExecutionSteps(
                    assistantMessage.id,
                );

                const currentRoom = useChatStore
                    .getState()
                    .rooms
                    .find(
                        (room) =>
                            room.id === targetRoomId,
                    );

                const currentAssistantMessage =
                    currentRoom?.messages.find(
                        (message) =>
                            message.id
                            === assistantMessage.id,
                    );

                if (
                    !currentAssistantMessage
                    || currentAssistantMessage
                        .content
                        .length === 0
                ) {
                    updateMessageContent(
                        targetRoomId,
                        assistantMessage.id,
                        "응답이 중단되었습니다.",
                    );
                }

                return;
            }

            clearMessageExecutionSteps(
                assistantMessage.id,
            );

            const budgetBlocked = error instanceof ChatBudgetBlockedError
                || (error instanceof Error && error.message.startsWith("AI 비용 한도 차단:"));
            if (budgetBlocked && error instanceof Error) {
                if (useChatStore.getState().activeRoomId === targetRoomId) {
                    setInput(current => current || input);
                    setFileError(error.message);
                    if (analysisCompleted && filesToUpload.length > 0) {
                        try {
                            const attached = await getChatFiles(targetRoomId);
                            useChatStore.getState().replaceFiles(targetRoomId, attached);
                            if (useChatStore.getState().activeRoomId === targetRoomId) setSelectedFiles([]);
                        } catch { /* retain local selections if server attachment refresh fails */ }
                    }
                }
                updateMessageContent(targetRoomId, assistantMessage.id, error.message);
                return;
            }

            console.error(
                "파일 업로드 또는 AI 응답 생성 중 오류가 발생했습니다.",
                error,
            );

            updateMessageContent(
                targetRoomId,
                assistantMessage.id,
                error instanceof ChatModelStreamError ? error.message : "파일 업로드 또는 응답 생성 중 오류가 발생했습니다.",
            );
        } finally {
            finishGenerating();
        }
    };

    const handleStop = (): void => {
        const analysisFileIds =
            [...activeAnalysisFileIdsRef.current];

        activeAnalysisFileIdsRef.current = [];

        stopGenerating();

        if (analysisFileIds.length === 0) {
            return;
        }

        void Promise.allSettled(
            analysisFileIds.map(
                (fileId) =>
                    cancelChatFileAnalysis(
                        fileId,
                    ),
            ),
        );
    };

    const handleKeyDown = (
        event: KeyboardEvent<HTMLTextAreaElement>,
    ): void => {
        if (composingRef.current || event.nativeEvent.isComposing || event.keyCode === 229) {
            return;
        }
        if (templatePicker.keyDown(event)) {
            return;
        }
        if (
            event.key === "Enter"
            && !event.shiftKey
        ) {
            event.preventDefault();

            void sendMessage();
        }
    };

    return (
        <div
            className="chat-input-area"
            onDragEnter={handleDragEnter}
            onDragOver={handleDragOver}
            onDragLeave={handleDragLeave}
            onDrop={handleDrop}
        >
            {playingVideo
                && playingVideo.roomId === activeRoomId
                && (
                    <ChatVideoPlayer
                        roomId={playingVideo.roomId}
                        fileId={playingVideo.fileId}
                        fileName={playingVideo.fileName}
                        onClose={() => {
                            setPlayingVideo(null);
                        }}
                    />
                )}

            <input
                ref={fileInputRef}
                type="file"
                className="file-input-hidden"
                multiple
                accept=".txt,.md,.java,.js,.ts,.tsx,.json,.sql,.xml,.yaml,.yml,.properties,.pdf,.docx,.xlsx,.png,.jpg,.jpeg,.gif,.webp,.mp4,.mkv"
                disabled={isGenerating}
                onChange={handleFileChange}
            />

            <input
                ref={playbackFileInputRef}
                type="file"
                className="file-input-hidden"
                accept=".mp4,.mkv"
                disabled={
                    isGenerating
                    || isPlaybackUploading
                }
                onChange={(event) => {
                    void handlePlaybackFileChange(event);
                }}
            />

            {isDraggingFile && !isGenerating && (
                <div
                    className="file-drop-overlay"
                    aria-hidden="true"
                >
                    <div className="file-drop-overlay-content">
                        <span className="file-drop-overlay-icon">+</span>

                        <strong>파일을 여기에 놓으세요</strong>

                        <span>
                            최대 5개까지 첨부할 수 있습니다
                        </span>
                    </div>
                </div>
            )}

            <div className="chat-composer">
                {activeRoomFiles.length > 0 && (
                    <div className="composer-file-section">
                        <div className="composer-file-section-header">
                            <span>Workspace files</span>

                            <span>
                                {activeRoomFiles.length}
                            </span>
                        </div>

                        <div className="composer-file-list">
                            {activeRoomFiles.map((file) => {
                                const isDeleting =
                                    deletingFileIds.has(
                                        file.id,
                                    );

                                return (
                                    <div
                                        key={file.id}
                                        className="composer-file-item uploaded"
                                    >
                                        <div className="composer-file-type">
                                            {file.extension.toUpperCase()}
                                        </div>

                                        <div className="composer-file-info">
                                            <span className="composer-file-name">
                                                {file.originalName}
                                            </span>

                                            <span className="composer-file-size">
                                                {formatFileSize(
                                                    file.size,
                                                )}

                                                {file.status === "PLAYBACK_ONLY" && (
                                                    <span className="composer-playback-status">
                                                        재생 전용
                                                    </span>
                                                )}
                                            </span>
                                        </div>

                                        {VIDEO_EXTENSIONS.has(
                                            file.extension.toLowerCase(),
                                        ) && (
                                            <button
                                                type="button"
                                                className="composer-file-play"
                                                title="원본 영상 재생"
                                                aria-label={`${file.originalName} 재생`}
                                                disabled={isDeleting}
                                                onClick={() => {
                                                    if (!activeRoomId) {
                                                        return;
                                                    }

                                                    setPlayingVideo({
                                                        roomId: activeRoomId,
                                                        fileId: file.id,
                                                        fileName: file.originalName,
                                                    });
                                                }}
                                            >
                                                <svg
                                                    width="16"
                                                    height="16"
                                                    viewBox="0 0 24 24"
                                                    fill="currentColor"
                                                    aria-hidden="true"
                                                >
                                                    <path d="M8 5v14l11-7z"/>
                                                </svg>
                                            </button>
                                        )}

                                        <button
                                            type="button"
                                            className="composer-file-remove"
                                            disabled={
                                                isGenerating
                                                || isDeleting
                                            }
                                            onClick={() => {
                                                void handleDeleteUploadedFile(
                                                    file.id,
                                                );
                                            }}
                                            aria-label={`${file.originalName} 삭제`}
                                            title="채팅방에서 파일 삭제"
                                        >
                                            {isDeleting
                                                ? "..."
                                                : "×"}
                                        </button>
                                    </div>
                                );
                            })}
                        </div>
                    </div>
                )}

                {selectedFiles.length > 0 && (
                    <div className="composer-file-section selected">
                        <div className="composer-file-section-header">
                            <span>Attachments</span>

                            <span>
                                {selectedFiles.length}/{MAX_FILE_COUNT}
                            </span>
                        </div>

                        <div className="composer-file-list">
                            {selectedFiles.map((
                                file,
                                index,
                            ) => {
                                const isImage =
                                    isImageFile(
                                        file.name,
                                    );

                                return (
                                    <div
                                        key={`${file.name}-${file.size}-${file.lastModified}`}
                                        className={
                                            isImage
                                                ? "composer-file-item image"
                                                : "composer-file-item"
                                        }
                                    >
                                        {isImage
                                            ? (
                                                <SelectedFilePreview
                                                    file={file}
                                                />
                                            )
                                            : (
                                                <div className="composer-file-type">
                                                    {getFileLabel(
                                                        file.name,
                                                    )}
                                                </div>
                                            )}

                                        <div className="composer-file-info">
                                            <span className="composer-file-name">
                                                {file.name}
                                            </span>

                                            <span className="composer-file-size">
                                                {formatFileSize(
                                                    file.size,
                                                )}
                                            </span>
                                        </div>

                                        <button
                                            type="button"
                                            className="composer-file-remove"
                                            disabled={isGenerating}
                                            onClick={() => {
                                                handleRemoveFile(
                                                    index,
                                                );
                                            }}
                                            aria-label={`${file.name} 삭제`}
                                            title="첨부 파일 삭제"
                                        >
                                            ×
                                        </button>
                                    </div>
                                );
                            })}
                        </div>
                    </div>
                )}

                {fileError && (
                    <div className="composer-file-error">
                        <span>!</span>

                        {fileError}
                    </div>
                )}

                {templatePicker.panel}
                {templatePicker.modal}
                <textarea
                    ref={inputRef}
                    className="chat-input"
                    value={input}
                    placeholder={
                        isGenerating
                            ? "AI Agent가 응답을 생성하고 있습니다..."
                            : "AI Agent에게 메시지를 보내세요..."
                    }
                    rows={1}
                    disabled={isGenerating}
                    onChange={handleChange}
                    onKeyDown={handleKeyDown}
                    onCompositionStart={() => {composingRef.current = true;}}
                    onCompositionEnd={(event) => {
                        composingRef.current = false;
                        templatePicker.onInputChange(event.currentTarget.value, false);
                    }}
                    onPaste={handlePaste}
                />

                <ChatVideoPresetSelector
                    selectedId={selectedVideoStylePresetId}
                    onSelectionChange={setSelectedVideoStylePresetId}
                    disabled={isGenerating}
                />

                <div className="chat-composer-actions">
                    <div className="chat-composer-actions-left">
                        <button
                            type="button"
                            className="composer-icon-button"
                            disabled={
                                isGenerating
                                || selectedFiles.length
                                >= MAX_FILE_COUNT
                            }
                            onClick={handleFileButtonClick}
                            aria-label="파일 첨부"
                            title="파일 첨부"
                        >
                            +
                        </button>

                        <button
                            type="button"
                            className="composer-playback-upload-button"
                            disabled={
                                isGenerating
                                || isPlaybackUploading
                            }
                            onClick={handlePlaybackFileButtonClick}
                            title="AI 분석 없이 영상 업로드"
                            aria-label="재생 전용 영상 업로드"
                        >
                            <svg
                                width="18"
                                height="18"
                                viewBox="0 0 24 24"
                                fill="none"
                                stroke="currentColor"
                                strokeWidth="1.7"
                                strokeLinecap="round"
                                strokeLinejoin="round"
                                aria-hidden="true"
                            >
                                <rect
                                    x="3"
                                    y="5"
                                    width="14"
                                    height="14"
                                    rx="2"
                                />

                                <path d="m17 10 4-3v10l-4-3"/>
                            </svg>

                            <span>
                                {isPlaybackUploading
                                    ? "업로드 중..."
                                    : "영상 업로드"}
                            </span>
                        </button>

                        <button type="button" className="composer-icon-button prompt-template-toggle"
                            disabled={isGenerating} aria-label="프롬프트 템플릿 열기"
                            title="프롬프트 템플릿 (/)" aria-expanded={templatePicker.open}
                            onClick={templatePicker.toggle}>
                            /
                        </button>

                        <span className="composer-file-hint">
                            TXT · PDF · DOCX · XLSX · Image · MP4 · mkv
                        </span>
                    </div>

                    <div className="chat-composer-actions-right">
                        {isActiveRoomGenerating
                            ? (
                                <button
                                    type="button"
                                    className="composer-stop-button"
                                    onClick={handleStop}
                                >
                                    <span className="composer-stop-icon" />

                                    중지
                                </button>
                            )
                            : (
                                <button
                                    type="button"
                                    className="composer-send-button"
                                    disabled={
                                        !input.trim()
                                        || ((personaUpdatingRoomId !== null && personaUpdatingRoomId === activeRoomId)
                || (modelUpdatingRoomId !== null && modelUpdatingRoomId === activeRoomId))
                                        || isPlaybackUploading
                                    }
                                    onClick={() => {
                                        void sendMessage();
                                    }}
                                    aria-label="메시지 전송"
                                    title="전송"
                                >
                                    ↑
                                </button>
                            )}
                    </div>
                </div>
            </div>

            <div className="chat-composer-footer">
                Enter로 전송 · Shift + Enter로 줄바꿈
            </div>
        </div>
    );
}

export default ChatInput;
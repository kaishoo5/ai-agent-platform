import {create} from "zustand";

import {
    createChatRoom,
    deleteChatFile,
    deleteChatRoom,
    getChatFiles,
    getChatRoom,
    getChatRoomMessages,
    getChatRooms,
    updateChatRoomPinned,
    updateChatRoomTitle,
} from "../api/chatApi";
import {assignChatPersona} from "../api/chatPersonaApi";
import {updateChatRoomModels} from "../api/chatRoomModelApi";
import type {ChatRoomModelSelection} from "../types/chatRoomModel";
import type {ChatFile, ChatMessage, ChatRoom, ChatSearchHit, ChatSource, VideoSummaryResult,} from "../types/chat";

const ACTIVE_ROOM_STORAGE_KEY =
    "ai-agent-active-room-id";

export type ExecutionStepStatus =
    | "running"
    | "completed"
    | "failed";

export interface ExecutionStep {
    id: string;
    code: string;
    status: ExecutionStepStatus;
    message: string;
}

const titleRefreshes = new Set<string>();
let personaRevision = 0;
const personaRevisions = new Map<string, number>();
let modelRevision = 0;
const modelRevisions = new Map<string, number>();
const titlePending = (room: ChatRoom | undefined) =>
    room?.titleState === "ELIGIBLE" || room?.titleState === "RUNNING";

interface SearchTarget {
    roomId: string;
    messageId: string;
    token: number;
}

let searchToken = 0;

interface ChatStore {
    searchTarget: SearchTarget | null;
    clearSearchTarget: (token: number) => void;
    openSearchResult: (hit: ChatSearchHit, signal: AbortSignal) => Promise<boolean>;

    watchAutoTitle: (roomId: string) => Promise<void>;

    rooms: ChatRoom[];

    activeRoomId: string | null;

    isLoadingRooms: boolean;

    isInitialized: boolean;

    isGenerating: boolean;
    personaUpdatingRoomId: string | null;
    modelUpdatingRoomId: string | null;
    updateRoomModels: (roomId: string, selection: ChatRoomModelSelection) => Promise<void>;
    updateRoomPersona: (roomId: string, personaId: string | null) => Promise<void>;

    generatingRoomId: string | null;

    abortController: AbortController | null;

    messageExecutionSteps: Record<string, ExecutionStep[]>;

    updateMessageExecutionStep: (
        messageId: string,
        step: ExecutionStep,
    ) => void;

    clearMessageExecutionSteps: (
        messageId: string,
    ) => void;

    startGenerating: (
        roomId: string,
        abortController: AbortController,
    ) => void;

    finishGenerating: () => void;

    stopGenerating: () => void;

    loadRooms: () => Promise<void>;

    createRoom: () => Promise<string>;

    setActiveRoom: (
        roomId: string,
    ) => Promise<void>;

    addMessage: (
        roomId: string,
        message: ChatMessage,
    ) => void;

    appendMessageContent: (
        roomId: string,
        messageId: string,
        content: string,
    ) => void;

    updateMessageContent: (
        roomId: string,
        messageId: string,
        content: string,
    ) => void;

    updateMessageVideoResult: (
        roomId: string,
        messageId: string,
        videoResult: VideoSummaryResult[],
    ) => void;

    updateMessageSources: (
        roomId: string,
        messageId: string,
        sources: ChatSource[],
        persisted?: boolean,
    ) => void;

    replaceMessages: (
        roomId: string,
        messages: ChatMessage[],
    ) => void;

    replaceFiles: (
        roomId: string,
        files: ChatFile[],
    ) => void;

    addFile: (
        roomId: string,
        file: ChatFile,
    ) => void;

    removeFile: (
        roomId: string,
        fileId: string,
    ) => void;

    deleteFile: (
        roomId: string,
        fileId: string,
    ) => Promise<void>;

    clearMessages: (
        roomId: string,
    ) => void;

    deleteRoom: (
        roomId: string,
    ) => Promise<void>;

    updateRoomTitle: (
        roomId: string,
        title: string,
    ) => Promise<void>;

    updateRoomPinned: (
        roomId: string,
        pinned: boolean,
    ) => Promise<void>;

    refreshMessages: (
        roomId: string,
    ) => Promise<void>;

    refreshRooms: () => Promise<void>;
}

export const useChatStore = create<ChatStore>((
    set,
    get,
) => ({
    searchTarget: null,

    clearSearchTarget: (token) => {
        if (get().searchTarget?.token === token) {
            set({searchTarget: null});
        }
    },

    openSearchResult: async (hit, signal) => {
        const initialRoom = get().rooms.find(room => room.id === hit.roomId);
        const [response, messages, files] = await Promise.all([
            getChatRoom(hit.roomId, signal),
            getChatRoomMessages(hit.roomId, signal),
            getChatFiles(hit.roomId, signal),
        ]);

        if (signal.aborted) {
            return false;
        }
        const state = get();
        const currentRoom = state.rooms.find(room => room.id === hit.roomId);
        // A room deleted locally while loading must never be reinserted.
        if (initialRoom && !currentRoom) {
            return false;
        }
        if (hit.messageId && !messages.some(message => message.id === hit.messageId)) {
            throw new Error("검색된 메시지가 삭제되거나 변경되었습니다.");
        }
        const preserveMessages = currentRoom && (
            state.generatingRoomId === hit.roomId || currentRoom.messages !== initialRoom?.messages
        );
        const preserveFiles = currentRoom && currentRoom.files !== initialRoom?.files;
        const room: ChatRoom = {
            ...response,
            messages: preserveMessages ? currentRoom.messages : messages,
            files: preserveFiles ? currentRoom.files : files,
        };

        set({
            rooms: currentRoom
                ? state.rooms.map(existing => existing.id === room.id ? room : existing)
                : [room, ...state.rooms],
            activeRoomId: room.id,
            searchTarget: hit.messageId ? {roomId: room.id, messageId: hit.messageId, token: ++searchToken} : null,
        });
        localStorage.setItem(ACTIVE_ROOM_STORAGE_KEY, room.id);
        return true;
    },

    rooms: [],

    activeRoomId: null,

    isLoadingRooms: false,

    isInitialized: false,

    isGenerating: false,
    personaUpdatingRoomId: null,
    modelUpdatingRoomId: null,

    generatingRoomId: null,

    abortController: null,

    messageExecutionSteps: {},

    updateMessageExecutionStep: (
        messageId,
        step,
    ) => {
        set((state) => {
            const currentSteps =
                state.messageExecutionSteps[messageId]
                ?? [];

            const existingIndex =
                currentSteps.findIndex(
                    (currentStep) =>
                        currentStep.id === step.id,
                );

            const nextSteps =
                existingIndex < 0
                    ? [
                        ...currentSteps,
                        step,
                    ]
                    : currentSteps.map(
                        (currentStep) =>
                            currentStep.id === step.id
                                ? step
                                : currentStep,
                    );

            return {
                messageExecutionSteps: {
                    ...state.messageExecutionSteps,
                    [messageId]: nextSteps,
                },
            };
        });
    },

    clearMessageExecutionSteps: (
        messageId,
    ) => {
        set((state) => {
            if (
                !state.messageExecutionSteps[messageId]
            ) {
                return state;
            }

            const nextSteps = {
                ...state.messageExecutionSteps,
            };

            delete nextSteps[
                messageId
                ];

            return {
                messageExecutionSteps:
                nextSteps,
            };
        });
    },

    startGenerating: (
        roomId,
        abortController,
    ) => {
        set({
            isGenerating: true,
            generatingRoomId: roomId,
            abortController,
        });
    },

    finishGenerating: () => {
        set({
            isGenerating: false,
            generatingRoomId: null,
            abortController: null,
        });
    },

    stopGenerating: () => {
        const abortController = get().abortController;

        abortController?.abort();
    },

    loadRooms: async () => {
        const {
            isLoadingRooms,
            isInitialized,
        } = get();

        if (
            isLoadingRooms
            || isInitialized
        ) {
            return;
        }

        set({
            isLoadingRooms: true,
        });

        try {
            const roomResponses = await getChatRooms();

            const rooms: ChatRoom[] = roomResponses.map(
                (room) => ({
                    ...room,
                    messages: get().rooms.find(existing => existing.id === room.id)?.messages ?? [],
                    files: get().rooms.find(existing => existing.id === room.id)?.files ?? [],
                }),
            );

            if (rooms.length === 0) {
                set({
                    rooms: [],
                    activeRoomId: null,
                    isInitialized: true,
                });

                await get().createRoom();

                return;
            }

            const storedActiveRoomId =
                localStorage.getItem(
                    ACTIVE_ROOM_STORAGE_KEY,
                );

            const activeRoomId =
                rooms.some(
                    (room) =>
                        room.id === storedActiveRoomId,
                )
                    ? storedActiveRoomId!
                    : rooms[0].id;

            set({
                rooms,
                activeRoomId,
                isInitialized: true,
            });

            await get().setActiveRoom(
                activeRoomId,
            );
            for (const room of rooms) {
                if (room.titleState === "RUNNING") {
                    void get().watchAutoTitle(room.id);
                }
            }
        } catch (error) {
            console.error(
                "채팅방 목록을 불러오는 중 오류가 발생했습니다.",
                error,
            );

            set({
                isInitialized: true,
            });
        } finally {
            set({
                isLoadingRooms: false,
            });
        }
    },

    watchAutoTitle: async (roomId) => {
        if (titleRefreshes.has(roomId) || !titlePending(get().rooms.find(room => room.id === roomId))) {
            return;
        }
        titleRefreshes.add(roomId);
        try {
            const deadline = Date.now() + 65_000;
            for (let attempt = 0; attempt < 24 && Date.now() < deadline; attempt++) {
                await new Promise(resolve => setTimeout(resolve, attempt < 5 ? 1000 : 3000));
                if (!titlePending(get().rooms.find(room => room.id === roomId))) {
                    return;
                }
                try {
                    const response = await getChatRoom(roomId);
                    set(state => ({
                        rooms: state.rooms.map(room =>
                            room.id === roomId && titlePending(room)
                                ? {...room, title: response.title, titleState: response.titleState}
                                : room,
                        ),
                    }));
                    if (!titlePending(get().rooms.find(room => room.id === roomId))) {
                        return;
                    }
                } catch {
                    // A deleted room or a transient network failure must never recreate a room.
                    if (!get().rooms.some(room => room.id === roomId)) {
                        return;
                    }
                }
            }
        } finally {
            titleRefreshes.delete(roomId);
        }
    },

    refreshRooms: async () => {
        const revision = personaRevision;
        const modelsRevision = modelRevision;
        try {
            const roomResponses = await getChatRooms();

            set((state) => ({
                rooms: roomResponses.map((roomResponse) => {
                    const existingRoom = state.rooms.find(
                        (room) => room.id === roomResponse.id,
                    );

                    return {
                        ...roomResponse,
                        ...(existingRoom && !titlePending(existingRoom)
                            && (roomResponse.titleState === "ELIGIBLE" || roomResponse.titleState === "RUNNING")
                            ? {title: existingRoom.title, titleState: existingRoom.titleState}
                            : {}),
                        ...(existingRoom && (personaRevisions.get(existingRoom.id) ?? 0) > revision
                            ? {personaId: existingRoom.personaId} : {}),
                        ...(existingRoom && (modelRevisions.get(existingRoom.id) ?? 0) > modelsRevision
                            ? {modelSelection: existingRoom.modelSelection} : {}),
                        messages: existingRoom?.messages ?? [],
                        files: existingRoom?.files ?? [],
                    };
                }),
            }));
        } catch (error) {
            console.error(
                "채팅방 목록 갱신 중 오류가 발생했습니다.",
                error,
            );
        }
    },

    createRoom: async () => {
        const {
            rooms,
            activeRoomId,
        } = get();

        const activeRoom = rooms.find(
            (room) => room.id === activeRoomId,
        );

        if (
            activeRoom
            && activeRoom.messages.length === 0
        ) {
            return activeRoom.id;
        }

        const roomResponse = await createChatRoom({
            title: "새 채팅",
        });

        const room: ChatRoom = {
            ...roomResponse,
            messages: [],
            files: [],
        };

        set((state) => ({
            rooms: [
                room,
                ...state.rooms,
            ],
            activeRoomId: room.id,
            searchTarget: null,
        }));

        localStorage.setItem(
            ACTIVE_ROOM_STORAGE_KEY,
            room.id,
        );

        return room.id;
    },

    setActiveRoom: async (
        roomId,
    ) => {
        const roomExists = get().rooms.some(
            (room) => room.id === roomId,
        );

        if (!roomExists) {
            return;
        }

        const initialRoom = get().rooms.find(room => room.id === roomId);
        const initialGeneratingRoomId = get().generatingRoomId;
        set((state) => ({
            activeRoomId: roomId,
            searchTarget: state.activeRoomId === roomId ? state.searchTarget : null,
        }));

        localStorage.setItem(
            ACTIVE_ROOM_STORAGE_KEY,
            roomId,
        );

        try {
            const [
                messages,
                files,
            ] = await Promise.all([
                getChatRoomMessages(
                    roomId,
                ),
                getChatFiles(
                    roomId,
                ),
            ]);

            const currentRoom = get().rooms.find(room => room.id === roomId);
            if (
                currentRoom
                && initialGeneratingRoomId !== roomId
                && get().generatingRoomId !== roomId
                && currentRoom.messages === initialRoom?.messages
            ) {
                get().replaceMessages(roomId, messages);
            }

            if (currentRoom && currentRoom.files === initialRoom?.files) {
                get().replaceFiles(roomId, files);
            }
        } catch (error) {
            console.error(
                "채팅방 데이터를 불러오는 중 오류가 발생했습니다.",
                error,
            );
        }
    },

    addMessage: (
        roomId,
        message,
    ) => {
        set((state) => ({
            rooms: state.rooms.map((room) => {
                if (room.id !== roomId) {
                    return room;
                }

                return {
                    ...room,
                    messages: [
                        ...room.messages,
                        message,
                    ],
                };
            }),
        }));
    },

    appendMessageContent: (
        roomId,
        messageId,
        content,
    ) => {
        set((state) => ({
            rooms: state.rooms.map((room) => {
                if (room.id !== roomId) {
                    return room;
                }

                return {
                    ...room,
                    messages: room.messages.map((message) => {
                        if (message.id !== messageId) {
                            return message;
                        }

                        return {
                            ...message,
                            content: message.content + content,
                        };
                    }),
                };
            }),
        }));
    },

    updateMessageContent: (
        roomId,
        messageId,
        content,
    ) => {
        set((state) => ({
            rooms: state.rooms.map((room) => {
                if (room.id !== roomId) {
                    return room;
                }

                return {
                    ...room,
                    messages: room.messages.map((message) => {
                        if (message.id !== messageId) {
                            return message;
                        }

                        return {
                            ...message,
                            content,
                        };
                    }),
                };
            }),
        }));
    },

    updateMessageVideoResult: (
        roomId,
        messageId,
        videoResult,
    ) => {
        set((state) => ({
            rooms: state.rooms.map((room) => {
                if (room.id !== roomId) {
                    return room;
                }

                return {
                    ...room,
                    messages: room.messages.map((message) => {
                        if (message.id !== messageId) {
                            return message;
                        }

                        return {
                            ...message,
                            videoResult,
                        };
                    }),
                };
            }),
        }));
    },

    updateMessageSources: (
        roomId,
        messageId,
        sources,
        persisted = false,
    ) => {
        set((state) => ({
            rooms: state.rooms.map((room) => {
                if (room.id !== roomId) {
                    return room;
                }

                return {
                    ...room,
                    messages: room.messages.map((message) => {
                        if (message.id !== messageId) {
                            return message;
                        }

                        return {
                            ...message,
                            sources,
                            sourcesPersisted: persisted,
                        };
                    }),
                };
            }),
        }));
    },

    replaceMessages: (
        roomId,
        messages,
    ) => {
        set((state) => ({
            rooms: state.rooms.map((room) => {
                if (room.id !== roomId) {
                    return room;
                }

                return {
                    ...room,
                    messages,
                };
            }),
        }));
    },

    replaceFiles: (
        roomId,
        files,
    ) => {
        set((state) => ({
            rooms: state.rooms.map((room) => {
                if (room.id !== roomId) {
                    return room;
                }

                return {
                    ...room,
                    files,
                };
            }),
        }));
    },

    addFile: (
        roomId,
        file,
    ) => {
        set((state) => ({
            rooms: state.rooms.map((room) => {
                if (room.id !== roomId) {
                    return room;
                }

                const fileExists = room.files.some(
                    (currentFile) =>
                        currentFile.id === file.id,
                );

                if (fileExists) {
                    return room;
                }

                return {
                    ...room,
                    files: [
                        ...room.files,
                        file,
                    ],
                };
            }),
        }));
    },

    removeFile: (
        roomId,
        fileId,
    ) => {
        set((state) => ({
            rooms: state.rooms.map((room) => {
                if (room.id !== roomId) {
                    return room;
                }

                return {
                    ...room,
                    files: room.files.filter(
                        (file) =>
                            file.id !== fileId,
                    ),
                };
            }),
        }));
    },

    deleteFile: async (
        roomId,
        fileId,
    ) => {
        try {
            await deleteChatFile(
                roomId,
                fileId,
            );

            get().removeFile(
                roomId,
                fileId,
            );
        } catch (error) {
            console.error(
                "파일 삭제 중 오류가 발생했습니다.",
                error,
            );

            throw error;
        }
    },

    clearMessages: (
        roomId,
    ) => {
        set((state) => ({
            rooms: state.rooms.map((room) => {
                if (room.id !== roomId) {
                    return room;
                }

                return {
                    ...room,
                    messages: [],
                };
            }),
        }));
    },

    updateRoomModels: async (roomId, selection) => {
        const state = get();
        if (state.modelUpdatingRoomId || (state.isGenerating && state.generatingRoomId === roomId)) {
            throw new Error("현재 모델을 변경할 수 없습니다.");
        }
        set({modelUpdatingRoomId: roomId});
        try {
            const response = await updateChatRoomModels(roomId, selection);
            modelRevisions.set(roomId, ++modelRevision);
            set(current => ({
                rooms: current.rooms.map(room => room.id === roomId
                    ? {...room, modelSelection: response.modelSelection}
                    : room),
            }));
        } finally {
            set({modelUpdatingRoomId: null});
        }
    },

    updateRoomPersona: async (roomId, personaId) => {
        const state = get();
        if (state.personaUpdatingRoomId || (state.isGenerating && state.generatingRoomId === roomId)) {
            throw new Error("현재 역할을 변경할 수 없습니다.");
        }
        set({personaUpdatingRoomId: roomId});
        try {
            const response = await assignChatPersona(roomId, personaId);
            personaRevisions.set(roomId, ++personaRevision);
            set(current => ({
                rooms: current.rooms.map(room => room.id === roomId
                    ? {...room, personaId: response.personaId ?? null}
                    : room),
            }));
        } finally {
            set({personaUpdatingRoomId: null});
        }
    },

    updateRoomTitle: async (
        roomId,
        title,
    ) => {
        const roomResponse =
            await updateChatRoomTitle(
                roomId,
                {
                    title,
                },
            );

        set((state) => ({
            rooms: state.rooms.map((room) =>
                room.id === roomId
                    ? {
                        ...room,
                        title: roomResponse.title,
                        titleState: roomResponse.titleState,
                        updatedAt: roomResponse.updatedAt,
                    }
                    : room
            ),
        }));
    },

    updateRoomPinned: async (
        roomId,
        pinned,
    ) => {
        const roomResponse =
            await updateChatRoomPinned(
                roomId,
                {
                    pinned,
                },
            );

        set((state) => ({
            rooms: state.rooms.map((room) =>
                room.id === roomId
                    ? {
                        ...room,
                        pinned: roomResponse.pinned,
                        updatedAt: roomResponse.updatedAt,
                    }
                    : room
            ),
        }));
    },

    deleteRoom: async (
        roomId,
    ) => {
        try {
            await deleteChatRoom(
                roomId,
            );

            const remainingRooms = get().rooms.filter(
                (room) => room.id !== roomId,
            );
            if (get().searchTarget?.roomId === roomId) {
                set({searchTarget: null});
            }

            if (remainingRooms.length === 0) {
                set({
                    rooms: [],
                    activeRoomId: null,
                });

                await get().createRoom();

                return;
            }

            const activeRoomId = get().activeRoomId;

            if (activeRoomId !== roomId) {
                set({
                    rooms: remainingRooms,
                });

                return;
            }

            const nextRoomId = remainingRooms[0].id;

            set({
                rooms: remainingRooms,
                activeRoomId: nextRoomId,
            });

            await get().setActiveRoom(
                nextRoomId,
            );
        } catch (error) {
            console.error(
                "채팅방 삭제 중 오류가 발생했습니다.",
                error,
            );
        }
    },

    refreshMessages: async (
        roomId,
    ) => {
        const messages =
            await getChatRoomMessages(
                roomId,
            );

        get().replaceMessages(
            roomId,
            messages,
        );
    },
}));
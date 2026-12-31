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
import {createChatProject, deleteChatProject, favoriteChatProject, getChatProjects, moveChatRoom, updateChatProject, saveProjectAiSettings} from "../api/chatProjectApi";
import type {ChatProject, ChatProjectDraft, ChatProjectAiSettings} from "../types/chatProject";
import type {ChatPersonaMode} from "../types/chatPersona";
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
let projectRevision = 0;
const projectRoomRevisions = new Map<string, number>();
let projectLoad: Promise<void> | null = null;
const EXPANSION_KEY = "ai-agent-project-expansion";
function storedExpansion(): Record<string, boolean> {
    try {
        const value = JSON.parse(localStorage.getItem(EXPANSION_KEY) ?? "{}") as unknown;
        if (value && typeof value === "object" && !Array.isArray(value)) {
            return Object.fromEntries(Object.entries(value).filter(([, flag]) => typeof flag === "boolean"));
        }
    } catch { /* unavailable or invalid storage */ }
    return {};
}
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
    projects: ChatProject[];
    expandedProjects: Record<string, boolean>;
    setProjectExpanded: (id: string, expanded: boolean) => void;
    projectsLoaded: boolean;
    projectError: string | null;
    projectBusy: boolean;
    loadProjects: () => Promise<void>;
    setProjectFileCount: (id: string, count: number) => void;
    setProjectMemoryCount: (id: string, count: number) => void;
    saveProject: (draft: ChatProjectDraft, id?: string) => Promise<ChatProject>;
    saveProjectAi: (id: string, draft: ChatProjectAiSettings) => Promise<ChatProjectAiSettings>;
    clearDeletedProjectPersona: (id: string) => void;
    favoriteProject: (id: string, favorite: boolean) => Promise<void>;
    deleteProject: (id: string) => Promise<void>;
    moveRoom: (id: string, projectId: string | null) => Promise<void>;

    activeRoomId: string | null;

    isLoadingRooms: boolean;

    isInitialized: boolean;

    isGenerating: boolean;
    personaUpdatingRoomId: string | null;
    modelUpdatingRoomId: string | null;
    updateRoomModels: (roomId: string, selection: ChatRoomModelSelection) => Promise<void>;
    updateRoomPersona: (roomId: string, personaId: string | null, mode?: ChatPersonaMode) => Promise<void>;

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

    createRoom: (projectId?: string | null) => Promise<string>;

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
        const initialProjectVersion = projectRevision;
        const initialPersonaVersion = personaRevision;
        const initialModelVersion = modelRevision;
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
            ...(currentRoom && (projectRoomRevisions.get(hit.roomId) ?? 0) > initialProjectVersion
                ? {projectId: currentRoom.projectId} : {}),
            ...(currentRoom && (personaRevisions.get(hit.roomId) ?? 0) > initialPersonaVersion
                ? {personaId: currentRoom.personaId, personaMode: currentRoom.personaMode} : {}),
            ...(currentRoom && (modelRevisions.get(hit.roomId) ?? 0) > initialModelVersion
                ? {modelSelection: currentRoom.modelSelection} : {}),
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
        if (room.projectId) {
            get().setProjectExpanded(room.projectId, true);
            if (!get().projects.some(p => p.id === room.projectId)) void get().loadProjects();
        }
        localStorage.setItem(ACTIVE_ROOM_STORAGE_KEY, room.id);
        return true;
    },

    rooms: [],
    projects: [],
    expandedProjects: storedExpansion(),
    setProjectExpanded: (id, expanded) => {
        const next = {...get().expandedProjects, [id]: expanded};
        try {localStorage.setItem(EXPANSION_KEY, JSON.stringify(next));} catch { /* optional persistence */ }
        set({expandedProjects: next});
    },
    projectsLoaded: false,
    projectError: null,
    projectBusy: false,

    setProjectMemoryCount: (id, count) => {
        if (get().projects.find(p => p.id === id)?.memoryCount === count) return;
        projectRevision++;
        set(state => ({projects: state.projects.map(p => p.id === id ? {...p, memoryCount: count} : p)}));
    },

    setProjectFileCount: (id, count) => {
        if (get().projects.find(p => p.id === id)?.sharedFileCount === count) return;
        projectRevision++;
        set(state => ({projects: state.projects.map(p => p.id === id ? {...p, sharedFileCount: count} : p)}));
    },

    loadProjects: async () => {
        if (projectLoad) return projectLoad;
        const revision = projectRevision;
        projectLoad = (async () => {
            try {
                const projects = await getChatProjects();
                if (revision === projectRevision) set({projects, projectsLoaded: true, projectError: null});
            } catch {
                set({projectError: "프로젝트 목록을 불러오지 못했습니다."});
            } finally {projectLoad = null;}
        })();
        return projectLoad;
    },

    saveProject: async (draft, id) => {
        if (get().projectBusy) throw new Error("프로젝트 처리 중입니다.");
        set({projectBusy: true});
        try {
            const project = id ? await updateChatProject(id, draft) : await createChatProject(draft);
            projectRevision++;
            set(state => ({projects: [...state.projects.filter(p => p.id !== project.id), project]}));
            if (!id) get().setProjectExpanded(project.id, true);
            return project;
        } finally {set({projectBusy: false});}
    },

    saveProjectAi: async (id, draft) => {
        if (get().projectBusy) throw new Error("프로젝트 처리 중입니다.");
        set({projectBusy: true});
        try {
            const saved = await saveProjectAiSettings(id, draft);
            projectRevision++;
            set(state => ({projects: state.projects.map(p => p.id === id
                ? {...p, defaultPersonaId: saved.defaultPersonaId, modelSelection: saved.modelSelection, ragExternalConsent: saved.ragExternalConsent} : p)}));
            return saved;
        } finally {set({projectBusy: false});}
    },

    clearDeletedProjectPersona: (id) => {
        projectRevision++;
        set(state => ({projects: state.projects.map(p => p.defaultPersonaId === id ? {...p, defaultPersonaId: null} : p)}));
    },

    favoriteProject: async (id, favorite) => {
        if (get().projectBusy) throw new Error("프로젝트 처리 중입니다.");
        set({projectBusy: true});
        try {
            const updated = await favoriteChatProject(id, favorite);
            projectRevision++;
            set(state => ({projects: state.projects.map(p => p.id === id ? updated : p)}));
        } finally {set({projectBusy: false});}
    },

    deleteProject: async (id) => {
        if (get().projectBusy) throw new Error("프로젝트 처리 중입니다.");
        const state = get();
        if (state.rooms.some(r => r.projectId === id && r.id === state.generatingRoomId)) {
            throw new Error("응답 생성 중인 채팅방이 있습니다.");
        }
        set({projectBusy: true});
        try {
            await deleteChatProject(id);
            const revision = ++projectRevision;
            set(current => ({
                projects: current.projects.filter(p => p.id !== id),
                rooms: current.rooms.map(r => {
                    if (r.projectId !== id) return r;
                    projectRoomRevisions.set(r.id, revision);
                    return {...r, projectId: null};
                }),
            }));
        } finally {set({projectBusy: false});}
    },

    moveRoom: async (id, projectId) => {
        if (get().projectBusy || get().generatingRoomId === id) throw new Error("현재 채팅방을 이동할 수 없습니다.");
        set({projectBusy: true});
        try {
            const response = await moveChatRoom(id, projectId);
            projectRoomRevisions.set(id, ++projectRevision);
            set(state => ({rooms: state.rooms.map(r => r.id === id ? {...r, projectId: response.projectId ?? null} : r)}));
            if (response.projectId) get().setProjectExpanded(response.projectId, true);
        } finally {set({projectBusy: false});}
    },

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
        const projectsRevision = projectRevision;
        try {
            const roomResponses = await getChatRooms();

            set((state) => ({
                rooms: [...state.rooms.filter(r => !roomResponses.some(response => response.id === r.id)
                    && (projectRoomRevisions.get(r.id) ?? 0) > projectsRevision), ...roomResponses.map((roomResponse) => {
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
                            ? {personaId: existingRoom.personaId, personaMode: existingRoom.personaMode} : {}),
                        ...(existingRoom && (modelRevisions.get(existingRoom.id) ?? 0) > modelsRevision
                            ? {modelSelection: existingRoom.modelSelection} : {}),
                        ...(existingRoom && (projectRoomRevisions.get(existingRoom.id) ?? 0) > projectsRevision
                            ? {projectId: existingRoom.projectId} : {}),
                        messages: existingRoom?.messages ?? [],
                        files: existingRoom?.files ?? [],
                    };
                })],
            }));
        } catch (error) {
            console.error(
                "채팅방 목록 갱신 중 오류가 발생했습니다.",
                error,
            );
        }
    },

    createRoom: async (projectId = null) => {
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
            && activeRoom.files.length === 0
            && projectId === null
            && (activeRoom.projectId ?? null) === projectId
            && get().generatingRoomId !== activeRoom.id
        ) {
            return activeRoom.id;
        }

        if (get().projectBusy) throw new Error("프로젝트 처리 중입니다.");
        set({projectBusy: true});
        const roomResponse = await createChatRoom({
            title: "새 채팅",
            projectId,
        }).finally(() => set({projectBusy: false}));
        projectRoomRevisions.set(roomResponse.id, ++projectRevision);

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

        if (room.projectId) get().setProjectExpanded(room.projectId, true);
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
        if (initialRoom?.projectId) get().setProjectExpanded(initialRoom.projectId, true);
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

    updateRoomPersona: async (roomId, personaId, mode) => {
        const state = get();
        if (state.personaUpdatingRoomId || (state.isGenerating && state.generatingRoomId === roomId)) {
            throw new Error("현재 역할을 변경할 수 없습니다.");
        }
        set({personaUpdatingRoomId: roomId});
        try {
            const response = await assignChatPersona(roomId, personaId, mode);
            personaRevisions.set(roomId, ++personaRevision);
            set(current => ({
                rooms: current.rooms.map(room => room.id === roomId
                    ? {...room, personaId: response.personaId ?? null, personaMode: response.personaMode ?? mode}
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
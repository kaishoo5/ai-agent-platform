import type {ChatPersonaMode} from "./chatPersona";
import type {ChatRoomModelSelection} from "./chatRoomModel";

export type ChatMessageRole =
    | "USER"
    | "ASSISTANT";

export type MessageRole =
    | "user"
    | "assistant";

export type VideoResultType =
    | "SUMMARY"
    | "SHORTS";

export interface VideoSummaryResult {
    fileId: string;
    fileName: string;
    durationSeconds: number;
    streamUrl: string;
    downloadUrl: string;
    type: VideoResultType;
}

export interface ChatSource {
    fileId: string;
    fileName: string;
    extension: string;
    chunkIndex: number;
    startMillis: number | null;
    endMillis: number | null;
    chunkId?: string | null;
    url?: string | null;
    title?: string | null;
    snippet?: string | null;
    sourceScope?: "ROOM" | "PROJECT" | "PROJECT_MEMORY" | "PROJECT_MEMORY_INPUT" | null;
    memoryId?: string | null;
    projectId?: string | null;
}

export interface SourcePreview {
    fileId: string;
    fileName: string;
    extension: string;
    originalChunkIndex: number;
    chunkIndex: number;
    content: string;
    pageNumber: number | null;
    previousChunkIndex: number | null;
    nextChunkIndex: number | null;
    video: boolean;
    startMillis: number | null;
    endMillis: number | null;
    videoPlayable: boolean;
}

export interface GeneratedFile {
    id: string;
    originalName: string;
    contentType: string | null;
    extension: string;
    size: number;
    createdAt: string;
}

export interface ChatMessage {
    id: string;
    roomId: string;
    role: ChatMessageRole;
    content: string;
    videoResult: VideoSummaryResult[];
    sources: ChatSource[];
    sourcesPersisted?: boolean;
    generatedFiles: GeneratedFile[];
    createdAt: string;
}

export interface ChatRoom {
    id: string;
    title: string;
    titleState?: "LEGACY" | "ELIGIBLE" | "RUNNING" | "CLOSED" | "MANUAL";
    projectId?: string | null;
    personaId?: string | null;
    personaMode?: ChatPersonaMode;
    projectRagEnabled?: boolean;
    projectRagConsent?: boolean;
    modelSelection?: ChatRoomModelSelection;
    pinned: boolean;
    createdAt: string;
    updatedAt: string;
    messages: ChatMessage[];
    files: ChatFile[];
}

export interface ChatRoomResponse {
    id: string;
    title: string;
    titleState?: "LEGACY" | "ELIGIBLE" | "RUNNING" | "CLOSED" | "MANUAL";
    projectId?: string | null;
    personaId?: string | null;
    personaMode?: ChatPersonaMode;
    projectRagEnabled?: boolean;
    projectRagConsent?: boolean;
    modelSelection?: ChatRoomModelSelection;
    pinned: boolean;
    createdAt: string;
    updatedAt: string;
}

export interface ChatSearchHit {
    roomId: string;
    title: string;
    titleMatched: boolean;
    projectId?: string | null;
    projectName?: string | null;
    messageId: string | null;
    messageRole: string | null;
    preview: string | null;
    lastConversationAt: string;
}

export interface ChatSearchPage {
    items: ChatSearchHit[];
    page: number;
    size: number;
    hasMore: boolean;
}

export interface ChatRoomCreateRequest {
    title: string;
    projectId?: string | null;
}

export interface ChatRoomTitleUpdateRequest {
    title: string;
}

export interface ChatRoomPinnedUpdateRequest {
    pinned: boolean;
}

export interface ChatRequest {
    message: string;
}

export interface ChatResponse {
    message: string;
}

export interface ChatStreamRequest {
    roomId: string;
    videoStylePresetId?: string;
    messages: Array<{
        role: MessageRole;
        content: string;
    }>;
}

export interface ChatFile {
    id: string;
    roomId: string;
    originalName: string;
    contentType: string | null;
    extension: string;
    size: number;
    status: string;
    createdAt: string;
}
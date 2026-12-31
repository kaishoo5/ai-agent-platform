import type {ChatRoomModelSelection} from "./chatRoomModel";

export interface ChatProjectDraft {
    name: string;
    description: string;
    icon: string;
    color: string;
    favorite: boolean;
}

export interface ChatProject extends ChatProjectDraft {
    id: string;
    roomCount: number;
    sharedFileCount?: number;
    memoryCount?: number;
    createdAt: string;
    updatedAt: string;
    lastActivityAt: string;
    defaultPersonaId?: string | null;
    modelSelection?: ChatRoomModelSelection;
    ragExternalConsent?: boolean;
}


export interface ChatProjectAiSettings {
    instructions: string;
    defaultPersonaId: string | null;
    modelSelection: ChatRoomModelSelection;
    ragExternalConsent?: boolean;
}

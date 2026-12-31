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
    createdAt: string;
    updatedAt: string;
    lastActivityAt: string;
}

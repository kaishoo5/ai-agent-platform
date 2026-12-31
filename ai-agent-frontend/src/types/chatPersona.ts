export type ChatPersonaMode = "INHERIT" | "DIRECT" | "NONE";

export interface ChatPersonaDraft {
    name: string;
    description: string;
    icon: string;
    instructions: string;
    defaultRole: boolean;
}

export interface ChatPersona extends ChatPersonaDraft {
    id: string;
    linkedRoomCount: number;
    linkedProjectCount?: number;
    createdAt: string;
    updatedAt: string;
}

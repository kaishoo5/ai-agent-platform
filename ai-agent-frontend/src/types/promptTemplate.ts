export const promptCategories = {
    GENERAL: "일반",
    VIDEO: "영상",
    DOCUMENT: "문서",
    DEVELOPMENT: "개발",
    ANALYSIS: "분석",
    OTHER: "기타",
} as const;

export type PromptCategory = keyof typeof promptCategories;

export interface PromptTemplateDraft {
    name: string;
    description: string;
    category: PromptCategory;
    content: string;
    favorite: boolean;
}

export interface PromptTemplate extends PromptTemplateDraft {
    id: string;
    createdAt: string;
    updatedAt: string;
}

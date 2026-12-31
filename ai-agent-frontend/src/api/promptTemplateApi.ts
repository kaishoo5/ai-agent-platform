import api from "./api";
import type {PromptCategory, PromptTemplate, PromptTemplateDraft} from "../types/promptTemplate";

const path = "/api/settings/prompt-templates";

export async function listPromptTemplates(signal?: AbortSignal, query = "", category?: PromptCategory) {
    return (await api.get<PromptTemplate[]>(path, {signal, params: {query, category}})).data;
}

export async function getPromptTemplate(id: string) {
    return (await api.get<PromptTemplate>(`${path}/${encodeURIComponent(id)}`)).data;
}

export async function savePromptTemplate(draft: PromptTemplateDraft, id?: string) {
    const response = id
        ? await api.put<PromptTemplate>(`${path}/${encodeURIComponent(id)}`, draft)
        : await api.post<PromptTemplate>(path, draft);
    return response.data;
}

export async function duplicatePromptTemplate(id: string) {
    return (await api.post<PromptTemplate>(`${path}/${encodeURIComponent(id)}/duplicate`)).data;
}

export async function favoritePromptTemplate(id: string, favorite: boolean) {
    return (await api.patch<PromptTemplate>(`${path}/${encodeURIComponent(id)}/favorite`, {favorite})).data;
}

export async function deletePromptTemplate(id: string) {
    await api.delete(`${path}/${encodeURIComponent(id)}`);
}

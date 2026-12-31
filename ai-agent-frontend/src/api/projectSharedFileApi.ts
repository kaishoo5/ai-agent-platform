import axios from "axios";
import API_BASE_URL from "../config/api";

export type ProjectFileStatus = "UPLOADED" | "ANALYZING" | "COMPLETED" | "FAILED" | "PREVIEW_ONLY" | "DELETE_PENDING";

export interface ProjectSharedFile {
    id: string;
    originalName: string;
    extension: string;
    size: number;
    createdAt: string;
    status: ProjectFileStatus;
    chunkCount: number;
    embeddingStatus: "COMPLETED" | "PROCESSING" | "NOT_AVAILABLE";
    analyzedAt: string | null;
    errorMessage: string | null;
    mediaPreview: boolean;
}

export interface ProjectFileList {
    files: ProjectSharedFile[];
    totalSize: number;
}

export interface ProjectChunkPreview {
    chunkIndex: number;
    content: string;
    startMillis: number | null;
    endMillis: number | null;
}

const base = (projectId: string) => `${API_BASE_URL}/api/chat/projects/${encodeURIComponent(projectId)}/files`;
const item = (projectId: string, id: string) => `${base(projectId)}/${encodeURIComponent(id)}`;

export const listProjectFiles = async (projectId: string, signal?: AbortSignal) =>
    (await axios.get<ProjectFileList>(base(projectId), {signal})).data;

export async function uploadProjectFile(projectId: string, file: File) {
    const form = new FormData();
    form.append("file", file);
    return (await axios.post<ProjectSharedFile>(base(projectId), form)).data;
}

export const analyzeProjectFile = async (projectId: string, id: string) =>
    (await axios.post<ProjectSharedFile>(`${item(projectId, id)}/analyze`, {consent: true})).data;

export const deleteProjectFile = async (projectId: string, id: string) =>
    axios.delete(item(projectId, id));

export const projectFileUrl = (projectId: string, id: string, inline = false) =>
    `${item(projectId, id)}/download${inline ? "?inline=true" : ""}`;

export const getProjectChunk = async (projectId: string, id: string, index: number, signal?: AbortSignal) =>
    (await axios.get<ProjectChunkPreview>(`${item(projectId, id)}/chunks/${index}`, {signal})).data;

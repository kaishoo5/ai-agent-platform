export type RagSearchMode = "HYBRID" | "VECTOR" | "KEYWORD";

export interface RagSearchInspectorRequest {
    roomId: string;
    fileIds: string[];
    projectFileIds?: string[];
    question: string;
    topK: number;
    mode: RagSearchMode;
}

export interface RagSearchDiagnostics {
    fileCount: number;
    chunkCount: number;
    vectorCandidates: number | null;
    keywordCandidates: number | null;
    combinedCandidates: number;
    duplicatesRemoved: number;
    returnedCount: number;
    embeddingMillis: number | null;
    searchMillis: number;
    embeddingUnavailable: boolean;
    fallback: boolean;
}

export interface RagSearchParameters {
    topK: number;
    minVectorScore: number;
    minKeywordCoverage: number;
    rrfConstant: number;
    candidatesPerChannel: number;
    preferredChunksPerFile: number;
    diversityScoreRatio: number;
}

export interface RagSearchHit {
    chunkId: string;
    sourceScope?: "ROOM" | "PROJECT";
    projectId?: string | null;
    rank: number;
    fileId: string;
    fileName: string;
    extension: string;
    chunkIndex: number;
    vectorSimilarity: number | null;
    keywordCoverage: number | null;
    keywordScore: number | null;
    vectorRank: number | null;
    keywordRank: number | null;
    rrfScore: number;
    selected: boolean;
    startMillis: number | null;
    endMillis: number | null;
    content: string;
}

export interface RagSearchInspectorResponse {
    mode: RagSearchMode;
    diagnostics: RagSearchDiagnostics;
    parameters: RagSearchParameters;
    hits: RagSearchHit[];
}

export interface RagSearchComparisonResponse {
    sharedMillis: number;
    embeddingMillis: number | null;
    totalMillis: number;
    results: RagSearchInspectorResponse[];
}

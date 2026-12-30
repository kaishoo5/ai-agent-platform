package com.agent.aiagent.domain.file.service;

import com.agent.aiagent.domain.file.entity.ChatFileChunk;

import java.util.List;

/** Internal diagnostic snapshot; never serialize the chunk entity directly in an API response. */
public record RagSearchInspection(
        List<Hit> hits,
        Diagnostics diagnostics,
        Parameters parameters
) {
    public record Hit(
            ChatFileChunk chunk,
            int rank,
            boolean selected,
            Double vectorSimilarity,
            Double keywordCoverage,
            Double keywordScore,
            Integer vectorRank,
            Integer keywordRank,
            double rrfScore
    ) {
    }

    public record Diagnostics(
            int fileCount,
            int chunkCount,
            Integer vectorCandidates,
            Integer keywordCandidates,
            int combinedCandidates,
            int duplicatesRemoved,
            int returnedCount,
            Double embeddingMillis,
            double searchMillis,
            boolean embeddingUnavailable,
            boolean fallback
    ) {
    }

    public record Parameters(
            int topK,
            double minVectorScore,
            double minKeywordCoverage,
            int rrfConstant,
            int candidatesPerChannel,
            int preferredChunksPerFile,
            double diversityScoreRatio
    ) {
    }
}

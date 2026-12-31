package com.agent.aiagent.domain.file.dto;

import com.agent.aiagent.domain.file.service.RagSearchInspection;
import com.agent.aiagent.domain.file.service.RagSearchMode;

import java.util.List;

public record RagSearchInspectorResponse(
        RagSearchMode mode,
        RagSearchInspection.Diagnostics diagnostics,
        RagSearchInspection.Parameters parameters,
        List<Hit> hits
) {
    public record Hit(
            int rank,
            String fileId,
            String fileName,
            String extension,
            int chunkIndex,
            Double vectorSimilarity,
            Double keywordCoverage,
            Double keywordScore,
            Integer vectorRank,
            Integer keywordRank,
            double rrfScore,
            boolean selected,
            Long startMillis,
            Long endMillis,
            String content,
            String chunkId,
            String sourceScope,
            String projectId
    ) {
    }
}

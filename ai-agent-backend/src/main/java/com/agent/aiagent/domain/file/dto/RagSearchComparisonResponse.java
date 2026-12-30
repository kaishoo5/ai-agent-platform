package com.agent.aiagent.domain.file.dto;

import java.util.List;

public record RagSearchComparisonResponse(
        double sharedMillis,
        Double embeddingMillis,
        double totalMillis,
        List<RagSearchInspectorResponse> results
) {
}

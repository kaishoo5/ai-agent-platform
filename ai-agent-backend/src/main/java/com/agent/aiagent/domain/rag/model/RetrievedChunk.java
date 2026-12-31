package com.agent.aiagent.domain.rag.model;

import com.agent.aiagent.domain.rag.model.RagChunk;

public record RetrievedChunk(
        RagChunk chunk,
        double embeddingScore,
        double keywordScore,
        double finalScore
) {
}
package com.agent.aiagent.domain.rag.model;

public record ChatSource(
        String fileId,
        String fileName,
        String extension,
        int chunkIndex,
        Long startMillis,
        Long endMillis,
        String chunkId
) {
    public ChatSource(String fileId, String fileName, String extension, int chunkIndex, Long startMillis, Long endMillis) {
        this(fileId, fileName, extension, chunkIndex, startMillis, endMillis, null);
    }
}
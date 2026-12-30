package com.agent.aiagent.domain.chat.dto;

public record SourcePreviewResponse(
        String fileId,
        String fileName,
        String extension,
        int originalChunkIndex,
        int chunkIndex,
        String content,
        Integer pageNumber,
        Integer previousChunkIndex,
        Integer nextChunkIndex,
        boolean video,
        Long startMillis,
        Long endMillis,
        boolean videoPlayable
) {
}

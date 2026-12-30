package com.agent.aiagent.domain.rag.model;

public record ChatSource(
        String fileId,
        String fileName,
        String extension,
        int chunkIndex,
        Long startMillis,
        Long endMillis,
        String chunkId,
        String url,
        String title,
        String snippet
) {
    public ChatSource(String fileId, String fileName, String extension, int chunkIndex, Long startMillis, Long endMillis) {
        this(fileId, fileName, extension, chunkIndex, startMillis, endMillis, null);
    }

    public ChatSource(String fileId, String fileName, String extension, int chunkIndex, Long startMillis, Long endMillis, String chunkId) {
        this(fileId, fileName, extension, chunkIndex, startMillis, endMillis, chunkId, null, null, null);
    }

    public static ChatSource web(String url, String title, String snippet) {
        return new ChatSource("", "", "", -1, null, null, null, url, title, snippet);
    }
}

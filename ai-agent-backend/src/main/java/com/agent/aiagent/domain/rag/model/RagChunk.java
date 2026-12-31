package com.agent.aiagent.domain.rag.model;

import com.agent.aiagent.domain.file.entity.ProjectSharedChunk;

/** Search-only view: persisted room and project chunks retain separate identities. */
public interface RagChunk {
    String getId();
    String getFileId();
    int getChunkIndex();
    String getContent();
    String getEmbedding();
    Long getStartMillis();
    Long getEndMillis();

    default String scope() { return "ROOM"; }
    default String projectId() { return null; }
    default String key() { return scope().equals("ROOM") ? getId() : "PROJECT:" + projectId() + ":" + getId(); }
    default String fileKey() { return scope().equals("ROOM") ? getFileId() : "PROJECT:" + projectId() + ":" + getFileId(); }

    record Project(String projectId, ProjectSharedChunk chunk) implements RagChunk {
        @Override public String scope() { return "PROJECT"; }
        @Override public String getId() { return chunk.getId(); }
        @Override public String getFileId() { return chunk.getFileId(); }
        @Override public int getChunkIndex() { return chunk.getChunkIndex(); }
        @Override public String getContent() { return chunk.getContent(); }
        @Override public String getEmbedding() { return chunk.getEmbedding(); }
        @Override public Long getStartMillis() { return chunk.getStartMillis(); }
        @Override public Long getEndMillis() { return chunk.getEndMillis(); }
    }
}

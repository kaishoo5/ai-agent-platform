package com.agent.aiagent.domain.file.entity;

/** Read-only input to the shared extractors; ownership stays with the caller. */
public interface FileAnalysisSource {
    String getId();
    String getOriginalName();
    String getStoredPath();
    String getExtension();
}

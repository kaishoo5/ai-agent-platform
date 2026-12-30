package com.agent.aiagent.domain.file.service;

public enum RagSearchMode {
    HYBRID,
    VECTOR,
    KEYWORD;

    boolean vectorEnabled() {
        return this != KEYWORD;
    }

    boolean keywordEnabled() {
        return this != VECTOR;
    }
}

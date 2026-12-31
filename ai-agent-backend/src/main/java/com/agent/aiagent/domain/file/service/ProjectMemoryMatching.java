package com.agent.aiagent.domain.file.service;

/** Reuse the existing Korean/English lexical matcher, including technical terms. */
public final class ProjectMemoryMatching {
    private ProjectMemoryMatching() {}
    public static double coverage(String question, String document) {
        var match = RagKeywordMatcher.match(RagKeywordMatcher.query(question), RagKeywordMatcher.document(document));
        return match.numericCompatible() ? match.coverage() : 0.0;
    }
}

package com.agent.aiagent.domain.file.service;

/** Reuse the existing Korean/English lexical matcher, including technical terms. */
public final class ProjectMemoryMatching {
    private ProjectMemoryMatching() {}
    public static double recallCoverage(String question, String document) {
        if (question == null || document == null) return 0;
        String focused = question.replaceAll("(?iu)(?:우리|현재|이)\\s+프로젝트(?:의|에서|는)?\\s*", "")
                .replaceAll("(?iu)(?:프로젝트의|프로젝트에서|프로젝트는|내가|이전에|지난번에|정했던|결정한|기억해달라고|했던|알려줘|알려주세요|뭐였지|뭐야|어떻게 되지|어떻게 만들기로 했지|어떻게 했지|뭔지|what was|please tell me)", " ")
                .replaceAll("[?!.,]+", " ").strip();
        double score = focused.isBlank() ? 0 : coverage(focused, document);
        // A compound recall may ask for multiple independent facts, each in a different memory.
        for (String part : focused.split("(?iu)(?:이랑|랑|하고|(?:과|와)\\s+|\\s+(?:및|그리고|and)\\s+)")) {
            if (part.isBlank()) continue;
            var query = RagKeywordMatcher.query(part.strip());
            if (query.terms().size() < 2 && part.strip().length() < 4) continue;
            score = Math.max(score, coverage(part.strip(), document));
        }
        return score;
    }

    public static double coverage(String question, String document) {
        var match = RagKeywordMatcher.match(RagKeywordMatcher.query(question), RagKeywordMatcher.document(document));
        return match.numericCompatible() ? match.coverage() : 0.0;
    }
}

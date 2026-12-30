package com.agent.aiagent.domain.file.service;

import java.util.Map;

/** Shared scan and independent ranking timings. Entries are internal snapshots. */
public record RagSearchComparison(
        double sharedMillis,
        Double embeddingMillis,
        double totalMillis,
        Map<RagSearchMode, RagSearchInspection> results
) {
}

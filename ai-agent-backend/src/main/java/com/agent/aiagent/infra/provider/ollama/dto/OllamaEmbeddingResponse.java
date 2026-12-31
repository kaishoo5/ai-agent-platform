package com.agent.aiagent.infra.provider.ollama.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.agent.aiagent.domain.usage.UsageMetrics;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Getter
@NoArgsConstructor
public class OllamaEmbeddingResponse {

    private String model;

    private List<List<Double>> embeddings =
            new ArrayList<>();

    @JsonProperty("prompt_eval_count")
    private Long promptEvalCount;

    @JsonProperty("prompt_eval_cached_count")
    private Long promptEvalCachedCount;

    @JsonProperty("total_duration")
    private Long totalDuration;

    @JsonProperty("load_duration")
    private Long loadDuration;

    public UsageMetrics usageMetrics() {
        return UsageMetrics.ollama(promptEvalCount, null, promptEvalCachedCount, totalDuration, loadDuration, null, null);
    }
}
package com.agent.aiagent.infra.provider.ollama.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.agent.aiagent.domain.usage.UsageMetrics;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class OllamaChatResponse {

    private String model;

    private OllamaChatMessage message;

    private boolean done;


    @JsonProperty("prompt_eval_count")
    private Long promptEvalCount;

    @JsonProperty("prompt_eval_cached_count")
    private Long promptEvalCachedCount;

    @JsonProperty("total_duration")
    private Long totalDuration;

    @JsonProperty("load_duration")
    private Long loadDuration;

    @JsonProperty("eval_count")
    private Long evalCount;

    @JsonProperty("prompt_eval_duration")
    private Long promptEvalDuration;

    @JsonProperty("eval_duration")
    private Long evalDuration;

    public UsageMetrics usageMetrics() {
        return UsageMetrics.ollama(promptEvalCount, evalCount, promptEvalCachedCount, totalDuration, loadDuration, promptEvalDuration, evalDuration);
    }
}
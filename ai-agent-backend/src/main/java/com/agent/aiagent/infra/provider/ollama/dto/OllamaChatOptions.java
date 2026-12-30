package com.agent.aiagent.infra.provider.ollama.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class OllamaChatOptions {

    private int num_ctx;

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private Integer num_predict;

    public OllamaChatOptions(int num_ctx) {
        this(num_ctx, null);
    }

    public OllamaChatOptions(int num_ctx, Integer num_predict) {
        this.num_ctx = num_ctx;
        this.num_predict = num_predict;
    }
}
package com.agent.aiagent.provider.chat;

import java.util.List;

public record ChatModelResponse(
        String content,
        boolean done,
        List<ChatModelToolCall> toolCalls,
        boolean completedNormally
) {
    // Preserve the existing completion contract for providers without a separate finish reason.
    public ChatModelResponse(String content, boolean done, List<ChatModelToolCall> toolCalls) {
        this(content, done, toolCalls, done);
    }

    public ChatModelResponse {
        completedNormally = done && completedNormally;
        toolCalls = toolCalls == null
                ? List.of()
                : List.copyOf(toolCalls);
    }

    public boolean hasToolCalls() {
        return !toolCalls.isEmpty();
    }
}
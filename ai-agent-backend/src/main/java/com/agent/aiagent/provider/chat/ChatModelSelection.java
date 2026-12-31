package com.agent.aiagent.provider.chat;

public record ChatModelSelection(String textModelId, String visionModelId) {

    public String modelId(ChatModelType type) {
        return type == ChatModelType.VISION ? visionModelId : textModelId;
    }
}

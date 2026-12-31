package com.agent.aiagent.domain.chat.dto;

import com.agent.aiagent.provider.chat.ModelProviderType;
import com.agent.aiagent.provider.chat.ChatModelType;

public record ChatRoomModelSelection(
        ModelProviderType textProvider,
        String textModel,
        ModelProviderType visionProvider,
        String visionModel
) {
    public String resolve(ChatModelType type, String inherited) {
        ModelProviderType provider = type == ChatModelType.TEXT ? textProvider : visionProvider;
        String model = type == ChatModelType.TEXT ? textModel : visionModel;
        if (provider == null && model == null) return inherited;
        if (provider == null || model == null || model.isBlank()) {
            throw new IllegalStateException("채팅방 모델 설정이 올바르지 않습니다. 전역 설정으로 초기화해 주세요.");
        }
        return provider == ModelProviderType.GEMINI ? "gemini:" + model : "ollama:" + model;
    }
}

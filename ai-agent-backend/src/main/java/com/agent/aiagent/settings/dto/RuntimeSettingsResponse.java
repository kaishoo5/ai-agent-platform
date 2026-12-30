package com.agent.aiagent.settings.dto;

import com.agent.aiagent.domain.video.model.VideoSubtitleStyle;
import com.agent.aiagent.domain.video.model.VideoTitleStyle;

import java.util.List;

public record RuntimeSettingsResponse(
        String backendStatus,
        String ollamaStatus,
        String ollamaEndpoint,
        String textModel,
        String visionModel,
        String embeddingModel,
        List<String> installedModels,
        List<String> geminiModels,
        String titleFont,
        String subtitleFont,
        VideoTitleStyle titleStyle,
        VideoTitleStyle defaultTitleStyle,
        VideoSubtitleStyle subtitleStyle,
        VideoSubtitleStyle defaultSubtitleStyle
) {
}
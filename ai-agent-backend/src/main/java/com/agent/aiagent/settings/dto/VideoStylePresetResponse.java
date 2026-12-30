package com.agent.aiagent.settings.dto;

import com.agent.aiagent.domain.video.model.VideoSubtitleStyle;
import com.agent.aiagent.domain.video.model.VideoTitleStyle;

import java.time.LocalDateTime;

public record VideoStylePresetResponse(
        String id,
        String name,
        String titleFont,
        String subtitleFont,
        VideoTitleStyle titleStyle,
        VideoSubtitleStyle subtitleStyle,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}

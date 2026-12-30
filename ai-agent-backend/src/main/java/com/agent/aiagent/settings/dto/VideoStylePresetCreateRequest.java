package com.agent.aiagent.settings.dto;

public record VideoStylePresetCreateRequest(
        String name,
        String titleFont,
        String subtitleFont,
        VideoSettingsUpdateRequest.TitleStyleRequest titleStyle,
        VideoSettingsUpdateRequest.SubtitleStyleRequest subtitleStyle
) {
}

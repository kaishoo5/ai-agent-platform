package com.agent.aiagent.settings.dto;

import com.agent.aiagent.domain.video.model.VideoFont;

public record VideoFontResponse(
        String id,
        String family,
        String fullName,
        String postScriptName,
        String fileName
) {

    public static VideoFontResponse from(VideoFont font) {

        return new VideoFontResponse(
                font.id(),
                font.family(),
                font.fullName(),
                font.postScriptName(),
                font.fileName()
        );
    }
}
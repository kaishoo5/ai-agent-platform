package com.agent.aiagent.domain.video.model;

import java.nio.file.Path;

public record VideoFont(
        String id,
        String family,
        String fullName,
        String postScriptName,
        String fileName,
        Path path
) {
}
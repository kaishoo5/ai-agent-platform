package com.agent.aiagent.settings.dto;

import java.time.LocalDateTime;

public record ChatPersonaResponse(
        String id,
        String name,
        String description,
        String icon,
        String instructions,
        boolean defaultRole,
        long linkedRoomCount,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        long linkedProjectCount
) {
}

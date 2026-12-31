package com.agent.aiagent.settings.dto;

public record ChatPersonaRequest(
        String name,
        String description,
        String icon,
        String instructions,
        Boolean defaultRole
) {
}

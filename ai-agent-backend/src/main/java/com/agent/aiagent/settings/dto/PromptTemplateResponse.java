package com.agent.aiagent.settings.dto;

import com.agent.aiagent.settings.entity.PromptTemplate.Category;

import java.time.LocalDateTime;

public record PromptTemplateResponse(
        String id,
        String name,
        String description,
        Category category,
        String content,
        boolean favorite,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}

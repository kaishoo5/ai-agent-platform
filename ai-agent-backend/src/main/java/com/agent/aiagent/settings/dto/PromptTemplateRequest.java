package com.agent.aiagent.settings.dto;

import com.agent.aiagent.settings.entity.PromptTemplate.Category;

public record PromptTemplateRequest(
        String name,
        String description,
        Category category,
        String content,
        Boolean favorite
) {
}

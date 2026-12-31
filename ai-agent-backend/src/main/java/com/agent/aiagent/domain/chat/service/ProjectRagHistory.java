package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.entity.ChatMessage;
import tools.jackson.databind.ObjectMapper;

public final class ProjectRagHistory {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ProjectRagHistory() {}

    public static boolean grounded(ChatMessage message) {
        return "assistant".equalsIgnoreCase(message.getRole()) && grounded(message.getSourceResult());
    }

    public static boolean memoryInput(ChatMessage message) {
        if (!"user".equalsIgnoreCase(message.getRole()) || message.getProjectContextId() == null) return false;
        if (com.agent.aiagent.domain.memory.service.ProjectMemoryIntent.explicitSave(message.getContent())) return true;
        String sources = message.getSourceResult();
        if (sources == null) return false;
        try {
            var json = MAPPER.readTree(sources);
            if (json.isArray()) for (var entry : json) {
                if ("PROJECT_MEMORY_INPUT".equals(entry.path("sourceScope").asText())) return true;
            }
            return false;
        } catch (RuntimeException invalid) { return sources.contains("PROJECT_MEMORY_INPUT"); }
    }

    public static boolean grounded(String sources) {
        if (sources == null || sources.isBlank()) return false;
        try {
            var json = MAPPER.readTree(sources);
            if (json.isArray()) {
                for (var entry : json) if (java.util.Set.of("PROJECT", "PROJECT_MEMORY").contains(entry.path("sourceScope").asText())) return true;
            }
            return false;
        } catch (RuntimeException invalid) {
            return sources.contains("sourceScope") && sources.contains("PROJECT");
        }
    }

    public static String serialize(java.util.List<com.agent.aiagent.domain.rag.model.ChatSource> sources) {
        return MAPPER.writeValueAsString(sources);
    }
}

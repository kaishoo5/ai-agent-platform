package com.agent.aiagent.domain.chat.dto;

import java.time.LocalDateTime;
import java.util.List;

public record ChatSearchResponse(
        List<Hit> items,
        int page,
        int size,
        boolean hasMore
) {
    public record Hit(
            String roomId,
            String title,
            boolean titleMatched,
            String messageId,
            String messageRole,
            String preview,
            LocalDateTime lastConversationAt,
            String projectId,
            String projectName
    ) {
    }
}

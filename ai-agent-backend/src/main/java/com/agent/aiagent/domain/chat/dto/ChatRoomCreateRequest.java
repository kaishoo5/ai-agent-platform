package com.agent.aiagent.domain.chat.dto;

public record ChatRoomCreateRequest(
        String title,
        String projectId
) {
    public ChatRoomCreateRequest(String title) { this(title, null); }
}
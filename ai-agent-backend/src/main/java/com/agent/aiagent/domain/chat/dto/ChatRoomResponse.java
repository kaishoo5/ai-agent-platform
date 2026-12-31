package com.agent.aiagent.domain.chat.dto;

import com.agent.aiagent.domain.chat.entity.ChatRoom;

import java.time.LocalDateTime;

public record ChatRoomResponse(
        String id,
        String title,
        boolean pinned,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        String titleState,
        String personaId,
        ChatRoomModelSelection modelSelection,
        String projectId,
        ChatRoom.PersonaMode personaMode,
        boolean projectRagEnabled,
        boolean projectRagConsent
) {

    public ChatRoomResponse(String id, String title, boolean pinned, LocalDateTime createdAt, LocalDateTime updatedAt,
                            String titleState, String personaId, ChatRoomModelSelection modelSelection, String projectId,
                            ChatRoom.PersonaMode personaMode) {
        this(id, title, pinned, createdAt, updatedAt, titleState, personaId, modelSelection, projectId, personaMode, true, false);
    }

    public static ChatRoomResponse from(ChatRoom chatRoom) {
        return from(chatRoom, chatRoom.projectRagConsent());
    }

    public static ChatRoomResponse from(ChatRoom chatRoom, boolean effectiveRagConsent) {
        return new ChatRoomResponse(
                chatRoom.getId(),
                chatRoom.getTitle(),
                chatRoom.isPinned(),
                chatRoom.getCreatedAt(),
                chatRoom.getUpdatedAt(),
                chatRoom.getTitleState(),
                chatRoom.getPersonaId(),
                chatRoom.modelSelection(),
                chatRoom.getProjectId(),
                chatRoom.effectivePersonaMode(),
                chatRoom.projectRagEnabled(),
                effectiveRagConsent
        );
    }
}

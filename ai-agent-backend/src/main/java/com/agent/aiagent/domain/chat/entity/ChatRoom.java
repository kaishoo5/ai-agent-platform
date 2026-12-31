package com.agent.aiagent.domain.chat.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Getter
@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "chat_room")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChatRoom {

    @Id
    @Column(name = "ID", length = 36, nullable = false)
    private String id;

    @Column(name = "TITLE", length = 200, nullable = false)
    private String title;

    @Column(name = "TITLE_STATE", length = 16, nullable = false)
    private String titleState = "LEGACY";

    @Column(name = "PINNED", nullable = false)
    private boolean pinned;

    @Column(name = "PERSONA_ID", length = 36)
    private String personaId;

    @Column(name = "SUMMARY", columnDefinition = "LONGTEXT")
    private String summary;

    @Column(name = "SUMMARY_UPDATED_AT")
    private LocalDateTime summaryUpdatedAt;

    @Column(name = "CREATED_AT", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "UPDATED_AT", nullable = false)
    private LocalDateTime updatedAt;

    public ChatRoom(String title) {
        this.id = UUID.randomUUID().toString();
        this.title = title;
        this.titleState = "새 채팅".equals(title) ? "ELIGIBLE" : "MANUAL";
        this.pinned = false;
    }

    public void changeTitle(
            String title
    ) {
        this.title = title;
        this.titleState = "CLOSED";
    }

    public void updateSummary(
            String summary
    ) {
        this.summary = summary;
        this.summaryUpdatedAt = LocalDateTime.now();
    }

    public void clearSummary() {
        this.summary = null;
        this.summaryUpdatedAt = null;
    }

    public void updateTitle(
            String title
    ) {
        this.title = title;
        this.titleState = "MANUAL";
        this.updatedAt = LocalDateTime.now();
    }

    public void updatePinned(
            boolean pinned
    ) {
        this.pinned = pinned;
    }

    public void updatePersona(String personaId) {
        this.personaId = personaId;
    }

    public void touch() {
        this.updatedAt = LocalDateTime.now();
    }

    @PrePersist
    private void prePersist() {
        LocalDateTime now = LocalDateTime.now();

        if (this.id == null) {
            this.id = UUID.randomUUID().toString();
        }

        if (this.title == null || this.title.isBlank()) {
            this.title = "새 채팅";
        }

        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    private void preUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}

package com.agent.aiagent.domain.chat.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Getter
@Entity
@Table(name = "chat_project", uniqueConstraints = @UniqueConstraint(name = "uk_chat_project_name", columnNames = "NAME_KEY"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChatProject {
    @Id
    @Column(name = "ID", length = 36)
    private String id;

    @Column(name = "NAME", nullable = false, length = 100)
    private String name;

    @Column(name = "NAME_KEY", nullable = false, length = 200)
    private String nameKey;

    @Column(name = "DESCRIPTION", nullable = false, length = 500)
    private String description;

    @Column(name = "ICON", nullable = false, length = 32)
    private String icon;

    @Column(name = "COLOR", nullable = false, length = 7)
    private String color;

    @Column(name = "FAVORITE", nullable = false)
    private boolean favorite;

    @Column(name = "CREATED_AT", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "UPDATED_AT", nullable = false)
    private LocalDateTime updatedAt;

    public ChatProject(String name, String key, String description, String icon, String color, boolean favorite) {
        this.id = UUID.randomUUID().toString();
        createdAt = LocalDateTime.now();
        update(name, key, description, icon, color, favorite);
    }

    public void update(String name, String key, String description, String icon, String color, boolean favorite) {
        this.name = name;
        this.nameKey = key;
        this.description = description;
        this.icon = icon;
        this.color = color;
        this.favorite = favorite;
        this.updatedAt = LocalDateTime.now();
    }

    public void favorite(boolean favorite) {
        this.favorite = favorite;
        this.updatedAt = LocalDateTime.now();
    }
}

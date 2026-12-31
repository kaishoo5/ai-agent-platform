package com.agent.aiagent.settings.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Getter
@Entity
@Table(name = "chat_persona")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChatPersona {

    @Id
    @Column(name = "id", length = 36, nullable = false)
    private String id;

    @Column(name = "name", length = 100, nullable = false)
    private String name;

    @Column(name = "description", length = 500, nullable = false)
    private String description;

    @Column(name = "icon", length = 32, nullable = false)
    private String icon;

    @Column(name = "instructions", columnDefinition = "TEXT", nullable = false)
    private String instructions;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public ChatPersona(String name, String description, String icon, String instructions) {
        this.id = UUID.randomUUID().toString();
        this.createdAt = now();
        update(name, description, icon, instructions);
    }

    public void update(String name, String description, String icon, String instructions) {
        this.name = name;
        this.description = description;
        this.icon = icon;
        this.instructions = instructions;
        this.updatedAt = now();
    }

    private static LocalDateTime now() {
        return LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
    }
}

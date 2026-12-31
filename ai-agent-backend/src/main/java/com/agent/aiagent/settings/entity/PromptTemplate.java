package com.agent.aiagent.settings.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Getter
@Entity
@Table(name = "prompt_template")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PromptTemplate {

    @Id
    @Column(name = "id", length = 36, nullable = false)
    private String id;

    @Column(name = "name", length = 100, nullable = false)
    private String name;

    @Column(name = "description", length = 500, nullable = false)
    private String description;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "category", length = 20, nullable = false)
    private Category category;

    @Column(name = "content", columnDefinition = "TEXT", nullable = false)
    private String content;

    @Column(name = "favorite", nullable = false)
    private boolean favorite;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public enum Category {
        GENERAL, VIDEO, DOCUMENT, DEVELOPMENT, ANALYSIS, OTHER
    }

    public PromptTemplate(String name, String description, Category category, String content, boolean favorite) {
        this.id = UUID.randomUUID().toString();
        this.createdAt = now();
        update(name, description, category, content, favorite);
    }

    public void update(String name, String description, Category category, String content, boolean favorite) {
        this.name = name;
        this.description = description;
        this.category = category;
        this.content = content;
        setFavorite(favorite);
    }

    public void setFavorite(boolean favorite) {
        this.favorite = favorite;
        this.updatedAt = now();
    }

    private static LocalDateTime now() {
        return LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
    }
}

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
@Table(name = "video_style_preset", uniqueConstraints = {
        @UniqueConstraint(name = "uk_video_style_preset_name", columnNames = "name_key")
})
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class VideoStylePreset {

    @Id
    @Column(name = "id", length = 36, nullable = false)
    private String id;

    @Column(name = "name", length = 100, nullable = false)
    private String name;

    @Column(name = "name_key", length = 300, nullable = false,
            columnDefinition = "VARCHAR(300) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin")
    private String nameKey;

    @Column(name = "title_font", length = 500, nullable = false)
    private String titleFont;

    @Column(name = "subtitle_font", length = 500, nullable = false)
    private String subtitleFont;

    @Column(name = "title_style_json", columnDefinition = "TEXT", nullable = false)
    private String titleStyleJson;

    @Column(name = "subtitle_style_json", columnDefinition = "TEXT", nullable = false)
    private String subtitleStyleJson;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public VideoStylePreset(
            String name,
            String nameKey,
            String titleFont,
            String subtitleFont,
            String titleStyleJson,
            String subtitleStyleJson
    ) {

        this.id = UUID.randomUUID().toString();
        this.name = name;
        this.nameKey = nameKey;
        this.titleFont = titleFont;
        this.subtitleFont = subtitleFont;
        this.titleStyleJson = titleStyleJson;
        this.subtitleStyleJson = subtitleStyleJson;
        this.createdAt = now();
        this.updatedAt = createdAt;
    }

    public void rename(String name, String nameKey) {

        this.name = name;
        this.nameKey = nameKey;
        this.updatedAt = now();
    }

    public void overwrite(
            String titleFont,
            String subtitleFont,
            String titleStyleJson,
            String subtitleStyleJson
    ) {

        this.titleFont = titleFont;
        this.subtitleFont = subtitleFont;
        this.titleStyleJson = titleStyleJson;
        this.subtitleStyleJson = subtitleStyleJson;
        this.updatedAt = now();
    }

    private static LocalDateTime now() {

        return LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
    }
}

package com.agent.aiagent.domain.video.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "video_edit_version", uniqueConstraints = {
        @UniqueConstraint(
                name = "uk_video_edit_version_project_number",
                columnNames = {"project_id", "version_number"}
        )
})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class VideoEditVersion {

    @Id
    @Column(name = "id", length = 36, nullable = false)
    private String id;

    @Column(name = "project_id", length = 36, nullable = false)
    private String projectId;

    @Column(name = "version_number", nullable = false)
    private int versionNumber;

    @Column(name = "output_path", nullable = false, length = 1000)
    private String outputPath;

    @Column(name = "start_millis", nullable = false)
    private long startMillis;

    @Column(name = "end_millis", nullable = false)
    private long endMillis;

    @Column(name = "title", length = 1000)
    private String title;

    @Column(name = "subtitle_path", length = 1000)
    private String subtitlePath;

    @Column(name = "title_font", length = 500)
    private String titleFont;

    @Column(name = "subtitle_font", length = 500)
    private String subtitleFont;

    @Column(name = "title_style", length = 2000)
    private String titleStyle;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public VideoEditVersion(
            String projectId,
            int versionNumber,
            String outputPath,
            long startMillis,
            long endMillis,
            String title
    ) {
        this(
                projectId,
                versionNumber,
                outputPath,
                startMillis,
                endMillis,
                title,
                null,
                null,
                null,
                null
        );
    }

    public VideoEditVersion(
            String projectId,
            int versionNumber,
            String outputPath,
            long startMillis,
            long endMillis,
            String title,
            String subtitlePath
    ) {
        this(
                projectId,
                versionNumber,
                outputPath,
                startMillis,
                endMillis,
                title,
                subtitlePath,
                null,
                null,
                null
        );
    }

    public VideoEditVersion(
            String projectId,
            int versionNumber,
            String outputPath,
            long startMillis,
            long endMillis,
            String title,
            String subtitlePath,
            String titleFont,
            String subtitleFont
    ) {
        this(
                projectId,
                versionNumber,
                outputPath,
                startMillis,
                endMillis,
                title,
                subtitlePath,
                titleFont,
                subtitleFont,
                null
        );
    }

    public VideoEditVersion(
            String projectId,
            int versionNumber,
            String outputPath,
            long startMillis,
            long endMillis,
            String title,
            String subtitlePath,
            String titleFont,
            String subtitleFont,
            String titleStyle
    ) {

        if (versionNumber < 1
                || startMillis < 0
                || endMillis <= startMillis) {

            throw new IllegalArgumentException(
                    "영상 편집 버전 또는 시간 구간이 올바르지 않습니다."
            );
        }

        this.id = UUID.randomUUID().toString();
        this.projectId = projectId;
        this.versionNumber = versionNumber;
        this.outputPath = outputPath;
        this.startMillis = startMillis;
        this.endMillis = endMillis;
        this.title = title;
        this.subtitlePath = subtitlePath;
        this.titleFont = titleFont;
        this.subtitleFont = subtitleFont;
        this.titleStyle = titleStyle;
    }

    @PrePersist
    private void prePersist() {

        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }
}
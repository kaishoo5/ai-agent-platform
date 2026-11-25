package com.agent.aiagent.domain.video.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "video_edit_project", indexes = {
        @Index(name = "idx_video_edit_project_room", columnList = "room_id"),
        @Index(name = "idx_video_edit_project_source", columnList = "source_file_id")
})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class VideoEditProject {

    @Id
    @Column(name = "id", length = 36, nullable = false)
    private String id;

    @Column(name = "room_id", length = 36, nullable = false)
    private String roomId;

    @Column(name = "source_file_id", length = 36, nullable = false)
    private String sourceFileId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public VideoEditProject(String roomId, String sourceFileId) {
        this.id = UUID.randomUUID().toString();
        this.roomId = roomId;
        this.sourceFileId = sourceFileId;
    }

    @PrePersist
    private void prePersist() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }
}

package com.agent.aiagent.domain.file.entity;

import com.agent.aiagent.domain.chat.entity.ChatProject;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Getter
@Entity
@Table(name = "project_shared_file",
        uniqueConstraints = @UniqueConstraint(name = "uk_project_file_hash", columnNames = {"project_id", "content_hash"}),
        indexes = @Index(name = "idx_project_file_status", columnList = "project_id,status"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProjectSharedFile implements FileAnalysisSource {
    public enum Status { UPLOADED, ANALYZING, COMPLETED, FAILED, PREVIEW_ONLY, DELETE_PENDING }

    @Id @Column(length = 36)
    private String id;
    @Column(name = "project_id", nullable = false, length = 36)
    private String projectId;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "project_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_shared_file_project"))
    private ChatProject project;
    @Column(nullable = false)
    private String originalName;
    @Column(nullable = false, length = 1000)
    private String storedPath;
    @Column(nullable = false, length = 20)
    private String extension;
    @Column(name = "content_hash", nullable = false, length = 64)
    private String contentHash;
    @Column(nullable = false)
    private long size;
    @Enumerated(EnumType.STRING)
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private Status status;
    @Column(nullable = false)
    private int chunkCount;
    @Column(length = 500)
    private String errorMessage;
    @Column(nullable = false)
    private LocalDateTime createdAt;
    private LocalDateTime analyzedAt;

    public ProjectSharedFile(String id, String projectId, String name, String path, String extension,
                             String hash, long size, boolean previewOnly) {
        this.id = id;
        this.projectId = projectId;
        this.originalName = name;
        this.storedPath = path;
        this.extension = extension;
        this.contentHash = hash;
        this.size = size;
        this.status = previewOnly ? Status.PREVIEW_ONLY : Status.UPLOADED;
        this.createdAt = LocalDateTime.now();
    }

    public void analyzing() {
        status = Status.ANALYZING;
        errorMessage = null;
    }

    public void completed(int count) {
        status = Status.COMPLETED;
        chunkCount = count;
        analyzedAt = LocalDateTime.now();
        errorMessage = null;
    }

    public void failed(String error) {
        status = Status.FAILED;
        errorMessage = error;
    }

    public void deleting() {
        status = Status.DELETE_PENDING;
        errorMessage = "삭제가 완료되지 않았습니다. 삭제를 다시 시도할 수 있습니다.";
    }
}

package com.agent.aiagent.domain.file.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Getter
@Table(name = "project_shared_chunk", uniqueConstraints =
        @UniqueConstraint(name = "uk_shared_chunk_index", columnNames = {"file_id", "chunk_index"}))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProjectSharedChunk {
    @Id @Column(length = 36)
    private String id;
    @Column(name = "file_id", nullable = false, length = 36)
    private String fileId;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "file_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_shared_chunk_file"))
    private ProjectSharedFile file;
    @Column(name = "chunk_index", nullable = false)
    private int chunkIndex;
    @Column(nullable = false, columnDefinition = "LONGTEXT")
    private String content;
    @Column(nullable = false, columnDefinition = "LONGTEXT")
    private String embedding;
    private Long startMillis;
    private Long endMillis;
    @Column(nullable = false)
    private LocalDateTime createdAt;

    public ProjectSharedChunk(String fileId, int index, String content, String embedding, Long start, Long end) {
        this.id = UUID.randomUUID().toString();
        this.fileId = fileId;
        this.chunkIndex = index;
        this.content = content;
        this.embedding = embedding;
        this.startMillis = start;
        this.endMillis = end;
        this.createdAt = LocalDateTime.now();
    }
}

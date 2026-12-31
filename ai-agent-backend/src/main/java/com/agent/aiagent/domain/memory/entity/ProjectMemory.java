package com.agent.aiagent.domain.memory.entity;

import com.agent.aiagent.domain.chat.entity.ChatProject;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.time.LocalDateTime;
import java.util.UUID;

@Getter
@Entity
@Table(name = "project_memory", uniqueConstraints = {
        @UniqueConstraint(name = "uk_project_memory_content", columnNames = {"PROJECT_ID", "CONTENT_HASH"}),
        @UniqueConstraint(name = "uk_project_memory_topic", columnNames = {"PROJECT_ID", "TOPIC_HASH"})
}, indexes = @Index(name = "idx_project_memory_pinned", columnList = "PROJECT_ID,PINNED,UPDATED_AT"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProjectMemory {
    @Id @Column(name = "ID", length = 36) private String id;
    @Column(name = "PROJECT_ID", length = 36, nullable = false) private String projectId;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "PROJECT_ID", insertable = false, updatable = false, foreignKey = @ForeignKey(name = "fk_project_memory_project"))
    private ChatProject project;
    // An opaque historical reference, intentionally no FK/cascade.
    @Column(name = "SOURCE_ROOM_ID", length = 36) private String sourceRoomId;
    @Column(name = "CATEGORY", length = 50, nullable = false) private String category;
    @Column(name = "TOPIC", length = 120, nullable = false) private String topic;
    @Column(name = "TOPIC_HASH", length = 64, nullable = false) private String topicHash;
    @Column(name = "CONTENT", length = 1000, nullable = false) private String content;
    @Column(name = "CONTENT_HASH", length = 64, nullable = false) private String contentHash;
    @Column(name = "EMBEDDING", columnDefinition = "LONGTEXT") private String embedding;
    @Column(name = "EMBEDDING_MODEL", length = 500) private String embeddingModel;
    @Column(name = "PINNED", nullable = false) private boolean pinned;
    @Column(name = "SOURCE_TYPE", length = 16, nullable = false) private String sourceType;
    @Column(name = "CREATED_AT", nullable = false, updatable = false) private LocalDateTime createdAt;
    @Column(name = "UPDATED_AT", nullable = false) private LocalDateTime updatedAt;

    public ProjectMemory(String projectId, String roomId, String category, String topic, String topicHash,
                         String content, String hash, boolean pinned, String sourceType, String embedding, String embeddingModel) {
        this.id = UUID.randomUUID().toString();
        this.projectId = projectId;
        this.sourceRoomId = roomId;
        this.sourceType = sourceType;
        createdAt = LocalDateTime.now();
        revise(category, topic, topicHash, content, hash, pinned, embedding, embeddingModel);
    }

    public void revise(String category, String topic, String topicHash, String content, String hash,
                       boolean pinned, String embedding, String embeddingModel) {
        this.category = category;
        this.topic = topic;
        this.topicHash = topicHash;
        this.content = content;
        this.contentHash = hash;
        this.pinned = pinned;
        this.embedding = embedding;
        this.embeddingModel = embeddingModel;
        updatedAt = LocalDateTime.now();
    }

    public void manualEdit() { sourceType = "MANUAL"; }
    public void pin(boolean value) { pinned = value; updatedAt = LocalDateTime.now(); }
}

package com.agent.aiagent.domain.chat.entity;

import jakarta.persistence.*;
import com.agent.aiagent.domain.chat.dto.ChatRoomModelSelection;
import com.agent.aiagent.provider.chat.ModelProviderType;
import com.agent.aiagent.settings.entity.ChatPersona;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Getter
@Entity
@Table(name = "chat_project", uniqueConstraints = @UniqueConstraint(name = "uk_chat_project_name", columnNames = "NAME_KEY"),
        indexes = @Index(name = "idx_chat_project_persona", columnList = "DEFAULT_PERSONA_ID"))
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

    @Column(name = "INSTRUCTIONS", columnDefinition = "TEXT")
    private String instructions;

    @Column(name = "DEFAULT_PERSONA_ID", length = 36)
    private String defaultPersonaId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "DEFAULT_PERSONA_ID", insertable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_chat_project_default_persona"))
    private ChatPersona defaultPersona;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "TEXT_PROVIDER", length = 16)
    private ModelProviderType textProvider;

    @Column(name = "TEXT_MODEL", length = 500)
    private String textModel;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "VISION_PROVIDER", length = 16)
    private ModelProviderType visionProvider;

    @Column(name = "VISION_MODEL", length = 500)
    private String visionModel;

    public ChatRoomModelSelection modelSelection() {
        return new ChatRoomModelSelection(textProvider, textModel, visionProvider, visionModel);
    }

    public void updateAiSettings(String instructions, String personaId, ChatRoomModelSelection models) {
        this.instructions = instructions;
        this.defaultPersonaId = personaId;
        this.textProvider = models.textProvider();
        this.textModel = models.textModel();
        this.visionProvider = models.visionProvider();
        this.visionModel = models.visionModel();
        this.updatedAt = LocalDateTime.now();
    }

    @Column(name = "RAG_EXTERNAL_CONSENT")
    private Boolean ragExternalConsent;

    public boolean ragConsent() { return Boolean.TRUE.equals(ragExternalConsent); }

    public void updateRagConsent(boolean consent) {
        ragExternalConsent = consent;
        updatedAt = LocalDateTime.now();
    }

    @Column(name = "MEMORY_ENABLED")
    private Boolean memoryEnabled;
    @Column(name = "MEMORY_AUTO_EXTRACT")
    private Boolean memoryAutoExtract;
    @Column(name = "MEMORY_EXTERNAL_CONSENT")
    private Boolean memoryExternalConsent;
    @Column(name = "MEMORY_REVISION")
    private Long memoryRevision;

    public boolean memoryEnabled() { return !Boolean.FALSE.equals(memoryEnabled); }
    public boolean memoryAutomatic() { return Boolean.TRUE.equals(memoryAutoExtract); }
    public boolean memoryConsent() { return Boolean.TRUE.equals(memoryExternalConsent); }
    public long memoryRevision() { return memoryRevision == null ? 0 : memoryRevision; }

    public void updateMemorySettings(boolean enabled, boolean automatic, boolean consent) {
        memoryEnabled = enabled;
        memoryAutoExtract = automatic;
        memoryExternalConsent = consent;
        incrementMemoryRevision();
    }

    public void incrementMemoryRevision() { memoryRevision = memoryRevision() + 1; }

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

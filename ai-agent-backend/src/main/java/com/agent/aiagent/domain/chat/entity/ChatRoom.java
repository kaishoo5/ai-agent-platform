package com.agent.aiagent.domain.chat.entity;

import com.agent.aiagent.domain.chat.dto.ChatRoomModelSelection;
import com.agent.aiagent.provider.chat.ModelProviderType;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Getter
@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "chat_room", indexes = @Index(name = "idx_chat_room_project", columnList = "PROJECT_ID"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChatRoom {

    @Id
    @Column(name = "ID", length = 36, nullable = false)
    private String id;

    @Column(name = "TITLE", length = 200, nullable = false)
    private String title;

    @Column(name = "TITLE_STATE", length = 16, nullable = false)
    private String titleState = "LEGACY";

    @Column(name = "PINNED", nullable = false)
    private boolean pinned;

    @Column(name = "PROJECT_ID", length = 36)
    private String projectId;

    @Column(name = "PROJECT_MEMBERSHIP_REVISION")
    private Long projectMembershipRevision;

    public long membershipRevision() { return projectMembershipRevision == null ? 0 : projectMembershipRevision; }

    @Column(name = "PROJECT_RAG_ENABLED")
    private Boolean projectRagEnabled;

    @Column(name = "PROJECT_RAG_CONSENT_ID", length = 36)
    private String projectRagConsentId;

    public boolean projectRagEnabled() { return !Boolean.FALSE.equals(projectRagEnabled); }

    @Column(name = "PROJECT_RAG_CONSENT_DENIED")
    private Boolean projectRagConsentDenied;

    public enum RagConsentMode { INHERIT, ALLOW, DENY }

    public RagConsentMode ragConsentMode() {
        if (projectId == null) return RagConsentMode.INHERIT;
        if (Boolean.TRUE.equals(projectRagConsentDenied)) return RagConsentMode.DENY;
        return projectId.equals(projectRagConsentId) ? RagConsentMode.ALLOW : RagConsentMode.INHERIT;
    }

    public boolean projectRagConsent() {
        return projectRagConsent(ragConsentMode() == RagConsentMode.INHERIT && project != null && project.ragConsent());
    }

    public boolean projectRagConsent(boolean projectDefault) {
        if (projectId == null) return false;
        return switch (ragConsentMode()) {
            case INHERIT -> projectDefault;
            case ALLOW -> true;
            case DENY -> false;
        };
    }

    public void updateProjectRag(boolean enabled, boolean consent) {
        updateProjectRag(enabled, consent ? RagConsentMode.ALLOW : RagConsentMode.DENY);
    }

    public void updateProjectRag(boolean enabled, RagConsentMode mode) {
        projectRagEnabled = enabled;
        projectRagConsentId = mode == RagConsentMode.ALLOW ? projectId : null;
        projectRagConsentDenied = mode == RagConsentMode.DENY ? true : null;
    }

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "PROJECT_ID", insertable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_chat_room_project"))
    private ChatProject project;

    @Column(name = "PERSONA_ID", length = 36)
    private String personaId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "PERSONA_MODE", length = 16)
    private PersonaMode personaMode;

    public enum PersonaMode { INHERIT, DIRECT, NONE }

    // Legacy rows have NULL mode; a previously null role remains explicitly none.
    public PersonaMode effectivePersonaMode() {
        if (personaMode != null) return personaMode;
        return personaId == null ? PersonaMode.NONE : PersonaMode.DIRECT;
    }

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

    @Column(name = "SUMMARY", columnDefinition = "LONGTEXT")
    private String summary;

    @Column(name = "SUMMARY_UPDATED_AT")
    private LocalDateTime summaryUpdatedAt;

    @Column(name = "CREATED_AT", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "UPDATED_AT", nullable = false)
    private LocalDateTime updatedAt;

    public ChatRoom(String title) {
        this.id = UUID.randomUUID().toString();
        this.title = title;
        this.titleState = "새 채팅".equals(title) ? "ELIGIBLE" : "MANUAL";
        this.pinned = false;
    }

    public void changeTitle(
            String title
    ) {
        this.title = title;
        this.titleState = "CLOSED";
    }

    public void updateSummary(
            String summary
    ) {
        this.summary = summary;
        this.summaryUpdatedAt = LocalDateTime.now();
    }

    public void clearSummary() {
        this.summary = null;
        this.summaryUpdatedAt = null;
    }

    public void updateTitle(
            String title
    ) {
        this.title = title;
        this.titleState = "MANUAL";
        this.updatedAt = LocalDateTime.now();
    }

    public void updatePinned(
            boolean pinned
    ) {
        this.pinned = pinned;
    }

    public void updateProject(String projectId) {
        this.projectId = projectId;
    }

    public void updatePersona(String personaId) {
        this.personaId = personaId;
        this.personaMode = personaId == null ? PersonaMode.NONE : PersonaMode.DIRECT;
    }

    public void inheritPersona() {
        this.personaId = null;
        this.personaMode = PersonaMode.INHERIT;
    }

    public ChatRoomModelSelection modelSelection() {
        return new ChatRoomModelSelection(textProvider, textModel, visionProvider, visionModel);
    }

    public void updateModels(ChatRoomModelSelection selection) {
        this.textProvider = selection.textProvider();
        this.textModel = selection.textModel();
        this.visionProvider = selection.visionProvider();
        this.visionModel = selection.visionModel();
    }

    public void touch() {
        this.updatedAt = LocalDateTime.now();
    }

    @PrePersist
    private void prePersist() {
        LocalDateTime now = LocalDateTime.now();

        if (this.id == null) {
            this.id = UUID.randomUUID().toString();
        }

        if (this.title == null || this.title.isBlank()) {
            this.title = "새 채팅";
        }

        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    private void preUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}

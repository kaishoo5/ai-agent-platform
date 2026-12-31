package com.agent.aiagent.domain.chat.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Getter
@NoArgsConstructor
public class ChatRequest {

    @NotBlank
    private String roomId;

    @NotEmpty
    private List<@Valid ChatMessageRequest> messages;

    private boolean regenerate;

    private List<String> fileIds = new ArrayList<>();

    // Optional composer selection; not part of the user message or Tool schema.
    private String videoStylePresetId;

    @com.fasterxml.jackson.annotation.JsonIgnore
    private boolean autoTitleSuppressed;

    @com.fasterxml.jackson.annotation.JsonIgnore
    private String ragProjectId;
    @com.fasterxml.jackson.annotation.JsonIgnore
    private boolean projectRagEnabled;
    @com.fasterxml.jackson.annotation.JsonIgnore
    private boolean projectRagConsent;
    @com.fasterxml.jackson.annotation.JsonIgnore
    private List<com.agent.aiagent.domain.rag.model.ChatSource> projectRagSources = List.of();

    public void setProjectRagSnapshot(String id, boolean enabled, boolean consent) {
        ragProjectId = id;
        projectRagEnabled = enabled;
        projectRagConsent = consent;
    }

    public void recordProjectRagSources(List<com.agent.aiagent.domain.rag.model.ChatSource> sources) {
        projectRagSources = sources.stream().filter(com.agent.aiagent.domain.rag.model.ChatSource::projectSource).toList();
        if (!projectRagSources.isEmpty()) suppressAutoTitle();
    }

    public boolean usedProjectRag() { return !projectRagSources.isEmpty(); }

    public void suppressAutoTitle() {
        autoTitleSuppressed = true;
    }
}
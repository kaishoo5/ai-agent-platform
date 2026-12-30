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

    public void suppressAutoTitle() {
        autoTitleSuppressed = true;
    }
}
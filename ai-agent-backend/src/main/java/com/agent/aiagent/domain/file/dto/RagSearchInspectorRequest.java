package com.agent.aiagent.domain.file.dto;

import com.agent.aiagent.domain.file.service.RagSearchMode;
import jakarta.validation.constraints.*;

import java.util.List;

public record RagSearchInspectorRequest(
        @NotBlank @Size(max = 36) String roomId,
        @Size(max = 1000) List<@NotBlank @Size(max = 36) String> fileIds,
        @NotBlank @Size(max = 2000) String question,
        @Min(1) @Max(20) Integer topK,
        RagSearchMode mode,
        @Size(max = 1000) List<@NotBlank @Size(max = 36) String> projectFileIds
) {
    public RagSearchInspectorRequest(String roomId, List<String> fileIds, String question, Integer topK, RagSearchMode mode) {
        this(roomId, fileIds, question, topK, mode, List.of());
    }

    public RagSearchInspectorRequest {
        fileIds = fileIds == null ? List.of() : fileIds;
        projectFileIds = projectFileIds == null ? List.of() : projectFileIds;
    }
}

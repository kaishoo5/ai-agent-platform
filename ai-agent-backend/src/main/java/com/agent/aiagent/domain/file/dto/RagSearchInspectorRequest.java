package com.agent.aiagent.domain.file.dto;

import com.agent.aiagent.domain.file.service.RagSearchMode;
import jakarta.validation.constraints.*;

import java.util.List;

public record RagSearchInspectorRequest(
        @NotBlank @Size(max = 36) String roomId,
        @NotEmpty @Size(max = 1000) List<@NotBlank @Size(max = 36) String> fileIds,
        @NotBlank @Size(max = 2000) String question,
        @Min(1) @Max(20) Integer topK,
        RagSearchMode mode
) {
}

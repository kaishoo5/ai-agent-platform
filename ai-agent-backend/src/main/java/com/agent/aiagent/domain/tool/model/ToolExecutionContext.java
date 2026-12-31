package com.agent.aiagent.domain.tool.model;

import java.util.List;

public record ToolExecutionContext(
        String roomId,
        List<String> fileIds,
        String videoStylePresetId,
        ProjectScope projectScope,
        com.agent.aiagent.domain.memory.service.ProjectMemorySnapshot memorySnapshot,
        String originalQuestion,
        com.agent.aiagent.domain.chat.service.ContextToolPolicy routingPolicy
) {

    public ToolExecutionContext {
        fileIds =
                fileIds == null
                        ? List.of()
                        : List.copyOf(fileIds);
    }

    public String searchScope(String requested) {
        return routingPolicy == null
                ? com.agent.aiagent.domain.rag.service.ProjectRagAccess.scope(requested,
                        projectScope == null ? originalQuestion : projectScope.question())
                : routingPolicy.resolveSearchScope(requested);
    }

    public record ProjectScope(String projectId, boolean enabled, boolean consent, String modelId, String question,
                               java.util.concurrent.atomic.AtomicBoolean lookupClaim) {
        public ProjectScope(String projectId, boolean enabled, boolean consent, String modelId, String question) {
            this(projectId, enabled, consent, modelId, question, new java.util.concurrent.atomic.AtomicBoolean());
        }
    }

    public ToolExecutionContext(String roomId, List<String> fileIds, String videoStylePresetId, ProjectScope projectScope,
                                com.agent.aiagent.domain.memory.service.ProjectMemorySnapshot memorySnapshot, String originalQuestion) {
        this(roomId, fileIds, videoStylePresetId, projectScope, memorySnapshot, originalQuestion, null);
    }

    public ToolExecutionContext(String roomId, List<String> fileIds, String videoStylePresetId, ProjectScope projectScope) {
        this(roomId, fileIds, videoStylePresetId, projectScope, null, null);
    }

    public ToolExecutionContext(String roomId, List<String> fileIds, String videoStylePresetId) {
        this(roomId, fileIds, videoStylePresetId, null);
    }

    public ToolExecutionContext(String roomId, List<String> fileIds) {
        this(roomId, fileIds, null);
    }

    public static ToolExecutionContext empty() {
        return new ToolExecutionContext(
                null,
                List.of()
        );
    }
}
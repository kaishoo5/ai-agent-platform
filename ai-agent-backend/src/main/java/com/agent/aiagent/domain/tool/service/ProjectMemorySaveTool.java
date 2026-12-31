package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.domain.memory.service.ProjectMemoryService;
import com.agent.aiagent.domain.tool.model.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class ProjectMemorySaveTool implements AgentTool {
    public static final String NAME = "project_memory_save";
    private final ProjectMemoryService memories;

    @Override public ToolSpecification getSpecification() {
        return new ToolSpecification(NAME, "현재 프로젝트의 명시적 기억 저장 요청을 서버 검증 후 처리합니다. 다른 프로젝트 지정 불가.",
                Map.of("category", new ToolParameter("string", "기억 카테고리", true),
                        "topic", new ToolParameter("string", "기억 주제", true)));
    }

    @Override public ToolResult execute(Map<String, Object> arguments) {
        return ToolResult.failure("현재 프로젝트 및 명시적 사용자 요청을 확인할 수 없습니다.");
    }

    @Override public ToolResult execute(Map<String, Object> arguments, ToolExecutionContext context) {
        if (context == null || context.memorySnapshot() == null || !context.memorySnapshot().roomId().equals(context.roomId()))
            return ToolResult.failure("현재 프로젝트를 확인할 수 없습니다.");
        try {
            var result = memories.explicit(context.memorySnapshot(), context.originalQuestion(),
                    String.valueOf(arguments.getOrDefault("category", "OTHER")), String.valueOf(arguments.getOrDefault("topic", "")));
            return ToolResult.success(result.duplicate() ? "동일한 프로젝트 기억이 이미 저장되어 있습니다."
                    : "프로젝트 기억에 저장했습니다.");
        } catch (ResponseStatusException ex) {
            return ToolResult.failure(ex.getReason());
        } catch (RuntimeException ex) {
            return ToolResult.failure("프로젝트 기억 저장에 실패했습니다.");
        }
    }
}

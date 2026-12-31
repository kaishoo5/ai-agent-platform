package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.domain.tool.model.ToolExecutionContext;
import com.agent.aiagent.domain.tool.model.ToolExecutionRequest;
import com.agent.aiagent.domain.tool.model.ToolResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class ToolExecutor {

    private final ToolRegistry toolRegistry;

    public ToolResult execute(
            ToolExecutionRequest request
    ) {
        if (request == null) {
            return ToolResult.failure(
                    "Tool 실행 요청이 없습니다."
            );
        }

        String toolName =
                request.toolName();

        if (
                toolName == null
                        || toolName.isBlank()
        ) {
            return ToolResult.failure(
                    "Tool 이름이 없습니다."
            );
        }

        Optional<AgentTool> optionalTool =
                toolRegistry.find(
                        toolName
                );

        if (optionalTool.isEmpty()) {
            log.warn(
                    "등록되지 않은 Tool 실행 요청입니다. toolName={}",
                    toolName
            );

            return ToolResult.failure(
                    "등록되지 않은 Tool입니다: "
                            + toolName
            );
        }

        Map<String, Object> arguments =
                request.arguments() == null
                        ? Map.of()
                        : request.arguments();

        ToolExecutionContext context =
                request.context() == null
                        ? ToolExecutionContext.empty()
                        : request.context();

        long started = System.nanoTime();
        try {
            log.debug("Tool 실행 시작. toolName={}", toolName);

            ToolResult result =
                    optionalTool
                            .get()
                            .execute(
                                    arguments,
                                    context
                            );

            if (result == null) result = ToolResult.failure(ToolResult.FailureReason.TOOL_EXECUTION_ERROR, "도구 응답이 없습니다.");
            logResult(toolName, arguments, context, result, started);
            return result;
        } catch (Exception exception) {
            ToolResult result = ToolResult.failure(ToolResult.FailureReason.TOOL_EXECUTION_ERROR,
                    "Tool 실행 중 오류가 발생했습니다.");
            logResult(toolName, arguments, context, result, started);
            return result;
        }
    }

    // Only trusted reason-code messages are logged; tool content/arguments/exceptions can contain secrets.
    private void logResult(String toolName, Map<String, Object> arguments, ToolExecutionContext context,
                           ToolResult result, long started) {
        long durationMs = (System.nanoTime() - started) / 1_000_000;
        if (result.success()) {
            log.info("Tool 실행 완료. toolName={}, success=true, durationMs={}", toolName, durationMs);
            return;
        }
        var project = context.projectScope();
        String scope = "attachment_search".equals(toolName)
                ? com.agent.aiagent.domain.rag.service.ProjectRagAccess.scope(
                        java.util.Objects.toString(arguments.get("scope"), "ALL"), project == null ? context.originalQuestion() : project.question())
                : "-";
        log.warn("Tool 실행 실패. toolName={}, reasonCode={}, message={}, roomId={}, projectId={}, scope={}, durationMs={}",
                toolName, result.failureReason(), result.failureReason().safeMessage(), context.roomId(),
                project == null ? null : project.projectId(), scope, durationMs);
    }
}
package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.domain.tool.model.ToolExecutionContext;
import com.agent.aiagent.domain.tool.model.ToolExecutionRequest;
import com.agent.aiagent.domain.tool.model.ToolResult;
import com.agent.aiagent.domain.chat.service.ContextToolPolicy;
import com.agent.aiagent.infra.filesystem.FileSystemProperties;
import com.agent.aiagent.infra.filesystem.LocalFileSafety;
import java.nio.file.Path;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
public class ToolExecutor {

    private final ToolRegistry toolRegistry;
    private final FileSystemProperties fileSystem;

    public ToolExecutor(ToolRegistry toolRegistry) {
        this(toolRegistry, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public ToolExecutor(ToolRegistry toolRegistry, FileSystemProperties fileSystem) {
        this.toolRegistry = toolRegistry;
        this.fileSystem = fileSystem;
    }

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
                    "등록되지 않은 Tool 실행 요청입니다."
            );

            return ToolResult.failure(
                    "등록되지 않은 Tool입니다."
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

        var routing = context.routingPolicy();
        boolean local = ContextToolPolicy.LOCAL_READ.contains(toolName) || ContextToolPolicy.LOCAL_WRITE.contains(toolName);
        if ((routing != null && !routing.allowsExecution(toolName))
                || (routing == null && (local || "web_search".equals(toolName)))) {
            return blocked(toolName, context, "NOT_ALLOWED_FOR_CONTEXT");
        }
        if (routing != null) arguments = routing.constrainedArguments(toolName, arguments);
        if (routing != null && "attachment_search".equals(toolName)) {
            String scope = com.agent.aiagent.domain.rag.service.ProjectRagAccess.scope(
                    java.util.Objects.toString(arguments.get("scope"), "ALL"), routing.question());
            if (!routing.searchAllowed(scope) || "PROJECT".equals(scope) && !routing.projectFile()
                    || "ROOM".equals(scope) && !routing.roomFile()
                    || "ALL".equals(scope) && !(routing.projectFile() && routing.roomFile())) {
                return blocked(toolName, context, "SEARCH_SCOPE_DENIED");
            }
        }
        if (local && !localPathAllowed(toolName, context, arguments)) {
            return blocked(toolName, context, "LOCAL_PATH_OR_SECRET_DENIED");
        }
        if (routing != null && ContextToolPolicy.SOURCE_TOOLS.contains(toolName)
                && (!routing.sourceAnalysis() || context.fileIds().isEmpty())) {
            return blocked(toolName, context, "NO_CODE_ATTACHMENT");
        }
        if (routing != null && "attachment_read_source".equals(toolName)) {
            try {
                if (LocalFileSafety.sensitiveName(Path.of(java.util.Objects.toString(arguments.get("sourcePath"), "")))) {
                    return blocked(toolName, context, "SENSITIVE_ATTACHMENT_SOURCE");
                }
            } catch (RuntimeException ex) {
                return blocked(toolName, context, "INVALID_SOURCE_PATH");
            }
        }
        long started = System.nanoTime();
        try {
            if (routing != null) routing.toolCalled();
            log.debug("Tool 실행 시작. toolName={}", toolName);

            ToolResult result =
                    optionalTool
                            .get()
                            .execute(
                                    arguments,
                                    context
                            );

            if (result != null && (local || "attachment_read_source".equals(toolName))
                    && LocalFileSafety.containsSecret(result.content())) {
                result = ToolResult.failure("민감 자격증명 또는 설정 원문은 모델에 전달할 수 없습니다.");
            }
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

    private boolean localPathAllowed(String name, ToolExecutionContext context, Map<String, Object> arguments) {
        var routing = context.routingPolicy();
        if (routing == null || fileSystem == null || !routing.localRead()
                || ContextToolPolicy.LOCAL_WRITE.contains(name) && !routing.localWrite()) return false;
        try {
            Path root = Path.of(fileSystem.getRootDirectory()).toAbsolutePath().normalize();
            Path path = root.resolve(java.util.Objects.toString(arguments.get("path"), "")).normalize();
            boolean config = "read_file".equals(name) && LocalFileSafety.redactedConfig(path)
                    && LocalFileSafety.explicitlyNamed(routing.question(), path);
            if (!LocalFileSafety.permits(root, path, config)) return false;
            return arguments.values().stream().filter(String.class::isInstance).map(String.class::cast)
                    .noneMatch(LocalFileSafety::containsSecret);
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private ToolResult blocked(String name, ToolExecutionContext context, String reason) {
        log.warn("Tool blocked. toolName={}, reason={}, roomId={}, projectId={}", name, reason, context.roomId(),
                context.projectScope() == null ? null : context.projectScope().projectId());
        return ToolResult.failure("현재 요청에서 해당 도구 또는 파일에 접근할 수 없습니다.");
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
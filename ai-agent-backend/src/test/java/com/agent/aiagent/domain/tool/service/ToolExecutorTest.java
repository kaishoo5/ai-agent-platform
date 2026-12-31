package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.domain.tool.model.ToolExecutionRequest;
import com.agent.aiagent.domain.tool.model.ToolResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import com.agent.aiagent.domain.tool.model.ToolExecutionContext;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class ToolExecutorTest {

    private ToolExecutor toolExecutor;

    @BeforeEach
    void setUp() {
        ToolRegistry toolRegistry =
                new ToolRegistry(
                        List.of(
                                new CurrentTimeTool()
                        )
                );

        toolExecutor =
                new ToolExecutor(
                        toolRegistry
                );
    }

    @Test
    void 현재_시간_Tool을_실행한다() {
        ToolExecutionRequest request =
                new ToolExecutionRequest(
                        "current_time",
                        Map.of(
                                "zoneId",
                                "Asia/Seoul"
                        )
                );

        ToolResult result =
                toolExecutor.execute(
                        request
                );

        assertThat(result.success())
                .isTrue();

        assertThat(result.content())
                .contains("KST");
    }

    @Test
    void 등록되지_않은_Tool은_실패한다() {
        ToolExecutionRequest request =
                new ToolExecutionRequest(
                        "unknown_tool",
                        Map.of()
                );

        ToolResult result =
                toolExecutor.execute(
                        request
                );

        assertThat(result.success())
                .isFalse();

        assertThat(result.content())
                .contains("등록되지 않은 Tool");
    }

    @Test
    void Tool_이름이_없으면_실패한다() {
        ToolExecutionRequest request =
                new ToolExecutionRequest(
                        null,
                        Map.of()
                );

        ToolResult result =
                toolExecutor.execute(
                        request
                );

        assertThat(result.success())
                .isFalse();

        assertThat(result.content())
                .contains("Tool 이름이 없습니다");
    }

    @Test
    void searchFailureLogsOnlyTrustedReasonAndContext(CapturedOutput output) {
        var search = mock(AgentTool.class);
        when(search.getName()).thenReturn("attachment_search");
        when(search.execute(anyMap(), any(ToolExecutionContext.class)))
                .thenReturn(ToolResult.failure(ToolResult.FailureReason.EXTERNAL_CONSENT_REQUIRED,
                        "PRIVATE_FILE_CONTENT"))
                .thenThrow(new IllegalStateException("SECRET_EXCEPTION"));
        var executor = new ToolExecutor(new ToolRegistry(List.of(search)));
        var ctx = new ToolExecutionContext("room-fixture", List.of(), null,
                new ToolExecutionContext.ProjectScope("project-fixture", true, false, "gemini:fixture", "PRIVATE_QUESTION"));
        var request = new ToolExecutionRequest("attachment_search", Map.of("scope", "PROJECT", "query", "PRIVATE_QUERY"), ctx);
        assertThat(executor.execute(request).failureReason()).isEqualTo(ToolResult.FailureReason.EXTERNAL_CONSENT_REQUIRED);
        assertThat(executor.execute(request).failureReason()).isEqualTo(ToolResult.FailureReason.TOOL_EXECUTION_ERROR);
        assertThat(output.getAll()).contains("toolName=attachment_search", "reasonCode=EXTERNAL_CONSENT_REQUIRED",
                "reasonCode=TOOL_EXECUTION_ERROR", "roomId=room-fixture", "projectId=project-fixture", "scope=PROJECT", "durationMs=")
                .doesNotContain("PRIVATE_FILE_CONTENT", "PRIVATE_QUESTION", "PRIVATE_QUERY", "SECRET_EXCEPTION");
    }

    @Test
    void arguments가_null이면_빈_Map으로_실행한다() {
        ToolExecutionRequest request =
                new ToolExecutionRequest(
                        "current_time",
                        null
                );

        ToolResult result =
                toolExecutor.execute(
                        request
                );

        assertThat(result.success())
                .isTrue();

        assertThat(result.content())
                .contains("KST");
    }
}
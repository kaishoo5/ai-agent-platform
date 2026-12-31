package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;
import com.agent.aiagent.domain.chat.service.*;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.memory.service.AgentMemoryService;
import com.agent.aiagent.domain.tool.model.ToolExecutionContext;
import com.agent.aiagent.domain.tool.model.ToolResult;
import com.agent.aiagent.domain.video.repository.*;
import com.agent.aiagent.domain.video.service.VideoSummaryFileService;
import com.agent.aiagent.provider.chat.*;
import com.agent.aiagent.settings.service.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

import static com.agent.aiagent.domain.tool.model.ToolResult.FailureReason.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class AttachmentSearchFailureRoutingTest {
    private final ChatModelProvider provider = mock(ChatModelProvider.class);
    private final ChatPersistenceService persistence = mock(ChatPersistenceService.class);
    private final ChatAutoTitleService titles = mock(ChatAutoTitleService.class);
    private final ToolCallProcessor processor = mock(ToolCallProcessor.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final ChatStreamingExecutor streaming = new ChatStreamingExecutor(provider, persistence,
            mock(AgentMemoryService.class), mock(ChatFileRepository.class), mapper, titles);
    private final ToolCallingExecutor executor = new ToolCallingExecutor(provider, processor,
            new ChatModelRequestBuilder(), streaming, mock(VideoSummaryFileService.class), mock(ModelSettingsService.class),
            mock(VideoEditProjectRepository.class), mock(VideoEditVersionRepository.class), mock(VideoStylePresetService.class));

    private ChatRequest request() {
        return mapper.readValue("""
                {"roomId":"room","messages":[{"role":"user","content":"등록된 문서에서 환불 정책을 찾아줘"}]}
                """, ChatRequest.class);
    }

    private ChatModelToolCall search(String query, String scope) {
        return new ChatModelToolCall("attachment_search", Map.of("query", query, "scope", scope));
    }

    private ChatModelResponse call(ChatModelToolCall call) {
        return new ChatModelResponse("", true, List.of(call));
    }

    private void execute(ChatRequest request) {
        var first = new ChatModelRequest(ChatModelType.TEXT,
                List.of(new ChatModelMessage("user", request.getMessages().getFirst().getContent())),
                List.of(new ChatModelTool("attachment_search", "", Map.of()))).withSelectedModelId("ollama:fixture");
        executor.execute(mock(SseEmitter.class), request, first, List.of(), List.of(), null);
    }

    @ParameterizedTest
    @EnumSource(value = ToolResult.FailureReason.class, names = {"PROJECT_ACCESS_DENIED", "PROJECT_RAG_DISABLED",
            "EXTERNAL_CONSENT_REQUIRED", "NO_ANALYZED_FILES"})
    void terminalFailureCannotBeRetriedWithChangedQueryOrEquivalentScope(ToolResult.FailureReason reason) {
        var request = request();
        request.setProjectRagSnapshot("project", true, true);
        var first = search("환불 정책", "PROJECT");
        var second = search("환불 조건", "ALL");
        when(provider.chatOnce(any())).thenReturn(call(first), call(second), call(second));
        when(processor.execute(anyList(), any(ToolExecutionContext.class)))
                .thenReturn(List.of(ToolResult.failure(reason, reason.safeMessage())));
        execute(request);
        verify(processor, times(1)).execute(eq(List.of(first)), any(ToolExecutionContext.class));
        verify(provider, times(2)).chatOnce(any());
        verify(titles).afterReply(request, reason.safeMessage());
        assertThat(request.isAutoTitleSuppressed()).isFalse();
        assertThat(request.isMemoryExtractionSuppressed()).isTrue();
    }

    @Test
    void noResultsThenNormalAnswerStillSchedulesTitle() {
        var request = request();
        when(provider.chatOnce(any())).thenReturn(call(search("환불 정책", "ALL")),
                new ChatModelResponse("관련 자료가 없습니다.", true, List.of()));
        when(processor.execute(anyList(), any(ToolExecutionContext.class)))
                .thenReturn(List.of(ToolResult.failure(NO_SEARCH_RESULTS, "관련 자료가 없습니다.")));
        execute(request);
        verify(titles).afterReply(request, "관련 자료가 없습니다.");
        verify(processor, times(1)).execute(anyList(), any(ToolExecutionContext.class));
    }

    @Test
    void substantiallyDifferentQueryCanRecoverAndTitleIsGenerated() {
        var request = request();
        var first = search("환불 정책", "ALL");
        var changed = search("결제 취소 기한", "ALL");
        when(provider.chatOnce(any())).thenReturn(call(first), call(changed),
                new ChatModelResponse("결제 취소 기한은 일주일입니다.", true, List.of()));
        when(processor.execute(eq(List.of(first)), any(ToolExecutionContext.class)))
                .thenReturn(List.of(ToolResult.failure(NO_SEARCH_RESULTS, "검색 결과 없음")));
        when(processor.execute(eq(List.of(changed)), any(ToolExecutionContext.class)))
                .thenReturn(List.of(ToolResult.success("취소 기한은 일주일")));
        execute(request);
        verify(processor, times(2)).execute(anyList(), any(ToolExecutionContext.class));
        verify(titles).afterReply(request, "결제 취소 기한은 일주일입니다.");
    }

    @Test
    void cosmeticQueryChangesDoNotRepeatFailedSearch() {
        var request = request();
        var first = search("REFUND Policy", "ALL");
        var next = search(" refund   policy ", "PROJECT");
        when(provider.chatOnce(any())).thenReturn(call(first), call(next));
        when(processor.execute(anyList(), any(ToolExecutionContext.class)))
                .thenReturn(List.of(ToolResult.failure(NO_SEARCH_RESULTS, "검색 결과 없음")));
        execute(request);
        verify(processor, times(1)).execute(anyList(), any(ToolExecutionContext.class));
        verify(provider, times(2)).chatOnce(any());
        verify(titles).afterReply(request, "검색 결과 없음");
    }

    @Test
    void abnormalFinalModelResponseAfterToolFailureDoesNotCreateTitle() {
        var request = request();
        when(provider.chatOnce(any())).thenReturn(call(search("환불 정책", "ALL")),
                new ChatModelResponse("일부 답변", true, List.of(), false));
        when(processor.execute(anyList(), any(ToolExecutionContext.class)))
                .thenReturn(List.of(ToolResult.failure(NO_SEARCH_RESULTS, "검색 결과 없음")));
        execute(request);
        verifyNoInteractions(titles);
        assertThat(request.isAutoTitleSuppressed()).isTrue();
    }
}

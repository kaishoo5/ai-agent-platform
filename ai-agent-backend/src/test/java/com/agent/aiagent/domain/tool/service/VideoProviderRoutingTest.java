package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;
import com.agent.aiagent.domain.chat.dto.ChatMessageRequest;
import com.agent.aiagent.domain.chat.service.ChatStreamingExecutor;
import com.agent.aiagent.domain.tool.model.ToolExecutionContext;
import com.agent.aiagent.domain.tool.model.ToolResult;
import com.agent.aiagent.domain.video.repository.VideoEditProjectRepository;
import com.agent.aiagent.domain.video.repository.VideoEditVersionRepository;
import com.agent.aiagent.domain.video.service.VideoSummaryFileService;
import com.agent.aiagent.infra.provider.gemini.GeminiChatModelProvider;
import com.agent.aiagent.infra.provider.ollama.OllamaChatModelProvider;
import com.agent.aiagent.infra.provider.router.RoutingChatModelProvider;
import com.agent.aiagent.provider.chat.*;
import com.agent.aiagent.settings.service.ModelSettingsService;
import com.agent.aiagent.settings.service.VideoStylePresetService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class VideoProviderRoutingTest {

    @ParameterizedTest
    @EnumSource(ModelProviderType.class)
    void provider별_실제_라우터는_한_번의_호출로_유효한_생성만_전달한다(ModelProviderType type) {
        OllamaChatModelProvider ollama = mock(OllamaChatModelProvider.class);
        GeminiChatModelProvider gemini = mock(GeminiChatModelProvider.class);
        ModelSettingsService models = mock(ModelSettingsService.class);
        boolean isGemini = type == ModelProviderType.GEMINI;
        when(models.getTextModel()).thenReturn(isGemini ? "gemini:test" : "ollama:test");
        RoutingChatModelProvider routing = new RoutingChatModelProvider(ollama, gemini, models);
        ChatModelProvider active = isGemini ? gemini : ollama;
        ChatModelProvider inactive = isGemini ? ollama : gemini;
        ToolCallProcessor processor = mock(ToolCallProcessor.class);
        ChatStreamingExecutor streaming = mock(ChatStreamingExecutor.class);
        ToolCallingExecutor executor = new ToolCallingExecutor(
                routing, processor, mock(ChatModelRequestBuilder.class), streaming,
                mock(VideoSummaryFileService.class), models, mock(VideoEditProjectRepository.class),
                mock(VideoEditVersionRepository.class), mock(VideoStylePresetService.class));

        ChatModelToolCall proposed = new ChatModelToolCall("video_shorts_generate",
                Map.of("fileId", "video", "durationSeconds", 30, "count", 1),
                isGemini ? "mock-thought-signature" : null);
        when(active.chatOnce(any())).thenReturn(new ChatModelResponse("", true, List.of(proposed)));
        when(processor.execute(eq(List.of(proposed)), any(ToolExecutionContext.class)))
                .thenReturn(List.of(ToolResult.failure("mock, no encoding")));

        ChatModelRequest modelRequest = new ChatModelRequest(ChatModelType.TEXT, List.of(),
                List.of(new ChatModelTool("video_shorts_generate", "shorts", Map.of())));
        for (String question : List.of("쇼츠 30초짜리로 만들어줘", "쇼츠용 썸네일 만들어줘")) {
            ChatMessageRequest message = new ChatMessageRequest();
            message.setRole("user");
            message.setContent(question);
            ChatRequest request = mock(ChatRequest.class);
            when(request.getMessages()).thenReturn(List.of(message));
            when(request.getRoomId()).thenReturn("room");
            when(request.getVideoStylePresetId()).thenReturn("selected-id");
            executor.execute(new SseEmitter(), request, modelRequest, List.of(), List.of("video"), null);
        }
        verify(active, times(2)).chatOnce(any());
        verifyNoInteractions(inactive);
        verify(processor).execute(eq(List.of(proposed)),
                eq(new ToolExecutionContext("room", List.of("video"), "selected-id")));
        verifyNoMoreInteractions(processor);
    }
}

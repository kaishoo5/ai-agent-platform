package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.memory.service.AgentMemoryService;
import com.agent.aiagent.provider.chat.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Flux;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.List;

import static org.mockito.Mockito.*;

class ChatAutoTitleCompletionTest {

    private final ChatModelProvider provider = mock(ChatModelProvider.class);
    private final ChatAutoTitleService titles = mock(ChatAutoTitleService.class);
    private final ChatRequest request = mock(ChatRequest.class);
    private final ChatModelRequest model = new ChatModelRequest(ChatModelType.TEXT, List.of(), List.of());
    private final ChatStreamingExecutor streaming = new ChatStreamingExecutor(
            provider, mock(ChatPersistenceService.class), mock(AgentMemoryService.class),
            mock(ChatFileRepository.class), new ObjectMapper(), titles);

    @Test
    void completedStreamingAndNonStreamingAnswersScheduleAfterSseCompletion() {
        when(request.getRoomId()).thenReturn("room");
        when(provider.chat(model)).thenReturn(Flux.just(new ChatModelResponse("답변", true, List.of())));
        SseEmitter emitter = mock(SseEmitter.class);
        streaming.execute(emitter, request, model, List.of(), List.of());
        var order = inOrder(emitter, titles);
        order.verify(emitter).complete();
        order.verify(titles).afterReply(request, "답변");

        SseEmitter second = mock(SseEmitter.class);
        streaming.executeCompletedResponse(second, request, "도구 응답", List.of(), List.of());
        var secondOrder = inOrder(second, titles);
        secondOrder.verify(second).complete();
        secondOrder.verify(titles).afterReply(request, "도구 응답");
    }

    @Test
    void streamingFailureDoesNotSchedule() {
        when(provider.chat(model)).thenReturn(Flux.error(new IllegalStateException("mock failure")));
        streaming.execute(mock(SseEmitter.class), request, model, List.of(), List.of());
        verifyNoInteractions(titles);
    }

    @Test
    void disconnectedClientDoesNotSchedule() throws IOException {
        SseEmitter emitter = mock(SseEmitter.class);
        doThrow(new IOException("cancelled")).when(emitter).send(any(SseEmitter.SseEventBuilder.class));
        when(provider.chat(model)).thenReturn(Flux.just(new ChatModelResponse("답변", true, List.of())));
        streaming.execute(emitter, request, model, List.of(), List.of());
        verifyNoInteractions(titles);
    }
}

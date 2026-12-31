package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;
import com.agent.aiagent.domain.chat.model.ChatExecutionContext;
import com.agent.aiagent.domain.tool.service.ToolCallingExecutor;
import com.agent.aiagent.provider.chat.*;
import com.agent.aiagent.settings.service.ChatPersonaService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ChatRoomModelOrchestratorTest {

    @ParameterizedTest
    @EnumSource(ChatModelType.class)
    void regenerateUsesAdmittedServerModelAndPersonaWithoutChangingInternalContext(ChatModelType type) {
        var mapper = new ObjectMapper();
        var summary = mock(ConversationSummaryService.class);
        var persistence = mock(ChatPersistenceService.class);
        var factory = mock(ChatModelRequestFactory.class);
        var executor = mock(ToolCallingExecutor.class);
        var streaming = mock(ChatStreamingExecutor.class);
        var rooms = mock(ChatPersonaService.class);
        var lease = mock(ChatPersonaService.Lease.class);
        var emitter = mock(SseEmitter.class);
        when(rooms.begin("room")).thenReturn(lease);
        when(lease.instructions()).thenReturn("saved persona");
        when(lease.projectInstructions()).thenReturn("saved project");
        when(lease.modelId(ChatModelType.TEXT)).thenReturn("ollama:snapshot-text");
        when(lease.modelId(ChatModelType.VISION)).thenReturn("gemini:snapshot-vision");
        when(streaming.createEmitter()).thenReturn(emitter);
        ChatRequest request = mapper.readValue("""
                {"roomId":"room","messages":[{"role":"user","content":"question"}],"regenerate":true}
                """, ChatRequest.class);
        var raw = new ChatModelRequest(type, List.of(new ChatModelMessage("user", "question")), List.of());
        when(factory.createContext(eq(request), any())).thenReturn(new ChatExecutionContext(raw, List.of(), List.of()));
        List<Runnable> queue = new ArrayList<>();
        var orchestrator = new ChatOrchestrator(summary, persistence, factory, executor, streaming, mapper, queue::add, rooms);
        orchestrator.stream(request);
        verify(rooms).begin("room");
        verifyNoInteractions(summary, persistence, factory, executor);
        queue.getFirst().run();
        var capture = ArgumentCaptor.forClass(ChatModelRequest.class);
        verify(executor).execute(eq(emitter), eq(request), capture.capture(), eq(List.of()), eq(List.of()), any(), isNull());
        assertThat(capture.getValue().selectedModelId()).isEqualTo(type == ChatModelType.TEXT
                ? "ollama:snapshot-text" : "gemini:snapshot-vision");
        assertThat(capture.getValue().personaInstructions()).isEqualTo("saved persona");
        assertThat(capture.getValue().projectInstructions()).isEqualTo("saved project");
        assertThat(raw.projectInstructions()).isNull();
        assertThat(raw.selectedModelId()).isNull();
        verify(summary).refreshSummaryIfNeeded("room", true);
        verifyNoInteractions(persistence);
        var completed = ArgumentCaptor.forClass(Runnable.class);
        verify(emitter).onCompletion(completed.capture());
        completed.getValue().run();
        verify(lease).close();
    }
}

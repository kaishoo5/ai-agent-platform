package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;
import com.agent.aiagent.domain.chat.model.ChatExecutionContext;
import com.agent.aiagent.domain.tool.service.ToolCallingExecutor;
import com.agent.aiagent.provider.chat.ChatModelMessage;
import com.agent.aiagent.provider.chat.ChatModelRequest;
import com.agent.aiagent.provider.chat.ChatModelType;
import com.agent.aiagent.settings.service.ChatPersonaService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ChatPersonaOrchestratorTest {

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void admissionSnapshotsBeforeQueueAndKeepsInternalWorkAndOriginalQuestionSeparate(boolean regenerate) {
        var mapper = new ObjectMapper();
        var summary = mock(ConversationSummaryService.class);
        var persistence = mock(ChatPersistenceService.class);
        var factory = mock(ChatModelRequestFactory.class);
        var tools = mock(ToolCallingExecutor.class);
        var streaming = mock(ChatStreamingExecutor.class);
        var roles = mock(ChatPersonaService.class);
        var lease = mock(ChatPersonaService.Lease.class);
        var emitter = mock(SseEmitter.class);
        when(roles.begin("room")).thenReturn(lease);
        when(lease.instructions()).thenReturn("SAVED_ROLE_ONLY");
        when(streaming.createEmitter()).thenReturn(emitter);
        ChatRequest request = mapper.readValue("""
                {"roomId":"room","messages":[{"role":"user","content":"question"}],"regenerate":%s}
                """.formatted(regenerate), ChatRequest.class);
        var raw = new ChatModelRequest(ChatModelType.TEXT, List.of(new ChatModelMessage("user", "question")), List.of());
        when(factory.createContext(eq(request), any())).thenReturn(new ChatExecutionContext(raw, List.of(), List.of()));
        List<Runnable> queue = new ArrayList<>();
        var orchestrator = new ChatOrchestrator(summary, persistence, factory, tools, streaming, mapper, queue::add, roles);

        assertThat(orchestrator.stream(request)).isSameAs(emitter);
        verify(roles).begin("room");
        verifyNoInteractions(summary, persistence, factory, tools);
        assertThat(queue).hasSize(1);
        queue.getFirst().run();

        verify(summary).refreshSummaryIfNeeded("room", regenerate);
        if (regenerate) verifyNoInteractions(persistence);
        else verify(persistence).saveUserMessage("room", "question");
        var capture = ArgumentCaptor.forClass(ChatModelRequest.class);
        verify(tools).execute(eq(emitter), eq(request), capture.capture(), eq(List.of()), eq(List.of()), any(), isNull());
        assertThat(capture.getValue().personaInstructions()).isEqualTo("SAVED_ROLE_ONLY");
        assertThat(capture.getValue().messages()).isEqualTo(raw.messages());
        assertThat(raw.personaInstructions()).isNull();
        verify(lease, never()).close();

        var completed = ArgumentCaptor.forClass(Runnable.class);
        verify(emitter).onCompletion(completed.capture());
        completed.getValue().run();
        verify(lease).close();
    }
}

package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;
import com.agent.aiagent.domain.chat.model.ChatExecutionContext;
import com.agent.aiagent.domain.memory.service.ProjectMemorySnapshot;
import com.agent.aiagent.domain.tool.service.ToolCallingExecutor;
import com.agent.aiagent.provider.chat.ChatModelMessage;
import com.agent.aiagent.provider.chat.ChatModelRequest;
import com.agent.aiagent.provider.chat.ChatModelType;
import com.agent.aiagent.settings.service.ChatPersonaService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.mockito.Mockito.*;

class ProjectMemoryRoutingTest {
    @ParameterizedTest
    @ValueSource(strings = {
            "이 파일을 저장해줘", "영상을 저장해줘", "설정을 저장해줘",
            "프리셋을 저장해줘", "결과를 저장해줘",
            "Java 25로 확정했어. 기억하지 마", "Java 25로 확정했어. 저장하지 마",
            "이 내용은 기억하지 말아줘", "메모리에 저장하지마",
            "이번 대화는 기억 안 했으면 좋겠어", "Don't remember this"
    })
    void nonMemoryRequestsFollowExistingAgentPath(String question) {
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
        when(lease.projectMemory()).thenReturn(new ProjectMemorySnapshot("room", "project", 0, 0, true, true, true));
        when(lease.modelId(ChatModelType.TEXT)).thenReturn("ollama:fixture");
        when(streaming.createEmitter()).thenReturn(emitter);
        ChatRequest request = mapper.readValue("{\"roomId\":\"room\",\"messages\":[{\"role\":\"user\",\"content\":"
                + mapper.writeValueAsString(question) + "}]}", ChatRequest.class);
        var raw = new ChatModelRequest(ChatModelType.TEXT, List.of(new ChatModelMessage("user", question)), List.of());
        when(factory.createContext(eq(request), any())).thenReturn(new ChatExecutionContext(raw, List.of(), List.of()));

        var orchestrator = new ChatOrchestrator(summary, persistence, factory, tools, streaming, mapper, Runnable::run, roles);
        orchestrator.stream(request);

        verify(persistence).saveUserMessage("room", question);
        verify(factory).createContext(eq(request), any());
        verify(tools).execute(eq(emitter), eq(request), argThat(r -> r.messages().equals(raw.messages())),
                eq(List.of()), eq(List.of()), any(), isNull());
        verify(tools, never()).executeProjectMemorySave(any(), any(), anyString());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "이 프로젝트에서는 Java 25를 사용한다고 기억해줘.",
            "앞으로 이 프로젝트 코드는 들여쓰기 4칸으로 작성해줘."
    })
    void explicitMemoryRequestsStillUseDirectSave(String question) {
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
        when(lease.projectMemory()).thenReturn(new ProjectMemorySnapshot("room", "project", 0, 0, true, false, false));
        when(streaming.createEmitter()).thenReturn(emitter);
        ChatRequest request = mapper.readValue("{\"roomId\":\"room\",\"messages\":[{\"role\":\"user\",\"content\":"
                + mapper.writeValueAsString(question) + "}]}", ChatRequest.class);

        var orchestrator = new ChatOrchestrator(summary, persistence, factory, tools, streaming, mapper, Runnable::run, roles);
        orchestrator.stream(request);

        verify(persistence).saveUserMessage("room", question);
        verify(tools).executeProjectMemorySave(emitter, request, question);
        verifyNoInteractions(factory, summary);
        verifyNoMoreInteractions(tools);
    }
}

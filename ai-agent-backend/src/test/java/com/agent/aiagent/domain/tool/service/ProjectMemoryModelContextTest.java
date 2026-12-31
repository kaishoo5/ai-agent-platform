package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;
import com.agent.aiagent.domain.chat.service.*;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.memory.service.*;
import com.agent.aiagent.domain.tool.model.ToolExecutionContext;
import com.agent.aiagent.domain.tool.model.ToolResult;
import com.agent.aiagent.domain.video.repository.*;
import com.agent.aiagent.domain.video.service.VideoSummaryFileService;
import com.agent.aiagent.provider.chat.*;
import com.agent.aiagent.settings.service.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Flux;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProjectMemoryModelContextTest {
    private final ChatModelProvider provider = mock(ChatModelProvider.class);
    private final ChatPersistenceService persistence = mock(ChatPersistenceService.class);
    private final AgentMemoryService global = mock(AgentMemoryService.class);
    private final ChatAutoTitleService titles = mock(ChatAutoTitleService.class);
    private final ToolCallProcessor processor = mock(ToolCallProcessor.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final ChatStreamingExecutor streaming = new ChatStreamingExecutor(provider, persistence, global,
            mock(ChatFileRepository.class), mapper, titles);
    private final ToolCallingExecutor executor = new ToolCallingExecutor(provider, processor, new ChatModelRequestBuilder(),
            streaming, mock(VideoSummaryFileService.class), mock(ModelSettingsService.class),
            mock(VideoEditProjectRepository.class), mock(VideoEditVersionRepository.class), mock(VideoStylePresetService.class));

    private ChatRequest request(String question) {
        ChatRequest request = mapper.readValue("{\"roomId\":\"room\",\"messages\":[{\"role\":\"user\",\"content\":"
                + mapper.writeValueAsString(question) + "}],\"projectMemorySnapshot\":{\"projectId\":\"fake\"}}", ChatRequest.class);
        assertThat(request.getProjectMemorySnapshot()).isNull();
        request.setProjectMemorySnapshot(new ProjectMemorySnapshot("room","project",0,0,true,false,true));
        return request;
    }

    @ParameterizedTest
    @ValueSource(strings = {"gemini:fixture","ollama:fixture"})
    void projectMemoryIsOnlyInFinalModelContextAndStoredAsIdNotBody(String modelId) {
        ChatRequest request = request("기술 스택 알려줘");
        request.selectProjectMemories(List.of(new ProjectMemoryService.Selection("memory","project","TECH_STACK","Java 버전","백엔드는 Java 25")));
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("preliminary",true,List.of()));
        when(provider.chat(any())).thenReturn(Flux.just(new ChatModelResponse("최종 답변",true,List.of())));
        var first = new ChatModelRequest(ChatModelType.TEXT, List.of(new ChatModelMessage("system","기존 정책"),
                new ChatModelMessage("system","[장기 메모리] 글로벌"),new ChatModelMessage("user","기술 스택 알려줘")),
                List.of(new ChatModelTool("web_search","",Map.of()))).withSelectedModelId(modelId)
                .withProjectInstructions("공통 지침").withPersonaInstructions("역할 지침");
        executor.execute(mock(SseEmitter.class), request, first, List.of(), List.of(), null);
        verify(provider).chatOnce(argThat(r -> r.messages().stream().noneMatch(m -> m.getContent().contains("백엔드는 Java 25"))));
        verify(provider).chat(argThat(r -> {
            List<ChatModelMessage> actual = r.messagesForProvider();
            List<String> text = actual.stream().map(ChatModelMessage::getContent).toList();
            return modelId.equals(r.selectedModelId()) && r.tools().isEmpty()
                    && text.get(0).contains("기존 정책") && text.get(1).contains("공통 지침") && text.get(2).contains("역할 지침")
                    && text.get(3).contains("글로벌") && text.get(4).contains("백엔드는 Java 25")
                    && "user".equals(actual.get(4).getRole()) && text.get(5).contains("기술 스택 알려줘");
        }));
        verify(persistence).saveAssistantMessage(eq("room"),eq("최종 답변"),isNull(),
                argThat(json -> json.contains("PROJECT_MEMORY") && json.contains("memoryId") && !json.contains("백엔드는 Java 25")));
        verifyNoInteractions(global,processor);
        verify(titles).afterReply(request, "최종 답변");
    }

    @Test
    void explicitSaveReturnsActualToolOutcomeWithoutCallingModel() {
        ChatRequest request = request("이 프로젝트에서는 Java 25를 사용한다고 기억해줘.");
        when(processor.execute(anyList(),any(ToolExecutionContext.class))).thenReturn(List.of(ToolResult.success("프로젝트 기억에 저장했습니다.")));
        executor.executeProjectMemorySave(mock(SseEmitter.class),request,"이 프로젝트에서는 Java 25를 사용한다고 기억해줘.");
        verify(processor).execute(argThat(calls -> calls.size()==1 && "project_memory_save".equals(calls.getFirst().name())),
                argThat(ctx -> ctx.memorySnapshot()!=null && ctx.memorySnapshot().projectId().equals("project")));
        verify(persistence).saveAssistantMessage(eq("room"),eq("프로젝트 기억에 저장했습니다."),isNull(),isNull());
        verifyNoInteractions(provider,global);
        verify(titles).afterReply(request, "프로젝트 기억에 저장했습니다.");
    }
}

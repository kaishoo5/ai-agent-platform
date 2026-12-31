package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;
import com.agent.aiagent.domain.chat.service.ChatAutoTitleService;
import com.agent.aiagent.domain.chat.service.ChatPersistenceService;
import com.agent.aiagent.domain.chat.service.ChatStreamingExecutor;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.memory.service.AgentMemoryService;
import com.agent.aiagent.domain.rag.model.ChatSource;
import com.agent.aiagent.domain.tool.model.ToolExecutionContext;
import com.agent.aiagent.domain.tool.model.ToolResult;
import com.agent.aiagent.domain.video.repository.VideoEditProjectRepository;
import com.agent.aiagent.domain.video.repository.VideoEditVersionRepository;
import com.agent.aiagent.domain.video.service.VideoSummaryFileService;
import com.agent.aiagent.provider.chat.*;
import com.agent.aiagent.settings.service.ModelSettingsService;
import com.agent.aiagent.settings.service.VideoStylePresetService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Flux;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProjectRagModelContextTest {
    @ParameterizedTest
    @ValueSource(strings = {"gemini:fixture", "ollama:fixture"})
    void projectEvidenceOnlyReachesFinalSnapshottedModelAndMixedSourcesAreStored(String modelId) throws Exception {
        ChatModelProvider model = mock(ChatModelProvider.class);
        ToolCallProcessor processor = mock(ToolCallProcessor.class);
        ChatPersistenceService persistence = mock(ChatPersistenceService.class);
        AgentMemoryService memory = mock(AgentMemoryService.class);
        ChatAutoTitleService titles = mock(ChatAutoTitleService.class);
        ObjectMapper mapper = new ObjectMapper();
        ChatStreamingExecutor streaming = new ChatStreamingExecutor(model, persistence, memory,
                mock(ChatFileRepository.class), mapper, titles);
        ToolCallingExecutor executor = new ToolCallingExecutor(model, processor, new ChatModelRequestBuilder(),
                streaming, mock(VideoSummaryFileService.class), mock(ModelSettingsService.class),
                mock(VideoEditProjectRepository.class), mock(VideoEditVersionRepository.class), mock(VideoStylePresetService.class));
        ChatRequest request = mapper.readValue("""
                {"roomId":"room","messages":[{"role":"user","content":"프로젝트 설계서와 웹 정보를 비교해줘"}],
                "ragProjectId":"forged","projectRagConsent":false}
                """, ChatRequest.class);
        assertThat(request.getRagProjectId()).isNull();
        request.setProjectRagSnapshot("project", true, true);
        var search = new ChatModelToolCall("attachment_search", Map.of("query", "설계서", "scope", "PROJECT"));
        var web = new ChatModelToolCall("web_search", Map.of("query", "공개 정보"));
        ChatSource source = ChatSource.project("project", "file", "설계서.txt", "txt", 0, null, null, "chunk");
        ChatSource website = ChatSource.web("https://example.com", "web", "public");
        when(model.chatOnce(any())).thenReturn(new ChatModelResponse("", true, List.of(web, search)));
        when(processor.execute(eq(List.of(web, search)), any(ToolExecutionContext.class))).thenReturn(List.of(
                ToolResult.success("공개 정보", Map.of(WebSearchSources.METADATA_KEY, List.of(website))),
                ToolResult.success("프로젝트 원문 비밀", Map.of("unifiedRag", true, "ragSources", List.of(source)))));
        when(model.chat(any())).thenReturn(Flux.just(new ChatModelResponse("최종 답변", true, List.of())));
        ChatModelRequest firstRequest = new ChatModelRequest(ChatModelType.TEXT,
                List.of(new ChatModelMessage("user", "프로젝트 설계서와 웹 정보를 비교해줘")),
                List.of(new ChatModelTool("attachment_search", "", Map.of()), new ChatModelTool("web_search", "", Map.of())))
                .withSelectedModelId(modelId);
        executor.execute(mock(SseEmitter.class), request, firstRequest, List.of(), List.of(), null);
        verify(model, times(1)).chatOnce(argThat(r -> r.messages().stream().noneMatch(m -> m.getContent() != null && m.getContent().contains("원문 비밀"))));
        verify(model, times(1)).chat(argThat(r -> modelId.equals(r.selectedModelId()) && r.tools().isEmpty()
                && r.messages().stream().anyMatch(m -> "user".equals(m.getRole()) && m.getContent().contains("프로젝트 원문 비밀"))
                && r.messages().stream().noneMatch(m -> "system".equals(m.getRole()) && m.getContent().contains("프로젝트 원문 비밀"))));
        verify(processor, times(1)).execute(anyList(), any(ToolExecutionContext.class));
        verify(persistence).saveAssistantMessage(eq("room"), eq("최종 답변"), isNull(),
                argThat(json -> json != null && json.contains("\"sourceScope\":\"PROJECT\"") && json.contains("https://example.com")));
        assertThat(request.usedProjectRag()).isTrue();
        assertThat(request.isAutoTitleSuppressed()).isFalse();
        assertThat(request.isMemoryExtractionSuppressed()).isTrue();
        verifyNoInteractions(memory);
        verify(titles).afterReply(request, "최종 답변");
    }
}

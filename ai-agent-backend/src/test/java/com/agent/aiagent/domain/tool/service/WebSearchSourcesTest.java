package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.domain.chat.dto.ChatMessageRequest;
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
import com.agent.aiagent.infra.tavily.TavilyClient;
import com.agent.aiagent.infra.tavily.dto.TavilySearchResponse;
import com.agent.aiagent.infra.tavily.dto.TavilySearchResult;
import com.agent.aiagent.provider.chat.*;
import com.agent.aiagent.settings.service.ModelSettingsService;
import com.agent.aiagent.settings.service.VideoStylePresetService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Flux;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WebSearchSourcesTest {

    private final TavilyClient tavily = mock(TavilyClient.class);
    private final WebSearchTool tool = new WebSearchTool(tavily, new WebSearchResultFilter());

    @Test
    void realSearchMetadataUsesSafeUrlsAndPreservesQueryAndPathCase() {
        List<TavilySearchResult> input = List.of(
                result("한글 제목", "https://Example.com/News?id=A", "<script>alert(1)</script>"),
                result("duplicate", "https://example.com:443/News?id=A", "duplicate"),
                result("한글 제목", "https://example.com/News?id=a", "different query"),
                result("한글 제목", "https://example.com/news?id=A", "different path"),
                result(null, "http://example.net/", null),
                result("bad", "javascript:alert(1)", "unsafe"),
                result("bad", "data:text/html,x", "unsafe"),
                result("bad", "https://user@example.com/", "unsafe"),
                result("bad", "//example.com/", "unsafe"),
                result("bad", "https://", "unsafe")
        );
        when(tavily.search("query", "basic", 10))
                .thenReturn(new TavilySearchResponse("query", input, 0, "mock"));

        ToolResult search = tool.execute(Map.of("query", "query", "maxResults", 10));
        assertThat(search.success()).isTrue();
        List<ChatSource> sources = new ArrayList<>();
        WebSearchSources.append(sources, search);
        WebSearchSources.append(sources, search);
        assertThat(sources).extracting(ChatSource::url).containsExactly(
                "https://Example.com/News?id=A", "https://example.com/News?id=a",
                "https://example.com/news?id=A", "http://example.net/");
        assertThat(sources.getFirst().snippet()).isEqualTo("<script>alert(1)</script>");
        assertThat(sources.getLast().title()).isNull();
        assertThat(sources.getLast().snippet()).isEmpty();
        assertThat(search.content()).contains("SOURCE_COUNT: 4", "https://example.com/News?id=a")
                .doesNotContain("javascript:", "data:text/html");
        verify(tavily).search("query", "basic", 10);
        verifyNoMoreInteractions(tavily);
    }

    @Test
    void ignoresFailedOrUnstructuredToolOutputAndPreservesFileIndices() {
        ChatSource file = new ChatSource("file", "doc.txt", "txt", 2, null, null, "chunk");
        List<ChatSource> sources = new ArrayList<>(List.of(file));
        ChatSource web = ChatSource.web("https://example.com/a?x=1", "Title", "Snippet");
        WebSearchSources.append(sources, ToolResult.failure("URL: https://example.com/fake"));
        WebSearchSources.append(sources, ToolResult.success("URL: https://example.com/unstructured"));
        WebSearchSources.append(sources, new ToolResult(false, "", Map.of(WebSearchSources.METADATA_KEY, List.of(web))));
        WebSearchSources.append(sources, ToolResult.success("", Map.of(WebSearchSources.METADATA_KEY, List.of(web))));
        assertThat(sources).containsExactly(file, web);
        assertThat(WebSearchSources.from(result("title", "https://example.com", "😀".repeat(1001))).snippet())
                .isEqualTo("😀".repeat(1000) + "…");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void multipleSearchRoundsPersistAndSendTheSameMixedSources(boolean gemini) throws Exception {
        ChatModelProvider provider = mock(ChatModelProvider.class);
        ToolCallProcessor processor = mock(ToolCallProcessor.class);
        ChatPersistenceService persistence = mock(ChatPersistenceService.class);
        ModelSettingsService settings = mock(ModelSettingsService.class);
        ObjectMapper mapper = new ObjectMapper();
        ChatStreamingExecutor streaming = new ChatStreamingExecutor(
                provider, persistence, mock(AgentMemoryService.class), mock(ChatFileRepository.class),
                mapper, mock(ChatAutoTitleService.class));
        ToolCallingExecutor executor = new ToolCallingExecutor(
                provider, processor, new ChatModelRequestBuilder(), streaming,
                mock(VideoSummaryFileService.class), settings, mock(VideoEditProjectRepository.class),
                mock(VideoEditVersionRepository.class), mock(VideoStylePresetService.class));
        ChatRequest request = mock(ChatRequest.class);
        ChatMessageRequest message = new ChatMessageRequest();
        message.setRole("user");
        message.setContent("웹 검색해서 알려줘");
        when(request.getRoomId()).thenReturn("room");
        when(request.getMessages()).thenReturn(List.of(message));
        when(settings.getTextModel()).thenReturn(gemini ? "gemini:test" : "ollama:test");

        ChatModelToolCall first = new ChatModelToolCall("web_search", Map.of("query", "one"));
        ChatModelToolCall second = new ChatModelToolCall("web_search", Map.of("query", "two"));
        when(provider.chatOnce(any())).thenReturn(
                new ChatModelResponse("", true, List.of(first)),
                new ChatModelResponse("", true, List.of(second)),
                new ChatModelResponse("답변 [1]", true, List.of()));
        when(provider.chat(any())).thenReturn(Flux.just(new ChatModelResponse("답변 [1]", true, List.of())));
        ChatSource one = ChatSource.web("https://example.com/A", "One", "First");
        ChatSource two = ChatSource.web("https://example.com/B?key=2", "Two", "Second");
        when(processor.execute(eq(List.of(first)), any(ToolExecutionContext.class)))
                .thenReturn(List.of(ToolResult.success("first", Map.of(WebSearchSources.METADATA_KEY, List.of(one)))));
        when(processor.execute(eq(List.of(second)), any(ToolExecutionContext.class)))
                .thenReturn(List.of(ToolResult.success("second", Map.of(WebSearchSources.METADATA_KEY, List.of(one, two)))));

        ChatSource document = new ChatSource("file", "doc.txt", "txt", 0, null, null);
        ChatSource video = new ChatSource("video", "clip.mp4", "mp4", 3, 500L, 2000L, "chunk");
        ChatModelRequest model = new ChatModelRequest(ChatModelType.TEXT, List.of(),
                List.of(new ChatModelTool("web_search", "", Map.of())));
        SseEmitter emitter = mock(SseEmitter.class);
        executor.execute(emitter, request, model, List.of(document, video), List.of(), null);

        String expectedJson = mapper.writeValueAsString(List.of(document, video, one, two));
        verify(persistence).saveAssistantMessage(eq("room"), eq("답변 [1]"), isNull(), eq(expectedJson));
        ArgumentCaptor<SseEmitter.SseEventBuilder> events = ArgumentCaptor.forClass(SseEmitter.SseEventBuilder.class);
        verify(emitter, atLeastOnce()).send(events.capture());
        assertThat(events.getAllValues()).anySatisfy(event ->
                assertThat(event.build()).anySatisfy(data -> assertThat(data.getData()).isEqualTo(expectedJson)));
        verify(processor, times(2)).execute(anyList(), any(ToolExecutionContext.class));
        verify(provider, times(3)).chatOnce(any());
        verify(provider, times(gemini ? 1 : 0)).chat(any());
        verify(emitter).complete();
    }

    @Test
    void legacyJsonCanStillDeserializeWithoutWebFields() {
        String legacy = """
                {"fileId":"f","fileName":"a.pdf","extension":"pdf","chunkIndex":1,"startMillis":null,"endMillis":null}
                """;
        ChatSource source = new ObjectMapper().readValue(legacy, ChatSource.class);
        assertThat(source).isEqualTo(new ChatSource("f", "a.pdf", "pdf", 1, null, null));
    }

    private static TavilySearchResult result(String title, String url, String content) {
        return new TavilySearchResult(title, url, content, 0.8);
    }
}

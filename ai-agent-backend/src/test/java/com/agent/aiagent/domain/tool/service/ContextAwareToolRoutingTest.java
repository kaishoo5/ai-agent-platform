package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;
import com.agent.aiagent.domain.chat.model.ChatAttachmentContext;
import com.agent.aiagent.domain.chat.model.ChatExecutionContext;
import com.agent.aiagent.domain.chat.model.ChatMessageContext;
import com.agent.aiagent.domain.chat.service.*;
import com.agent.aiagent.domain.file.entity.ChatFile;
import com.agent.aiagent.domain.file.entity.ChatFileStatus;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.memory.service.AgentMemoryService;
import com.agent.aiagent.domain.memory.service.ProjectMemoryService;
import com.agent.aiagent.domain.tool.model.*;
import com.agent.aiagent.domain.video.repository.VideoEditProjectRepository;
import com.agent.aiagent.domain.video.repository.VideoEditVersionRepository;
import com.agent.aiagent.domain.video.service.VideoSummaryFileService;
import com.agent.aiagent.infra.filesystem.FileSystemProperties;
import com.agent.aiagent.provider.chat.*;
import com.agent.aiagent.settings.service.ModelSettingsService;
import com.agent.aiagent.settings.service.VideoStylePresetService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Flux;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
class ContextAwareToolRoutingTest {
    @TempDir Path root;
    private final ObjectMapper mapper = new ObjectMapper();
    private final ChatAttachmentContextFactory attachments = mock(ChatAttachmentContextFactory.class);
    private final ChatMessageContextFactory messages = mock(ChatMessageContextFactory.class);
    private final ChatFileRepository files = mock(ChatFileRepository.class);
    private final ChatModelProvider provider = mock(ChatModelProvider.class);
    private final ChatPersistenceService persistence = mock(ChatPersistenceService.class);
    private final ChatAutoTitleService titles = mock(ChatAutoTitleService.class);
    private final VideoStylePresetService presets = mock(VideoStylePresetService.class);
    private AgentTool web, search, structure, overview, readSource, localRead;
    private ToolExecutor actualExecutor;
    private ChatModelRequestFactory factory;
    private ToolCallingExecutor calling;

    @BeforeEach
    void setup() throws Exception {
        web = tool("web_search");
        search = tool("attachment_search");
        structure = tool("attachment_project_structure");
        overview = tool("attachment_codebase_overview");
        readSource = tool("attachment_read_source");
        var fs = new FileSystemProperties();
        fs.setRootDirectory(root.toString());
        localRead = spy(new ReadFileTool(fs));
        Files.writeString(root.resolve("Example.java"), "class Example { int value = 1; }");
        Files.writeString(root.resolve("application.properties"), "spring.datasource.password=PRIVATE_PASSWORD_FIXTURE\nserver.port=8080");
        var registry = new ToolRegistry(List.of(web, search, structure, overview, readSource, localRead,
                new ListFilesTool(fs), new SearchFilesTool(fs), tool("calculator"), tool("current_time"),
                tool("video_shorts_generate"), tool("video_summary_generate"), tool("drama_summary_generate"),
                tool("video_edit"), tool("video_font_list"), tool("video_style_preset_lookup"), tool("write_file")));
        actualExecutor = new ToolExecutor(registry, fs);
        var processor = new ToolCallProcessor(actualExecutor, mock(VideoToolArgumentsGuard.class));
        var streaming = new ChatStreamingExecutor(provider, persistence, mock(AgentMemoryService.class), files, mapper, titles);
        factory = new ChatModelRequestFactory(attachments, messages, registry, files, new ChatModelToolMapper(), presets);
        calling = new ToolCallingExecutor(provider, processor, new ChatModelRequestBuilder(), streaming,
                mock(VideoSummaryFileService.class), mock(ModelSettingsService.class), mock(VideoEditProjectRepository.class),
                mock(VideoEditVersionRepository.class), presets);
        when(attachments.create(any())).thenReturn(new ChatAttachmentContext(List.of(), List.of()));
        when(provider.chat(any())).thenReturn(Flux.just(new ChatModelResponse("정상 답변", true, List.of())));
    }

    private AgentTool tool(String name) {
        AgentTool tool = mock(AgentTool.class);
        when(tool.getName()).thenReturn(name);
        when(tool.getSpecification()).thenReturn(new ToolSpecification(name, name, Map.of()));
        when(tool.execute(anyMap(), any(ToolExecutionContext.class))).thenReturn(ToolResult.success("정상 도구 결과"));
        return tool;
    }

    private ChatRequest request(String question, boolean project) {
        var r = mapper.readValue("{\"roomId\":\"room\",\"messages\":[{\"role\":\"user\",\"content\":"
                + mapper.writeValueAsString(question) + "}]}", ChatRequest.class);
        if (project) r.setProjectRagSnapshot("project", true, true);
        when(messages.createContext(anyString(), anyBoolean(), anyList(), anyList(), any()))
                .thenReturn(new ChatMessageContext(List.of(new ChatModelMessage("user", question)), List.of()));
        return r;
    }

    private ChatExecutionContext route(ChatRequest r) {
        return factory.createContext(r);
    }

    private Set<String> names(ChatExecutionContext c) {
        return new HashSet<>(c.modelRequest().tools().stream().map(ChatModelTool::name).toList());
    }

    private void run(ChatRequest r, ChatExecutionContext c) {
        calling.execute(mock(SseEmitter.class), r, c.modelRequest().withSelectedModelId("gemini:fixture"),
                c.sources(), c.documentFileIds(), null, c.videoRequestPolicy());
    }

    private ChatModelResponse call(ChatModelToolCall... calls) {
        return new ChatModelResponse("", true, List.of(calls));
    }

    private ToolExecutionContext context(ChatRequest r) {
        return new ToolExecutionContext("room", List.of(), null, null, null, null, r.getToolRoutingPolicy());
    }

    @ParameterizedTest
    @ValueSource(strings = {"우리 프로젝트 운영 서버 이름이 뭐였지?", "우리 프로젝트 정기 배포 일정이 어떻게 되지?",
            "우리 프로젝트 다음 개발 항목이 뭐였지?", "우리 프로젝트 운영 서버 이름이랑 정기 배포 일정 알려줘.",
            "이전에 결정한 개발 규칙 알려줘.", "브랜치명 어떻게 만들기로 했지?", "내가 기억해달라고 했던 내용 알려줘."})
    void memoryRecallUsesOnlyFinalModelAndNeverCallsTools(String question) {
        var r = request(question, true);
        var c = route(r);
        assertThat(names(c)).isEmpty();
        assertThat(r.getToolRoutingPolicy().memoryOnly()).isTrue();
        r.selectProjectMemories(List.of(new ProjectMemoryService.Selection("memory", "project", "TECH_STACK", "서버", "PRIVATE_MEMORY_FIXTURE")));
        run(r, c);
        verify(provider, never()).chatOnce(any());
        verify(provider).chat(argThat(req -> req.tools().isEmpty() && req.messages().stream()
                .anyMatch(m -> m.getContent().contains("PRIVATE_MEMORY_FIXTURE"))));
        verify(web, never()).execute(anyMap(), any(ToolExecutionContext.class));
        verify(search, never()).execute(anyMap(), any(ToolExecutionContext.class));
        verify(structure, never()).execute(anyMap(), any(ToolExecutionContext.class));
        verify(localRead, never()).execute(anyMap(), any(ToolExecutionContext.class));
        verifyNoInteractions(attachments);
        verify(titles).afterReply(r, "정상 답변");
    }

    @Test
    void ordinaryRoomInternalRequestHasNoToolsEvenIfModelFabricatesLocalCall() {
        var r = request("우리 프로젝트 운영 서버 이름이 뭐였지?", false);
        var c = route(r);
        assertThat(names(c)).isEmpty();
        when(provider.chat(any())).thenReturn(Flux.just(call(new ChatModelToolCall("read_file", Map.of("path", "application.properties")))));
        run(r, c);
        verify(localRead, never()).execute(anyMap(), any(ToolExecutionContext.class));
        assertThat(actualExecutor.execute(new ToolExecutionRequest("read_file", Map.of("path", "Example.java"), context(r))).success()).isFalse();
        assertThat(actualExecutor.execute(new ToolExecutionRequest("web_search", Map.of("query", "server"), context(r))).success()).isFalse();
        verify(web, never()).execute(anyMap(), any(ToolExecutionContext.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"오늘 서울 날씨 알려줘.", "최신 Java 버전 검색해줘.", "Spring Boot 공식 문서 찾아줘.",
            "오늘 뉴스 알려줘.", "인터넷에서 검색해줘.", "최신 Java 버전 웹 검색해줘", "인터넷에서 Spring Boot 공식 문서 찾아줘"})
    void publicWebRequestAdvertisesAndExecutesOnlyWeb(String question) {
        var r = request(question, true);
        var c = route(r);
        assertThat(names(c)).containsExactly("web_search");
        when(provider.chatOnce(any())).thenReturn(call(new ChatModelToolCall("web_search", Map.of("query", "MODEL_PRIVATE_VALUE"))));
        run(r, c);
        verify(web).execute(argThat(args -> question.equals(args.get("query"))), any(ToolExecutionContext.class));
        verify(provider).chatOnce(any());
        verify(provider).chat(any());
        verify(localRead, never()).execute(anyMap(), any(ToolExecutionContext.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"웹 검색하지 말고 알려줘", "인터넷에서 검색하지 마", "외부 검색 없이 답변해줘",
            "웹 검색 대신 네가 아는 내용으로 알려줘", "최신 Java 버전 웹 검색하지 말고 설명해줘",
            "Don't search the web", "Do not search the internet", "웹 검색하지말고 설명해줘",
            "웹 검색하지 말고 설명해줘. 오늘 서울 날씨 알려줘",
            "절대 웹 검색하지 마. 그리고 오늘 서울 날씨 웹 검색해줘"})
    void explicitWebOptOutPreventsAdvertisementAndExecutionEvenWithOldAttachment(String question) {
        var r = request(question, true);
        when(attachments.create(any())).thenReturn(new ChatAttachmentContext(List.of("zip"), List.of()));
        var zip = mock(ChatFile.class);
        when(zip.getExtension()).thenReturn("zip");
        when(zip.getStatus()).thenReturn(ChatFileStatus.COMPLETED);
        when(files.findByIdAndRoomId("zip", "room")).thenReturn(Optional.of(zip));
        var c = route(r);
        assertThat(names(c)).isEmpty();
        assertThat(r.getToolRoutingPolicy().webAllowed()).isFalse();
        when(provider.chat(any())).thenReturn(Flux.just(call(new ChatModelToolCall("web_search", Map.of("query", "forbidden")))));
        run(r, c);
        assertThat(actualExecutor.execute(new ToolExecutionRequest("web_search", Map.of("query", "forbidden"), context(r))).success()).isFalse();
        verify(web, never()).execute(anyMap(), any(ToolExecutionContext.class));
        verify(search, never()).execute(anyMap(), any(ToolExecutionContext.class));
        verify(structure, never()).execute(anyMap(), any(ToolExecutionContext.class));
        verify(localRead, never()).execute(anyMap(), any(ToolExecutionContext.class));
        verify(provider, never()).chatOnce(any());
    }

    @Test
    void compoundWebOptOutDoesNotPreventSeparateExplicitPublicSearchOrSendNegatedClause() {
        var r = request("최신 Java 버전 웹 검색하지 말고 설명해줘. 그리고 오늘 서울 날씨 웹 검색해줘.", true);
        var c = route(r);
        assertThat(names(c)).containsExactly("web_search");
        when(provider.chatOnce(any())).thenReturn(call(new ChatModelToolCall("web_search", Map.of("query", "Java 및 날씨"))));
        run(r, c);
        verify(web).execute(argThat(args -> args.get("query").toString().contains("서울 날씨")
                && !args.get("query").toString().contains("Java")
                && !args.get("query").toString().contains("하지 말고")), any(ToolExecutionContext.class));
        verify(localRead, never()).execute(anyMap(), any(ToolExecutionContext.class));
    }

    @Test
    void actualWebToolLogsNoSearchTextResultBodyOrRawError(org.springframework.boot.test.system.CapturedOutput output) {
        var tavily = mock(com.agent.aiagent.infra.tavily.TavilyClient.class);
        when(tavily.search(anyString(), anyString(), anyInt())).thenReturn(
                new com.agent.aiagent.infra.tavily.dto.TavilySearchResponse("PRIVATE_QUERY_FIXTURE",
                        List.of(new com.agent.aiagent.infra.tavily.dto.TavilySearchResult("PRIVATE_TITLE_FIXTURE",
                                "https://example.test/page", "PRIVATE_BODY_FIXTURE", 0.9)), 0.1, "fixture"))
                .thenThrow(new IllegalStateException("PRIVATE_RAW_ERROR_FIXTURE"));
        var actual = new WebSearchTool(tavily, new WebSearchResultFilter());
        assertThat(actual.execute(Map.of("query", "PRIVATE_QUERY_FIXTURE")).success()).isTrue();
        assertThat(actual.execute(Map.of("query", "PRIVATE_QUERY_FIXTURE")).success()).isFalse();
        assertThat(output.getAll()).contains("resultCount=1", "type=IllegalStateException")
                .doesNotContain("PRIVATE_QUERY_FIXTURE", "PRIVATE_TITLE_FIXTURE", "PRIVATE_BODY_FIXTURE", "PRIVATE_RAW_ERROR_FIXTURE");
    }

    @Test
    void unauthorizedLocalCallFromWebSelectionIsBlockedBeforeExecution() {
        var r = request("오늘 서울 날씨 알려줘.", true);
        var c = route(r);
        when(provider.chatOnce(any())).thenReturn(call(new ChatModelToolCall("read_file", Map.of("path", "application.properties"))));
        run(r, c);
        verify(localRead, never()).execute(anyMap(), any(ToolExecutionContext.class));
        verify(provider).chatOnce(any());
        verify(provider, never()).chat(any());
    }

    @Test
    void mixedMemoryAndPublicQuestionSendsOnlyPublicClauseToActualWebTool() {
        var r = request("우리 프로젝트 운영 서버 이름이 뭐였지? 그리고 오늘 서울 날씨 알려줘.", true);
        var c = route(r);
        assertThat(names(c)).containsExactly("web_search");
        r.selectProjectMemories(List.of(new ProjectMemoryService.Selection("memory", "project", "TECH_STACK", "서버", "PRIVATE_SERVER_FIXTURE")));
        when(provider.chatOnce(any())).thenReturn(call(new ChatModelToolCall("web_search", Map.of("query", "PRIVATE_SERVER_FIXTURE 서울 날씨"))));
        run(r, c);
        verify(provider).chatOnce(argThat(req -> req.messages().stream().noneMatch(m -> m.getContent().contains("PRIVATE_SERVER_FIXTURE"))));
        verify(web).execute(argThat(args -> args.get("query").toString().contains("서울 날씨")
                && !args.get("query").toString().contains("서버") && !args.get("query").toString().contains("PRIVATE_SERVER_FIXTURE")),
                any(ToolExecutionContext.class));
        verify(provider).chat(argThat(req -> req.tools().isEmpty() && req.messages().stream().anyMatch(m -> m.getContent().contains("PRIVATE_SERVER_FIXTURE"))));
    }

    @Test
    void privateProjectResultAndIndependentPublicWebRequestAreBothHandledWithoutLeakage() {
        var r = request("프로젝트 공용 파일에서 코드명 찾아줘. 그리고 오늘 서울 날씨 알려줘.", true);
        var c = route(r);
        assertThat(names(c)).containsExactlyInAnyOrder("attachment_search", "web_search");
        var source = com.agent.aiagent.domain.rag.model.ChatSource.project("project", "file", "private.txt", "txt", 0, null, null, "chunk");
        when(search.execute(anyMap(), any(ToolExecutionContext.class))).thenReturn(
                ToolResult.success("PRIVATE_PROJECT_FILE_FIXTURE", Map.of("unifiedRag", true, "ragSources", List.of(source))));
        when(provider.chatOnce(any())).thenReturn(call(new ChatModelToolCall("attachment_search", Map.of("query", "코드명", "scope", "ALL"))));
        run(r, c);
        verify(search).execute(argThat(args -> "PROJECT".equals(args.get("scope"))), any(ToolExecutionContext.class));
        verify(web).execute(argThat(args -> args.get("query").toString().contains("서울 날씨")
                && !args.get("query").toString().contains("PRIVATE_PROJECT_FILE_FIXTURE")
                && !args.get("query").toString().contains("프로젝트")), any(ToolExecutionContext.class));
        verify(provider).chatOnce(any());
        verify(provider).chat(argThat(req -> req.tools().isEmpty()
                && req.messages().stream().anyMatch(m -> m.getContent().contains("PRIVATE_PROJECT_FILE_FIXTURE"))));
    }

    @Test
    void terminalProjectFailureStillProcessesOnlyExplicitIndependentPublicClause() {
        var r = request("프로젝트 공용 파일에서 코드명 찾아줘. 그리고 오늘 서울 날씨 알려줘.", true);
        var c = route(r);
        when(search.execute(anyMap(), any(ToolExecutionContext.class))).thenReturn(
                ToolResult.failure(ToolResult.FailureReason.EXTERNAL_CONSENT_REQUIRED, "동의 필요"));
        when(provider.chatOnce(any())).thenReturn(call(new ChatModelToolCall("attachment_search", Map.of("query", "코드명"))))
                .thenThrow(new AssertionError("unnecessary discovery call"));
        run(r, c);
        verify(search).execute(anyMap(), any(ToolExecutionContext.class));
        verify(web).execute(argThat(args -> args.get("query").toString().contains("서울 날씨")
                && !args.get("query").toString().contains("코드명")), any(ToolExecutionContext.class));
        verify(provider).chatOnce(any());
        verify(provider).chat(argThat(req -> req.tools().isEmpty()));
    }

    @Test
    void codeEditingInstructionsAndMemoryRecallNeverGrantWriteAccess() {
        var how = request("로컬 Example.java 코드 수정 방법 알려줘.", false);
        assertThat(names(route(how))).contains("read_file").doesNotContain("write_file", "ai_edit_code");
        var recall = request("이전에 결정한 소스코드 수정 규칙 알려줘.", true);
        assertThat(names(route(recall))).isEmpty();
    }

    @Test
    void explicitProjectFailureDoesNotOfferOrExecuteFallbackSearch() {
        var r = request("프로젝트 공용 파일에서 코드명 찾아줘.", true);
        var c = route(r);
        assertThat(names(c)).containsExactly("attachment_search");
        when(search.execute(anyMap(), any(ToolExecutionContext.class))).thenReturn(
                ToolResult.failure(ToolResult.FailureReason.EXTERNAL_CONSENT_REQUIRED, "동의 필요"));
        when(provider.chatOnce(any())).thenReturn(call(new ChatModelToolCall("attachment_search", Map.of("query", "코드명", "scope", "ALL"))))
                .thenThrow(new AssertionError("unexpected second model call"));
        run(r, c);
        verify(search).execute(argThat(args -> "PROJECT".equals(args.get("scope"))), any(ToolExecutionContext.class));
        verify(provider).chatOnce(any());
        verifyNoMoreInteractions(provider);
        verify(web, never()).execute(anyMap(), any(ToolExecutionContext.class));
        verify(localRead, never()).execute(anyMap(), any(ToolExecutionContext.class));
        verify(structure, never()).execute(anyMap(), any(ToolExecutionContext.class));
        verify(titles).afterReply(eq(r), contains("외부 전송 동의"));
    }

    @Test
    void explicitLocalSourceReadWorksButConfigAndSymlinkAreBlocked() throws Exception {
        var r = request("로컬 Example.java 소스코드를 분석해줘.", false);
        var c = route(r);
        assertThat(names(c)).contains("read_file", "search_files", "list_files").doesNotContain("web_search", "write_file", "attachment_search");
        var ctx = context(r);
        var safe = actualExecutor.execute(new ToolExecutionRequest("read_file", Map.of("path", "Example.java"), ctx));
        assertThat(safe.success()).isTrue();
        assertThat(safe.content()).contains("class Example");
        assertThat(actualExecutor.execute(new ToolExecutionRequest("read_file", Map.of("path", "application.properties"), ctx)).success()).isFalse();
        Path outside = Files.createTempFile("outside-source", ".java");
        try {
            Files.writeString(outside, "OUTSIDE_PRIVATE");
            Files.createSymbolicLink(root.resolve("Link.java"), outside);
            assertThat(actualExecutor.execute(new ToolExecutionRequest("read_file", Map.of("path", "Link.java"), ctx)).success()).isFalse();
            var listed = actualExecutor.execute(new ToolExecutionRequest("list_files", Map.of("path", ""), ctx));
            assertThat(listed.content()).contains("Example.java").doesNotContain("application.properties", "Link.java");
        } finally {
            Files.deleteIfExists(outside);
        }
    }

    @Test
    void sensitiveIndexedZipChunksAndKnownCredentialFilesAreNotReturned() {
        assertThat(com.agent.aiagent.infra.filesystem.LocalFileSafety.safeIndexedSource(
                "SOURCE_PATH: src/main/resources/application-prod.yml\npassword: PRIVATE_FIXTURE")).isFalse();
        assertThat(com.agent.aiagent.infra.filesystem.LocalFileSafety.safeIndexedSource(
                "SOURCE_PATH: src/Example.java\nString password = \"SECRET_LITERAL_FIXTURE\";")).isFalse();
        assertThat(com.agent.aiagent.infra.filesystem.LocalFileSafety.safeIndexedSource(
                "SOURCE_PATH: src/Example.java\nclass Example {}")).isTrue();
        assertThat(com.agent.aiagent.infra.filesystem.LocalFileSafety.sensitiveSourcePath(".npmrc")).isTrue();
        assertThat(com.agent.aiagent.infra.filesystem.LocalFileSafety.sensitiveSourcePath("config\\private.key")).isTrue();
    }

    @Test
    void explicitlyNamedConfigReturnsOnlyRedactedStructure() {
        var r = request("로컬 application.properties 파일 읽어줘.", false);
        route(r);
        var result = actualExecutor.execute(new ToolExecutionRequest("read_file", Map.of("path", "application.properties"), context(r)));
        assertThat(result.success()).isTrue();
        assertThat(result.content()).contains("spring.datasource.password = [REDACTED]", "server.port = [REDACTED]")
                .doesNotContain("PRIVATE_PASSWORD_FIXTURE", "8080");
    }

    @Test
    void projectWithoutMemoryReturnsDirectNoticeWithoutDiscoveryModelOrWeb() {
        var r = request("우리 프로젝트 운영 서버 이름이 뭐였지?", true);
        var roles = mock(com.agent.aiagent.settings.service.ChatPersonaService.class);
        var lease = mock(com.agent.aiagent.settings.service.ChatPersonaService.Lease.class);
        when(roles.begin("room")).thenReturn(lease);
        when(lease.projectId()).thenReturn("project");
        when(lease.projectRagEnabled()).thenReturn(true);
        when(lease.projectRagConsent()).thenReturn(true);
        when(lease.projectMemory()).thenReturn(new com.agent.aiagent.domain.memory.service.ProjectMemorySnapshot(
                "room", "project", 0, 0, true, false, true));
        when(lease.modelId(any())).thenReturn("gemini:fixture");
        var projectMemory = mock(ProjectMemoryService.class);
        when(projectMemory.select(any(), anyString(), anyString())).thenReturn(List.of());
        var streaming = new ChatStreamingExecutor(provider, persistence, mock(AgentMemoryService.class), files, mapper, titles);
        var orchestrator = new ChatOrchestrator(mock(ConversationSummaryService.class), persistence, factory, calling,
                streaming, mapper, Runnable::run, roles, projectMemory);
        orchestrator.stream(r);
        verify(persistence).saveAssistantMessage(eq("room"), contains("관련된 기억을 확인할 수 없습니다"), isNull(), isNull());
        verifyNoInteractions(provider);
        verify(web, never()).execute(anyMap(), any(ToolExecutionContext.class));
        verify(localRead, never()).execute(anyMap(), any(ToolExecutionContext.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"INSTRUCTIONS", "ROLE", "HISTORY", "SUMMARY", "GLOBAL_MEMORY"})
    void projectRecallWithNoSelectedMemoryUsesExistingAuthorizedContextWithoutTools(String evidence) {
        String question = "우리 프로젝트 기술 스택이 어떻게 되지?";
        String fact = "백엔드는 Java 25와 Spring Boot 4를 사용한다.";
        var r = request(question, true);
        var roles = mock(com.agent.aiagent.settings.service.ChatPersonaService.class);
        var lease = mock(com.agent.aiagent.settings.service.ChatPersonaService.Lease.class);
        when(roles.begin("room")).thenReturn(lease);
        when(lease.projectId()).thenReturn("project");
        when(lease.projectMemory()).thenReturn(new com.agent.aiagent.domain.memory.service.ProjectMemorySnapshot(
                "room", "project", 0, 0, true, false, true));
        when(lease.modelId(any())).thenReturn("gemini:fixture");
        List<ChatModelMessage> context = new ArrayList<>();
        context.add(new ChatModelMessage("system", "기존 시스템 정책"));
        switch (evidence) {
            case "INSTRUCTIONS" -> when(lease.projectInstructions()).thenReturn(fact);
            case "ROLE" -> when(lease.instructions()).thenReturn(fact);
            case "HISTORY" -> {
                context.add(new ChatModelMessage("user", fact));
                context.add(new ChatModelMessage("assistant", "확인했습니다."));
            }
            case "SUMMARY" -> context.add(new ChatModelMessage("system", "[대화 요약 메모리] " + fact));
            case "GLOBAL_MEMORY" -> context.add(new ChatModelMessage("system", "[장기 메모리] 이 프로젝트: " + fact));
            default -> throw new AssertionError();
        }
        context.add(new ChatModelMessage("user", question));
        when(messages.createContext(anyString(), anyBoolean(), anyList(), anyList(), any()))
                .thenReturn(new ChatMessageContext(context, List.of()));
        var projectMemory = mock(ProjectMemoryService.class);
        when(projectMemory.select(any(), anyString(), anyString())).thenReturn(List.of());
        var streaming = new ChatStreamingExecutor(provider, persistence, mock(AgentMemoryService.class), files, mapper, titles);
        var orchestrator = new ChatOrchestrator(mock(ConversationSummaryService.class), persistence, factory, calling,
                streaming, mapper, Runnable::run, roles, projectMemory);
        when(provider.chat(any())).thenReturn(Flux.just(new ChatModelResponse(fact, true, List.of())));
        orchestrator.stream(r);
        verify(provider).chat(argThat(req -> req.tools().isEmpty()
                && req.messagesForProvider().stream().anyMatch(m -> m.getContent().contains(fact))
                && req.messages().stream().anyMatch(m -> m.getContent().contains("근거에 없는 정보는 확인할 수 없다고"))));
        verify(provider, never()).chatOnce(any());
        verify(persistence).saveAssistantMessage("room", fact, null, null);
        verify(web, never()).execute(anyMap(), any(ToolExecutionContext.class));
        verify(search, never()).execute(anyMap(), any(ToolExecutionContext.class));
        verify(localRead, never()).execute(anyMap(), any(ToolExecutionContext.class));
    }

    @Test
    void ordinaryRoomProjectRecallCannotUseUnscopedHistoryAsOtherProjectEvidence() {
        String question = "우리 프로젝트 기술 스택이 어떻게 되지?";
        var r = request(question, false);
        when(messages.createContext(anyString(), anyBoolean(), anyList(), anyList(), any()))
                .thenReturn(new ChatMessageContext(List.of(new ChatModelMessage("user", "다른 프로젝트는 Java 25"),
                        new ChatModelMessage("user", question)), List.of()));
        var roles = mock(com.agent.aiagent.settings.service.ChatPersonaService.class);
        var lease = mock(com.agent.aiagent.settings.service.ChatPersonaService.Lease.class);
        when(roles.begin("room")).thenReturn(lease);
        when(lease.modelId(any())).thenReturn("gemini:fixture");
        var streaming = new ChatStreamingExecutor(provider, persistence, mock(AgentMemoryService.class), files, mapper, titles);
        var orchestrator = new ChatOrchestrator(mock(ConversationSummaryService.class), persistence, factory, calling,
                streaming, mapper, Runnable::run, roles, mock(ProjectMemoryService.class));
        orchestrator.stream(r);
        verify(persistence).saveAssistantMessage(eq("room"), contains("프로젝트에 소속되어 있지 않아"), isNull(), isNull());
        verifyNoInteractions(provider);
        verify(web, never()).execute(anyMap(), any(ToolExecutionContext.class));
        verify(localRead, never()).execute(anyMap(), any(ToolExecutionContext.class));
    }

    @Test
    void completedZipCanStillExecuteRealStructureOverviewAndSourceRead() {
        var r = request("첨부 ZIP 프로젝트의 소스코드를 분석해줘.", false);
        when(attachments.create(any())).thenReturn(new ChatAttachmentContext(List.of("zip"), List.of()));
        var zip = mock(ChatFile.class);
        when(zip.getExtension()).thenReturn("zip");
        when(zip.getStatus()).thenReturn(ChatFileStatus.COMPLETED);
        when(files.findByIdAndRoomId("zip", "room")).thenReturn(Optional.of(zip));
        var c = route(r);
        when(provider.chatOnce(any())).thenReturn(
                call(new ChatModelToolCall("attachment_project_structure", Map.of())),
                call(new ChatModelToolCall("attachment_read_source", Map.of("sourcePath", "Example.java"))),
                new ChatModelResponse("코드 분석", true, List.of()),
                new ChatModelResponse("코드 분석 완료", true, List.of()));
        run(r, c);
        verify(structure).execute(anyMap(), any(ToolExecutionContext.class));
        verify(overview).execute(anyMap(), any(ToolExecutionContext.class));
        verify(readSource).execute(argThat(args -> "Example.java".equals(args.get("sourcePath"))), any(ToolExecutionContext.class));
        verify(web, never()).execute(anyMap(), any(ToolExecutionContext.class));
    }

    @Test
    void zipFailureCannotTriggerGroundingLoopAndRealZipSourceToolsRemainAvailable() {
        var r = request("첨부 ZIP 프로젝트 소스코드를 분석해줘.", false);
        when(attachments.create(any())).thenReturn(new ChatAttachmentContext(List.of("zip"), List.of()));
        var zip = mock(ChatFile.class);
        when(zip.getExtension()).thenReturn("zip");
        when(zip.getStatus()).thenReturn(ChatFileStatus.COMPLETED);
        when(files.findByIdAndRoomId("zip", "room")).thenReturn(Optional.of(zip));
        var c = route(r);
        assertThat(names(c)).contains("attachment_project_structure", "attachment_codebase_overview", "attachment_read_source", "attachment_search")
                .doesNotContain("read_file", "web_search");
        when(structure.execute(anyMap(), any(ToolExecutionContext.class))).thenReturn(ToolResult.failure("분석할 소스 없음"));
        when(provider.chatOnce(any())).thenReturn(call(new ChatModelToolCall("attachment_project_structure", Map.of())))
                .thenThrow(new AssertionError("grounding retry"));
        run(r, c);
        verify(structure).execute(anyMap(), any(ToolExecutionContext.class));
        verify(overview, never()).execute(anyMap(), any(ToolExecutionContext.class));
        verify(provider).chatOnce(any());
    }
}

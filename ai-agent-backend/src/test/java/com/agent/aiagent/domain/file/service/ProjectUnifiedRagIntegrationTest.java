package com.agent.aiagent.domain.file.service;

import com.agent.aiagent.domain.chat.dto.*;
import com.agent.aiagent.domain.chat.entity.*;
import com.agent.aiagent.domain.chat.repository.*;
import com.agent.aiagent.domain.chat.service.*;
import com.agent.aiagent.domain.file.dto.RagSearchInspectorRequest;
import com.agent.aiagent.domain.file.entity.*;
import com.agent.aiagent.domain.file.repository.*;
import com.agent.aiagent.domain.rag.model.ChatSource;
import com.agent.aiagent.domain.rag.service.ProjectUnifiedRagService;
import com.agent.aiagent.domain.tool.model.ToolExecutionContext;
import com.agent.aiagent.provider.chat.*;
import com.agent.aiagent.provider.embedding.EmbeddingProvider;
import com.agent.aiagent.settings.service.ModelSettingsService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@Transactional
class ProjectUnifiedRagIntegrationTest {
    @Autowired ChatRoomRepository rooms;
    @Autowired ChatProjectRepository projects;
    @Autowired ChatMessageRepository messages;
    @Autowired ChatFileRepository roomFiles;
    @Autowired ChatFileChunkRepository roomChunks;
    @Autowired ProjectSharedFileRepository projectFiles;
    @Autowired ProjectSharedChunkRepository projectChunks;
    @Autowired ProjectUnifiedRagService service;
    @Autowired RagSearchInspectorService inspector;
    @Autowired SourcePreviewService preview;
    @Autowired ConversationSummaryService history;
    @Autowired ChatPersistenceService persistence;
    @Autowired com.agent.aiagent.domain.tool.service.ToolCallProcessor toolProcessor;
    @Autowired ObjectMapper mapper;
    @Autowired jakarta.persistence.EntityManager em;
    @MockitoBean EmbeddingProvider embedding;
    @MockitoBean(name = "routingChatModelProvider") ChatModelProvider model;
    @MockitoBean ModelSettingsService models;

    private ChatProject project() {
        String key = UUID.randomUUID().toString();
        return projects.saveAndFlush(new ChatProject(key, key, "", "📁", "#123456", false));
    }

    private ChatRoom room(ChatProject project) {
        ChatRoom room = new ChatRoom("fixture");
        room.updateProject(project == null ? null : project.getId());
        return rooms.saveAndFlush(room);
    }

    private ChatFile roomFile(ChatRoom room, String content) {
        var file = new ChatFile(room.getId(), "same.txt", "stored", "/private", "text/plain", "txt", 10);
        file.markCompleted();
        roomFiles.saveAndFlush(file);
        roomChunks.saveAndFlush(ChatFileChunk.builder().id(UUID.randomUUID().toString()).roomId(room.getId())
                .fileId(file.getId()).chunkIndex(0).content(content).embedding("[1,0]").createdAt(LocalDateTime.now()).build());
        return file;
    }

    private ProjectSharedFile projectFile(ChatProject project, String content, String extension) {
        var file = new ProjectSharedFile(UUID.randomUUID().toString(), project.getId(), "same." + extension, "/private",
                extension, UUID.randomUUID().toString(), 10, false);
        file.completed(1);
        projectFiles.saveAndFlush(file);
        projectChunks.saveAndFlush(new ProjectSharedChunk(file.getId(), 0, content, "[1,0]",
                "mp4".equals(extension) ? 500L : null, "mp4".equals(extension) ? 2500L : null));
        return file;
    }

    private ToolExecutionContext ctx(ChatRoom room, List<String> ids, String modelId, boolean consent) {
        return new ToolExecutionContext(room.getId(), ids, null,
                new ToolExecutionContext.ProjectScope(room.getProjectId(), true, consent, modelId, "환불 정책 찾아줘"));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(value = com.agent.aiagent.domain.tool.model.ToolResult.FailureReason.class,
            names = {"PROJECT_ACCESS_DENIED", "PROJECT_RAG_DISABLED", "EXTERNAL_CONSENT_REQUIRED", "NO_ANALYZED_FILES"})
    void actualSearchFailurePersistsAssistantReplyAndCompletesForTitle(
            com.agent.aiagent.domain.tool.model.ToolResult.FailureReason reason) {
        var project = reason == com.agent.aiagent.domain.tool.model.ToolResult.FailureReason.PROJECT_ACCESS_DENIED ? null : project();
        var room = new ChatRoom("새 채팅");
        room.updateProject(project == null ? null : project.getId());
        boolean enabled = reason != com.agent.aiagent.domain.tool.model.ToolResult.FailureReason.PROJECT_RAG_DISABLED;
        boolean consent = reason != com.agent.aiagent.domain.tool.model.ToolResult.FailureReason.EXTERNAL_CONSENT_REQUIRED;
        room.updateProjectRag(enabled, consent);
        rooms.saveAndFlush(room);
        String question = "프로젝트 공용 파일에서 프로젝트 코드명과 내부 테스트 승인 번호를 찾아줘.";
        var request = mapper.readValue("{\"roomId\":" + mapper.writeValueAsString(room.getId())
                + ",\"messages\":[{\"role\":\"user\",\"content\":" + mapper.writeValueAsString(question) + "}]}", ChatRequest.class);
        request.setProjectRagSnapshot(room.getProjectId(), enabled, consent);
        request.recordPersistedUserMessage(persistence.saveUserMessage(room.getId(), question));
        var titles = mock(ChatAutoTitleService.class);
        var memory = mock(com.agent.aiagent.domain.memory.service.AgentMemoryService.class);
        var streaming = new ChatStreamingExecutor(model, persistence, memory, roomFiles, mapper, titles);
        var executor = new com.agent.aiagent.domain.tool.service.ToolCallingExecutor(model, toolProcessor,
                new ChatModelRequestBuilder(), streaming,
                mock(com.agent.aiagent.domain.video.service.VideoSummaryFileService.class), models,
                mock(com.agent.aiagent.domain.video.repository.VideoEditProjectRepository.class),
                mock(com.agent.aiagent.domain.video.repository.VideoEditVersionRepository.class),
                mock(com.agent.aiagent.settings.service.VideoStylePresetService.class));
        // Even if the model omits the explicit PROJECT scope, the user's exact restriction is respected.
        when(model.chatOnce(any())).thenReturn(new ChatModelResponse("", true, List.of(
                new ChatModelToolCall("attachment_search", Map.of("query", "프로젝트 코드명 내부 테스트 승인 번호", "scope", "ALL")))))
                .thenThrow(new AssertionError("unnecessary response model call"));
        var modelRequest = new ChatModelRequest(ChatModelType.TEXT, List.of(new ChatModelMessage("user", question)),
                List.of(new ChatModelTool("attachment_search", "", Map.of()))).withSelectedModelId("gemini:fixture");
        var emitter = mock(org.springframework.web.servlet.mvc.method.annotation.SseEmitter.class);
        executor.execute(emitter, request, modelRequest, List.of(), List.of(), null);
        em.flush();
        em.clear();
        var stored = messages.findAllByRoomIdOrderByCreatedAtAsc(room.getId());
        assertThat(stored).hasSize(2);
        assertThat(stored.stream().filter(m -> "user".equals(m.getRole())).findFirst().orElseThrow().getContent()).isEqualTo(question);
        String answer = stored.stream().filter(m -> "assistant".equals(m.getRole())).findFirst().orElseThrow().getContent();
        assertThat(answer).contains(switch (reason) {
            case PROJECT_ACCESS_DENIED -> "프로젝트에 소속되어 있지 않아";
            case PROJECT_RAG_DISABLED -> "꺼져 있습니다";
            case EXTERNAL_CONSENT_REQUIRED -> "외부 전송 동의가 필요합니다";
            case NO_ANALYZED_FILES -> "분석이 완료된 공용 파일이 없습니다";
            default -> throw new AssertionError();
        });
        verify(model).chatOnce(any());
        verify(model, never()).chat(any());
        verifyNoInteractions(embedding, memory);
        verify(emitter).complete();
        verify(titles).afterReply(request, answer);
        assertThat(request.isMemoryExtractionSuppressed()).isTrue();
    }

    @Test
    void combinedScopeConsentRerankingAndNoCrossRoomLeak() {
        var a = project();
        var b = project();
        var room = room(a);
        var foreign = room(a);
        var attached = roomFile(room, "환불 정책 방 근거");
        roomFile(foreign, "환불 정책 다른방비밀");
        var shared = projectFile(a, "환불 정책 공용 근거", "txt");
        projectFile(b, "환불 정책 다른프로젝트비밀", "txt");
        when(embedding.embed(List.of("환불 정책"))).thenReturn(List.of(List.of(1.0, 0.0)));
        when(models.getTextModel()).thenReturn("gemini:fixture");
        var denied = service.search(ctx(room, List.of(), "gemini:fixture", false), "환불 정책", "PROJECT", null, null);
        assertThat(denied.success()).isFalse();
        assertThat(denied.failureReason()).isEqualTo(com.agent.aiagent.domain.tool.model.ToolResult.FailureReason.EXTERNAL_CONSENT_REQUIRED);
        verifyNoInteractions(embedding, model);

        // Local Ollama can use project text, but external reranking without consent cannot.
        var local = service.search(ctx(room, List.of(attached.getId()), "ollama:fixture", false), "환불 정책", "ALL", null, null);
        assertThat(local.content()).contains("방 근거", "공용 근거").doesNotContain("다른방비밀", "다른프로젝트비밀", "/private");
        verifyNoInteractions(model);
        verify(embedding, times(1)).embed(List.of("환불 정책"));
        assertThat((List<?>) local.metadata().get("ragSources")).hasSize(2);
        assertThat(service.search(ctx(room, List.of(), "ollama:fixture", false), "환불 정책", "PROJECT", null, null).content())
                .contains("공용 근거").doesNotContain("방 근거");
        room.updateProjectRag(true, true);
        rooms.saveAndFlush(room);
        when(model.chatOnce(any())).thenReturn(new ChatModelResponse("1,2", true, List.of()));
        var external = service.search(ctx(room, List.of(attached.getId()), "gemini:fixture", true), "환불 정책", "ALL", null, null);
        assertThat(external.success()).isTrue();
        verify(model).chatOnce(argThat(req -> "gemini:fixture".equals(req.selectedModelId())
                && req.messages().stream().anyMatch(m -> m.getContent().contains("공용 근거") && m.getContent().contains("방 근거"))
                && req.messages().stream().noneMatch(m -> m.getContent().contains("다른방비밀") || m.getContent().contains("다른프로젝트비밀"))));
        room.updateProjectRag(false, true);
        rooms.saveAndFlush(room);
        assertThat(service.search(ctx(room, List.of(), "gemini:fixture", true), "환불 정책", "PROJECT", null, null).success()).isFalse();
        assertThat(service.search(ctx(room, List.of(attached.getId()), "gemini:fixture", true), "환불 정책", "ALL", null, null)).isNull();
        assertThat(projectFiles.findById(shared.getId())).isPresent();
    }

    @Test
    void inheritedConsentAndRoomOverrideAreEnforcedAtActualSearch() {
        var a = project(); var b = project(); var room = room(a); var general = room(null);
        projectFile(a, "환불 정책 공용 근거", "txt");
        projectFile(b, "환불 정책 외부 프로젝트 비밀", "txt");
        a.updateRagConsent(true);
        projects.saveAndFlush(a);
        em.flush(); em.clear();
        room = rooms.findById(room.getId()).orElseThrow();
        assertThat(room.projectRagConsent()).isTrue();
        when(embedding.embed(List.of("환불 정책"))).thenReturn(List.of(List.of(1.0, 0.0)));
        when(models.getTextModel()).thenReturn("ollama:fixture");
        var admitted = ctx(room, List.of(), "gemini:fixture", true);
        var allowed = service.search(admitted, "환불 정책", "PROJECT", null, null);
        assertThat(allowed.content()).contains("공용 근거").doesNotContain("외부 프로젝트 비밀");
        room.updateProjectRag(true, ChatRoom.RagConsentMode.DENY);
        rooms.saveAndFlush(room);
        assertThat(service.search(ctx(room, List.of(), "gemini:fixture", true), "환불 정책", "PROJECT", null, null).failureReason())
                .isEqualTo(com.agent.aiagent.domain.tool.model.ToolResult.FailureReason.EXTERNAL_CONSENT_REQUIRED);
        assertThat(service.search(ctx(room, List.of(), "ollama:fixture", false), "환불 정책", "PROJECT", null, null).success()).isTrue();
        assertThat(service.search(ctx(general, List.of(), "gemini:fixture", true), "환불 정책", "PROJECT", null, null).failureReason())
                .isEqualTo(com.agent.aiagent.domain.tool.model.ToolResult.FailureReason.PROJECT_ACCESS_DENIED);
    }

    @Test
    void compareAndVideoTimeScopeReuseStoredChunksAndValidateMovement() {
        var a = project(); var b = project(); var room = room(a);
        var attached = roomFile(room, "환불 정책 방 근거");
        var shared = projectFile(a, "환불 정책 영상 구간", "mp4");
        var other = projectFile(b, "환불 정책 다른프로젝트", "txt");
        when(embedding.embed(List.of("환불 정책"))).thenReturn(List.of(List.of(1.0, 0.0)));
        var request = new RagSearchInspectorRequest(room.getId(), List.of(attached.getId()), "환불 정책", 5, RagSearchMode.HYBRID, List.of(shared.getId()));
        var comparison = inspector.compare(request);
        verify(embedding, times(1)).embed(List.of("환불 정책"));
        assertThat(comparison.results()).hasSize(3);
        var hybrid = inspector.inspect(request);
        assertThat(comparison.results().getFirst().hits()).extracting(h -> h.chunkId())
                .containsExactlyElementsOf(hybrid.hits().stream().map(h -> h.chunkId()).toList());
        assertThat(hybrid.hits()).extracting(h -> h.sourceScope()).containsExactlyInAnyOrder("ROOM", "PROJECT");
        assertThatThrownBy(() -> inspector.inspect(new RagSearchInspectorRequest(room.getId(), List.of(),
                "환불 정책", 5, RagSearchMode.KEYWORD, List.of(other.getId())))).isInstanceOf(ResponseStatusException.class);
        var timed = service.search(ctx(room, List.of(), "ollama:fixture", false), "환불 정책", "PROJECT", 0L, 1000L);
        assertThat(timed.content()).contains("500~2500 ms", "영상 구간");
        var previous = ctx(room, List.of(), "ollama:fixture", false);
        rooms.moveProject(room.getId(), b.getId());
        em.flush();
        em.clear();
        assertThat(service.search(previous, "환불 정책", "PROJECT", null, null).success()).isFalse();
        assertThat(inspector.projectOptions(room.getId())).extracting(f -> f.id()).containsExactly(other.getId());
        rooms.moveProject(room.getId(), null);
        em.flush();em.clear();
        assertThat(inspector.projectOptions(room.getId())).isEmpty();
    }

    @Test
    void explicitSelectionSettingsAndConsentResetAndNoRepeatedQuery() {
        var a = project(); var b = project(); var room = room(a);
        projectFile(a, "환불 정책", "txt");
        when(embedding.embed(List.of("환불 정책"))).thenReturn(List.of(List.of(1.0, 0.0)));
        when(models.getTextModel()).thenReturn("gemini:fixture");
        var scope = ctx(room, List.of(), "ollama:fixture", false);
        assertThat(service.search(scope, "환불 정책", "PROJECT", null, null).success()).isTrue();
        assertThat(service.search(scope, "환불 정책", "PROJECT", null, null).success()).isFalse();
        verify(embedding, times(1)).embed(List.of("환불 정책"));
        assertThat(com.agent.aiagent.domain.rag.service.ProjectRagAccess.explicitlyNotRetrieval("안녕하세요!")).isTrue();
        assertThat(com.agent.aiagent.domain.rag.service.ProjectRagAccess.scope("ALL", "방금 첨부한 파일만 분석해줘")).isEqualTo("ROOM");
        assertThat(com.agent.aiagent.domain.rag.service.ProjectRagAccess.scope("ALL", "프로젝트 파일 전체에서 검색해줘")).isEqualTo("PROJECT");
        assertThat(room.projectRagEnabled()).isTrue();
        room.updateProjectRag(true, true);
        rooms.saveAndFlush(room);
        assertThat(room.projectRagConsent()).isTrue();
        rooms.moveProject(room.getId(), b.getId());em.flush();em.clear();
        assertThat(rooms.findById(room.getId()).orElseThrow().projectRagConsent()).isFalse();
    }

    @Test
    void storedProjectSourceCannotBeReusedAfterReanalysisOrMoveAndHistoryIsIsolated() {
        var a = project(); var b = project(); var room = room(a);
        var file = projectFile(a, "기밀 원문", "txt");
        var chunk = projectChunks.searchCandidates(a.getId(), List.of(file.getId())).getFirst();
        ChatSource source = ChatSource.project(a.getId(), file.getId(), file.getOriginalName(), file.getExtension(),
                chunk.getChunkIndex(), null, null, chunk.getId());
        var reply = messages.saveAndFlush(new ChatMessage(room, "assistant", "이전 프로젝트 유래 비밀",
                null, mapper.writeValueAsString(List.of(source, ChatSource.web("https://example.com", "web", "ref")))));
        messages.saveAndFlush(new ChatMessage(room, "user", "다음 질문"));
        assertThat(preview.preview(room.getId(), reply.getId(), 0, null).content()).isEqualTo("기밀 원문");
        assertThat(history.createConversationContext(room.getId(), false)).extracting(ChatModelMessage::getContent)
                .noneMatch(text -> text.contains("이전 프로젝트 유래 비밀"));
        file.failed("rerank failure");
        projectFiles.saveAndFlush(file);
        assertThat(inspector.projectOptions(room.getId())).hasSize(1);
        projectChunks.deleteForFile(file.getId());
        projectChunks.saveAndFlush(new ProjectSharedChunk(file.getId(), 0, "다른 새 원문", "[1,0]", null, null));
        assertThatThrownBy(() -> preview.preview(room.getId(), reply.getId(), 0, null)).isInstanceOf(ResponseStatusException.class);
        rooms.moveProject(room.getId(), b.getId());em.flush();em.clear();
        assertThatThrownBy(() -> preview.preview(room.getId(), reply.getId(), 0, null)).isInstanceOf(ResponseStatusException.class);
        assertThat(messages.findById(reply.getId()).orElseThrow().getContent()).isEqualTo("이전 프로젝트 유래 비밀");
    }
}

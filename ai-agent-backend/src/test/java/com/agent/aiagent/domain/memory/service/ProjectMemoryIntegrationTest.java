package com.agent.aiagent.domain.memory.service;

import com.agent.aiagent.domain.chat.dto.ChatRoomCreateRequest;
import com.agent.aiagent.domain.chat.entity.*;
import com.agent.aiagent.domain.chat.repository.*;
import com.agent.aiagent.domain.chat.service.*;
import com.agent.aiagent.domain.memory.repository.*;
import com.agent.aiagent.domain.rag.model.ChatSource;
import com.agent.aiagent.domain.usage.BudgetBlockedException;
import com.agent.aiagent.infra.ollama.OllamaClient;
import com.agent.aiagent.provider.chat.*;
import com.agent.aiagent.settings.service.ModelSettingsService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.ObjectMapper;

import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
class ProjectMemoryIntegrationTest {
    @Autowired ChatProjectService projects;
    @Autowired ChatProjectRepository projectRepo;
    @Autowired ChatRoomRepository rooms;
    @Autowired ChatMessageRepository messages;
    @Autowired ProjectMemoryService service;
    @Autowired ProjectMemoryRepository memories;
    @Autowired AgentMemoryRepository globals;
    @Autowired AgentMemorySettingsService globalSettings;
    @Autowired ProjectMemoryReferenceService references;
    @Autowired ConversationSummaryService history;
    @Autowired ChatRoomService roomService;
    @Autowired ChatModelRequestFactory contextFactory;
    @Autowired ChatPersistenceService persistence;
    @Autowired com.agent.aiagent.domain.tool.service.ToolCallingExecutor calling;
    @Autowired ChatStreamingExecutor streaming;
    @Autowired com.agent.aiagent.settings.service.ChatPersonaService roles;
    @Autowired ObjectMapper mapper;
    @MockitoBean OllamaClient ollama;
    @MockitoBean(name = "routingChatModelProvider") ChatModelProvider model;
    @MockitoBean ModelSettingsService models;
    private final List<String> projectsCreated = new ArrayList<>();
    private final List<String> roomsCreated = new ArrayList<>();
    private boolean originalGlobal;

    @BeforeEach
    void setup() {
        originalGlobal = globalSettings.isEnabled();
        globalSettings.updateEnabled(true);
        when(models.getTextModel()).thenReturn("ollama:fixture");
        when(models.getEmbeddingModel()).thenReturn("fixture-embed");
        when(ollama.embedForModel(eq("fixture-embed"), anyList())).thenReturn(List.of(List.of(1.0, 0.0)));
    }

    @AfterEach
    void cleanup() {
        for (String room : roomsCreated) {
            messages.deleteAll(messages.findAllByRoomIdOrderByCreatedAtAsc(room));
            if (rooms.existsById(room)) rooms.deleteById(room);
        }
        for (String project : projectsCreated) {
            if (projectRepo.existsById(project)) {service.clear(project);projects.delete(project);}
        }
        globalSettings.updateEnabled(originalGlobal);
        MemoryQueryCache.clear();
    }

    private String project() {
        String id = projects.create(new ChatProjectService.Request("Memory-" + UUID.randomUUID(), "", "📁", "#123456", false)).id();
        projectsCreated.add(id);
        return id;
    }

    private String room(String project) {
        ChatRoom room = new ChatRoom("memory fixture");
        room.updateProject(project);
        String id = rooms.saveAndFlush(room).getId();
        roomsCreated.add(id);
        return id;
    }

    private ProjectMemorySnapshot snapshot(String roomId) {
        var room = rooms.findById(roomId).orElseThrow();
        if (room.getProjectId() == null) return null;
        var p = projectRepo.findById(room.getProjectId()).orElseThrow();
        return new ProjectMemorySnapshot(roomId, p.getId(), p.memoryRevision(), room.membershipRevision(),
                p.memoryEnabled(), p.memoryAutomatic(), p.memoryConsent());
    }

    private ProjectMemoryService.Draft draft(String topic, String content, boolean pin) {
        return new ProjectMemoryService.Draft("TECH_STACK", topic, content, pin, null);
    }

    private ProjectMemoryService.Settings changeSettings(String id, boolean enabled, boolean automatic, boolean consent) {
        return service.updateSettings(id, new ProjectMemoryService.SettingsRequest(enabled, automatic, consent, service.state(id).settings().revision()));
    }

    private static void denied(HttpStatus status, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(status));
    }

    @Test
    void defaultsCrudSharedRetrievalExplicitDedupAndConflict() {
        String a = project(), b = project(), room1 = room(a), room2 = room(a), foreign = room(b), general = room(null);
        long globalBefore = globals.count();
        var initial = service.state(a);
        assertThat(initial.settings().enabled()).isTrue();
        assertThat(initial.settings().automatic()).isFalse();
        assertThat(initial.settings().consent()).isFalse();
        var explicit = service.explicit(snapshot(room1), "이 프로젝트에서는 Java 25를 사용한다고 기억해줘.", "TECH_STACK", "Java 버전");
        assertThat(explicit.item().content()).contains("Java 25").doesNotContain("기억해줘");
        assertThat(explicit.item().sourceRoomId()).isEqualTo(room1);
        var same = service.explicit(snapshot(room1), "이 프로젝트에서는 JAVA   25를 사용한다고 기억해줘.", "TECH_STACK", "Java 버전");
        assertThat(same.duplicate()).isTrue();
        assertThat(same.item().id()).isEqualTo(explicit.item().id());
        denied(HttpStatus.CONFLICT, () -> service.explicit(snapshot(room1), "Java 21을 사용한다고 기억해줘.", "TECH_STACK", "Java 플랫폼"));
        denied(HttpStatus.BAD_REQUEST, () -> service.explicit(snapshot(room1), "Java에 대해 알려줘", "TECH_STACK", "Java"));
        denied(HttpStatus.BAD_REQUEST, () -> service.create(a, draft("api key", "API Key=secret", false)));
        var updated = service.update(a, explicit.item().id(), new ProjectMemoryService.Draft("TECH_STACK", "Java 버전",
                "백엔드는 Java 25를 사용한다.", true, service.state(a).items().getFirst().updatedAt()));
        assertThat(updated.pinned()).isTrue();
        service.create(b, draft("PostgreSQL", "PostgreSQL을 사용한다.", true));
        var selected = service.select(snapshot(room2), "Java 버전", "ollama:fixture");
        assertThat(selected).extracting(ProjectMemoryService.Selection::content).containsExactly("백엔드는 Java 25를 사용한다.");
        assertThat(service.select(snapshot(foreign), "Java 버전", "ollama:fixture")).noneMatch(s -> s.content().contains("Java 25"));
        assertThat(service.select(snapshot(general), "Java 버전", "ollama:fixture")).isEmpty();
        denied(HttpStatus.CONFLICT, () -> projects.delete(a));
        service.pin(a, updated.id(), false);
        rooms.deleteById(room1);
        assertThat(service.state(a).items().getFirst().sourceRoomStatus()).isEqualTo("DELETED");
        assertThat(globals.count()).isEqualTo(globalBefore);
        denied(HttpStatus.NOT_FOUND, () -> service.delete(b, updated.id()));
        service.delete(a, updated.id());
        assertThat(service.state(a).count()).isZero();
    }

    @Test
    void conversationalRecallAndCompoundFactsUseSameProjectLexicalEvidenceWithoutEmbedding() {
        when(models.getEmbeddingModel()).thenReturn(null);
        String a = project(), b = project(), room = room(a), foreign = room(b);
        service.create(a, draft("운영 서버 이름", "운영 서버 이름은 BLUE-ORCA입니다.", false));
        service.create(a, draft("정기 배포 일정", "정기 배포 일정은 금요일입니다.", false));
        service.create(a, draft("다음 개발 항목", "다음 개발 항목은 모니터링 개선입니다.", false));
        service.create(b, draft("운영 서버 이름", "운영 서버 이름은 OTHER-PROJECT입니다.", false));
        assertThat(service.select(snapshot(room), "우리 프로젝트 운영 서버 이름이 뭐였지?", "ollama:fixture"))
                .extracting(ProjectMemoryService.Selection::content).containsExactly("운영 서버 이름은 BLUE-ORCA입니다.");
        assertThat(service.select(snapshot(room), "우리 프로젝트 운영 서버 이름이랑 정기 배포 일정 알려줘.", "ollama:fixture"))
                .extracting(ProjectMemoryService.Selection::content)
                .contains("운영 서버 이름은 BLUE-ORCA입니다.", "정기 배포 일정은 금요일입니다.")
                .noneMatch(text -> text.contains("OTHER-PROJECT"));
        assertThat(service.select(snapshot(room), "우리 프로젝트 다음 개발 항목이 뭐였지?", "ollama:fixture"))
                .extracting(ProjectMemoryService.Selection::content).containsExactly("다음 개발 항목은 모니터링 개선입니다.");
        assertThat(service.select(snapshot(foreign), "우리 프로젝트 운영 서버 이름이 뭐였지?", "ollama:fixture"))
                .extracting(ProjectMemoryService.Selection::content).containsExactly("운영 서버 이름은 OTHER-PROJECT입니다.");
        verifyNoInteractions(model);
    }

    @ParameterizedTest
    @ValueSource(strings = {"EMPTY", "PROJECT_OFF", "GLOBAL_OFF"})
    void commonInstructionsReachToolFreeFinalModelEvenWithoutProjectMemory(String setting) {
        String a = project(), room = room(a);
        String question = "우리 프로젝트 기술 스택이 어떻게 되지?";
        String instructions = "백엔드는 Java 25와 Spring Boot 4를 사용한다. 프론트엔드는 React와 TypeScript를 사용한다.";
        var p = projectRepo.findById(a).orElseThrow();
        p.updateAiSettings(instructions, null, new com.agent.aiagent.domain.chat.dto.ChatRoomModelSelection(null, null, null, null));
        projectRepo.saveAndFlush(p);
        if ("PROJECT_OFF".equals(setting)) changeSettings(a, false, false, false);
        if ("GLOBAL_OFF".equals(setting)) globalSettings.updateEnabled(false);
        assertThat(memories.findAllByProjectIdOrderByPinnedDescUpdatedAtDesc(a)).isEmpty();
        when(models.chatDefaults()).thenReturn(new ChatModelSelection("ollama:fixture", "ollama:fixture"));
        when(models.getEmbeddingModel()).thenReturn(null);
        when(model.chat(any())).thenReturn(reactor.core.publisher.Flux.just(new ChatModelResponse(instructions, true, List.of())));
        var request = mapper.readValue("{\"roomId\":" + mapper.writeValueAsString(room)
                + ",\"messages\":[{\"role\":\"user\",\"content\":" + mapper.writeValueAsString(question) + "}]}", com.agent.aiagent.domain.chat.dto.ChatRequest.class);
        // Resolve the actual DB-backed lease (including Memory settings and project instruction).
        // Close it explicitly because this synchronous test does not initialize a servlet SSE handler.
        try (var lease = roles.begin(room)) {
            assertThat(lease.projectInstructions()).isEqualTo(instructions);
            assertThat(lease.projectMemory().enabled()).isEqualTo(!"PROJECT_OFF".equals(setting));
            assertThat(service.select(lease.projectMemory(), question, "ollama:fixture")).isEmpty();
            var admitted = mock(com.agent.aiagent.settings.service.ChatPersonaService.class);
            when(admitted.begin(room)).thenReturn(lease);
            var orchestrator = new ChatOrchestrator(history, persistence, contextFactory, calling, streaming, mapper,
                    Runnable::run, admitted, service);
            orchestrator.stream(request);
        }
        verify(model).chat(argThat(req -> req.tools().isEmpty() && "ollama:fixture".equals(req.selectedModelId())
                && req.messagesForProvider().stream().anyMatch(m -> m.getContent().contains(instructions))
                && req.messages().stream().anyMatch(m -> m.getContent().contains("근거에 없는 정보는 확인할 수 없다고"))));
        verify(model, never()).chatOnce(any());
        assertThat(request.getToolRoutingPolicy().allowed()).isEmpty();
        assertThat(messages.findAllByRoomIdOrderByCreatedAtAsc(room)).extracting(ChatMessage::getContent)
                .contains(question, instructions);
    }

    @Test
    void consentOffGlobalOffAndQuestionVectorReuse() {
        String a = project(), room = room(a);
        service.create(a, draft("Java 버전", "Java 25", true));
        clearInvocations(ollama, model);
        assertThat(service.select(snapshot(room), "Java", "gemini:fixture")).isEmpty();
        verifyNoInteractions(ollama, model);
        MemoryQueryCache.remember("Java", "fixture-embed", List.of(1.0, 0.0));
        assertThat(service.select(snapshot(room), "Java", "ollama:fixture")).hasSize(1);
        verifyNoInteractions(ollama, model);
        assertThat(service.select(snapshot(room), "Java", "ollama:fixture-cloud")).isEmpty();
        changeSettings(a, true, false, true);
        assertThat(service.select(snapshot(room), "Java", "gemini:fixture")).hasSize(1);
        var stale = snapshot(room);
        changeSettings(a, true, false, false);
        denied(HttpStatus.CONFLICT, () -> service.updateSettings(a,
                new ProjectMemoryService.SettingsRequest(true, true, true, stale.revision())));
        assertThat(service.state(a).settings().consent()).isFalse();
        assertThat(service.select(stale, "Java", "gemini:fixture")).isEmpty();
        assertThat(service.select(snapshot(room), "Java", "gemini:fixture")).isEmpty();
        globalSettings.updateEnabled(false);
        assertThat(service.select(snapshot(room), "Java", "ollama:fixture")).isEmpty();
        denied(HttpStatus.CONFLICT, () -> service.explicit(snapshot(room), "Java 26을 기억해줘", "TECH_STACK", "Java"));
        assertThat(service.state(a).count()).isEqualTo(1);
        globalSettings.updateEnabled(true);
        changeSettings(a, false, true, true);
        assertThat(service.select(snapshot(room), "Java", "gemini:fixture")).isEmpty();
        assertThat(service.state(a).count()).isEqualTo(1);
    }

    @Test
    void autoExtractionOnlyExactConfirmedUserTextAndStaleWorkCannotRecreateAfterClear() throws Exception {
        String a = project(), b = project(), room = room(a);
        String user = "백엔드는 Java 25를 사용한다.";
        String response = "확인했습니다.";
        service.autoExtract(snapshot(room), user, response);
        verifyNoInteractions(model);
        changeSettings(a, true, true, false);
        when(models.getTextModel()).thenReturn("gemini:fixture");
        service.autoExtract(snapshot(room), user, response);
        verifyNoInteractions(model);
        when(models.getTextModel()).thenReturn("ollama:fixture");
        when(model.chatOnce(any())).thenReturn(new ChatModelResponse("""
                [{"category":"TECH_STACK","topic":"Java 버전","content":"Java 25를 사용한다"},
                 {"category":"TECH_STACK","topic":"허위","content":"Go 9를 사용한다"}]
                """, true, List.of()));
        var userMessage = messages.saveAndFlush(new ChatMessage(rooms.findById(room).orElseThrow(), "user", user));
        service.autoExtract(snapshot(room), user, response, userMessage.getId());
        assertThat(messages.findById(userMessage.getId()).orElseThrow().getSourceResult()).contains("PROJECT_MEMORY_INPUT");
        assertThat(history.createConversationContext(room, false)).extracting(ChatModelMessage::getContent)
                .noneMatch(text -> text.contains(user));
        assertThat(service.state(a).items()).hasSize(1);
        assertThat(service.state(a).items().getFirst().sourceType()).isEqualTo("AUTO");
        assertThat(service.state(a).items().getFirst().content()).isEqualTo("Java 25를 사용한다");
        verify(model).chatOnce(argThat(r -> r.usageType() == com.agent.aiagent.domain.usage.UsageType.MEMORY
                && "ollama:fixture".equals(r.selectedModelId()) && r.tools().isEmpty()));
        when(model.chatOnce(any())).thenThrow(new BudgetBlockedException("budget"));
        service.autoExtract(snapshot(room), "Spring Boot 4.1.4를 사용한다.", response);
        assertThat(service.state(a).count()).isEqualTo(1);
        CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
        doAnswer(invocation -> {
            started.countDown();
            assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
            return new ChatModelResponse("[{\"category\":\"TECH_STACK\",\"topic\":\"Spring Boot 버전\",\"content\":\"Spring Boot 4.1.4를 사용한다\"}]", true, List.of());
        }).when(model).chatOnce(any());
        var pending = snapshot(room);
        try (var executor = Executors.newSingleThreadExecutor()) {
            Future<?> work = executor.submit(() -> service.autoExtract(pending, "Spring Boot 4.1.4를 사용한다.", response));
            assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
            service.clear(a);
            projects.move(room, b);
            projects.move(room, a);
            release.countDown();
            work.get(10, TimeUnit.SECONDS);
        } finally {release.countDown();}
        assertThat(service.state(a).count()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Java 25로 확정했어. 기억하지 마",
            "Java 25로 확정했어. 저장하지 마",
            "이 내용은 기억하지 말아줘",
            "메모리에 저장하지마",
            "이번 대화는 기억 안 했으면 좋겠어",
            "Don't remember this",
            "Do not remember this. Java 25를 기억해줘",
            "이 파일을 저장해줘", "영상을 저장해줘", "설정을 저장해줘",
            "프리셋을 저장해줘", "결과를 저장해줘"
    })
    void rejectedSavingIntentNeverCallsExtractionModelOrWritesMemory(String question) {
        String a = project(), b = project(), roomA = room(a), roomB = room(b);
        var existing = service.create(b, draft("DB", "DB는 MariaDB", true)).item();
        changeSettings(a, true, true, true);
        when(models.getTextModel()).thenReturn("gemini:fixture");
        // A permissive model could otherwise extract this exact substring.
        when(model.chatOnce(any())).thenReturn(new ChatModelResponse(mapper.writeValueAsString(List.of(
                Map.of("category", "TECH_STACK", "topic", "새 기억", "content", question))), true, List.of()));
        clearInvocations(ollama, model);
        long globalBefore = globals.count();
        var before = snapshot(roomA);
        denied(HttpStatus.BAD_REQUEST, () -> service.explicit(before, question, "TECH_STACK", "새 기억"));
        service.autoExtract(before, question, "확인했습니다.");
        verifyNoInteractions(model, ollama);
        assertThat(service.state(a).count()).isZero();
        assertThat(snapshot(roomA).revision()).isEqualTo(before.revision());
        assertThat(globals.count()).isEqualTo(globalBefore);
        assertThat(service.state(b).items()).extracting(ProjectMemoryService.Item::id).containsExactly(existing.id());
        assertThat(service.select(snapshot(roomB), "DB", "ollama:fixture"))
                .extracting(ProjectMemoryService.Selection::id).containsExactly(existing.id());
        assertThat(service.select(snapshot(roomA), "DB", "ollama:fixture")).isEmpty();
    }

    @Test
    void historicReferenceAndProjectConversationNeverExposeOtherProjectAfterMove() {
        String a = project(), b = project(), room = room(a);
        var item = service.create(a, draft("DB", "DB는 MariaDB", true)).item();
        var entity = rooms.findById(room).orElseThrow();
        var reply = messages.saveAndFlush(new ChatMessage(entity, "assistant", "프로젝트 A 비밀 답변",
                null, mapper.writeValueAsString(List.of(ChatSource.memory(a, item.id())))));
        messages.saveAndFlush(new ChatMessage(entity, "user", "프로젝트 A 비공개 질문"));
        assertThat(references.resolve(room, reply.getId()).getFirst().content()).isEqualTo(item.content());
        assertThat(history.createConversationContext(room, false)).extracting(ChatModelMessage::getContent)
                .noneMatch(m -> m.contains("프로젝트 A 비밀 답변"));
        projects.move(room, b);
        denied(HttpStatus.CONFLICT, () -> history.createConversationContext(room, true));
        assertThat(references.resolve(room, reply.getId()).getFirst().available()).isFalse();
        assertThat(references.resolve(room, reply.getId()).getFirst().content()).isNull();
        assertThat(history.createConversationContext(room, false)).extracting(ChatModelMessage::getContent)
                .noneMatch(m -> m.contains("프로젝트 A 비공개 질문"));
        assertThat(messages.findById(reply.getId()).orElseThrow().getContent()).isEqualTo("프로젝트 A 비밀 답변");
        projects.move(room, a);
        service.delete(a, item.id());
        assertThat(references.resolve(room, reply.getId()).getFirst().available()).isFalse();
    }

    @Test
    void editedQuestionCannotBeSavedAsAnOldAutomaticMemory() {
        String a = project(), room = room(a);
        changeSettings(a, true, true, false);
        String original = "백엔드는 Java 21을 사용한다.";
        String corrected = "백엔드는 Java 25를 사용한다.";
        var user = messages.saveAndFlush(new ChatMessage(rooms.findById(room).orElseThrow(), "user", original));
        var admitted = snapshot(room);
        roomService.editUserMessage(room, user.getId(), new com.agent.aiagent.domain.chat.dto.ChatMessageEditRequest(corrected));
        when(model.chatOnce(any())).thenReturn(new ChatModelResponse(
                "[{\"category\":\"TECH_STACK\",\"topic\":\"Java 버전\",\"content\":\"Java 21을 사용한다\"}]", true, List.of()));
        service.autoExtract(admitted, original, "확인했습니다.", user.getId());
        assertThat(service.state(a).count()).isZero();
        assertThat(messages.findById(user.getId()).orElseThrow().getContent()).isEqualTo(corrected);
        assertThat(messages.findById(user.getId()).orElseThrow().getSourceResult()).isNull();
    }

    @Test
    void concurrentDuplicateInsertIsAtomic() throws Exception {
        String a = project();
        CountDownLatch start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<ProjectMemoryService.SaveResult> task = () -> {start.await();return service.create(a, draft("Java", "Java 25", false));};
            Future<ProjectMemoryService.SaveResult> one = pool.submit(task), two = pool.submit(task);
            start.countDown();
            var first = one.get(10, TimeUnit.SECONDS);
            var second = two.get(10, TimeUnit.SECONDS);
            assertThat(first.item().id()).isEqualTo(second.item().id());
            assertThat(first.duplicate()).isNotEqualTo(second.duplicate());
            assertThat(service.state(a).count()).isEqualTo(1);
        }
    }
}

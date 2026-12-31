package com.agent.aiagent.domain.file.service;

import com.agent.aiagent.domain.chat.dto.ChatRoomCreateRequest;
import com.agent.aiagent.domain.chat.repository.ChatProjectRepository;
import com.agent.aiagent.domain.chat.service.ChatProjectService;
import com.agent.aiagent.domain.chat.service.ChatRoomService;
import com.agent.aiagent.domain.file.entity.ChatFile;
import com.agent.aiagent.domain.file.entity.ProjectSharedChunk;
import com.agent.aiagent.domain.file.entity.ProjectSharedFile;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.file.repository.ProjectSharedChunkRepository;
import com.agent.aiagent.domain.file.repository.ProjectSharedFileRepository;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
class ProjectSharedFileIntegrationTest {
    @Autowired ChatProjectService projects;
    @Autowired ChatProjectRepository projectRepo;
    @Autowired ChatRoomService rooms;
    @Autowired ChatFileRepository roomFiles;
    @Autowired ChatFileService chatFileService;
    @Autowired ProjectSharedFileRepository files;
    @Autowired ProjectSharedChunkRepository chunks;
    @Autowired PlatformTransactionManager manager;
    @TempDir Path storage;
    private ProjectFileAnalysis analysis;
    private ProjectSharedFileService service;
    private final Queue<Runnable> tasks = new ConcurrentLinkedQueue<>();
    private final List<String> projectIds = new ArrayList<>();

    @BeforeEach
    void setup() {
        analysis = mock(ProjectFileAnalysis.class);
        ExecutorService executor = mock(ExecutorService.class);
        doAnswer(invocation -> {tasks.add(invocation.getArgument(0)); return null;}).when(executor).execute(any(Runnable.class));
        service = new ProjectSharedFileService(projectRepo, files, chunks, analysis, executor, manager, storage.toString());
    }

    @AfterEach
    void cleanup() {
        for (String project : projectIds) {
            if (!projectRepo.existsById(project)) continue;
            for (var f : files.findAllByProjectIdOrderByCreatedAtDesc(project)) {
                if (f.getStatus() == ProjectSharedFile.Status.ANALYZING) {
                    f.failed("test cleanup");
                    files.saveAndFlush(f);
                }
                service.delete(project, f.getId());
            }
            projects.delete(project);
        }
    }

    private String project() {
        String id = projects.create(new ChatProjectService.Request("Shared-" + UUID.randomUUID(), "", "📁", "#123456", false)).id();
        projectIds.add(id);
        return id;
    }

    private MockMultipartFile upload(String name, String value) {
        return new MockMultipartFile("file", name, "text/plain", value.getBytes(StandardCharsets.UTF_8));
    }

    private static void status(HttpStatus expected, Runnable operation) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(ResponseStatusException.class,
                ex -> assertThat(ex.getStatusCode()).isEqualTo(expected));
    }

    @Test
    void isolatedOriginalsDedupAndRoomLifecycle() throws Exception {
        String a = project(), b = project();
        var one = service.upload(a, upload("fixture.txt", "original"));
        var other = service.upload(a, upload("fixture.txt", "different"));
        var isolated = service.upload(b, upload("fixture.txt", "original"));
        assertThat(service.list(a).files()).hasSize(2);
        assertThat(service.list(a).totalSize()).isEqualTo(17);
        assertThat(tasks).isEmpty();
        verifyNoInteractions(analysis);
        status(HttpStatus.CONFLICT, () -> service.upload(a, upload("renamed.txt", "original")));
        status(HttpStatus.BAD_REQUEST, () -> service.upload(a, upload("../escape.txt", "bad")));
        status(HttpStatus.BAD_REQUEST, () -> service.upload(a, upload("bad.exe", "bad")));
        status(HttpStatus.NOT_FOUND, () -> service.detail(b, one.id()));
        status(HttpStatus.NOT_FOUND, () -> service.download(b, one.id(), false));
        status(HttpStatus.NOT_FOUND, () -> service.delete(b, one.id()));
        status(HttpStatus.NOT_FOUND, () -> service.startAnalysis(b, one.id(), true));
        status(HttpStatus.NOT_FOUND, () -> service.preview(b, one.id(), 0));
        status(HttpStatus.NOT_FOUND, () -> chatFileService.requireChatFile(one.id()));
        status(HttpStatus.CONFLICT, () -> projects.delete(a));
        assertThatThrownBy(() -> projectRepo.deleteById(a)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(service.download(a, one.id(), false).resource().getFile().toPath())
                .hasContent("original");
        assertThat(service.download(b, isolated.id(), false).resource().getFile().toPath())
                .isNotEqualTo(service.download(a, one.id(), false).resource().getFile().toPath());

        String room = rooms.createRoom(new ChatRoomCreateRequest("folder", a)).id();
        String roomFile = roomFiles.saveAndFlush(new ChatFile(room, "room.txt", "room.txt", "fixture", "text/plain", "txt", 1)).getId();
        try {
            projects.move(room, b);
            assertThat(roomFiles.findById(roomFile).orElseThrow().getRoomId()).isEqualTo(room);
            rooms.deleteRoom(room);
            assertThat(service.detail(a, one.id()).id()).isEqualTo(one.id());
        } finally {
            roomFiles.deleteById(roomFile);
        }
        Path path = service.download(a, one.id(), false).resource().getFile().toPath();
        service.delete(a, one.id());
        assertThat(path).doesNotExist();
        assertThat(service.detail(a, other.id()).id()).isEqualTo(other.id());
        status(HttpStatus.NOT_FOUND, () -> service.detail(a, one.id()));
    }

    @Test
    void explicitConsentAsyncRetryAndAtomicReplacement() throws Exception {
        String p = project();
        var f = service.upload(p, upload("notes.txt", "fixture"));
        status(HttpStatus.BAD_REQUEST, () -> service.startAnalysis(p, f.id(), false));
        verifyNoInteractions(analysis);
        when(analysis.prepare(any())).thenThrow(new IllegalStateException("private fixture"))
                .thenReturn(List.of(new ProjectSharedChunk(f.id(), 0, "first", "[0.5]", null, null)))
                .thenThrow(new IllegalStateException("failure"))
                .thenReturn(List.of(new ProjectSharedChunk(f.id(), 0, "second", "[0.7]", null, null)));
        service.startAnalysis(p, f.id(), true);
        status(HttpStatus.CONFLICT, () -> service.delete(p, f.id()));
        status(HttpStatus.CONFLICT, () -> service.startAnalysis(p, f.id(), true));
        tasks.remove().run();
        assertThat(service.detail(p, f.id()).status()).isEqualTo(ProjectSharedFile.Status.FAILED);
        assertThat(service.detail(p, f.id()).errorMessage()).doesNotContain("private fixture");
        service.startAnalysis(p, f.id(), true);
        tasks.remove().run();
        assertThat(service.detail(p, f.id()).chunkCount()).isEqualTo(1);
        assertThat(service.preview(p, f.id(), 0).content()).isEqualTo("first");
        service.startAnalysis(p, f.id(), true);
        tasks.remove().run();
        assertThat(service.detail(p, f.id()).embeddingStatus()).isEqualTo("COMPLETED");
        assertThat(service.preview(p, f.id(), 0).content()).isEqualTo("first");
        service.startAnalysis(p, f.id(), true);
        tasks.remove().run();
        assertThat(service.preview(p, f.id(), 0).content()).isEqualTo("second");
        service.startAnalysis(p, f.id(), true);
        service.recoverInterrupted();
        assertThat(service.detail(p, f.id()).status()).isEqualTo(ProjectSharedFile.Status.FAILED);
        assertThat(service.preview(p, f.id(), 0).content()).isEqualTo("second");
        tasks.clear(); // simulated process restart; queued invocation is no longer running
        Path path = service.download(p, f.id(), false).resource().getFile().toPath();
        service.delete(p, f.id());
        assertThat(path).doesNotExist();
        assertThat(chunks.preview(f.id(), 0)).isEmpty();
    }

    @Test
    void budgetRefusalAndImagePreviewDoNotStartUnapprovedAnalysis() throws Exception {
        String p = project();
        var image = service.upload(p, upload("image.png", "fixture image"));
        assertThat(image.status()).isEqualTo(ProjectSharedFile.Status.PREVIEW_ONLY);
        status(HttpStatus.BAD_REQUEST, () -> service.startAnalysis(p, image.id(), true));
        assertThat(service.download(p, image.id(), true).extension()).isEqualTo("png");
        var document = service.upload(p, upload("notes.txt", "fixture"));
        status(HttpStatus.NOT_FOUND, () -> service.download(p, document.id(), true));
        when(analysis.prepare(any())).thenThrow(new com.agent.aiagent.domain.usage.BudgetBlockedException("fixture"));
        service.startAnalysis(p, document.id(), true);
        tasks.remove().run();
        assertThat(service.detail(p, document.id()).status()).isEqualTo(ProjectSharedFile.Status.FAILED);
        assertThat(service.detail(p, document.id()).errorMessage()).contains("비용 한도");
        assertThat(service.detail(p, document.id()).chunkCount()).isZero();
        assertThat(tasks).isEmpty();
        verify(analysis, times(1)).prepare(any());
    }

    @Test
    void deletionIntentSurvivesFilesystemFailureAndConcurrentProjectDeletion() throws Exception {
        String p = project();
        var f = service.upload(p, upload("notes.txt", "fixture"));
        Path path = service.download(p, f.id(), false).resource().getFile().toPath();
        Files.delete(path);
        Files.createDirectory(path);
        Files.writeString(path.resolve("child"), "fixture");
        status(HttpStatus.INTERNAL_SERVER_ERROR, () -> service.delete(p, f.id()));
        assertThat(service.detail(p, f.id()).status()).isEqualTo(ProjectSharedFile.Status.DELETE_PENDING);
        status(HttpStatus.CONFLICT, () -> projects.delete(p));
        status(HttpStatus.NOT_FOUND, () -> service.download(p, f.id(), false));
        Files.delete(path.resolve("child"));
        Files.delete(path);
        service.delete(p, f.id());
        projects.delete(p);

        String race = project();
        CountDownLatch go = new CountDownLatch(1);
        AtomicReference<String> winner = new AtomicReference<>();
        try (var pool = Executors.newFixedThreadPool(2)) {
            Future<?> create = pool.submit(() -> {
                go.await();
                try {winner.set(service.upload(race, upload("race.txt", "fixture")).id());}
                catch (ResponseStatusException ex) {assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);}
                return null;
            });
            Future<?> delete = pool.submit(() -> {
                go.await();
                try {projects.delete(race);}
                catch (ResponseStatusException ex) {assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);}
                return null;
            });
            go.countDown();
            create.get(15, TimeUnit.SECONDS);
            delete.get(15, TimeUnit.SECONDS);
        }
        if (winner.get() == null) assertThat(projectRepo.existsById(race)).isFalse();
        else assertThat(service.detail(race, winner.get()).id()).isEqualTo(winner.get());
    }
}

package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatRoomCreateRequest;
import com.agent.aiagent.domain.chat.dto.ChatRoomModelSelection;
import com.agent.aiagent.domain.chat.dto.ChatRoomPinnedUpdateRequest;
import com.agent.aiagent.domain.chat.dto.ChatSearchResponse;
import com.agent.aiagent.domain.chat.entity.ChatMessage;
import com.agent.aiagent.domain.chat.repository.ChatMessageRepository;
import com.agent.aiagent.domain.chat.repository.ChatProjectRepository;
import com.agent.aiagent.domain.chat.repository.ChatRoomRepository;
import com.agent.aiagent.domain.file.entity.ChatFile;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.provider.chat.ModelProviderType;
import com.agent.aiagent.settings.service.ChatPersonaService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.AdditionalAnswers.delegatesTo;

@SpringBootTest
class ChatProjectIntegrationTest {
    @Autowired private ChatProjectService projects;
    @Autowired private ChatProjectRepository projectRepository;
    @Autowired private ChatRoomService chatRooms;
    @Autowired private ChatRoomRepository rooms;
    @Autowired private ChatMessageRepository messages;
    @Autowired private ChatFileRepository files;
    @Autowired private ChatPersonaService personas;
    @Autowired private ChatSearchService search;
    @Autowired private PlatformTransactionManager manager;

    private ChatProjectService.Request request(String name, boolean favorite) {
        return new ChatProjectService.Request(name, "description", "📁", "#64748b", favorite);
    }

    @Test
    void crudGroupingSearchAndDeletionPreserveRoomAndContent() {
        String tag = "ProjectFixture-" + UUID.randomUUID();
        List<String> pids = new ArrayList<>();
        List<String> rids = new ArrayList<>();
        List<String> mids = new ArrayList<>();
        List<String> fids = new ArrayList<>();
        try {
            var a = projects.create(request(tag + " A", false)); pids.add(a.id());
            var b = projects.create(request(tag + " B", true)); pids.add(b.id());
            assertThat(projects.list().stream().filter(p -> pids.contains(p.id())).map(ChatProjectService.Response::id))
                    .containsExactly(b.id(), a.id());
            assertStatus(HttpStatus.CONFLICT, () -> projects.create(request((" " + tag + " A ").toUpperCase(), false)));
            assertStatus(HttpStatus.BAD_REQUEST, () -> projects.create(request("   ", false)));
            assertStatus(HttpStatus.CONFLICT, () -> projects.update(a.id(), request(tag + " B", false)));
            assertThat(projects.update(a.id(), new ChatProjectService.Request(tag + " A renamed", "new", "🎬", "#123456", false))
                    .description()).isEqualTo("new");
            assertThat(projects.favorite(a.id(), true).favorite()).isTrue();
            String general = chatRooms.createRoom(new ChatRoomCreateRequest(tag, null)).id(); rids.add(general);
            String linked = chatRooms.createRoom(new ChatRoomCreateRequest(tag, a.id())).id(); rids.add(linked);
            assertThat(chatRooms.getRoom(linked).projectId()).isEqualTo(a.id());
            assertThat(chatRooms.getRoom(general).projectId()).isNull();
            assertThat(projects.list().stream().filter(p -> p.id().equals(a.id())).findFirst().orElseThrow().roomCount()).isEqualTo(1);

            var room = rooms.findById(linked).orElseThrow();
            String mid = messages.saveAndFlush(new ChatMessage(room, "user", "question " + tag, "video-result", "source-result")).getId();
            mids.add(mid);
            String fid = files.saveAndFlush(new ChatFile(linked, "fixture.txt", "fixture.txt", "fixture-path", "text/plain", "txt", 12)).getId();
            fids.add(fid);
            personas.assignModels(linked, new ChatRoomModelSelection(ModelProviderType.OLLAMA, "fixture", null, null));
            chatRooms.updatePinned(linked, new ChatRoomPinnedUpdateRequest(true));
            var original = chatRooms.getRoom(linked);
            assertThat(search.search(tag, 0, 20, a.id()).items()).extracting(ChatSearchResponse.Hit::roomId).containsExactly(linked);
            assertThat(search.search(tag, 0, 20, "general").items()).extracting(ChatSearchResponse.Hit::roomId).containsExactly(general);
            assertThat(search.search(tag, 0, 20).items()).extracting(ChatSearchResponse.Hit::roomId).containsExactlyInAnyOrder(general, linked);
            assertThat(search.search(tag, 0, 20, a.id()).items().getFirst().projectName()).endsWith("A renamed");

            assertThat(projects.move(linked, b.id()).projectId()).isEqualTo(b.id());
            assertThat(projects.move(linked, null).projectId()).isNull();
            assertThat(projects.move(general, b.id()).projectId()).isEqualTo(b.id());
            projects.move(linked, b.id());
            projects.delete(b.id()); pids.remove(b.id());
            assertThat(chatRooms.getRoom(linked).projectId()).isNull();
            assertThat(chatRooms.getRoom(general).projectId()).isNull();
            assertThat(chatRooms.getRoom(linked).id()).isEqualTo(linked);
            assertThat(chatRooms.getRoom(linked).pinned()).isTrue();
            assertThat(chatRooms.getRoom(linked).modelSelection()).isEqualTo(original.modelSelection());
            assertThat(chatRooms.getRoom(linked).personaId()).isEqualTo(original.personaId());
            assertThat(chatRooms.getRoom(linked).updatedAt()).isEqualTo(original.updatedAt());
            assertThat(messages.findById(mid).orElseThrow().getContent()).isEqualTo("question " + tag);
            assertThat(messages.findById(mid).orElseThrow().getVideoResult()).isEqualTo("video-result");
            assertThat(messages.findById(mid).orElseThrow().getSourceResult()).isEqualTo("source-result");
            assertThat(files.findById(fid).orElseThrow().getRoomId()).isEqualTo(linked);
            assertStatus(HttpStatus.NOT_FOUND, () -> projects.move(linked, b.id()));
            assertStatus(HttpStatus.NOT_FOUND, () -> chatRooms.createRoom(new ChatRoomCreateRequest("missing", b.id())));
            projects.delete(a.id()); pids.remove(a.id()); // empty
        } finally {
            mids.forEach(messages::deleteById);
            fids.forEach(files::deleteById);
            rids.forEach(rooms::deleteById);
            pids.forEach(projects::delete);
        }
    }

    @Test
    void activeLeaseBlocksMutationAndFailedDeleteRollsBackMembership() {
        var project = projects.create(request("ProjectFixture-" + UUID.randomUUID(), false));
        String room = chatRooms.createRoom(new ChatRoomCreateRequest("fixture", project.id())).id();
        try {
            try (var lease = personas.begin(room)) {
                assertStatus(HttpStatus.CONFLICT, () -> projects.move(room, null));
                assertStatus(HttpStatus.CONFLICT, () -> projects.delete(project.id()));
                assertThat(chatRooms.getRoom(room).projectId()).isEqualTo(project.id());
            }
            var failingRepo = mock(ChatProjectRepository.class, delegatesTo(projectRepository));
            doThrow(new IllegalStateException("forced rollback")).when(failingRepo).delete(any());
            var failing = new ChatProjectService(failingRepo, rooms, personas, manager);
            assertThatThrownBy(() -> failing.delete(project.id())).isInstanceOf(IllegalStateException.class);
            assertThat(chatRooms.getRoom(room).projectId()).isEqualTo(project.id());
            assertThat(projectRepository.existsById(project.id())).isTrue();
            projects.delete(project.id());
            assertThat(chatRooms.getRoom(room).projectId()).isNull();
        } finally {
            rooms.deleteById(room);
            if (projectRepository.existsById(project.id())) projects.delete(project.id());
        }
    }

    @Test
    void concurrentCreateAndDeleteCannotLeaveDanglingRoom() throws Exception {
        var project = projects.create(request("ProjectFixture-" + UUID.randomUUID(), false));
        var start = new CountDownLatch(1);
        String roomId = null;
        try (var pool = Executors.newFixedThreadPool(2)) {
            Future<String> create = pool.submit(() -> {
                start.await();
                try {return chatRooms.createRoom(new ChatRoomCreateRequest("fixture", project.id())).id();}
                catch (ResponseStatusException denied) {
                    assertThat(denied.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                    return null;
                }
            });
            Future<?> delete = pool.submit(() -> {start.await(); projects.delete(project.id()); return null;});
            start.countDown();
            roomId = create.get(15, TimeUnit.SECONDS);
            delete.get(15, TimeUnit.SECONDS);
            assertThat(projectRepository.existsById(project.id())).isFalse();
            if (roomId != null) assertThat(chatRooms.getRoom(roomId).projectId()).isNull();
        } finally {
            if (roomId != null) rooms.deleteById(roomId);
            if (projectRepository.existsById(project.id())) projects.delete(project.id());
        }
    }

    @Test
    void concurrentMoveAndDeleteAndRestrictiveForeignKey() throws Exception {
        var project = projects.create(request("ProjectFixture-" + UUID.randomUUID(), false));
        String room = chatRooms.createRoom(new ChatRoomCreateRequest("fixture", project.id())).id();
        try {
            // Verify the database itself refuses deleting a linked project.
            assertThatThrownBy(() -> projectRepository.deleteById(project.id()))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThat(chatRooms.getRoom(room).projectId()).isEqualTo(project.id());
            projects.move(room, null);
            var start = new CountDownLatch(1);
            try (var pool = Executors.newFixedThreadPool(2)) {
                Future<?> move = pool.submit(() -> {
                    start.await();
                    try {projects.move(room, project.id());}
                    catch (ResponseStatusException denied) {
                        assertThat(denied.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                    }
                    return null;
                });
                Future<?> delete = pool.submit(() -> {start.await(); projects.delete(project.id()); return null;});
                start.countDown();
                move.get(15, TimeUnit.SECONDS);
                delete.get(15, TimeUnit.SECONDS);
            }
            assertThat(projectRepository.existsById(project.id())).isFalse();
            assertThat(chatRooms.getRoom(room).projectId()).isNull();
        } finally {
            rooms.deleteById(room);
            if (projectRepository.existsById(project.id())) projects.delete(project.id());
        }
    }

    private static void assertStatus(HttpStatus status, Runnable task) {
        assertThatThrownBy(task::run).isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(status));
    }
}

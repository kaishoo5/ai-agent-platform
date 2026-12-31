package com.agent.aiagent.settings.service;

import com.agent.aiagent.domain.chat.entity.ChatRoom;
import com.agent.aiagent.domain.chat.repository.ChatRoomRepository;
import com.agent.aiagent.domain.chat.service.ChatRoomService;
import com.agent.aiagent.settings.dto.ChatPersonaRequest;
import com.agent.aiagent.settings.repository.AppSettingRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class ChatPersonaPersistenceTest {

    @Autowired private ChatPersonaService service;
    @Autowired private ChatRoomService chatRooms;
    @Autowired private ChatRoomRepository rooms;
    @Autowired private AppSettingRepository settings;

    @Test
    void defaultsRoomIsolationSnapshotAndDeletionUseActualDatabase() {
        String previous = settings.findById(ChatPersonaService.DEFAULT_KEY)
                .map(setting -> setting.getValue()).orElse("");
        List<String> ids = new ArrayList<>();
        List<String> roomIds = new ArrayList<>();
        String tag = UUID.randomUUID().toString();
        try {
            String legacy = rooms.save(new ChatRoom("legacy " + tag)).getId();
            roomIds.add(legacy);
            var first = service.create(request("Backend " + tag, "first\nrole", true));
            ids.add(first.id());
            var second = service.create(request("Frontend " + tag, "second role", false));
            ids.add(second.id());

            String one = chatRooms.createRoom(null).id();
            roomIds.add(one);
            assertThat(chatRooms.getRoom(one).personaId()).isEqualTo(first.id());
            assertThat(chatRooms.getRoom(legacy).personaId()).isNull();

            service.defaultRole(second.id(), true);
            String two = chatRooms.createRoom(null).id();
            roomIds.add(two);
            assertThat(chatRooms.getRoom(two).personaId()).isEqualTo(second.id());
            assertThat(chatRooms.getRoom(one).personaId()).isEqualTo(first.id());
            assertThat(service.detail(first.id()).linkedRoomCount()).isEqualTo(1);
            assertThat(service.list(tag.toUpperCase()).stream().map(p -> p.id()).toList())
                    .containsExactly(second.id(), first.id());

            try (var active = service.begin(one); var concurrent = service.begin(one); var other = service.begin(two)) {
                assertThat(active.instructions()).isEqualTo("first\nrole");
                assertThat(other.instructions()).isEqualTo("second role");
                assertConflict(() -> service.assign(one, null));
                assertConflict(() -> service.delete(first.id()));
                service.update(first.id(), request("Backend updated " + tag, "new version", false));
                assertThat(active.instructions()).isEqualTo("first\nrole");
                active.close(); // idempotent and a second request is still active.
                assertConflict(() -> service.assign(one, second.id()));
            }
            try (var later = service.begin(one)) {
                assertThat(later.instructions()).isEqualTo("new version");
            }

            var copy = service.duplicate(first.id());
            ids.add(copy.id());
            assertThat(copy.id()).isNotEqualTo(first.id());
            assertThat(copy.instructions()).isEqualTo("new version");
            assertThat(copy.defaultRole()).isFalse();

            service.assign(legacy, first.id());
            assertThat(service.detail(first.id()).linkedRoomCount()).isEqualTo(2);
            service.delete(first.id());
            ids.remove(first.id());
            assertThat(chatRooms.getRoom(one).personaId()).isNull();
            assertThat(chatRooms.getRoom(legacy).personaId()).isNull();
            assertThat(chatRooms.getRoom(two).personaId()).isEqualTo(second.id());
            service.assign(two, null);
            assertThat(chatRooms.getRoom(two).personaId()).isNull();
            service.defaultRole(second.id(), false);
            String three = chatRooms.createRoom(null).id();
            roomIds.add(three);
            assertThat(chatRooms.getRoom(three).personaId()).isNull();
            service.defaultRole(second.id(), true);
            service.delete(second.id());
            ids.remove(second.id());
            assertThat(settings.findById(ChatPersonaService.DEFAULT_KEY).orElseThrow().getValue()).isEmpty();
        } finally {
            roomIds.forEach(rooms::deleteById);
            ids.forEach(service::delete);
            if (!previous.isEmpty()) {
                service.defaultRole(previous, true);
            }
        }
    }

    @Test
    void validatesRequiredFieldsSizeAndUnknownRoles() {
        assertBad(() -> service.create(request(" ", "instruction", false)));
        assertBad(() -> service.create(request("name", "\u00A0", false)));
        assertBad(() -> service.create(request("name", "a".repeat(8001), false)));
        assertBad(() -> service.create(new ChatPersonaRequest("name", "", "", "instructions", false)));
        assertThatThrownBy(() -> service.detail(UUID.randomUUID().toString()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    private ChatPersonaRequest request(String name, String instructions, boolean defaultRole) {
        return new ChatPersonaRequest(name, "설명", "🛠️", instructions, defaultRole);
    }

    private void assertConflict(Runnable task) {
        assertThatThrownBy(task::run).isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    private void assertBad(Runnable task) {
        assertThatThrownBy(task::run).isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }
}

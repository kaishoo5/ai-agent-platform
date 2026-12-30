package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatRoomTitleUpdateRequest;
import com.agent.aiagent.domain.chat.entity.ChatRoom;
import com.agent.aiagent.domain.chat.repository.ChatRoomRepository;
import com.agent.aiagent.settings.service.ChatTitleSettingsService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class ChatTitlePersistenceTest {

    @Autowired private ChatRoomRepository rooms;
    @Autowired private ChatRoomService service;
    @Autowired private ChatTitleSettingsService settings;
    @Autowired private EntityManager em;

    @Test
    void claimIsSingleAndManualTitleWinsEvenIfDefaultText() {
        String id = rooms.saveAndFlush(new ChatRoom("새 채팅")).getId();
        assertThat(rooms.claimAutoTitle(id)).isEqualTo(1);
        assertThat(rooms.claimAutoTitle(id)).isZero();
        em.clear();
        service.updateTitle(id, new ChatRoomTitleUpdateRequest("새 채팅"));
        em.flush();
        em.clear();
        assertThat(rooms.finishAutoTitle(id, "AI 제목")).isZero();
        ChatRoom room = rooms.findById(id).orElseThrow();
        assertThat(room.getTitle()).isEqualTo("새 채팅");
        assertThat(room.getTitleState()).isEqualTo("MANUAL");
    }

    @Test
    void deletedRoomCannotBeRecreatedAndCompletedRoomCannotBeClaimed() {
        String id = rooms.saveAndFlush(new ChatRoom("새 채팅")).getId();
        assertThat(rooms.claimAutoTitle(id)).isEqualTo(1);
        assertThat(rooms.finishAutoTitle(id, "첫 제목")).isEqualTo(1);
        assertThat(rooms.claimAutoTitle(id)).isZero();
        em.clear();
        assertThat(rooms.findById(id)).get().extracting(ChatRoom::getTitle).isEqualTo("첫 제목");

        String deleted = rooms.saveAndFlush(new ChatRoom("새 채팅")).getId();
        assertThat(rooms.claimAutoTitle(deleted)).isEqualTo(1);
        em.clear();
        service.deleteRoom(deleted);
        em.flush();
        assertThat(rooms.finishAutoTitle(deleted, "제목")).isZero();
    }

    @Test
    void settingsPersistAndCustomRoomsAreNeverClaimed() {
        settings.update(false);
        em.flush();
        em.clear();
        assertThat(settings.isEnabled()).isFalse();
        settings.update(true);
        em.flush();
        em.clear();
        assertThat(settings.isEnabled()).isTrue();
        String id = rooms.saveAndFlush(new ChatRoom("수동 제목")).getId();
        assertThat(rooms.claimAutoTitle(id)).isZero();
    }
}

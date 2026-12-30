package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatSearchResponse;
import com.agent.aiagent.domain.chat.entity.ChatMessage;
import com.agent.aiagent.domain.chat.entity.ChatRoom;
import com.agent.aiagent.domain.chat.repository.ChatMessageRepository;
import com.agent.aiagent.domain.chat.repository.ChatRoomRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Transactional
class ChatSearchServiceTest {

    @Autowired private ChatSearchService service;
    @Autowired private ChatRoomRepository rooms;
    @Autowired private ChatMessageRepository messages;
    @Autowired private EntityManager em;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void titleFirstThenLastConversationAndOneResultPerRoom() {
        ChatRoom title = room("Korean 통합 AlphaSearch");
        message(title, "user", "alphaSearch 오래된 질문", 1);
        ChatMessage newestMatching = message(title, "assistant", "최근 ALPHASEARCH 답변", 2);
        ChatRoom recent = room("메시지 결과");
        ChatMessage matching = message(recent, "user", "alphasearch 질문", 3);
        message(recent, "assistant", "더 최근이지만 검색어 없음", 5);
        ChatRoom older = room("응답 결과");
        message(older, "assistant", "AlphaSearch 답변", 4);

        var result = service.search(" ALPHASEARCH ", 0, 20);

        assertThat(result.items()).extracting(ChatSearchResponse.Hit::roomId)
                .containsExactly(title.getId(), recent.getId(), older.getId());
        assertThat(result.items().getFirst().titleMatched()).isTrue();
        assertThat(result.items().getFirst().messageId()).isEqualTo(newestMatching.getId());
        assertThat(result.items().get(1).messageId()).isEqualTo(matching.getId());
        assertThat(result.items().get(1).lastConversationAt()).isEqualTo(at(5));
        assertThat(result.hasMore()).isFalse();
    }

    @Test
    void koreanAndLiteralSpecialCharactersAreMatchedWithoutWildcardExpansion() {
        ChatRoom literal = room("특수 검색");
        ChatMessage message = message(literal, "assistant", "한국어 SYM%_!\\' 검색", 1);
        ChatRoom similar = room("기타");
        message(similar, "user", "SYMXZ!\\' 검색", 2);

        var korean = service.search("한국어", 0, 20);
        assertThat(korean.items()).extracting(ChatSearchResponse.Hit::roomId).containsExactly(literal.getId());

        var special = service.search("sym%_!\\'", 0, 20);
        assertThat(special.items()).extracting(ChatSearchResponse.Hit::messageId).containsExactly(message.getId());
        assertThat(special.items().getFirst().preview()).contains("SYM%_!\\'");
        assertThat(service.search("' OR 1=1 --", 0, 20).items()).isEmpty();
    }

    @Test
    void previewIsBoundedAndContainsMatchFarInsideLongMessage() {
        ChatRoom room = room("긴 메시지");
        ChatMessage target = message(room, "assistant",
                "x".repeat(1500) + "찾을문구SEARCH" + "y".repeat(1500), 1);

        var hit = service.search("찾을문구search", 0, 20).items().getFirst();
        assertThat(hit.messageId()).isEqualTo(target.getId());
        assertThat(hit.messageRole()).isEqualTo("assistant");
        assertThat(hit.preview()).startsWith("…").endsWith("…")
                .contains("찾을문구SEARCH").hasSizeLessThanOrEqualTo(322);
    }

    @Test
    void paginationAndRecentSearchReturnDistinctRoomsAndExcludeDeletedRooms() {
        ChatRoom first = room("PageToken");
        message(first, "user", "first", 1);
        ChatRoom second = room("PageToken");
        message(second, "assistant", "second", 2);
        ChatRoom third = room("PageToken");
        message(third, "user", "third", 3);
        ChatRoom deleted = room("PageToken");
        rooms.delete(deleted);
        em.flush();

        var p0 = service.search("PageToken", 0, 2);
        var p1 = service.search("PageToken", 1, 2);
        assertThat(p0.items()).extracting(ChatSearchResponse.Hit::roomId).containsExactly(third.getId(), second.getId());
        assertThat(p0.hasMore()).isTrue();
        assertThat(p1.items()).extracting(ChatSearchResponse.Hit::roomId).containsExactly(first.getId());
        assertThat(p1.hasMore()).isFalse();

        var recent = service.search(" ", 0, 3);
        assertThat(recent.items()).extracting(ChatSearchResponse.Hit::roomId).containsExactly(third.getId(), second.getId(), first.getId());
        assertThat(recent.items()).allSatisfy(hit -> {
            assertThat(hit.messageId()).isNull();
            assertThat(hit.preview()).isNull();
        });
    }

    @Test
    void roleFilterAndInvalidPageLimits() {
        ChatRoom ignored = room("기타 역할");
        message(ignored, "system", "HiddenRoleToken", 1);
        assertThat(service.search("HiddenRoleToken", 0, 20).items()).isEmpty();
        assertThatThrownBy(() -> service.search("x", -1, 20)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.search("x", 0, 101)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.search("x".repeat(201), 0, 20)).isInstanceOf(ResponseStatusException.class);
    }

    private ChatRoom room(String title) {
        return rooms.saveAndFlush(new ChatRoom(title));
    }

    private ChatMessage message(ChatRoom room, String role, String content, int minute) {
        ChatMessage message = messages.saveAndFlush(new ChatMessage(room, role, content));
        jdbc.update("UPDATE chat_message SET CREATED_AT = ? WHERE ID = ?", at(minute), message.getId());
        return message;
    }

    private LocalDateTime at(int minute) {
        return LocalDateTime.of(2090, 1, 1, 0, minute);
    }
}

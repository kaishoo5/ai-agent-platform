package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;
import com.agent.aiagent.domain.chat.entity.ChatMessage;
import com.agent.aiagent.domain.chat.entity.ChatRoom;
import com.agent.aiagent.domain.chat.repository.ChatMessageRepository;
import com.agent.aiagent.domain.chat.repository.ChatRoomRepository;
import com.agent.aiagent.infra.provider.gemini.GeminiChatModelProvider;
import com.agent.aiagent.infra.provider.ollama.OllamaChatModelProvider;
import com.agent.aiagent.infra.provider.router.RoutingChatModelProvider;
import com.agent.aiagent.provider.chat.*;
import com.agent.aiagent.settings.service.ChatTitleSettingsService;
import com.agent.aiagent.settings.service.ModelSettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ChatAutoTitleServiceTest {

    private final ChatRoomRepository rooms = mock(ChatRoomRepository.class);
    private final ChatMessageRepository messages = mock(ChatMessageRepository.class);
    private final ChatTitleSettingsService settings = mock(ChatTitleSettingsService.class);
    private final ChatModelProvider provider = mock(ChatModelProvider.class);
    private final List<Runnable> tasks = new ArrayList<>();
    private final ChatAutoTitleService service =
            new ChatAutoTitleService(rooms, messages, settings, provider, tasks::add);
    private final ChatRequest request = mock(ChatRequest.class);

    @BeforeEach
    void setup() {
        when(request.getRoomId()).thenReturn("room");
        when(rooms.claimAutoTitle("room")).thenReturn(1, 0);
        ChatRoom running = mock(ChatRoom.class);
        when(running.getTitleState()).thenReturn("RUNNING");
        when(rooms.findById("room")).thenReturn(Optional.of(running));
        when(messages.findFirstByRoomIdAndRoleOrderByCreatedAtAsc("room", "user"))
                .thenReturn(Optional.of(new ChatMessage(new ChatRoom("새 채팅"), "user", "Redis 연결 오류 해결")));
        when(settings.isEnabled()).thenReturn(true);
    }

    @Test
    void firstReplyIsAsynchronousAndClaimedOnlyOnce() {
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("제목: \"**Redis 연결 문제** ✨\"", true, List.of()));
        service.afterReply(request, "답변");
        service.afterReply(request, "두 번째 답변");
        verifyNoInteractions(rooms, provider);
        tasks.forEach(Runnable::run);
        verify(provider).chatOnce(any());
        verify(rooms).finishAutoTitle("room", "Redis 연결 문제");
    }

    @Test
    void failedModelUsesQuestionAndSettingOffSkipsModel() {
        when(provider.chatOnce(any())).thenThrow(new IllegalStateException());
        service.generate("room", "답변");
        verify(rooms).finishAutoTitle("room", "Redis 연결 오류 해결");
        when(rooms.claimAutoTitle("room")).thenReturn(1);
        when(settings.isEnabled()).thenReturn(false);
        service.generate("room", "답변");
        verify(provider, times(1)).chatOnce(any());
        verify(rooms, times(2)).finishAutoTitle("room", "Redis 연결 오류 해결");
    }

    @Test
    void emptyFailedAndRegeneratedRepliesAreNotScheduled() {
        service.afterReply(request, "");
        when(request.isAutoTitleSuppressed()).thenReturn(true);
        service.afterReply(request, "오류 안내");
        when(request.isAutoTitleSuppressed()).thenReturn(false);
        when(request.isRegenerate()).thenReturn(true);
        service.afterReply(request, "재생성");
        assertThat(tasks).isEmpty();
        verifyNoInteractions(rooms, provider);
    }

    @Test
    void deletedBeforeModelCallSkipsProvider() {
        when(rooms.findById("room")).thenReturn(Optional.empty());
        service.generate("room", "답변");
        verifyNoInteractions(provider);
    }

    @ParameterizedTest
    @EnumSource(ModelProviderType.class)
    void configuredTextProviderReceivesOnlyBoundedTextAndNoTools(ModelProviderType type) {
        var ollama = mock(OllamaChatModelProvider.class);
        var gemini = mock(GeminiChatModelProvider.class);
        var models = mock(ModelSettingsService.class);
        boolean isGemini = type == ModelProviderType.GEMINI;
        when(models.getTextModel()).thenReturn(isGemini ? "gemini:test" : "ollama:test");
        ChatModelProvider active = isGemini ? gemini : ollama;
        when(active.chatOnce(any())).thenReturn(new ChatModelResponse("제목", true, List.of()));
        var routing = new RoutingChatModelProvider(ollama, gemini, models);
        var titles = new ChatAutoTitleService(rooms, messages, settings, routing, tasks::add);
        titles.afterReply(request, "가".repeat(5000));
        tasks.getFirst().run();
        var capture = ArgumentCaptor.forClass(ChatModelRequest.class);
        verify(active).chatOnce(capture.capture());
        verifyNoInteractions(isGemini ? ollama : gemini);
        ChatModelRequest sent = capture.getValue();
        assertThat(sent.modelType()).isEqualTo(ChatModelType.TEXT);
        assertThat(sent.maxOutputTokens()).isEqualTo(64);
        assertThat(sent.tools()).isEmpty();
        assertThat(sent.messages()).hasSize(2).allSatisfy(message -> assertThat(message.getImages()).isNull());
        assertThat(sent.messages().get(1).getContent()).endsWith("가".repeat(1600));
        assertThat(sent.messages().get(1).getContent()).doesNotContain("가".repeat(1601));
    }

    @Test
    void titleCleanupUsesUnicodeLength() {
        assertThat(ChatAutoTitleService.clean("## 제목: \"안녕하세요\n반갑습니다\" ✨")).isEqualTo("안녕하세요 반갑습니다");
        assertThat(ChatAutoTitleService.clean("가".repeat(100))).hasSize(30);
    }
}

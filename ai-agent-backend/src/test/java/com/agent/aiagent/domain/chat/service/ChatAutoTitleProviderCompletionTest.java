package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;
import com.agent.aiagent.domain.chat.entity.ChatRoom;
import com.agent.aiagent.domain.chat.repository.ChatRoomRepository;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.memory.service.AgentMemoryService;
import com.agent.aiagent.infra.gemini.GeminiClient;
import com.agent.aiagent.infra.ollama.OllamaClient;
import com.agent.aiagent.infra.provider.gemini.GeminiChatModelProvider;
import com.agent.aiagent.infra.provider.ollama.OllamaChatModelProvider;
import com.agent.aiagent.infra.provider.ollama.OllamaToolMapper;
import com.agent.aiagent.infra.provider.ollama.dto.OllamaChatMessage;
import com.agent.aiagent.infra.provider.ollama.dto.OllamaChatResponse;
import com.agent.aiagent.provider.chat.*;
import com.agent.aiagent.settings.service.ChatTitleSettingsService;
import com.agent.aiagent.settings.service.ModelSettingsService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Flux;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ChatAutoTitleProviderCompletionTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final GeminiClient geminiClient = mock(GeminiClient.class);
    private final ModelSettingsService models = mock(ModelSettingsService.class);
    private final GeminiChatModelProvider gemini = new GeminiChatModelProvider(geminiClient, mapper, models);
    private final ChatModelRequest model = new ChatModelRequest(ChatModelType.TEXT,
            List.of(new ChatModelMessage("user", "question")), List.of());
    private final ChatPersistenceService persistence = mock(ChatPersistenceService.class);
    private final ChatAutoTitleService titles = mock(ChatAutoTitleService.class);

    @Test
    void geminiStopOnlyEventIsPreservedAndCompletesPreviouslyStreamedText() {
        when(models.getTextModel()).thenReturn("gemini:test");
        mockGeminiStream(Flux.just(event("정상 답변", ""), event("", "STOP")));
        List<ChatModelResponse> responses = gemini.chat(model).collectList().block();
        assertThat(responses).hasSize(2);
        assertThat(responses.getLast().content()).isEmpty();
        assertThat(responses.getLast().done()).isTrue();
        assertThat(responses.getLast().completedNormally()).isTrue();

        ChatRequest request = request("질문");
        SseEmitter emitter = mock(SseEmitter.class);
        streaming(gemini, titles).execute(emitter, request, model, List.of(), List.of());
        verify(titles).afterReply(request, "정상 답변");
        verify(persistence).saveAssistantMessage("room", "정상 답변", null, null);
        verify(emitter).complete();
    }

    @Test
    void geminiStopWithTextStillCompletesAndEmptyStopAloneDoesNotCreateTitle() {
        when(models.getTextModel()).thenReturn("gemini:test");
        mockGeminiStream(Flux.just(event("정상 답변", "STOP")));
        ChatRequest successful = request("질문");
        streaming(gemini, titles).execute(mock(SseEmitter.class), successful, model, List.of(), List.of());
        verify(titles).afterReply(successful, "정상 답변");

        mockGeminiStream(Flux.just(event("", "STOP")));
        streaming(gemini, titles).execute(mock(SseEmitter.class), request("빈 답변"), model, List.of(), List.of());
        verifyNoMoreInteractions(titles);
    }

    @Test
    void geminiMissingFinishSignalNeverSchedulesTitle() {
        when(models.getTextModel()).thenReturn("gemini:test");
        mockGeminiStream(Flux.just(event("일부 답변", ""), mapper.readTree("{\"usageMetadata\":{}}")));
        assertThat(gemini.chat(model).collectList().block()).hasSize(1);
        streaming(gemini, titles).execute(mock(SseEmitter.class), request("질문"), model, List.of(), List.of());
        verifyNoInteractions(titles);
    }

    @ParameterizedTest
    @ValueSource(strings = {"SAFETY", "MAX_TOKENS", "RECITATION", "OTHER", "BLOCKLIST", "MALFORMED_FUNCTION_CALL"})
    void geminiAbnormalTerminalEventsKeepSseOutputButNeverCreateTitle(String reason) {
        when(models.getTextModel()).thenReturn("gemini:test");
        mockGeminiStream(Flux.just(event("일부 답변", ""), event("", reason)));
        List<ChatModelResponse> responses = gemini.chat(model).collectList().block();
        assertThat(responses).hasSize(2);
        assertThat(responses.getLast().done()).isTrue();
        assertThat(responses.getLast().completedNormally()).isFalse();

        SseEmitter emitter = mock(SseEmitter.class);
        ChatRequest request = request("질문");
        streaming(gemini, titles).execute(emitter, request, model, List.of(), List.of());
        assertThat(request.isAutoTitleSuppressed()).isTrue();
        verify(persistence).saveAssistantMessage("room", "일부 답변", null, null);
        verify(emitter).complete();
        verifyNoInteractions(titles);

        mockGeminiStream(Flux.just(event("일부 답변", reason)));
        streaming(gemini, titles).execute(mock(SseEmitter.class), request("질문"), model, List.of(), List.of());
        verifyNoInteractions(titles);
    }

    @ParameterizedTest
    @ValueSource(strings = {"STOP", "SAFETY", "MAX_TOKENS", "OTHER", ""})
    void geminiNonStreamingSeparatesNormalStatusFromCompletion(String reason) {
        when(models.getTextModel()).thenReturn("gemini:test");
        when(geminiClient.generateContent(model.messages(), model.tools(), "test")).thenReturn(event("답변", reason));
        ChatModelResponse reply = gemini.chatOnce(model);
        assertThat(reply.done()).isTrue();
        assertThat(reply.completedNormally()).isEqualTo("STOP".equals(reason));
        assertThat(reply.content()).isEqualTo("답변");

        ChatModelRequest brief = new ChatModelRequest(ChatModelType.TEXT, model.messages(), List.of(), 64);
        when(geminiClient.generateBriefContent(brief.messages(), "test", 64)).thenReturn(event("제목", reason));
        ChatModelResponse title = gemini.chatOnce(brief);
        assertThat(title.done()).isTrue();
        assertThat(title.completedNormally()).isEqualTo("STOP".equals(reason));
    }

    @Test
    void ollamaLegacyDoneOnlyEventStillCompletesNormally() {
        var client = mock(OllamaClient.class);
        when(models.getTextModel()).thenReturn("ollama:test");
        var ollama = new OllamaChatModelProvider(client, mock(OllamaToolMapper.class), mapper, models);
        OllamaChatResponse text = new OllamaChatResponse();
        text.setMessage(new OllamaChatMessage("assistant", "Ollama 답변", null));
        OllamaChatResponse end = new OllamaChatResponse();
        end.setDone(true);
        when(client.chat(anyString(), anyList(), anyList())).thenReturn(Flux.just(text, end));
        ChatRequest request = request("질문");
        streaming(ollama, titles).execute(mock(SseEmitter.class), request, model, List.of(), List.of());
        verify(titles).afterReply(request, "Ollama 답변");
    }

    @Test
    void firstFailedAndCancelledRequestsDoNotContaminateNextSuccessfulPair() throws IOException {
        when(models.getTextModel()).thenReturn("gemini:test");
        var rooms = mock(ChatRoomRepository.class);
        when(rooms.claimAutoTitle("room")).thenReturn(1, 0);
        ChatRoom room = mock(ChatRoom.class);
        when(room.getTitleState()).thenReturn("RUNNING");
        when(rooms.findById("room")).thenReturn(Optional.of(room));
        var settings = mock(ChatTitleSettingsService.class);
        when(settings.isEnabled()).thenReturn(true);
        var titleProvider = mock(ChatModelProvider.class);
        when(titleProvider.chatOnce(any())).thenReturn(new ChatModelResponse("성공 제목", true, List.of()));
        List<Runnable> tasks = new ArrayList<>();
        var service = new ChatAutoTitleService(rooms, settings, titleProvider, tasks::add);
        var executor = streaming(gemini, service);

        mockGeminiStream(Flux.error(new IllegalStateException("mock failure")));
        executor.execute(mock(SseEmitter.class), request("실패 질문"), model, List.of(), List.of());
        mockGeminiStream(Flux.just(event("취소 답변", "STOP")));
        SseEmitter cancelled = mock(SseEmitter.class);
        doThrow(new IOException("cancelled")).when(cancelled).send(any(SseEmitter.SseEventBuilder.class));
        executor.execute(cancelled, request("취소 질문"), model, List.of(), List.of());
        assertThat(tasks).isEmpty();

        ChatRequest successful = mapper.readValue("""
                {"roomId":"room","messages":[{"role":"user","content":"실패 질문"},
                {"role":"user","content":"취소 질문"},{"role":"assistant","content":"취소 답변"},
                {"role":"user","content":"성공 질문"}]}
                """, ChatRequest.class);
        mockGeminiStream(Flux.just(event("성공 답변", ""), event("", "STOP")));
        executor.execute(mock(SseEmitter.class), successful, model, List.of(), List.of());
        assertThat(tasks).hasSize(1);
        tasks.getFirst().run();
        var captured = ArgumentCaptor.forClass(ChatModelRequest.class);
        verify(titleProvider).chatOnce(captured.capture());
        assertThat(captured.getValue().messages().getLast().getContent())
                .isEqualTo("Question:\n성공 질문\nAnswer:\n성공 답변");
        verify(rooms).finishAutoTitle("room", "성공 제목");
    }

    private ChatStreamingExecutor streaming(ChatModelProvider provider, ChatAutoTitleService service) {
        return new ChatStreamingExecutor(provider, persistence, mock(AgentMemoryService.class),
                mock(ChatFileRepository.class), mapper, service);
    }

    private void mockGeminiStream(Flux<JsonNode> stream) {
        when(geminiClient.streamGenerateContent(model.messages(), model.tools(), "test")).thenReturn(stream);
    }

    private ChatRequest request(String question) {
        return mapper.readValue("{\"roomId\":\"room\",\"messages\":[{\"role\":\"user\",\"content\":"
                + mapper.writeValueAsString(question) + "}]}", ChatRequest.class);
    }

    private JsonNode event(String text, String reason) {
        return mapper.readTree("{\"candidates\":[{"
                + (text.isEmpty() ? "" : "\"content\":{\"parts\":[{\"text\":" + mapper.writeValueAsString(text) + "}]},")
                + "\"finishReason\":" + mapper.writeValueAsString(reason) + "}]}");
    }
}

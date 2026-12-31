package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.tool.model.ToolResult;
import com.agent.aiagent.infra.gemini.GeminiClient;
import com.agent.aiagent.infra.ollama.OllamaClient;
import com.agent.aiagent.infra.provider.gemini.GeminiChatModelProvider;
import com.agent.aiagent.infra.provider.gemini.GeminiToolMapper;
import com.agent.aiagent.infra.provider.ollama.OllamaChatModelProvider;
import com.agent.aiagent.infra.provider.ollama.OllamaToolMapper;
import com.agent.aiagent.infra.provider.ollama.dto.OllamaChatMessage;
import com.agent.aiagent.infra.provider.ollama.dto.OllamaChatResponse;
import com.agent.aiagent.infra.provider.router.RoutingChatModelProvider;
import com.agent.aiagent.provider.chat.*;
import com.agent.aiagent.settings.service.ModelSettingsService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Flux;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ChatRoomModelProviderTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final GeminiClient geminiClient = mock(GeminiClient.class);
    private final OllamaClient ollamaClient = mock(OllamaClient.class);
    private final ModelSettingsService settings = mock(ModelSettingsService.class);
    private final GeminiChatModelProvider gemini = new GeminiChatModelProvider(geminiClient, mapper, settings);
    private final OllamaChatModelProvider ollama = new OllamaChatModelProvider(ollamaClient, new OllamaToolMapper(), mapper, settings);
    private final RoutingChatModelProvider router = new RoutingChatModelProvider(ollama, gemini, settings);
    private final String png = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jX1sAAAAASUVORK5CYII=";
    private final JsonNode answer = mapper.readTree("{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"ok\"}]},\"finishReason\":\"STOP\"}]}");

    @Test
    void explicitVisionAndTextUseExactModelsAcrossToolRoundsEvenWhenGlobalChanges() {
        var response = new OllamaChatResponse();
        response.setMessage(new OllamaChatMessage("assistant", "ok", null));
        response.setDone(true);
        when(ollamaClient.chatOnce(eq("local:latest"), anyList(), anyList())).thenReturn(response);
        when(ollamaClient.chat(eq("local:latest"), anyList(), anyList())).thenReturn(Flux.just(response));
        when(geminiClient.generateContent(anyList(), anyList(), eq("configured-vision"))).thenReturn(answer);
        when(geminiClient.streamGenerateContent(anyList(), anyList(), eq("configured-vision"))).thenReturn(Flux.just(answer));

        var tools = List.of(new ChatModelTool("calculator", "calc", Map.of()));
        var text = new ChatModelRequest(ChatModelType.TEXT, List.of(new ChatModelMessage("user", "question")), tools)
                .withSelectedModelId("ollama:local:latest").withPersonaInstructions("saved role");
        var vision = new ChatModelRequest(ChatModelType.VISION, List.of(new ChatModelMessage("user", "image", List.of(png))), tools)
                .withSelectedModelId("gemini:configured-vision");

        when(settings.getTextModel()).thenReturn("gemini:global-changed");
        when(settings.getVisionModel()).thenReturn("global-local");
        assertThat(router.chatOnce(text).content()).isEqualTo("ok");
        assertThat(router.chatOnce(vision).content()).isEqualTo("ok");

        var next = new ChatModelRequestBuilder().appendToolResults(text,
                List.of(new ChatModelToolCall("calculator", Map.of(), null)),
                List.of(ToolResult.failure("mock")), tools);
        assertThat(next.selectedModelId()).isEqualTo(text.selectedModelId());
        assertThat(next.personaInstructions()).isEqualTo("saved role");
        assertThat(router.chatOnce(next).content()).isEqualTo("ok");
        router.chat(next.withMessagesAndTools(text.messages(), List.of())).collectList().block();
        router.chat(vision.withMessagesAndTools(vision.messages(), List.of())).collectList().block();
        verify(ollamaClient, times(2)).chatOnce(eq("local:latest"), anyList(), anyList());
        verify(ollamaClient).chat(eq("local:latest"), anyList(), eq(List.of()));
        verify(geminiClient).generateContent(anyList(), eq(tools), eq("configured-vision"));
        verify(geminiClient).streamGenerateContent(anyList(), eq(List.of()), eq("configured-vision"));
        verifyNoInteractions(settings);
    }

    @Test
    void projectAndRoleSnapshotsReachExactProviderModelsAndStayOutOfInternalRequests() {
        var response = new OllamaChatResponse();
        response.setMessage(new OllamaChatMessage("assistant", "ok", null));
        response.setDone(true);
        var base = List.of(new ChatModelMessage("system", "POLICY"), new ChatModelMessage("user", "question"));
        var tools = List.of(new ChatModelTool("calculator", "calc", Map.of()));
        var request = new ChatModelRequest(ChatModelType.TEXT, base, tools)
                .withProjectInstructions("PROJECT_SENTINEL").withPersonaInstructions("ROLE_SENTINEL")
                .withSelectedModelId("ollama:project-text");
        when(ollamaClient.chatOnce(eq("project-text"), anyList(), anyList())).thenAnswer(call -> {
            List<OllamaChatMessage> sent = call.getArgument(1);
            assertThat(sent.get(0).getContent()).isEqualTo("POLICY");
            assertThat(sent.get(1).getContent()).contains("PROJECT_SENTINEL", "낮은 우선순위");
            assertThat(sent.get(2).getContent()).contains("ROLE_SENTINEL");
            assertThat(sent.get(3).getContent()).isEqualTo("question");
            return response;
        });
        when(geminiClient.generateContent(anyList(), eq(tools), eq("project-vision"))).thenAnswer(call -> {
            List<ChatModelMessage> sent = call.getArgument(0);
            assertThat(sent.get(0).getContent()).isEqualTo("POLICY");
            assertThat(sent.get(1).getContent()).contains("PROJECT_SENTINEL");
            assertThat(sent.get(2).getContent()).contains("ROLE_SENTINEL");
            assertThat(sent.get(3).getContent()).isEqualTo("question");
            return answer;
        });
        assertThat(router.chatOnce(request).content()).isEqualTo("ok");
        var vision = new ChatModelRequest(ChatModelType.VISION, base, tools)
                .withProjectInstructions(request.projectInstructions()).withPersonaInstructions(request.personaInstructions())
                .withSelectedModelId("gemini:project-vision");
        assertThat(router.chatOnce(vision).content()).isEqualTo("ok");
        var round = new ChatModelRequestBuilder().appendToolResults(request,
                List.of(new ChatModelToolCall("calculator", Map.of(), null)), List.of(ToolResult.failure("fixture")), tools);
        assertThat(round.projectInstructions()).isEqualTo(request.projectInstructions());
        assertThat(round.selectedModelId()).isEqualTo(request.selectedModelId());
        assertThat(round.messages()).noneMatch(message -> message.getContent() != null && message.getContent().contains("PROJECT_SENTINEL"));
        router.chatOnce(round);
        verifyNoInteractions(settings);
        when(settings.getTextModel()).thenReturn("gemini:internal");
        var internal = new ChatModelRequest(ChatModelType.TEXT, base, List.of(), 64);
        when(geminiClient.generateBriefContent(eq(base), eq("internal"), eq(64))).thenReturn(answer);
        router.chatOnce(internal);
        verify(geminiClient).generateBriefContent(eq(base), eq("internal"), eq(64));
    }

    @Test
    void internalRequestStillUsesGlobalAndFailureNeverFallsBack() {
        when(settings.getTextModel()).thenReturn("gemini:internal");
        when(geminiClient.generateBriefContent(anyList(), eq("internal"), eq(64))).thenReturn(answer);
        router.chatOnce(new ChatModelRequest(ChatModelType.TEXT, List.of(new ChatModelMessage("user", "title")), List.of(), 64));
        verify(geminiClient).generateBriefContent(anyList(), eq("internal"), eq(64));
        var selected = new ChatModelRequest(ChatModelType.TEXT, List.of(new ChatModelMessage("user", "query")), List.of())
                .withSelectedModelId("ollama:missing");
        when(ollamaClient.chatOnce(eq("missing"), anyList(), anyList()))
                .thenThrow(ChatModelFailure.http(ModelProviderType.OLLAMA, 404));
        when(ollamaClient.chat(eq("missing"), anyList(), anyList()))
                .thenReturn(Flux.error(ChatModelFailure.http(ModelProviderType.OLLAMA, 404)));
        assertThatThrownBy(() -> router.chatOnce(selected)).isInstanceOf(ChatModelFailure.class).hasMessageContaining("모델이 없거나");
        assertThatThrownBy(() -> router.chat(selected).blockLast()).isInstanceOf(ChatModelFailure.class);
        verifyNoMoreInteractions(geminiClient);
    }

    @Test
    void selectedGeminiVisionSerializesRealParsedInlineMimeAndSafetyIsReported() {
        var client = new GeminiClient(mapper, new GeminiToolMapper(), "", "http://127.0.0.1:9", "configured");
        Map<?, ?> payload = ReflectionTestUtils.invokeMethod(client, "createRequestBody",
                List.of(new ChatModelMessage("user", "image", List.of(png))), List.of());
        JsonNode body = mapper.valueToTree(payload);
        assertThat(body.path("contents").get(0).path("parts").get(1).path("inlineData").path("mimeType").asText()).isEqualTo("image/png");
        assertThat(body.path("contents").get(0).path("parts").get(1).path("inlineData").path("data").asText()).isEqualTo(png);

        var blocked = mapper.readTree("{\"candidates\":[{\"finishReason\":\"SAFETY\"}]}");
        when(geminiClient.generateContent(anyList(), anyList(), eq("selected"))).thenReturn(blocked);
        when(geminiClient.streamGenerateContent(anyList(), anyList(), eq("selected"))).thenReturn(Flux.just(blocked));
        var request = new ChatModelRequest(ChatModelType.TEXT, List.of(new ChatModelMessage("user", "query")), List.of())
                .withSelectedModelId("gemini:selected");
        assertThatThrownBy(() -> router.chatOnce(request)).isInstanceOf(ChatModelFailure.class).hasMessageContaining("안전 정책");
        assertThatThrownBy(() -> router.chat(request).blockLast()).isInstanceOf(ChatModelFailure.class).hasMessageContaining("안전 정책");
        verifyNoInteractions(ollamaClient, settings);
    }
}

package com.agent.aiagent.infra.provider.gemini;

import com.agent.aiagent.infra.gemini.GeminiClient;
import com.agent.aiagent.settings.service.ModelSettingsService;
import com.agent.aiagent.provider.chat.ModelProviderType;
import com.agent.aiagent.provider.chat.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
public class GeminiChatModelProvider implements ChatModelProvider {

    private final GeminiClient geminiClient;
    private final ObjectMapper objectMapper;
    private final ModelSettingsService modelSettingsService;

    public GeminiChatModelProvider(
            GeminiClient geminiClient,
            ObjectMapper objectMapper,
            ModelSettingsService modelSettingsService
    ) {
        this.geminiClient = geminiClient;
        this.objectMapper = objectMapper;
        this.modelSettingsService = modelSettingsService;
    }

    @Override
    public ChatModelResponse chatOnce(
            ChatModelRequest request
    ) {
        validateRequest(request);

        JsonNode response = request.maxOutputTokens() == null
                ? geminiClient.generateContent(request.messagesForProvider(), request.tools(), resolveSelectedModel(request))
                : geminiClient.generateBriefContent(request.messagesForProvider(), resolveSelectedModel(request), request.maxOutputTokens());

        rejectSafety(request, response);
        JsonNode candidates =
                response.path("candidates");

        if (!candidates.isArray() || candidates.isEmpty()) {
            throw new IllegalStateException(
                    "Gemini 응답에 candidates가 없습니다."
            );
        }

        JsonNode candidate = candidates.get(0);

        JsonNode parts = candidate
                .path("content")
                .path("parts");

        if (!parts.isArray() || parts.isEmpty()) {
            throw new IllegalStateException(
                    "Gemini 응답에 parts가 없습니다. finishReason="
                            + candidate.path("finishReason").asText("")
            );
        }

        StringBuilder content =
                new StringBuilder();

        List<ChatModelToolCall> toolCalls =
                new ArrayList<>();

        for (JsonNode part : parts) {
            if (request.maxOutputTokens() != null && part.path("thought").asBoolean(false)) {
                continue;
            }
            JsonNode textNode = part.path("text");

            if (!textNode.isMissingNode()
                    && !textNode.isNull()) {
                content.append(textNode.asText(""));
            }

            JsonNode functionCall =
                    part.path("functionCall");

            if (functionCall.isObject()) {
                toolCalls.add(
                        toChatModelToolCall(part)
                );
            }
        }

        String answer = content.toString();

        if (answer.isBlank() && toolCalls.isEmpty()) {
            throw new IllegalStateException(
                    "Gemini 응답에 텍스트와 Tool 호출이 모두 없습니다. "
                            + "finishReason="
                            + candidate.path("finishReason").asText("")
            );
        }

        log.info(
                "Gemini 응답 변환 완료. contentLength={}, toolCallCount={}",
                answer.length(),
                toolCalls.size()
        );

        boolean completedNormally = "STOP".equals(candidate.path("finishReason").asText(""));
        return new ChatModelResponse(
                answer,
                true,
                toolCalls,
                completedNormally
        );
    }

    @Override
    public Flux<ChatModelResponse> chat(
            ChatModelRequest request
    ) {
        return Flux.defer(() -> {
            validateRequest(request);

            return geminiClient.streamGenerateContent(
                            request.messagesForProvider(),
                            request.tools(),
                            resolveSelectedModel(request)
                    )
                    .map(response -> {
                        rejectSafety(request, response);
                        return toStreamingResponse(response);
                    })
                    .filter(response ->
                            (response.content() != null && !response.content().isEmpty())
                                    || response.hasToolCalls()
                                    || response.done()
                    );
        });
    }

    private void rejectSafety(ChatModelRequest request, JsonNode response) {
        if (request.selectedModelId() == null) return; // preserve existing internal completion policy
        String block = response.path("promptFeedback").path("blockReason").asText("");
        if (!block.isBlank() && !"BLOCK_REASON_UNSPECIFIED".equals(block)) {
            throw new ChatModelFailure("Gemini 안전 정책으로 요청이 차단되었습니다. 질문 또는 첨부 내용을 확인해 주세요.");
        }
        for (JsonNode candidate : response.path("candidates")) {
            String reason = candidate.path("finishReason").asText("");
            if (java.util.Set.of("SAFETY", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII", "RECITATION", "IMAGE_SAFETY").contains(reason)) {
                throw new ChatModelFailure("Gemini 안전 정책으로 응답이 차단되었습니다. 질문 또는 첨부 내용을 확인해 주세요.");
            }
        }
    }

    private ChatModelResponse toStreamingResponse(
            JsonNode response
    ) {
        JsonNode candidates = response.path("candidates");

        if (!candidates.isArray() || candidates.isEmpty()) {
            return new ChatModelResponse("", false, List.of());
        }

        JsonNode candidate = candidates.get(0);
        JsonNode parts = candidate.path("content").path("parts");
        StringBuilder content = new StringBuilder();
        List<ChatModelToolCall> toolCalls = new ArrayList<>();

        if (parts.isArray()) {
            for (JsonNode part : parts) {
                JsonNode textNode = part.path("text");

                if (textNode.isTextual()) {
                    content.append(textNode.asText());
                }

                if (part.path("functionCall").isObject()) {
                    toolCalls.add(toChatModelToolCall(part));
                }
            }
        }

        String finishReason = candidate.path("finishReason").asText("");
        boolean done = !finishReason.isBlank();

        return new ChatModelResponse(
                content.toString(),
                done,
                toolCalls,
                "STOP".equals(finishReason)
        );
    }


    private ChatModelToolCall toChatModelToolCall(
            JsonNode part
    ) {
        JsonNode functionCall =
                part.path("functionCall");

        String name = functionCall
                .path("name")
                .asText("");

        if (name.isBlank()) {
            throw new IllegalStateException(
                    "Gemini functionCall에 name이 없습니다."
            );
        }

        JsonNode argsNode =
                functionCall.path("args");

        Map<String, Object> arguments;

        if (argsNode.isObject()) {
            arguments = objectMapper.convertValue(
                    argsNode,
                    new TypeReference<Map<String, Object>>() {
                    }
            );
        } else if (argsNode.isMissingNode()
                || argsNode.isNull()) {
            arguments = Map.of();
        } else {
            throw new IllegalStateException(
                    "Gemini functionCall.args가 객체가 아닙니다. tool="
                            + name
            );
        }

        JsonNode signatureNode =
                part.path("thoughtSignature");

        String thoughtSignature =
                signatureNode.isTextual()
                        ? signatureNode.asText()
                        : null;

        log.info(
                "Gemini Tool 호출 감지. tool={}, argumentCount={}, hasThoughtSignature={}",
                com.agent.aiagent.domain.chat.service.ContextToolPolicy.safeToolName(name),
                arguments.size(),
                thoughtSignature != null
                        && !thoughtSignature.isBlank()
        );

        return new ChatModelToolCall(
                name,
                arguments,
                thoughtSignature
        );
    }

    private String resolveSelectedModel(ChatModelRequest request) {
        String modelId = request.selectedModelId() != null ? request.selectedModelId() : switch (request.modelType()) {
            case TEXT -> modelSettingsService.getTextModel();
            case VISION -> modelSettingsService.getVisionModel();
        };
        return ModelProviderType.resolveModelName(modelId);
    }

    private void validateRequest(
            ChatModelRequest request
    ) {
        if (request == null) {
            throw new IllegalArgumentException(
                    "Gemini 요청이 비어 있습니다."
            );
        }

        if (request.messages() == null
                || request.messages().isEmpty()) {
            throw new IllegalArgumentException(
                    "Gemini 대화 메시지가 비어 있습니다."
            );
        }

        for (ChatModelMessage message : request.messages()) {
            if (message == null) {
                continue;
            }

            if (request.selectedModelId() == null && message.getImages() != null
                    && !message.getImages().isEmpty()) {
                throw new UnsupportedOperationException(
                        "Gemini 이미지 입력은 아직 연결되지 않았습니다."
                );
            }

            String role = message.getRole();

            if (role == null
                    || (!"system".equalsIgnoreCase(role)
                    && !"user".equalsIgnoreCase(role)
                    && !"assistant".equalsIgnoreCase(role)
                    && !"model".equalsIgnoreCase(role)
                    && !"tool".equalsIgnoreCase(role))) {
                throw new UnsupportedOperationException(
                        "지원하지 않는 Gemini 메시지 역할: " + role
                );
            }
        }
    }
}

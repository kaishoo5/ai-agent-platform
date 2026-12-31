package com.agent.aiagent.infra.ollama;

import com.agent.aiagent.infra.provider.ollama.dto.*;
import com.agent.aiagent.settings.service.ModelSettingsService;
import com.agent.aiagent.provider.chat.ChatModelFailure;
import com.agent.aiagent.provider.chat.ModelProviderType;
import com.agent.aiagent.domain.usage.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Flux;

import java.util.List;

@Slf4j
@Component
public class OllamaClient {

    private static final String TOOL_CALL_PARSE_ERROR =
            "error parsing tool call";

    private static final int CHAT_ONCE_MAX_ATTEMPTS =
            2;

    private final WebClient ollamaWebClient;
    private final ModelSettingsService modelSettingsService;
    private final UsageRecorder usageRecorder;

    public OllamaClient(WebClient ollamaWebClient, ModelSettingsService modelSettingsService, UsageRecorder usageRecorder) {
        this.ollamaWebClient = ollamaWebClient;
        this.modelSettingsService = modelSettingsService;
        this.usageRecorder = usageRecorder;
    }

    public Flux<OllamaChatResponse> chat(
            String model,
            List<OllamaChatMessage> messages
    ) {
        return chat(
                model,
                messages,
                List.of()
        );
    }

    public Flux<OllamaChatResponse> chat(
            String model,
            List<OllamaChatMessage> messages,
            List<OllamaTool> tools
    ) {
        OllamaChatRequest request =
                OllamaRequestBuilder.build(
                        model,
                        messages,
                        tools
                );

        UsageContext captured = UsageContext.current();
        return Flux.deferContextual(ctx -> {
            UsageRecorder.Call usage = usageRecorder.begin("OLLAMA", model,
                    ctx.getOrDefault(UsageContext.REACTOR_KEY, captured), false, true);
            return ollamaWebClient.post()
                .uri("/api/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_NDJSON)
                .bodyValue(request)
                .retrieve()
                .onStatus(
                        http -> http.isError(),
                        response ->
                                response.bodyToMono(String.class)
                                        .defaultIfEmpty("")
                                        .flatMap(errorBody -> {
                                            log.error(
                                                    "Ollama API 오류. status={}, model={}",
                                                    response.statusCode(),
                                                    model
                                            );

                                            return reactor.core.publisher.Mono.error(ChatModelFailure.http(ModelProviderType.OLLAMA, response.statusCode().value()));
                                        })
                )
                .bodyToFlux(OllamaChatResponse.class)
                .doOnNext(value -> observeChat(usage, value))
                .doOnComplete(() -> usage.finish(reactor.core.publisher.SignalType.ON_COMPLETE))
                .doOnError(error -> usage.finish(reactor.core.publisher.SignalType.ON_ERROR))
                .doOnCancel(() -> usage.finish(reactor.core.publisher.SignalType.CANCEL))
                .doFinally(usage::finish);
        });
    }

    public List<List<Double>> embed(List<String> inputs) {
        if (inputs == null || inputs.isEmpty()) return List.of();
        return embedForModel(modelSettingsService.getEmbeddingModel(), inputs);
    }

    public List<List<Double>> embedForModel(String model, List<String> inputs) {
        if (
                inputs == null
                        || inputs.isEmpty()
        ) {
            return List.of();
        }

        OllamaEmbeddingRequest request =
                new OllamaEmbeddingRequest(
                        model,
                        inputs
                );

        UsageRecorder.Call usage = usageRecorder.begin("OLLAMA", request.getModel(),
                UsageContext.current().withType(UsageType.EMBEDDING), false, false);
        String status = "FAILED";
        try {
            OllamaEmbeddingResponse response =
                ollamaWebClient.post()
                        .uri("/api/embed")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .bodyValue(request)
                        .retrieve()
                        .onStatus(
                                http -> http.isError(),
                                clientResponse -> {
                                    // Embedding errors can echo the input; never write the response body to logs.
                                    log.error("Ollama embedding 호출 실패. status={}", clientResponse.statusCode());
                                    return clientResponse.createException();
                                }
                        )
                        .bodyToMono(
                                OllamaEmbeddingResponse.class
                        )
                        .block();

        if (response != null) usage.ollama(response.usageMetrics(), true);
        if (
                response == null
                        || response.getEmbeddings() == null
                        || response.getEmbeddings().isEmpty()
        ) {
            throw new IllegalStateException(
                    "Ollama embedding 응답이 비어 있습니다."
            );
        }

            status = "SUCCESS";
            return response.getEmbeddings();
        } finally {
            usage.finish(status);
        }
    }

    public OllamaChatResponse chatOnce(
            String model,
            List<OllamaChatMessage> messages
    ) {
        return chatOnce(
                model,
                messages,
                List.of()
        );
    }

    public OllamaChatResponse chatOnce(
            String model,
            List<OllamaChatMessage> messages,
            List<OllamaTool> tools
    ) {
        OllamaChatRequest request =
                OllamaRequestBuilder.build(
                        model,
                        messages,
                        tools,
                        false
                );

        int toolCount =
                tools == null
                        ? 0
                        : tools.size();

        for (
                int attempt = 1;
                attempt <= CHAT_ONCE_MAX_ATTEMPTS;
                attempt++
        ) {
            try {
                log.info(
                        "Ollama chatOnce 요청. model={}, toolCount={}, attempt={}/{}",
                        model,
                        toolCount,
                        attempt,
                        CHAT_ONCE_MAX_ATTEMPTS
                );

                OllamaChatResponse response =
                        executeChatOnce(
                                model,
                                request
                        );

                log.info("Ollama chatOnce 응답 수신. model={}", model);

                if (
                        response == null
                                || response.getMessage() == null
                ) {
                    throw new IllegalStateException(
                            "Ollama chat 응답이 비어 있습니다."
                    );
                }

                return response;

            } catch (OllamaChatException exception) {
                boolean toolCallParseError =
                        exception.getResponseBody().contains(
                                TOOL_CALL_PARSE_ERROR
                        );

                if (
                        toolCallParseError
                                && attempt < CHAT_ONCE_MAX_ATTEMPTS
                ) {
                    log.warn(
                            "Ollama Tool Call JSON 파싱 오류가 발생하여 재시도합니다. "
                                    + "model={}, attempt={}/{}",
                            model,
                            attempt,
                            CHAT_ONCE_MAX_ATTEMPTS
                    );

                    continue;
                }

                throw exception;
            }
        }

        throw new IllegalStateException(
                "Ollama chat 호출에 실패했습니다."
        );
    }

    public OllamaChatResponse chatBrief(String model, List<OllamaChatMessage> messages, int maxTokens) {
        OllamaChatRequest request = OllamaChatRequest.builder()
                .model(model)
                .messages(messages)
                .tools(List.of())
                .options(new OllamaChatOptions(4096, maxTokens))
                .think(model.startsWith("gpt-oss") ? "low" : Boolean.FALSE)
                .stream(false)
                .build();
        return executeChatOnce(model, request, java.time.Duration.ofSeconds(45));
    }

    /**
     * 실제 non-streaming Ollama chat API를 한 번 호출한다.
     */
    private OllamaChatResponse executeChatOnce(
            String model,
            OllamaChatRequest request
    ) {
        return executeChatOnce(model, request, null);
    }

    private OllamaChatResponse executeChatOnce(String model, OllamaChatRequest request, java.time.Duration timeout) {
        UsageRecorder.Call usage = usageRecorder.begin("OLLAMA", model, UsageContext.current(), false, false);
        String status = "FAILED";
        try {
            var response = ollamaWebClient.post()
                .uri("/api/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .retrieve()
                .onStatus(
                        http -> http.isError(),
                        clientResponse ->
                                clientResponse.bodyToMono(String.class)
                                        .defaultIfEmpty("")
                                        .flatMap(errorBody -> {
                                            log.error(
                                                    "Ollama chat 호출 실패. status={}, model={}",
                                                    clientResponse.statusCode(),
                                                    model
                                            );

                                            return reactor.core.publisher.Mono.error(
                                                    new OllamaChatException(
                                                            clientResponse.statusCode().value(),
                                                            errorBody
                                                    )
                                            );
                                        })
                )
                .bodyToMono(OllamaChatResponse.class);
            OllamaChatResponse result = timeout == null ? response.block() : response.block(timeout);
            if (result != null) {
                observeChat(usage, result);
                if (result.getMessage() != null) status = "SUCCESS";
            }
            return result;
        } finally {
            usage.finish(status);
        }
    }

    private void observeChat(UsageRecorder.Call usage, OllamaChatResponse response) {
        usage.ollama(response.usageMetrics(), response.isDone());
        if (response.getMessage() != null && response.getMessage().getToolCalls() != null
                && !response.getMessage().getToolCalls().isEmpty()) usage.toolCall();
    }

    /**
     * 모델이 Tool Call arguments를 잘못된 JSON으로 생성하여
     * Ollama가 Tool Call parsing 오류를 반환했는지 확인한다.
     *
     * 이 경우에만 동일 요청을 한 번 재시도한다.
     */
    private boolean isToolCallParseError(
            WebClientResponseException exception
    ) {
        String responseBody =
                exception.getResponseBodyAsString();

        return responseBody != null
                && responseBody.contains(
                TOOL_CALL_PARSE_ERROR
        );
    }

    private static class OllamaChatException
            extends ChatModelFailure {

        private final int statusCode;
        private final String responseBody;

        private OllamaChatException(
                int statusCode,
                String responseBody
        ) {
            super(
                    ChatModelFailure.http(ModelProviderType.OLLAMA, statusCode).getMessage()
            );

            this.statusCode = statusCode;
            this.responseBody =
                    responseBody == null
                            ? ""
                            : responseBody;
        }

        public int getStatusCode() {
            return statusCode;
        }

        public String getResponseBody() {
            return responseBody;
        }
    }
}
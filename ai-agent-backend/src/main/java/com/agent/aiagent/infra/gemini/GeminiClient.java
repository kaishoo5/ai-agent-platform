package com.agent.aiagent.infra.gemini;

import com.agent.aiagent.infra.provider.gemini.GeminiToolMapper;
import com.agent.aiagent.provider.chat.ChatModelMessage;
import com.agent.aiagent.domain.usage.*;
import org.springframework.beans.factory.annotation.Autowired;
import com.agent.aiagent.provider.chat.ChatModelFailure;
import com.agent.aiagent.provider.chat.ModelProviderType;
import com.agent.aiagent.provider.chat.ChatModelTool;
import com.agent.aiagent.provider.chat.ChatModelToolCall;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Component
public class GeminiClient {

    private static final Duration REQUEST_TIMEOUT =
            Duration.ofSeconds(180);

    private static final Duration VIDEO_ANALYSIS_TIMEOUT = Duration.ofMinutes(10);
    private static final int MAX_RATE_LIMIT_RETRIES = 2;
    private static final long DEFAULT_RETRY_DELAY_SECONDS = 35;
    private static final long MAX_RETRY_DELAY_SECONDS = 120;
    private static final Pattern RETRY_DELAY_PATTERN =
            Pattern.compile("retryDelay[^0-9]{1,30}(\\d+)s");

    private final WebClient webClient;
    private final ObjectMapper objectMapper;
    private final GeminiToolMapper geminiToolMapper;
    private final String apiKey;
    private final String model;
    private final UsageRecorder usageRecorder;

    public GeminiClient(ObjectMapper objectMapper, GeminiToolMapper geminiToolMapper,
                        String apiKey, String baseUrl, String model) {
        this(objectMapper, geminiToolMapper, apiKey, baseUrl, model, UsageRecorder.disabled());
    }

    @Autowired
    public GeminiClient(
            ObjectMapper objectMapper,
            GeminiToolMapper geminiToolMapper,
            @Value("${gemini.api.key:}") String apiKey,
            @Value("${gemini.api.base-url}") String baseUrl,
            @Value("${gemini.api.model}") String model, UsageRecorder usageRecorder
    ) {
        this.webClient = WebClient.builder()
                .baseUrl(baseUrl)
                .build();

        this.objectMapper = objectMapper;
        this.geminiToolMapper = geminiToolMapper;
        this.apiKey = apiKey;
        this.model = model;
        this.usageRecorder = usageRecorder;
    }

    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank();
    }

    public JsonNode generateContent(String prompt) {
        if (prompt == null || prompt.isBlank()) {
            throw new IllegalArgumentException(
                    "Gemini 프롬프트가 비어 있습니다."
            );
        }

        return generateContent(
                List.of(new ChatModelMessage("user", prompt)),
                List.of()
        );
    }

    public JsonNode generateContent(
            List<ChatModelMessage> messages
    ) {
        return generateContent(messages, List.of());
    }

    public JsonNode generateContent(
            List<ChatModelMessage> messages,
            List<ChatModelTool> tools
    ) {
        return generateContent(messages, tools, model);
    }

    public JsonNode generateContent(
            List<ChatModelMessage> messages,
            List<ChatModelTool> tools,
            String selectedModel
    ) {
        return executeGenerateContent(createRequestBody(messages, tools),
                REQUEST_TIMEOUT, true, selectedModel);
    }

    public JsonNode generateBriefContent(List<ChatModelMessage> messages, String selectedModel, int maxTokens) {
        Map<String, Object> body = createRequestBody(messages, List.of());
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("maxOutputTokens", maxTokens);
        // Gemini 2.5 Flash supports a zero thinking budget; other models may require thinking.
        if (selectedModel.startsWith("gemini-2.5-flash")) {
            config.put("thinkingConfig", Map.of("thinkingBudget", 0));
        } else if (selectedModel.startsWith("gemini-3") || selectedModel.startsWith("gemini-4")) {
            config.put("thinkingConfig", Map.of("thinkingLevel", "LOW"));
        }
        body.put("generationConfig", config);
        return executeGenerateContent(body, Duration.ofSeconds(45), false, selectedModel);
    }

    /** Gemini Files API에서 받은 URI를 사용하여 MP4 내용을 분석한다. */
    public JsonNode analyzeVideo(String fileUri, String mimeType, String prompt) {
        if (fileUri == null || !fileUri.startsWith("https://generativelanguage.googleapis.com/")) {
            throw new IllegalArgumentException("올바른 Gemini Files URI가 아닙니다.");
        }
        if (!"video/mp4".equalsIgnoreCase(mimeType)) {
            throw new IllegalArgumentException("현재는 video/mp4만 지원합니다.");
        }
        if (prompt == null || prompt.isBlank()) {
            throw new IllegalArgumentException("영상 분석 질문이 비어 있습니다.");
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("contents", List.of(Map.of(
                "role", "user",
                "parts", List.of(
                        Map.of("fileData", Map.of("mimeType", mimeType, "fileUri", fileUri)),
                        Map.of("text", prompt)
                )
        )));
        body.put("generationConfig", Map.of("maxOutputTokens", 8192));
        try (var ignored = UsageContext.current().withType(UsageType.VIDEO_ANALYSIS).open()) {
            return executeGenerateContent(body, VIDEO_ANALYSIS_TIMEOUT, false);
        }
    }

    /** Gemini Files API 영상의 지정 구간만 분석한다. 시간 단위는 초다. */
    public JsonNode analyzeVideoSegment(
            String fileUri, String mimeType, String prompt,
            long startSeconds, long endSeconds
    ) {
        if (fileUri == null || !fileUri.startsWith("https://generativelanguage.googleapis.com/")) {
            throw new IllegalArgumentException("올바른 Gemini Files URI가 아닙니다.");
        }
        if (!"video/mp4".equalsIgnoreCase(mimeType)) {
            throw new IllegalArgumentException("현재는 video/mp4만 지원합니다.");
        }
        if (prompt == null || prompt.isBlank() || startSeconds < 0 || endSeconds <= startSeconds) {
            throw new IllegalArgumentException("영상 분석 구간 또는 프롬프트가 올바르지 않습니다.");
        }

        Map<String, Object> fileData = Map.of(
                "mimeType", mimeType,
                "fileUri", fileUri
        );
        Map<String, Object> videoMetadata = Map.of(
                "startOffset", startSeconds + "s",
                "endOffset", endSeconds + "s"
        );
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("contents", List.of(Map.of(
                "role", "user",
                "parts", List.of(
                        Map.of("fileData", fileData, "videoMetadata", videoMetadata),
                        Map.of("text", prompt)
                )
        )));
        body.put("generationConfig", Map.of("maxOutputTokens", 8192));
        try (var ignored = UsageContext.current().withType(UsageType.VIDEO_ANALYSIS).open()) {
            return executeGenerateContent(body, VIDEO_ANALYSIS_TIMEOUT, false);
        }
    }

    public Flux<JsonNode> streamGenerateContent(
            List<ChatModelMessage> messages
    ) {
        return streamGenerateContent(messages, List.of());
    }

    public Flux<JsonNode> streamGenerateContent(
            List<ChatModelMessage> messages,
            List<ChatModelTool> tools
    ) {
        return streamGenerateContent(messages, tools, model);
    }

    public Flux<JsonNode> streamGenerateContent(
            List<ChatModelMessage> messages,
            List<ChatModelTool> tools,
            String selectedModel
    ) {
        UsageContext captured = UsageContext.current();
        return Flux.deferContextual(ctx -> {
            Map<String, Object> requestBody = createRequestBody(messages, tools);

            if (apiKey == null || apiKey.isBlank()) {
                return Flux.error(new ChatModelFailure("Gemini API Key가 설정되지 않았습니다."));
            }

            UsageContext context = ctx.getOrDefault(UsageContext.REACTOR_KEY, captured);
            CallDiagnostics diagnostics = new CallDiagnostics("STREAM", selectedModel, context);
            UsageRecorder.Call usage = usageRecorder.begin("GEMINI", selectedModel,
                    context,
                    containsMedia(requestBody), true, UsageBudgetEstimate.gemini(requestBody, containsMedia(requestBody)));
            log.info("Gemini 스트리밍 API 호출 시작. model={}, toolsEnabled={}",
                    selectedModel, requestBody.containsKey("tools"));

            return webClient.post()
                    .uri("/v1beta/models/{model}:streamGenerateContent?alt=sse", selectedModel)
                    .header("x-goog-api-key", apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.TEXT_EVENT_STREAM)
                    .bodyValue(requestBody)
                    .exchangeToFlux(response -> {
                        int httpStatus = response.statusCode().value();
                        diagnostics.headers(httpStatus);
                        if (response.statusCode().isError()) {
                            usage.geminiHttpError(httpStatus);
                            return response.releaseBody().thenMany(
                                    Flux.error(ChatModelFailure.http(ModelProviderType.GEMINI, httpStatus)));
                        }
                        return response.bodyToFlux(new ParameterizedTypeReference<ServerSentEvent<String>>() {});
                    })
                    .mapNotNull(event -> {
                        String data = event.data();
                        if (data == null || data.isBlank()) {
                            return null;
                        }
                        diagnostics.phase = "DECODE_RESPONSE";
                        JsonNode parsed = objectMapper.readTree(data);
                        diagnostics.phase = "READ_RESPONSE";
                        return parsed;
                    })
                    .timeout(REQUEST_TIMEOUT)
                    .doOnNext(usage::gemini)
                    .doOnComplete(() -> usage.finish(reactor.core.publisher.SignalType.ON_COMPLETE))
                    .doOnError(error -> usage.finish(reactor.core.publisher.SignalType.ON_ERROR))
                    .doOnCancel(() -> usage.finish(reactor.core.publisher.SignalType.CANCEL))
                    .doFinally(usage::finish)
                    .doOnComplete(() -> log.info("Gemini 스트리밍 API 완료. model={}", selectedModel))
                    .doOnError(diagnostics::failed)
                    .onErrorMap(error -> safeFailure(error));
        });
    }

    private Map<String, Object> createRequestBody(
            List<ChatModelMessage> messages,
            List<ChatModelTool> tools
    ) {
        if (messages == null || messages.isEmpty()) {
            throw new IllegalArgumentException(
                    "Gemini 대화 메시지가 비어 있습니다."
            );
        }

        List<Map<String, Object>> contents =
                new ArrayList<>();

        StringBuilder systemInstruction =
                new StringBuilder();

        for (ChatModelMessage message : messages) {
            if (message == null) {
                continue;
            }

            String role = message.getRole();

            if (role == null || role.isBlank()) {
                continue;
            }

            if ("system".equalsIgnoreCase(role)) {
                String content = message.getContent();

                if (content != null && !content.isBlank()) {
                    if (!systemInstruction.isEmpty()) {
                        systemInstruction.append("\n\n");
                    }

                    systemInstruction.append(content);
                }

                continue;
            }

            if ("tool".equalsIgnoreCase(role)) {
                contents.add(createToolResponse(message));
                continue;
            }

            contents.add(createConversationMessage(message));
        }

        if (contents.isEmpty()) {
            throw new IllegalArgumentException(
                    "Gemini에 전달할 대화 메시지가 없습니다."
            );
        }

        Map<String, Object> requestBody =
                new LinkedHashMap<>();

        requestBody.put("contents", contents);

        if (!systemInstruction.isEmpty()) {
            requestBody.put(
                    "systemInstruction",
                    Map.of(
                            "parts",
                            List.of(
                                    Map.of(
                                            "text",
                                            systemInstruction.toString()
                                    )
                            )
                    )
            );
        }

        requestBody.put(
                "generationConfig",
                Map.of("maxOutputTokens", 2048)
        );

        if (tools != null && !tools.isEmpty()) {
            requestBody.put(
                    "tools",
                    geminiToolMapper.map(tools)
            );
        }

        return requestBody;
    }


    private Map<String, Object> createConversationMessage(
            ChatModelMessage message
    ) {
        String role = message.getRole();

        String geminiRole;

        if ("user".equalsIgnoreCase(role)) {
            geminiRole = "user";
        } else if ("assistant".equalsIgnoreCase(role)
                || "model".equalsIgnoreCase(role)) {
            geminiRole = "model";
        } else {
            throw new UnsupportedOperationException(
                    "지원하지 않는 Gemini 메시지 역할: " + role
            );
        }

        List<Map<String, Object>> parts =
                new ArrayList<>();

        String content = message.getContent();

        if (content != null && !content.isBlank()) {
            parts.add(
                    Map.of("text", content)
            );
        }

        List<ChatModelToolCall> toolCalls =
                message.getToolCalls();

        if (toolCalls != null && !toolCalls.isEmpty()) {
            if (!"model".equals(geminiRole)) {
                throw new IllegalArgumentException(
                        "Tool 호출은 assistant 메시지에만 포함할 수 있습니다."
                );
            }

            for (ChatModelToolCall toolCall : toolCalls) {
                Map<String, Object> functionCall =
                        new LinkedHashMap<>();

                functionCall.put(
                        "name",
                        toolCall.name()
                );

                functionCall.put(
                        "args",
                        toolCall.arguments()
                );

                Map<String, Object> part =
                        new LinkedHashMap<>();

                part.put(
                        "functionCall",
                        functionCall
                );

                String thoughtSignature =
                        toolCall.thoughtSignature();

                if (thoughtSignature != null
                        && !thoughtSignature.isBlank()) {
                    part.put(
                            "thoughtSignature",
                            thoughtSignature
                    );
                }

                parts.add(part);
            }
        }

        if (message.getImages() != null
                && !message.getImages().isEmpty()) {
            if (!"user".equals(geminiRole)) {
                throw new ChatModelFailure("이미지는 사용자 메시지에만 첨부할 수 있습니다.");
            }
            for (String image : message.getImages()) {
                parts.add(Map.of("inlineData", Map.of("mimeType", imageMimeType(image), "data", image)));
            }
        }

        if (parts.isEmpty()) {
            throw new IllegalArgumentException(
                    "Gemini 메시지 내용이 비어 있습니다. role=" + role
            );
        }

        return Map.of(
                "role", geminiRole,
                "parts", parts
        );
    }

    private String imageMimeType(String image) {
        // ChatImageEncoder returns raw base64 from the stored file. Inspect only
        // the header, not a guessed file extension or the full image payload.
        try {
            if (image == null || image.length() < 16) throw new IllegalArgumentException();
            byte[] head = Base64.getDecoder().decode(image.substring(0, 16));
            if ((head[0] & 255) == 0xFF && (head[1] & 255) == 0xD8 && (head[2] & 255) == 0xFF) return "image/jpeg";
            if ((head[0] & 255) == 0x89 && head[1] == 'P' && head[2] == 'N' && head[3] == 'G'
                    && head[4] == 13 && head[5] == 10 && head[6] == 26 && head[7] == 10) return "image/png";
            if (head[0] == 'R' && head[1] == 'I' && head[2] == 'F' && head[3] == 'F'
                    && head[8] == 'W' && head[9] == 'E' && head[10] == 'B' && head[11] == 'P') return "image/webp";
        } catch (IllegalArgumentException ignored) {
            // No conversion, guessing, or fallback to another provider.
        }
        throw new ChatModelFailure("Gemini 이미지 요청에서는 PNG, JPEG 또는 WebP 파일을 사용해 주세요.");
    }

    private Map<String, Object> createToolResponse(
            ChatModelMessage message
    ) {
        String toolName = message.getToolName();

        if (toolName == null || toolName.isBlank()) {
            throw new IllegalArgumentException(
                    "Gemini Tool 응답에 toolName이 없습니다."
            );
        }

        String content = message.getContent();

        Map<String, Object> response =
                new LinkedHashMap<>();

        response.put(
                "result",
                content == null ? "" : content
        );

        return Map.of(
                "role", "user",
                "parts", List.of(
                        Map.of(
                                "functionResponse",
                                Map.of(
                                        "name", toolName,
                                        "response", response
                                )
                        )
                )
        );
    }

    private JsonNode executeGenerateContent(
            Map<String, Object> requestBody
    ) {
        return executeGenerateContent(requestBody, REQUEST_TIMEOUT, true);
    }

    private JsonNode executeGenerateContent(
            Map<String, Object> requestBody,
            Duration timeout,
            boolean retryOnRateLimit
    ) {
        return executeGenerateContent(requestBody, timeout, retryOnRateLimit, model);
    }

    private JsonNode executeGenerateContent(
            Map<String, Object> requestBody,
            Duration timeout,
            boolean retryOnRateLimit,
            String selectedModel
    ) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new ChatModelFailure("Gemini API Key가 설정되지 않았습니다.");
        }

        UsageContext context = UsageContext.current();
        int maxAttempts = retryOnRateLimit ? MAX_RATE_LIMIT_RETRIES + 1 : 1;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                return executeGenerateContentOnce(requestBody, timeout, selectedModel, context);
            } catch (GeminiRateLimitException e) {
                if (attempt >= maxAttempts) {
                    log.warn("Gemini 호출 제한으로 최종 실패. model={}, attempts={}", selectedModel, attempt);
                    throw e;
                }

                long delaySeconds = e.retryDelaySeconds();
                log.warn("Gemini 429 호출 제한. model={}, attempt={}/{}, retryAfter={}s",
                        selectedModel, attempt, maxAttempts, delaySeconds);

                try {
                    Thread.sleep(Duration.ofSeconds(delaySeconds));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Gemini 재시도 대기 중 작업이 중단되었습니다.", interrupted);
                }
            }
        }

        throw new IllegalStateException("Gemini API 재시도 횟수를 초과했습니다.");
    }

    private JsonNode executeGenerateContentOnce(
            Map<String, Object> requestBody,
            Duration timeout,
            String selectedModel, UsageContext context
    ) {
        log.info("Gemini API 호출 시작. model={}, toolsEnabled={}",
                selectedModel, requestBody.containsKey("tools"));

        UsageRecorder.Call call = usageRecorder.begin("GEMINI", selectedModel, context,
                containsMedia(requestBody), false, UsageBudgetEstimate.gemini(requestBody, containsMedia(requestBody)));
        String status = "FAILED";
        CallDiagnostics diagnostics = new CallDiagnostics("GENERATE", selectedModel, context);
        try {
            String responseBody = webClient.post()
                    .uri("/v1beta/models/{model}:generateContent", selectedModel)
                    .header("x-goog-api-key", apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .bodyValue(requestBody)
                    .exchangeToMono(response -> {
                        int httpStatus = response.statusCode().value();
                        diagnostics.headers(httpStatus);
                        if (response.statusCode().isError()) {
                            call.geminiHttpError(httpStatus);
                            if (httpStatus == 429) {
                                return response.bodyToMono(String.class)
                                        .defaultIfEmpty("")
                                        .flatMap(body -> Mono.error(new GeminiRateLimitException(
                                                body, parseRetryDelaySeconds(body))));
                            }
                            return response.releaseBody().then(Mono.error(
                                    ChatModelFailure.http(ModelProviderType.GEMINI, httpStatus)));
                        }
                        return response.bodyToMono(String.class);
                    })
                    .timeout(timeout)
                    .block();

            if (responseBody == null || responseBody.isBlank()) {
                throw new IllegalStateException("Gemini API 응답이 비어 있습니다.");
            }

            diagnostics.phase = "DECODE_RESPONSE";
            JsonNode result = objectMapper.readTree(responseBody);
            call.gemini(result);
            status = "SUCCESS";
            log.info("Gemini API 호출 완료. model={}", selectedModel);
            return result;
        } catch (Exception e) {
            diagnostics.failed(e);
            throw safeFailure(e);
        } finally {
            call.finish(status);
        }
    }

    private static ChatModelFailure safeFailure(Throwable error) {
        if (error instanceof ChatModelFailure failure) return failure;
        if (CallDiagnostics.timedOut(error)) {
            return new ChatModelFailure("Gemini API 응답 시간이 초과되었습니다. 잠시 후 다시 시도해 주세요.");
        }
        if (error instanceof WebClientRequestException) {
            return new ChatModelFailure("Gemini API 서버에 연결하지 못했습니다.");
        }
        // Do not attach the raw exception: upstream bodies, headers and URLs may contain secrets.
        return new ChatModelFailure("Gemini API 응답을 처리하지 못했습니다.");
    }

    /** One diagnostic per actual HTTP attempt; no throwable messages, bodies or stack traces. */
    private static final class CallDiagnostics {
        private final String operation;
        private final String model;
        private final UsageContext context;
        private final long started = System.nanoTime();
        private volatile Integer httpStatus;
        private volatile String phase = "CONNECT_OR_SEND";

        private CallDiagnostics(String operation, String model, UsageContext context) {
            this.operation = operation;
            this.model = model;
            this.context = context;
        }

        private void headers(int status) {
            httpStatus = status;
            phase = status >= 400 ? "HTTP_STATUS" : "READ_RESPONSE";
        }

        private void failed(Throwable error) {
            log.warn("Gemini API 호출 실패. operation={}, stage={}, httpStatus={}, exceptionType={}, model={}, roomId={}, durationMs={}, timeout={}",
                    operation, phase, httpStatus, error.getClass().getSimpleName(), model, context.roomId(),
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started), timedOut(error));
        }

        private static boolean timedOut(Throwable error) {
            for (int depth = 0; error != null && depth < 16; depth++, error = error.getCause()) {
                if (error instanceof TimeoutException || error instanceof java.net.SocketTimeoutException
                        || error.getClass().getSimpleName().endsWith("TimeoutException")) return true;
            }
            return false;
        }
    }

    private boolean containsMedia(Map<String, Object> body) {
        Object contents = body.get("contents");
        if (contents instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> message && message.get("parts") instanceof List<?> parts) {
                    for (Object part : parts) {
                        if (part instanceof Map<?, ?> data && (data.containsKey("inlineData") || data.containsKey("fileData"))) return true;
                    }
                }
            }
        }
        return false;
    }

    private long parseRetryDelaySeconds(String responseBody) {
        if (responseBody != null) {
            Matcher matcher = RETRY_DELAY_PATTERN.matcher(responseBody);
            if (matcher.find()) {
                try {
                    long seconds = Long.parseLong(matcher.group(1));
                    return Math.max(1, Math.min(seconds + 2, MAX_RETRY_DELAY_SECONDS));
                } catch (NumberFormatException ignored) {
                    // Gemini 응답이 예상과 다르면 기본 대기 시간을 사용한다.
                }
            }
        }
        return DEFAULT_RETRY_DELAY_SECONDS;
    }

    public String getModel() {
        return model;
    }

    private static final class GeminiRateLimitException extends ChatModelFailure {
        private final long retryDelaySeconds;

        private GeminiRateLimitException(String responseBody, long retryDelaySeconds) {
            super("Gemini API 요청 제한 또는 사용량 한도에 도달했습니다. 잠시 후 다시 시도해 주세요.");
            this.retryDelaySeconds = retryDelaySeconds;
        }

        private long retryDelaySeconds() {
            return retryDelaySeconds;
        }
    }
}

package com.agent.aiagent.provider.chat;

import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

/** Safe user-facing failures, without upstream bodies, headers, keys or URLs. */
public class ChatModelFailure extends IllegalStateException {

    public ChatModelFailure(String message) {
        super(message);
    }

    public static ChatModelFailure http(ModelProviderType provider, int status) {
        String name = provider == ModelProviderType.GEMINI ? "Gemini" : "Ollama";
        return new ChatModelFailure(switch (status) {
            case 401, 403 -> name + " 인증 또는 모델 접근 권한을 확인해 주세요.";
            case 404 -> name + " 모델이 없거나 사용 불가능합니다. 모델 목록을 새로고침해 주세요.";
            case 429 -> name + " API 요청 제한 또는 사용량 한도에 도달했습니다. 잠시 후 다시 시도해 주세요.";
            case 400, 415, 422 -> name + " 모델이 요청 형식, 이미지 또는 Tool Calling을 지원하지 않을 수 있습니다. 선택한 모델을 확인해 주세요.";
            default -> name + " 서버에서 요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.";
        });
    }

    public static ChatModelFailure forRequest(String modelId, Throwable error) {
        if (error instanceof ChatModelFailure failure) return failure;
        ModelProviderType type = ModelProviderType.fromModelId(modelId);
        String name = type == ModelProviderType.GEMINI ? "Gemini" : "Ollama";
        if (error instanceof WebClientResponseException response) return http(type, response.getStatusCode().value());
        if (error instanceof WebClientRequestException || error instanceof java.util.concurrent.TimeoutException) {
            return new ChatModelFailure(name + " 서버에 연결하지 못했거나 응답 시간이 초과되었습니다. 서버 상태를 확인해 주세요.");
        }
        return new ChatModelFailure(name + " 모델 응답을 처리하지 못했습니다. 모델 설정 및 서버 상태를 확인해 주세요.");
    }
}

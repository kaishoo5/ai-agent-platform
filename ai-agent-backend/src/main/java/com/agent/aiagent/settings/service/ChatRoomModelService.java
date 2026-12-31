package com.agent.aiagent.settings.service;

import com.agent.aiagent.domain.chat.dto.ChatRoomModelSelection;
import com.agent.aiagent.domain.chat.dto.ChatRoomResponse;
import com.agent.aiagent.infra.gemini.GeminiClient;
import com.agent.aiagent.provider.chat.ModelProviderType;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ChatRoomModelService {

    private final RuntimeSettingsService runtime;
    private final ModelSettingsService settings;
    private final ChatPersonaService rooms;
    private final GeminiClient gemini;

    public ChatRoomResponse update(String roomId, ChatRoomModelSelection request) {
        validate(request);
        return rooms.assignModels(roomId, request);
    }

    public void validate(ChatRoomModelSelection request) {
        if (request == null) throw bad("모델 설정이 필요합니다.");
        validatePair(request.textProvider(), request.textModel());
        validatePair(request.visionProvider(), request.visionModel());
        List<String> installed = request.textProvider() == ModelProviderType.OLLAMA
                || request.visionProvider() == ModelProviderType.OLLAMA ? runtime.getInstalledModels() : List.of();
        validateModel(request.textProvider(), request.textModel(), installed, false);
        validateModel(request.visionProvider(), request.visionModel(), installed, true);
        // Validation may query Ollama; final mutation happens in the shared transaction boundary.
    }

    private void validatePair(ModelProviderType provider, String model) {
        if (provider == null && model == null) return;
        if (provider == null || model == null || model.isBlank() || model.length() > 500
                || !model.equals(model.strip()) || model.contains("://")) {
            throw bad("Provider와 모델을 함께 선택하거나 전역 설정을 선택해 주세요.");
        }
    }

    private void validateModel(ModelProviderType provider, String model, List<String> installed, boolean vision) {
        if (provider == null) return;
        if (provider == ModelProviderType.GEMINI) {
            if (!settings.geminiModelIds().contains("gemini:" + model)) {
                throw bad("등록되지 않은 Gemini 모델입니다.");
            }
            if (!gemini.isConfigured()) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Gemini API Key가 설정되지 않았습니다.");
            }
            // Existing Gemini catalog does not expose image modality metadata.
            // Do not infer capability from a model name; provider rejection is reported.
            return;
        }
        if (installed == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Ollama 서버에 연결할 수 없습니다.");
        }
        if (!installed.contains(model)) throw bad("설치되지 않은 Ollama 모델입니다. 모델 목록을 새로고침해 주세요.");
        if (vision && runtime.getOllamaVisionSupport(model) == RuntimeSettingsService.VisionSupport.UNSUPPORTED) {
            throw bad("선택한 Ollama 모델은 이미지 입력(Vision)을 지원하지 않습니다.");
        }
    }

    private ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}

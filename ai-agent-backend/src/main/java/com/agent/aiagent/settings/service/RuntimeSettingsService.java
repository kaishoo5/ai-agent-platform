package com.agent.aiagent.settings.service;

import com.agent.aiagent.domain.video.model.VideoSubtitleStyle;
import com.agent.aiagent.domain.video.model.VideoTitleStyle;
import com.agent.aiagent.infra.ollama.OllamaConfig;
import com.agent.aiagent.settings.dto.ModelSettingsUpdateRequest;
import com.agent.aiagent.settings.dto.RuntimeSettingsResponse;
import com.agent.aiagent.settings.dto.VideoSettingsUpdateRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Service
public class RuntimeSettingsService {

    private final WebClient ollamaWebClient;
    private final ModelSettingsService modelSettingsService;
    private final VideoSettingsService videoSettingsService;

    public RuntimeSettingsService(
            WebClient ollamaWebClient,
            ModelSettingsService modelSettingsService,
            VideoSettingsService videoSettingsService
    ) {
        this.ollamaWebClient = ollamaWebClient;
        this.modelSettingsService = modelSettingsService;
        this.videoSettingsService = videoSettingsService;
    }

    public RuntimeSettingsResponse getRuntimeSettings() {

        List<String> installedModels =
                getInstalledModels();

        return createResponse(installedModels);
    }

    public RuntimeSettingsResponse updateModels(
            ModelSettingsUpdateRequest request
    ) {

        List<String> installedModels =
                getInstalledModels();

        modelSettingsService.updateModels(
                request,
                installedModels
        );

        return createResponse(installedModels);
    }

    public RuntimeSettingsResponse updateVideoSettings(
            VideoSettingsUpdateRequest request
    ) {

        videoSettingsService.updateVideoSettings(
                request
        );

        return getRuntimeSettings();
    }

    private RuntimeSettingsResponse createResponse(
            List<String> installedModels
    ) {

        String ollamaStatus =
                installedModels == null ? "DOWN" : "UP";

        List<String> geminiModels = modelSettingsService.geminiModelIds();

        return new RuntimeSettingsResponse(
                "UP",
                ollamaStatus,
                OllamaConfig.OLLAMA_BASE_URL,
                modelSettingsService.getTextModel(),
                modelSettingsService.getVisionModel(),
                modelSettingsService.getEmbeddingModel(),
                installedModels == null
                        ? List.of()
                        : installedModels,
                geminiModels,
                videoSettingsService.getTitleFont(),
                videoSettingsService.getSubtitleFont(),
                videoSettingsService.getTitleStyle(),
                VideoTitleStyle.defaults(),
                videoSettingsService.getSubtitleStyle(),
                VideoSubtitleStyle.defaults()
        );
    }

    public List<String> getInstalledModels() {

        try {

            JsonNode response = ollamaWebClient.get()
                    .uri("/api/tags")
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block(Duration.ofSeconds(3));

            if (response == null) {
                return List.of();
            }

            JsonNode models = response.path("models");

            if (!models.isArray()) {
                return List.of();
            }

            List<String> installedModels =
                    new ArrayList<>();

            models.forEach(model -> {

                String name =
                        model.path("name").asText("");

                if (!name.isBlank()) {
                    installedModels.add(name);
                }
            });

            return installedModels;

        } catch (Exception e) {

            log.warn(
                    "Ollama 상태 확인에 실패했습니다. type={}",
                    e.getClass().getSimpleName()
            );

            return null;
        }
    }
    public enum VisionSupport { SUPPORTED, UNSUPPORTED, UNKNOWN }

    public VisionSupport getOllamaVisionSupport(String modelName) {
        try {
            JsonNode response = ollamaWebClient.post()
                    .uri("/api/show")
                    .bodyValue(java.util.Map.of("model", modelName))
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block(Duration.ofSeconds(3));
            JsonNode capabilities = response == null ? null : response.path("capabilities");
            if (capabilities == null || !capabilities.isArray() || capabilities.isEmpty()) {
                return VisionSupport.UNKNOWN;
            }
            for (JsonNode capability : capabilities) {
                if ("vision".equals(capability.asText())) return VisionSupport.SUPPORTED;
            }
            return VisionSupport.UNSUPPORTED;
        } catch (Exception e) {
            return VisionSupport.UNKNOWN;
        }
    }
}
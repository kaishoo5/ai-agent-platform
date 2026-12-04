package com.agent.aiagent.settings.controller;

import com.agent.aiagent.domain.video.service.VideoFontService;
import com.agent.aiagent.settings.dto.ModelSettingsUpdateRequest;
import com.agent.aiagent.settings.dto.RuntimeSettingsResponse;
import com.agent.aiagent.settings.dto.VideoFontResponse;
import com.agent.aiagent.settings.dto.VideoSettingsUpdateRequest;
import com.agent.aiagent.settings.service.RuntimeSettingsService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/settings")
public class RuntimeSettingsController {

    private final RuntimeSettingsService runtimeSettingsService;
    private final VideoFontService videoFontService;

    @GetMapping("/runtime")
    public RuntimeSettingsResponse getRuntimeSettings() {

        return runtimeSettingsService.getRuntimeSettings();
    }

    @PutMapping("/models")
    public RuntimeSettingsResponse updateModels(
            @RequestBody ModelSettingsUpdateRequest request
    ) {

        return runtimeSettingsService.updateModels(
                request
        );
    }

    @PutMapping("/video")
    public RuntimeSettingsResponse updateVideoSettings(
            @RequestBody VideoSettingsUpdateRequest request
    ) {

        return runtimeSettingsService.updateVideoSettings(
                request
        );
    }

    @GetMapping("/video/fonts")
    public List<VideoFontResponse> getVideoFonts() {

        return videoFontService.listFonts()
                .stream()
                .map(VideoFontResponse::from)
                .toList();
    }
}
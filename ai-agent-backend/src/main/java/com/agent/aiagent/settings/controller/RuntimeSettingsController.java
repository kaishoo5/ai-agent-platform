package com.agent.aiagent.settings.controller;

import com.agent.aiagent.domain.video.service.VideoFontService;
import com.agent.aiagent.settings.dto.ModelSettingsUpdateRequest;
import com.agent.aiagent.settings.dto.RuntimeSettingsResponse;
import com.agent.aiagent.settings.dto.VideoFontResponse;
import com.agent.aiagent.settings.dto.VideoSettingsUpdateRequest;
import com.agent.aiagent.settings.service.RuntimeSettingsService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.List;
import java.util.Locale;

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

    @GetMapping("/video/fonts/{fontId}/file")
    public ResponseEntity<Resource> getVideoFontFile(
            @PathVariable String fontId
    ) {

        return videoFontService.findPreviewFontFile(fontId)
                .map(path -> {
                    String fileName = path.getFileName()
                            .toString()
                            .toLowerCase(Locale.ROOT);

                    MediaType mediaType = MediaType.parseMediaType(
                            fileName.endsWith(".otf") ? "font/otf" : "font/ttf"
                    );

                    return ResponseEntity.ok()
                            .contentType(mediaType)
                            .cacheControl(
                                    CacheControl.maxAge(Duration.ofHours(1))
                                            .cachePrivate()
                            )
                            .header("X-Content-Type-Options", "nosniff")
                            .<Resource>body(new FileSystemResource(path));
                })
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

}

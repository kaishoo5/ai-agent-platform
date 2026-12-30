package com.agent.aiagent.settings.controller;

import com.agent.aiagent.settings.dto.VideoSettingsUpdateRequest;
import com.agent.aiagent.settings.dto.VideoStylePresetCreateRequest;
import com.agent.aiagent.settings.dto.VideoStylePresetNameRequest;
import com.agent.aiagent.settings.dto.VideoStylePresetResponse;
import com.agent.aiagent.settings.service.VideoStylePresetService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/settings/video/presets")
public class VideoStylePresetController {

    private final VideoStylePresetService service;

    @GetMapping
    public List<VideoStylePresetResponse> list() {

        return service.list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public VideoStylePresetResponse create(
            @RequestBody VideoStylePresetCreateRequest request
    ) {

        return service.create(request);
    }

    @PutMapping("/{id}")
    public VideoStylePresetResponse overwrite(
            @PathVariable String id,
            @RequestBody VideoSettingsUpdateRequest request
    ) {

        return service.overwrite(id, request);
    }

    @PatchMapping("/{id}/name")
    public VideoStylePresetResponse rename(
            @PathVariable String id,
            @RequestBody VideoStylePresetNameRequest request
    ) {

        return service.rename(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String id) {

        service.delete(id);
    }
}

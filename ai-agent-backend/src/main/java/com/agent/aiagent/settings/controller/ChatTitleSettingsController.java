package com.agent.aiagent.settings.controller;

import com.agent.aiagent.settings.service.ChatTitleSettingsService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/settings/chat-title")
public class ChatTitleSettingsController {

    private final ChatTitleSettingsService settings;

    public record Enabled(@NotNull Boolean enabled) {}

    @GetMapping
    public Enabled get() {
        return new Enabled(settings.isEnabled());
    }

    @PutMapping
    public Enabled update(@RequestBody @Valid Enabled request) {
        return new Enabled(settings.update(request.enabled()));
    }
}

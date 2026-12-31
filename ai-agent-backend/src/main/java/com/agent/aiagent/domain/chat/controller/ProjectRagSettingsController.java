package com.agent.aiagent.domain.chat.controller;

import com.agent.aiagent.domain.chat.dto.ChatRoomResponse;
import com.agent.aiagent.domain.chat.service.ProjectRagSettingsService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/chat/rooms/{roomId}/project-rag")
public class ProjectRagSettingsController {
    private final ProjectRagSettingsService service;

    @GetMapping
    public ProjectRagSettingsService.State get(@PathVariable String roomId) {
        return service.get(roomId);
    }

    @PatchMapping
    public ChatRoomResponse update(@PathVariable String roomId, @RequestBody ProjectRagSettingsService.Request request) {
        return service.update(roomId, request);
    }
}

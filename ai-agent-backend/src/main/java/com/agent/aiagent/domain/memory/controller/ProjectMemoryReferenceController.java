package com.agent.aiagent.domain.memory.controller;

import com.agent.aiagent.domain.memory.service.ProjectMemoryReferenceService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/chat/rooms/{roomId}/messages/{messageId}/project-memory-references")
public class ProjectMemoryReferenceController {
    private final ProjectMemoryReferenceService service;

    @GetMapping
    public List<ProjectMemoryReferenceService.Reference> references(@PathVariable String roomId, @PathVariable String messageId) {
        return service.resolve(roomId, messageId);
    }
}

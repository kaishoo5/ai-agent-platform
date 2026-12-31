package com.agent.aiagent.domain.memory.controller;

import com.agent.aiagent.domain.memory.service.ProjectMemoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/chat/projects/{projectId}/memory")
public class ProjectMemoryController {
    private final ProjectMemoryService service;
    public record PinRequest(Boolean pinned) {}

    @GetMapping
    public ProjectMemoryService.State list(@PathVariable String projectId) { return service.state(projectId); }

    @PutMapping("/settings")
    public ProjectMemoryService.Settings settings(@PathVariable String projectId, @RequestBody ProjectMemoryService.SettingsRequest request) {
        return service.updateSettings(projectId, request);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProjectMemoryService.SaveResult create(@PathVariable String projectId, @RequestBody ProjectMemoryService.Draft draft) {
        return service.create(projectId, draft);
    }

    @PutMapping("/{memoryId}")
    public ProjectMemoryService.Item update(@PathVariable String projectId, @PathVariable String memoryId,
                                             @RequestBody ProjectMemoryService.Draft draft) {
        return service.update(projectId, memoryId, draft);
    }

    @PatchMapping("/{memoryId}/pin")
    public ProjectMemoryService.Item pin(@PathVariable String projectId, @PathVariable String memoryId, @RequestBody PinRequest request) {
        if (request == null || request.pinned() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "고정 상태를 확인해 주세요.");
        return service.pin(projectId, memoryId, request.pinned());
    }

    @DeleteMapping("/{memoryId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String projectId, @PathVariable String memoryId) {
        service.delete(projectId, memoryId);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clear(@PathVariable String projectId) { service.clear(projectId); }
}

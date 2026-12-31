package com.agent.aiagent.settings.controller;

import com.agent.aiagent.settings.dto.ChatPersonaRequest;
import com.agent.aiagent.settings.dto.ChatPersonaResponse;
import com.agent.aiagent.settings.service.ChatPersonaService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/settings/chat-personas")
public class ChatPersonaController {

    private final ChatPersonaService service;

    @GetMapping
    public List<ChatPersonaResponse> list(@RequestParam(defaultValue = "") String query) {
        return service.list(query);
    }

    @GetMapping("/{id}")
    public ChatPersonaResponse detail(@PathVariable String id) {
        return service.detail(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ChatPersonaResponse create(@RequestBody ChatPersonaRequest request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    public ChatPersonaResponse update(@PathVariable String id, @RequestBody ChatPersonaRequest request) {
        return service.update(id, request);
    }

    @PostMapping("/{id}/duplicate")
    @ResponseStatus(HttpStatus.CREATED)
    public ChatPersonaResponse duplicate(@PathVariable String id) {
        return service.duplicate(id);
    }

    @PatchMapping("/{id}/default")
    public ChatPersonaResponse defaultRole(@PathVariable String id, @RequestBody DefaultRequest request) {
        return service.defaultRole(id, request.defaultRole());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String id) {
        service.delete(id);
    }

    public record DefaultRequest(Boolean defaultRole) {
    }
}

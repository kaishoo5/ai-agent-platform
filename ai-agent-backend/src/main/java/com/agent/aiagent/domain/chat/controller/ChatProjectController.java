package com.agent.aiagent.domain.chat.controller;

import com.agent.aiagent.domain.chat.dto.ChatRoomResponse;
import com.agent.aiagent.domain.chat.service.ChatProjectService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/chat")
public class ChatProjectController {
    private final ChatProjectService service;

    @GetMapping("/projects")
    public List<ChatProjectService.Response> list() { return service.list(); }

    @PostMapping("/projects")
    @ResponseStatus(HttpStatus.CREATED)
    public ChatProjectService.Response create(@RequestBody ChatProjectService.Request request) {
        return service.create(request);
    }

    @PutMapping("/projects/{id}")
    public ChatProjectService.Response update(@PathVariable String id, @RequestBody ChatProjectService.Request request) {
        return service.update(id, request);
    }

    public record FavoriteRequest(Boolean favorite) {}
    public record MoveRequest(String projectId) {}

    @PatchMapping("/projects/{id}/favorite")
    public ChatProjectService.Response favorite(@PathVariable String id, @RequestBody FavoriteRequest request) {
        return service.favorite(id, request.favorite());
    }

    @DeleteMapping("/projects/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String id) { service.delete(id); }

    @PatchMapping("/rooms/{id}/project")
    public ChatRoomResponse move(@PathVariable String id, @RequestBody MoveRequest request) {
        return service.move(id, request.projectId());
    }
}

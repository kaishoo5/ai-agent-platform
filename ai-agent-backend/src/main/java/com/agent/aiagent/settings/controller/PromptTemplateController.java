package com.agent.aiagent.settings.controller;

import com.agent.aiagent.settings.dto.PromptTemplateRequest;
import com.agent.aiagent.settings.dto.PromptTemplateResponse;
import com.agent.aiagent.settings.entity.PromptTemplate.Category;
import com.agent.aiagent.settings.service.PromptTemplateService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/settings/prompt-templates")
public class PromptTemplateController {

    private final PromptTemplateService service;

    @GetMapping
    public List<PromptTemplateResponse> list(
            @RequestParam(defaultValue = "") String query,
            @RequestParam(required = false) Category category
    ) {
        return service.list(query, category);
    }

    @GetMapping("/{id}")
    public PromptTemplateResponse detail(@PathVariable String id) {
        return service.detail(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PromptTemplateResponse create(@RequestBody PromptTemplateRequest request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    public PromptTemplateResponse update(@PathVariable String id, @RequestBody PromptTemplateRequest request) {
        return service.update(id, request);
    }

    @PostMapping("/{id}/duplicate")
    @ResponseStatus(HttpStatus.CREATED)
    public PromptTemplateResponse duplicate(@PathVariable String id) {
        return service.duplicate(id);
    }

    @PatchMapping("/{id}/favorite")
    public PromptTemplateResponse favorite(@PathVariable String id, @RequestBody FavoriteRequest request) {
        return service.favorite(id, request.favorite());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String id) {
        service.delete(id);
    }

    public record FavoriteRequest(Boolean favorite) {
    }
}

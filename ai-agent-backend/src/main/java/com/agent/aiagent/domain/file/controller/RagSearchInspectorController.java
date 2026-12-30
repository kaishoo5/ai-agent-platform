package com.agent.aiagent.domain.file.controller;

import com.agent.aiagent.domain.file.dto.RagSearchInspectorRequest;
import com.agent.aiagent.domain.file.dto.RagSearchComparisonResponse;
import com.agent.aiagent.domain.file.dto.RagSearchInspectorResponse;
import com.agent.aiagent.domain.file.service.RagSearchInspectorService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/rag")
public class RagSearchInspectorController {

    private final RagSearchInspectorService service;

    @PostMapping("/compare")
    public RagSearchComparisonResponse compare(@Valid @RequestBody RagSearchInspectorRequest request) {
        return service.compare(request);
    }

    @PostMapping("/inspect")
    public RagSearchInspectorResponse inspect(@Valid @RequestBody RagSearchInspectorRequest request) {
        return service.inspect(request);
    }
}

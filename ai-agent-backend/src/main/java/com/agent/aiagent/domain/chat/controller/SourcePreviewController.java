package com.agent.aiagent.domain.chat.controller;

import com.agent.aiagent.domain.chat.dto.SourcePreviewResponse;
import com.agent.aiagent.domain.chat.service.SourcePreviewService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/chat/rooms/{roomId}/messages/{messageId}/sources")
public class SourcePreviewController {

    private final SourcePreviewService service;

    @GetMapping("/{sourceIndex}")
    public SourcePreviewResponse preview(
            @PathVariable String roomId,
            @PathVariable String messageId,
            @PathVariable int sourceIndex,
            @RequestParam(required = false) Integer chunkIndex
    ) {
        return service.preview(roomId, messageId, sourceIndex, chunkIndex);
    }
}

package com.agent.aiagent.domain.chat.controller;

import com.agent.aiagent.domain.chat.dto.ChatRoomModelSelection;
import com.agent.aiagent.domain.chat.dto.ChatRoomResponse;
import com.agent.aiagent.settings.service.ChatRoomModelService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/chat/rooms/{roomId}/models")
public class ChatRoomModelController {

    private final ChatRoomModelService service;

    @PutMapping
    public ChatRoomResponse updateModels(@PathVariable String roomId, @RequestBody ChatRoomModelSelection request) {
        return service.update(roomId, request);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> modelError(ResponseStatusException exception) {
        String message = exception.getReason() == null ? "모델 설정을 저장하지 못했습니다." : exception.getReason();
        return ResponseEntity.status(exception.getStatusCode()).body(Map.of("message", message));
    }
}

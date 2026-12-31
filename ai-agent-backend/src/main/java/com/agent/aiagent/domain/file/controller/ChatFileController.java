package com.agent.aiagent.domain.file.controller;

import com.agent.aiagent.domain.file.dto.ChatFileResponse;
import com.agent.aiagent.domain.file.dto.ChatFileUploadResponse;
import com.agent.aiagent.domain.file.service.ChatFileAnalysisExecutor;
import com.agent.aiagent.domain.file.service.ChatFileService;
import com.agent.aiagent.domain.file.service.FileAnalysisProgressService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

@RestController
@RequestMapping("/api/files")
@RequiredArgsConstructor
public class ChatFileController {

    private final ChatFileService chatFileService;
    private final FileAnalysisProgressService fileAnalysisProgressService;
    private final ChatFileAnalysisExecutor chatFileAnalysisExecutor;

    @PostMapping(
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    public ChatFileUploadResponse upload(
            @RequestParam String roomId,
            @RequestPart MultipartFile file,
            @RequestParam(defaultValue = "true")
            boolean analyze
    ) {
        return chatFileService.upload(
                roomId,
                file,
                analyze
        );
    }

    @GetMapping
    public List<ChatFileResponse> findAll(
            @RequestParam String roomId
    ) {
        return chatFileService.findAllByRoomId(
                roomId
        );
    }

    @GetMapping("/{fileId}/stream")
    public ResponseEntity<Resource> streamVideo(
            @PathVariable String fileId,
            @RequestParam String roomId
    ) {
        Resource resource =
                chatFileService.getOriginalVideo(
                        roomId,
                        fileId
                );

        MediaType mediaType =
                MediaTypeFactory
                        .getMediaType(resource)
                        .orElse(MediaType.APPLICATION_OCTET_STREAM);

        return ResponseEntity
                .ok()
                .contentType(mediaType)
                .body(resource);
    }

    @GetMapping(
            value = "/{fileId}/progress",
            produces = MediaType.TEXT_EVENT_STREAM_VALUE
    )
    public SseEmitter progress(
            @PathVariable String fileId
    ) {
        chatFileService.requireChatFile(fileId);
        return fileAnalysisProgressService.subscribe(
                fileId
        );
    }

    @PostMapping("/{fileId}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(
            @PathVariable String fileId
    ) {
        chatFileService.requireChatFile(fileId);
        chatFileAnalysisExecutor.cancel(
                fileId
        );
    }

    @DeleteMapping("/{fileId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(
            @PathVariable String fileId,
            @RequestParam String roomId
    ) {
        chatFileService.delete(
                roomId,
                fileId
        );
    }
}
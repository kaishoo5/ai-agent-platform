package com.agent.aiagent.domain.file.controller;

import com.agent.aiagent.domain.file.service.ProjectSharedFileService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;

@RestController
@RequestMapping("/api/chat/projects/{projectId}/files")
@RequiredArgsConstructor
public class ProjectSharedFileController {
    private final ProjectSharedFileService files;

    public record AnalyzeRequest(boolean consent) {}

    @GetMapping
    public ProjectSharedFileService.FileList list(@PathVariable String projectId) {
        return files.list(projectId);
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ProjectSharedFileService.FileInfo upload(@PathVariable String projectId, @RequestPart MultipartFile file) {
        return files.upload(projectId, file);
    }

    @GetMapping("/{fileId}")
    public ProjectSharedFileService.FileInfo detail(@PathVariable String projectId, @PathVariable String fileId) {
        return files.detail(projectId, fileId);
    }

    @PostMapping("/{fileId}/analyze")
    public ProjectSharedFileService.FileInfo analyze(@PathVariable String projectId, @PathVariable String fileId,
                                                     @RequestBody AnalyzeRequest request) {
        return files.startAnalysis(projectId, fileId, request != null && request.consent());
    }

    @GetMapping("/{fileId}/chunks/{index}")
    public ProjectSharedFileService.Preview preview(@PathVariable String projectId, @PathVariable String fileId,
                                                    @PathVariable int index) {
        return files.preview(projectId, fileId, index);
    }

    @GetMapping("/{fileId}/download")
    public ResponseEntity<Resource> download(@PathVariable String projectId, @PathVariable String fileId,
                                             @RequestParam(defaultValue = "false") boolean inline) {
        var download = files.download(projectId, fileId, inline);
        MediaType media = inline ? MediaTypeFactory.getMediaType(download.filename()).orElse(MediaType.APPLICATION_OCTET_STREAM)
                : MediaType.APPLICATION_OCTET_STREAM;
        return ResponseEntity.ok().contentType(media)
                .header(HttpHeaders.CONTENT_DISPOSITION, (inline ? ContentDisposition.inline() : ContentDisposition.attachment())
                        .filename(download.filename(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(download.resource());
    }

    @DeleteMapping("/{fileId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String projectId, @PathVariable String fileId) {
        files.delete(projectId, fileId);
    }
}

package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.SourcePreviewResponse;
import com.agent.aiagent.domain.chat.entity.ChatMessage;
import com.agent.aiagent.domain.chat.repository.ChatMessageRepository;
import com.agent.aiagent.domain.chat.repository.ChatRoomRepository;
import com.agent.aiagent.domain.file.entity.ChatFile;
import com.agent.aiagent.domain.file.repository.ChatFileChunkRepository;
import com.agent.aiagent.domain.file.repository.ChatFileChunkRepository.SourcePreviewChunk;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.file.repository.ProjectSharedFileRepository;
import com.agent.aiagent.domain.file.repository.ProjectSharedChunkRepository;
import com.agent.aiagent.domain.file.entity.ProjectSharedFile;
import com.agent.aiagent.domain.file.service.ProjectSharedFileService;
import org.springframework.core.io.Resource;
import com.agent.aiagent.domain.rag.model.ChatSource;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SourcePreviewService {

    private final ChatRoomRepository rooms;
    private final ChatMessageRepository messages;
    private final ChatFileRepository files;
    private final ChatFileChunkRepository chunks;
    private final ObjectMapper objectMapper;
    private final ProjectSharedFileRepository projectFiles;
    private final ProjectSharedChunkRepository projectChunks;
    private final ProjectSharedFileService projectFileService;

    @Transactional
    public SourcePreviewResponse preview(String roomId, String messageId, int sourceIndex, Integer chunkIndex) {
        if (sourceIndex < 0 || (chunkIndex != null && chunkIndex < 0)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "출처 위치가 올바르지 않습니다.");
        }

        if (!rooms.existsById(roomId)) {
            throw missingSource();
        }
        ChatMessage message = messages.findByIdAndRoomId(messageId, roomId)
                .filter(value -> "assistant".equalsIgnoreCase(value.getRole()))
                .orElseThrow(SourcePreviewService::missingSource);
        ChatSource source = readSource(message, sourceIndex);
        if (source.projectSource()) return projectPreview(roomId, message, source, chunkIndex);
        if (source.sourceScope() != null && !"ROOM".equals(source.sourceScope())) throw missingSource();

        // Trust the stored assistant source, not a client-provided file ID or time range.
        ChatFile file = files.findByIdAndRoomId(source.fileId(), roomId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "출처 파일이 삭제되었거나 존재하지 않습니다."));

        SourcePreviewChunk original = requireChunk(roomId, file.getId(), source.chunkIndex(), message.getCreatedAt());
        if ((source.chunkId() != null && !source.chunkId().equals(original.getId()))
                || !Objects.equals(source.startMillis(), original.getStartMillis())
                || !Objects.equals(source.endMillis(), original.getEndMillis())) {
            throw missingChunk();
        }

        String extension = file.getExtension() == null ? "" : file.getExtension().toLowerCase(Locale.ROOT);
        boolean video = "mp4".equals(extension) || "mkv".equals(extension);
        int selectedIndex = chunkIndex == null ? source.chunkIndex() : chunkIndex;
        if (video && selectedIndex != source.chunkIndex()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "영상 출처는 참고한 구간만 조회할 수 있습니다.");
        }

        SourcePreviewChunk selected = selectedIndex == source.chunkIndex()
                ? original
                : requireChunk(roomId, file.getId(), selectedIndex, message.getCreatedAt());

        Integer previous = null;
        Integer next = null;
        if (!video) {
            previous = chunks.findPreviousSourceIndex(roomId, file.getId(), selectedIndex, message.getCreatedAt());
            next = chunks.findNextSourceIndex(roomId, file.getId(), selectedIndex, message.getCreatedAt());
        }

        Long start = selected.getStartMillis();
        Long end = selected.getEndMillis();
        boolean playable = false;
        if (video && start != null && end != null && start >= 0 && end > start) {
            try {
                // Check metadata only. The existing streaming API revalidates the room/file on playback.
                Path path = Path.of(file.getStoredPath()).toAbsolutePath().normalize();
                playable = Files.isRegularFile(path) && Files.isReadable(path);
            } catch (InvalidPathException | SecurityException ignored) {
                // Stored analysis remains readable even if the video itself cannot be played.
            }
        }

        return new SourcePreviewResponse(
                file.getId(), file.getOriginalName(), extension,
                source.chunkIndex(), selectedIndex, selected.getContent(),
                null, // The current stored chunk schema has no page number.
                previous, next, video, start, end, playable
        );
    }

    private ProjectSharedFile requireProjectFile(String roomId, ChatSource source) {
        var room = rooms.findForTitleUpdate(roomId).orElseThrow(SourcePreviewService::missingSource);
        if (source.projectId() == null || !source.projectId().equals(room.getProjectId())) throw missingSource();
        return projectFiles.findByIdAndProjectId(source.fileId(), source.projectId())
                .filter(f -> f.getStatus() != ProjectSharedFile.Status.DELETE_PENDING && f.getAnalyzedAt() != null)
                .orElseThrow(SourcePreviewService::missingSource);
    }

    private SourcePreviewResponse projectPreview(String roomId, ChatMessage message, ChatSource source, Integer chunkIndex) {
        ProjectSharedFile file = requireProjectFile(roomId, source);
        var original = projectChunks.preview(file.getId(), source.chunkIndex()).orElseThrow(SourcePreviewService::missingChunk);
        // A project source always has a generation-specific immutable chunk ID.
        if (source.chunkId() == null || !source.chunkId().equals(original.getId())
                || !Objects.equals(source.startMillis(), original.getStartMillis())
                || !Objects.equals(source.endMillis(), original.getEndMillis())
                || original.getCreatedAt().isAfter(message.getCreatedAt())) throw missingChunk();
        int selectedIndex = chunkIndex == null ? source.chunkIndex() : chunkIndex;
        boolean video = "mp4".equals(file.getExtension()) || "mkv".equals(file.getExtension());
        if (video && selectedIndex != source.chunkIndex()) throw missingChunk();
        var selected = selectedIndex == source.chunkIndex() ? original
                : projectChunks.preview(file.getId(), selectedIndex).orElseThrow(SourcePreviewService::missingChunk);
        if (selected.getCreatedAt().isAfter(message.getCreatedAt())) throw missingChunk();
        boolean playable = false;
        if ("mp4".equals(file.getExtension()) && selected.getStartMillis() != null && selected.getEndMillis() != null) {
            try { playable = projectFileService.download(source.projectId(), file.getId(), true).resource().isReadable(); }
            catch (ResponseStatusException ignored) { /* original text is still available */ }
        }
        return new SourcePreviewResponse(file.getId(), file.getOriginalName(), file.getExtension(), source.chunkIndex(),
                selectedIndex, selected.getContent(), null,
                !video && selectedIndex > 0 ? selectedIndex - 1 : null,
                !video && selectedIndex + 1 < file.getChunkCount() ? selectedIndex + 1 : null,
                video, selected.getStartMillis(), selected.getEndMillis(), playable);
    }

    @Transactional
    public Resource projectStream(String roomId, String messageId, int sourceIndex) {
        if (sourceIndex < 0) throw missingSource();
        ChatMessage message = messages.findByIdAndRoomId(messageId, roomId)
                .filter(value -> "assistant".equalsIgnoreCase(value.getRole()))
                .orElseThrow(SourcePreviewService::missingSource);
        ChatSource source = readSource(message, sourceIndex);
        if (!source.projectSource() || !projectPreview(roomId, message, source, null).videoPlayable()) throw missingSource();
        return projectFileService.download(source.projectId(), source.fileId(), true).resource();
    }

    private ChatSource readSource(ChatMessage message, int index) {
        if (message.getSourceResult() == null || message.getSourceResult().isBlank()) {
            throw missingSource();
        }
        try {
            JsonNode sources = objectMapper.readTree(message.getSourceResult());
            if (!sources.isArray() || index >= sources.size()) {
                throw missingSource();
            }
            JsonNode entry = sources.get(index);
            // Require an actual stored file/chunk reference; don't interpret URL-only sources.
            if (!entry.path("fileId").isTextual() || entry.path("fileId").asText().isBlank()
                    || !entry.path("chunkIndex").isIntegralNumber() || !entry.path("chunkIndex").canConvertToInt()
                    || entry.path("chunkIndex").asInt() < 0) {
                throw missingSource();
            }
            return objectMapper.treeToValue(entry, ChatSource.class);
        } catch (ResponseStatusException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw missingSource();
        }
    }

    private SourcePreviewChunk requireChunk(String roomId, String fileId, int index, LocalDateTime referencedAt) {
        List<SourcePreviewChunk> matching = chunks.findSourcePreview(roomId, fileId, index, PageRequest.of(0, 2));
        if (matching.size() != 1) {
            throw missingChunk();
        }
        SourcePreviewChunk chunk = matching.getFirst();
        // Old source records only have an index/time range. A newer replacement cannot be its original text.
        if (chunk.getCreatedAt() == null || chunk.getCreatedAt().isAfter(referencedAt)) {
            throw missingChunk();
        }
        return chunk;
    }

    private static ResponseStatusException missingSource() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "저장된 답변 출처를 찾을 수 없습니다.");
    }

    private static ResponseStatusException missingChunk() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "참고한 원문 청크가 삭제되었거나 변경되었습니다.");
    }
}

package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.SourcePreviewResponse;
import com.agent.aiagent.domain.chat.entity.ChatMessage;
import com.agent.aiagent.domain.chat.entity.ChatRoom;
import com.agent.aiagent.domain.chat.repository.ChatMessageRepository;
import com.agent.aiagent.domain.chat.repository.ChatRoomRepository;
import com.agent.aiagent.domain.file.entity.ChatFile;
import com.agent.aiagent.domain.file.entity.ChatFileChunk;
import com.agent.aiagent.domain.file.repository.ChatFileChunkRepository;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.rag.model.ChatSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Transactional
class SourcePreviewServiceTest {

    @Autowired private SourcePreviewService service;
    @Autowired private ChatRoomRepository rooms;
    @Autowired private ChatMessageRepository messages;
    @Autowired private ChatFileRepository files;
    @Autowired private ChatFileChunkRepository chunks;
    @Autowired private ObjectMapper mapper;

    @TempDir Path tempDir;

    @Test
    void legacyDocumentSourceUsesExactSavedTextWithAdjacentChunkBoundaries() {
        ChatRoom room = room();
        ChatFile file = file(room, "pdf", tempDir.resolve("missing.pdf"));
        chunk(file, 0, "앞 청크", null, null);
        ChatFileChunk original = chunk(file, 2, "원문 <script>text</script>\n한국어", null, null);
        chunk(file, 4, "다음 청크", null, null);

        // Historical JSON has no chunkId or page number.
        String legacy = """
                [{"fileId":"%s","fileName":"sample.pdf","extension":"pdf","chunkIndex":2,
                "startMillis":null,"endMillis":null}]
                """.formatted(file.getId());
        ChatMessage reply = reply(room, legacy);

        SourcePreviewResponse hit = service.preview(room.getId(), reply.getId(), 0, null);
        assertThat(hit.fileId()).isEqualTo(file.getId());
        assertThat(hit.fileName()).isEqualTo("sample.pdf");
        assertThat(hit.content()).isEqualTo(original.getContent());
        assertThat(hit.pageNumber()).isNull();
        assertThat(hit.originalChunkIndex()).isEqualTo(2);
        assertThat(hit.previousChunkIndex()).isZero();
        assertThat(hit.nextChunkIndex()).isEqualTo(4);
        assertThat(hit.video()).isFalse();

        var first = service.preview(room.getId(), reply.getId(), 0, 0);
        assertThat(first.content()).isEqualTo("앞 청크");
        assertThat(first.previousChunkIndex()).isNull();
        assertThat(first.nextChunkIndex()).isEqualTo(2);

        var last = service.preview(room.getId(), reply.getId(), 0, 4);
        assertThat(last.content()).isEqualTo("다음 청크");
        assertThat(last.nextChunkIndex()).isNull();
        assertThat(last.previousChunkIndex()).isEqualTo(2);
        assertThat(service.preview(room.getId(), reply.getId(), 0, null).content()).isEqualTo(original.getContent());
    }

    @Test
    void videoKeepsActualStoredTimestampsAndTextEvenWhenPlaybackUnavailable() throws Exception {
        ChatRoom room = room();
        Path path = Files.writeString(tempDir.resolve("sample.mp4"), "mock file");
        ChatFile file = file(room, "mp4", path);
        ChatFileChunk original = chunk(file, 3, "[화면 분석]\n실제 저장된 원문", 1234L, 9876L);
        ChatMessage reply = reply(room, source(file, original));

        var preview = service.preview(room.getId(), reply.getId(), 0, null);
        assertThat(preview.video()).isTrue();
        assertThat(preview.startMillis()).isEqualTo(1234L);
        assertThat(preview.endMillis()).isEqualTo(9876L);
        assertThat(preview.content()).isEqualTo(original.getContent());
        assertThat(preview.videoPlayable()).isTrue();
        assertThat(preview.previousChunkIndex()).isNull();
        assertThat(preview.nextChunkIndex()).isNull();

        Files.delete(path);
        var missingVideo = service.preview(room.getId(), reply.getId(), 0, null);
        assertThat(missingVideo.videoPlayable()).isFalse();
        assertThat(missingVideo.content()).isEqualTo(original.getContent());

        // Legacy video analysis can have no saved time range, which must not be invented.
        ChatFileChunk noTime = chunk(file, 5, "시간이 저장되지 않은 영상 분석", null, null);
        ChatMessage older = reply(room, source(file, noTime));
        var noTimePreview = service.preview(room.getId(), older.getId(), 0, null);
        assertThat(noTimePreview.startMillis()).isNull();
        assertThat(noTimePreview.endMillis()).isNull();
        assertThat(noTimePreview.videoPlayable()).isFalse();
    }

    @Test
    void blocksForeignRoomFileAndUnreferencedSourceAndInvalidVideoIndex() {
        ChatRoom own = room();
        ChatRoom foreign = room();
        ChatFile ownFile = file(own, "mp4", tempDir.resolve("own.mp4"));
        ChatFile foreignFile = file(foreign, "txt", tempDir.resolve("foreign.txt"));
        ChatFileChunk ownChunk = chunk(ownFile, 0, "own", 0L, 1000L);
        chunk(ownFile, 1, "other video chunk", 1000L, 2000L);
        ChatFileChunk foreignChunk = chunk(foreignFile, 0, "foreign secret", null, null);
        ChatMessage legitimate = reply(own, source(ownFile, ownChunk));
        ChatMessage malicious = reply(own, source(foreignFile, foreignChunk));
        ChatMessage userMessage = messages.saveAndFlush(new ChatMessage(own, "user", "user", null, source(ownFile, ownChunk)));

        missing(() -> service.preview(foreign.getId(), legitimate.getId(), 0, null));
        missing(() -> service.preview(own.getId(), malicious.getId(), 0, null));
        missing(() -> service.preview(own.getId(), legitimate.getId(), 1, null));
        missing(() -> service.preview(own.getId(), userMessage.getId(), 0, null));

        assertThatThrownBy(() -> service.preview(own.getId(), legitimate.getId(), 0, 1))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void missingFileAndChunkAndMismatchedReferenceAreNotServed() {
        ChatRoom room = room();
        ChatFile file = file(room, "txt", tempDir.resolve("source.txt"));
        ChatFileChunk original = chunk(file, 0, "source", null, null);
        ChatMessage valid = reply(room, source(file, original));
        ChatMessage wrong = reply(room, mapper.writeValueAsString(List.of(
                new ChatSource(file.getId(), file.getOriginalName(), file.getExtension(), 0, null, null, "wrong-id")
        )));
        missing(() -> service.preview(room.getId(), wrong.getId(), 0, null));
        missing(() -> service.preview(room.getId(), valid.getId(), 0, 99));

        chunks.delete(original);
        chunks.flush();
        missing(() -> service.preview(room.getId(), valid.getId(), 0, null));

        ChatFileChunk remaining = chunk(file, 2, "orphan chunk", null, null);
        ChatMessage deleted = reply(room, source(file, remaining));
        files.delete(file);
        files.flush();
        missing(() -> service.preview(room.getId(), deleted.getId(), 0, null));
    }

    @Test
    void newerReplacementCannotBeMistakenForLegacyOriginal() {
        ChatRoom room = room();
        ChatFile file = file(room, "docx", tempDir.resolve("source.docx"));
        ChatMessage reply = reply(room, mapper.writeValueAsString(List.of(
                new ChatSource(file.getId(), file.getOriginalName(), file.getExtension(), 0, null, null)
        )));
        chunks.saveAndFlush(ChatFileChunk.builder().id(UUID.randomUUID().toString())
                .roomId(room.getId()).fileId(file.getId()).chunkIndex(0).content("new unrelated content")
                .embedding("[]").createdAt(reply.getCreatedAt().plusHours(1)).build());
        missing(() -> service.preview(room.getId(), reply.getId(), 0, null));
    }

    @Test
    void rejectsMalformedStoredSourceAndTimestampMismatch() {
        ChatRoom room = room();
        ChatFile file = file(room, "mp4", tempDir.resolve("source.mp4"));
        chunk(file, 0, "video", 1000L, 2000L);
        ChatMessage mismatch = reply(room, mapper.writeValueAsString(List.of(
                new ChatSource(file.getId(), file.getOriginalName(), file.getExtension(), 0, 500L, 2000L)
        )));
        missing(() -> service.preview(room.getId(), mismatch.getId(), 0, null));
        missing(() -> service.preview(room.getId(), reply(room, "[{\"url\":\"https://example.com\"}]").getId(), 0, null));
    }

    private void missing(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
                ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    private ChatRoom room() {
        return rooms.saveAndFlush(new ChatRoom("source preview"));
    }

    private ChatFile file(ChatRoom room, String extension, Path path) {
        ChatFile file = new ChatFile(room.getId(), "sample." + extension, "stored." + extension,
                path.toString(), "application/octet-stream", extension, 10L);
        file.markCompleted();
        return files.saveAndFlush(file);
    }

    private ChatFileChunk chunk(ChatFile file, int index, String content, Long start, Long end) {
        return chunks.saveAndFlush(ChatFileChunk.builder().id(UUID.randomUUID().toString())
                .roomId(file.getRoomId()).fileId(file.getId()).chunkIndex(index).content(content)
                .embedding("[]").createdAt(LocalDateTime.now().minusSeconds(5))
                .startMillis(start).endMillis(end).build());
    }

    private String source(ChatFile file, ChatFileChunk chunk) {
        return mapper.writeValueAsString(List.of(new ChatSource(file.getId(), file.getOriginalName(),
                file.getExtension(), chunk.getChunkIndex(), chunk.getStartMillis(), chunk.getEndMillis(), chunk.getId())));
    }

    private ChatMessage reply(ChatRoom room, String json) {
        return messages.saveAndFlush(new ChatMessage(room, "assistant", "answer", null, json));
    }
}

package com.agent.aiagent.domain.file.service;

import com.agent.aiagent.domain.chat.entity.ChatMessage;
import com.agent.aiagent.domain.chat.entity.ChatRoom;
import com.agent.aiagent.domain.chat.repository.ChatMessageRepository;
import com.agent.aiagent.domain.chat.repository.ChatRoomRepository;
import com.agent.aiagent.domain.file.controller.RagSearchInspectorController;
import com.agent.aiagent.domain.file.dto.RagSearchInspectorRequest;
import com.agent.aiagent.domain.file.entity.ChatFile;
import com.agent.aiagent.domain.file.entity.ChatFileChunk;
import com.agent.aiagent.domain.file.repository.ChatFileChunkRepository;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.memory.repository.AgentMemoryRepository;
import com.agent.aiagent.provider.chat.ChatModelProvider;
import com.agent.aiagent.provider.embedding.EmbeddingProvider;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class RagSearchInspectorIntegrationTest {

    @Autowired private RagSearchInspectorService service;
    @Autowired private RagSearchInspectorController controller;
    @Autowired private ChatRoomRepository rooms;
    @Autowired private ChatFileRepository files;
    @Autowired private ChatFileChunkRepository chunks;
    @Autowired private ChatMessageRepository messages;
    @Autowired private AgentMemoryRepository memories;
    @Autowired private EntityManager entityManager;
    @Autowired private ObjectMapper mapper;
    @MockitoBean private EmbeddingProvider embedding;
    @MockitoBean(name = "routingChatModelProvider") private ChatModelProvider model;

    @Test
    void apiValidatesRoomAndFileScopeAndDoesNotWriteAnyData() throws Exception {
        ChatRoom room = rooms.saveAndFlush(new ChatRoom("진단용 채팅"));
        ChatRoom other = rooms.saveAndFlush(new ChatRoom("다른 채팅"));
        ChatFile doc = file(room, "report.txt", "txt");
        ChatFile video = file(room, "clip.mp4", "mp4");
        ChatFile foreign = file(other, "foreign.txt", "txt");
        ChatFileChunk original = chunk(doc, 0, "Java 25 <script>원문</script>", null, null);
        chunk(video, 7, "Java 25 영상", 1234L, 9000L);
        chunk(foreign, 0, "Java 25 타 방", null, null);
        messages.saveAndFlush(new ChatMessage(room, "assistant", "그대로 유지", null, null));
        entityManager.flush();
        entityManager.clear();
        LocalDateTime updatedAt = rooms.findById(room.getId()).orElseThrow().getUpdatedAt();
        long roomCount = rooms.count(), fileCount = files.count(), chunkCount = chunks.count();
        long messageCount = messages.count(), memoryCount = memories.count();
        var mvc = MockMvcBuilders.standaloneSetup(controller).build();

        var request = new RagSearchInspectorRequest(room.getId(), List.of(doc.getId(), video.getId()), "Java 25", null, RagSearchMode.KEYWORD);
        String response = mvc.perform(post("/api/rag/inspect").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(request)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.parameters.topK").value(5))
                .andExpect(jsonPath("$.diagnostics.fileCount").value(2))
                .andExpect(jsonPath("$.diagnostics.chunkCount").value(2))
                .andExpect(jsonPath("$.diagnostics.returnedCount").value(2))
                .andReturn().getResponse().getContentAsString();
        assertThat(response).doesNotContain("storedPath", "private-path", "embedding\":", "타 방");
        var json = mapper.readTree(response);
        assertThat(json.path("hits").size()).isEqualTo(2);
        assertThat(service.inspect(request).hits()).anySatisfy(hit -> {
            assertThat(hit.fileName()).isEqualTo("clip.mp4");
            assertThat(hit.chunkIndex()).isEqualTo(7);
            assertThat(hit.startMillis()).isEqualTo(1234L);
            assertThat(hit.endMillis()).isEqualTo(9000L);
        });

        for (var invalid : List.of(
                new RagSearchInspectorRequest(room.getId(), List.of(foreign.getId()), "Java", 5, RagSearchMode.VECTOR),
                new RagSearchInspectorRequest("missing", List.of(doc.getId()), "Java", 5, RagSearchMode.VECTOR),
                new RagSearchInspectorRequest(room.getId(), List.of("missing"), "Java", 5, RagSearchMode.VECTOR))) {
            mvc.perform(post("/api/rag/inspect").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(invalid)))
                    .andExpect(status().isNotFound());
        }
        for (var invalid : List.of(
                new RagSearchInspectorRequest(room.getId(), List.of(doc.getId()), "Java", 21, null),
                new RagSearchInspectorRequest(room.getId(), List.of(doc.getId()), "Java", 0, null),
                new RagSearchInspectorRequest(room.getId(), List.of(doc.getId(), doc.getId()), "Java", 5, null),
                new RagSearchInspectorRequest(room.getId(), List.of(), "Java", 5, null),
                new RagSearchInspectorRequest(room.getId(), List.of(doc.getId()), " ", 5, null))) {
            mvc.perform(post("/api/rag/inspect").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(invalid)))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(post("/api/rag/inspect").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(request).replace("KEYWORD", "INVALID")))
                .andExpect(status().isBadRequest());

        entityManager.flush();
        entityManager.clear();
        assertThat(rooms.count()).isEqualTo(roomCount);
        assertThat(files.count()).isEqualTo(fileCount);
        assertThat(chunks.count()).isEqualTo(chunkCount);
        assertThat(messages.count()).isEqualTo(messageCount);
        assertThat(memories.count()).isEqualTo(memoryCount);
        assertThat(rooms.findById(room.getId()).orElseThrow().getTitle()).isEqualTo("진단용 채팅");
        assertThat(rooms.findById(room.getId()).orElseThrow().getUpdatedAt()).isEqualTo(updatedAt);
        assertThat(chunks.findById(original.getId()).orElseThrow().getContent()).isEqualTo(original.getContent());
        assertThat(chunks.findById(original.getId()).orElseThrow().getEmbedding()).isEqualTo(original.getEmbedding());
        verifyNoInteractions(embedding, model);
    }

    @Test
    void compareEndpointSharesEmbeddingAndRejectsForeignFilesBeforeCallingIt() throws Exception {
        ChatRoom room = rooms.saveAndFlush(new ChatRoom("compare"));
        ChatRoom other = rooms.saveAndFlush(new ChatRoom("not selected"));
        ChatFile doc = file(room, "report.txt", "txt");
        ChatFile foreign = file(other, "private.txt", "txt");
        chunk(doc, 0, "Java 25", null, null);
        chunk(foreign, 0, "Java 25 private content", null, null);
        when(embedding.embed(List.of("Java 25"))).thenReturn(List.of(List.of(1.0, 0.0)));
        var mvc = MockMvcBuilders.standaloneSetup(controller).build();
        var invalid = new RagSearchInspectorRequest(room.getId(), List.of(foreign.getId()), "Java 25", 5, null);
        mvc.perform(post("/api/rag/compare").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(invalid)))
                .andExpect(status().isNotFound());
        verifyNoInteractions(embedding);
        var request = new RagSearchInspectorRequest(room.getId(), List.of(doc.getId()), "Java 25", 5, null);
        String response = mvc.perform(post("/api/rag/compare").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.results.length()").value(3))
                .andExpect(jsonPath("$.results[0].mode").value("HYBRID"))
                .andExpect(jsonPath("$.results[1].mode").value("VECTOR"))
                .andExpect(jsonPath("$.results[2].mode").value("KEYWORD"))
                .andReturn().getResponse().getContentAsString();
        assertThat(response).doesNotContain("private content", "storedPath", "private-path", "embedding\":");
        verify(embedding).embed(List.of("Java 25"));
        verifyNoInteractions(model);
    }

    private ChatFile file(ChatRoom room, String name, String extension) {
        ChatFile file = new ChatFile(room.getId(), name, "stored", "/private-path/stored", "application/octet-stream", extension, 10);
        file.markCompleted();
        return files.saveAndFlush(file);
    }

    private ChatFileChunk chunk(ChatFile file, int index, String text, Long start, Long end) {
        return chunks.saveAndFlush(ChatFileChunk.builder().id(UUID.randomUUID().toString()).roomId(file.getRoomId())
                .fileId(file.getId()).chunkIndex(index).content(text).embedding("[1,0]").createdAt(LocalDateTime.now())
                .startMillis(start).endMillis(end).build());
    }
}

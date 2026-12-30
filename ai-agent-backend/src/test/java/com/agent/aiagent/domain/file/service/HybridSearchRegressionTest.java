package com.agent.aiagent.domain.file.service;

import com.agent.aiagent.domain.file.entity.ChatFile;
import com.agent.aiagent.domain.file.entity.ChatFileChunk;
import com.agent.aiagent.domain.file.repository.ChatFileChunkRepository;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.rag.model.ChatSource;
import com.agent.aiagent.domain.rag.model.RetrievedChunk;
import com.agent.aiagent.domain.rag.service.RagChunkRerankService;
import com.agent.aiagent.provider.chat.ChatModelProvider;
import com.agent.aiagent.provider.chat.ChatModelResponse;
import com.agent.aiagent.provider.embedding.EmbeddingProvider;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class HybridSearchRegressionTest {

    private final ChatFileChunkRepository chunks = mock(ChatFileChunkRepository.class);
    private final EmbeddingProvider embedding = mock(EmbeddingProvider.class);
    private final EmbeddingJsonConverter converter = spy(new EmbeddingJsonConverter(new ObjectMapper()));
    private final EmbeddingFileChunkSearchService service =
            new EmbeddingFileChunkSearchService(chunks, embedding, converter, new RagSearchProperties());

    @Test
    void keywordFallbackRejectsForeignRoomAndUnselectedFilesAndDoesNotDuplicate() {
        var valid = chunk("a", "room", "f", "Spring Boot 4.1.4", "[1,0]");
        var duplicate = chunk("b", "room", "f", "Spring  Boot 4.1.4", "[1,0]");
        var old = chunk("c", "room", "f", "Spring Boot 4.1.0", "[1,0]");
        when(chunks.findAllByRoomIdAndFileIdInOrderByFileIdAscChunkIndexAsc("room", List.of("f")))
                .thenReturn(List.of(valid, duplicate, old, chunk("foreign", "other", "f", valid.getContent(), "[1,0]"),
                        chunk("unselected", "room", "g", valid.getContent(), "[1,0]")));
        when(embedding.embed(List.of("4.1.4"))).thenThrow(new IllegalStateException("unavailable"));
        assertThat(service.search("room", List.of("f"), "4.1.4", 5)).extracting(r -> r.chunk().getId()).containsExactly("a");
        verify(embedding).embed(List.of("4.1.4"));
        verifyNoInteractions(converter);
    }

    @Test
    void multipleQueriesLoadPermittedChunksAndDeserializeOnlyOnce() {
        var a = chunk("a", "room", "f", "Java 25", "[1,0]");
        var b = chunk("b", "room", "f", "Redis 장애", "[0,1]");
        var broken = chunk("bad", "room", "f", "Redis 복구", "invalid");
        when(chunks.findAllByRoomIdAndFileIdInOrderByFileIdAscChunkIndexAsc("room", List.of("f")))
                .thenReturn(List.of(a, b, broken));
        when(embedding.embed(List.of("Java 25"))).thenReturn(List.of(List.of(1.0, 0.0)));
        when(embedding.embed(List.of("Redis"))).thenReturn(List.of(List.of(0.0, 1.0)));
        assertThat(service.searchQueries("room", List.of("f"), List.of("Java 25", "Redis", "Redis"), 5))
                .extracting(r -> r.chunk().getId()).containsExactlyInAnyOrder("a", "b", "bad");
        verify(chunks).findAllByRoomIdAndFileIdInOrderByFileIdAscChunkIndexAsc("room", List.of("f"));
        verify(embedding, times(2)).embed(anyList());
        verify(converter, times(3)).deserialize(anyString());
    }

    @Test
    void distinctVideoIntervalsAndDocumentSourcesSurvivePromptConstruction() {
        ChatFile doc = new ChatFile("room", "report.txt", "report.txt", "unused", "text/plain", "txt", 100);
        ChatFile video = new ChatFile("room", "clip.mp4", "clip.mp4", "unused", "video/mp4", "mp4", 100);
        doc.markCompleted();
        video.markCompleted();
        List<String> files = List.of(doc.getId(), video.getId());
        var text = chunk("doc", "room", doc.getId(), "긴급 승인", "[1,0]");
        var v1 = ChatFileChunk.builder().id("video1").roomId("room").fileId(video.getId()).chunkIndex(3)
                .content("긴급 승인").embedding("[1,0]").startMillis(1000L).endMillis(2000L).build();
        var v2 = ChatFileChunk.builder().id("video2").roomId("room").fileId(video.getId()).chunkIndex(4)
                .content("긴급 승인").embedding("[1,0]").startMillis(3000L).endMillis(4000L).build();
        when(chunks.findAllByRoomIdAndFileIdInOrderByFileIdAscChunkIndexAsc("room", files)).thenReturn(List.of(text, v1, v2));
        when(embedding.embed(List.of("긴급 승인"))).thenReturn(List.of(List.of(1.0, 0.0)));
        ChatFileRepository fileRepo = mock(ChatFileRepository.class);
        when(fileRepo.findAllById(files)).thenReturn(List.of(doc, video));
        ChatModelProvider provider = mock(ChatModelProvider.class);
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("1,2,3", true, List.of()));
        var result = new FilePromptBuilder(fileRepo, service, new RagChunkRerankService(provider))
                .buildResult("room", files, "긴급 승인", "긴급 승인", List.of());
        assertThat(result.sources()).extracting(ChatSource::chunkId).containsExactlyInAnyOrder("doc", "video1", "video2");
        assertThat(result.sources()).filteredOn(source -> "video1".equals(source.chunkId())).singleElement()
                .satisfies(source -> {
                    assertThat(source.chunkIndex()).isEqualTo(3);
                    assertThat(source.startMillis()).isEqualTo(1000L);
                    assertThat(source.endMillis()).isEqualTo(2000L);
                });
        verify(provider).chatOnce(any());
    }

    @Test
    void rerankDoesNotFillRejectedCandidatesOrAddCalls() {
        List<RetrievedChunk> candidates = List.of(
                new RetrievedChunk(chunk("a", "room", "f", "one", "[1,0]"), 1, 1, .03),
                new RetrievedChunk(chunk("b", "room", "g", "two", "[1,0]"), 1, 1, .02));
        ChatModelProvider provider = mock(ChatModelProvider.class);
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("2", true, List.of()),
                new ChatModelResponse("NONE", true, List.of()),
                new ChatModelResponse("", true, List.of()));
        var rerank = new RagChunkRerankService(provider);
        assertThat(rerank.rerank("question", candidates, 5)).containsExactly(candidates.getLast());
        assertThat(rerank.rerank("question", candidates, 5)).isEmpty();
        assertThat(rerank.rerank("question", candidates, 5)).containsExactlyElementsOf(candidates);
        verify(provider, times(3)).chatOnce(any());
    }

    @Test
    void emptyChannelDoesNotVoteAndUnrelatedCandidatesAreRejected() {
        List<String> files = List.of("f");
        var semantic = chunk("semantic", "room", "f", "Connection abruptly closed", "[1,0]");
        var unrelated = chunk("noise", "room", "f", "office lunch", "[0,1]");
        when(chunks.findAllByRoomIdAndFileIdInOrderByFileIdAscChunkIndexAsc("room", files))
                .thenReturn(List.of(semantic, unrelated));
        when(embedding.embed(List.of("network disconnect"))).thenReturn(List.of(List.of(1.0, 0.0)));
        List<RetrievedChunk> result = service.search("room", files, "network disconnect", 5);
        assertThat(result).singleElement().satisfies(value -> {
            assertThat(value.chunk().getId()).isEqualTo("semantic");
            assertThat(value.finalScore()).isEqualTo(1.0 / 61);
        });
        when(embedding.embed(List.of("unmatched code"))).thenReturn(List.of());
        assertThat(service.search("room", files, "unmatched code", 5)).isEmpty();
    }

    @Test
    void similarScoreDiversityDoesNotForceUnrelatedFilesIntoResults() {
        List<String> files = List.of("f", "g", "h");
        when(chunks.findAllByRoomIdAndFileIdInOrderByFileIdAscChunkIndexAsc("room", files))
                .thenReturn(List.of(chunk("a", "room", "f", "Redis 장애 one", "[1,0]"),
                        chunk("b", "room", "f", "Redis 장애 two", "[1,0]"),
                        chunk("c", "room", "f", "Redis 장애 three", "[1,0]"),
                        chunk("d", "room", "g", "Redis 장애 four", "[1,0]"),
                        chunk("e", "room", "h", "unrelated", "[0,1]")));
        when(embedding.embed(List.of("Redis 장애"))).thenReturn(List.of(List.of(1.0, 0.0)));
        assertThat(service.search("room", files, "Redis 장애", 3))
                .extracting(result -> result.chunk().getId()).containsExactly("a", "b", "d");
    }

    private static ChatFileChunk chunk(String id, String room, String file, String content, String embedding) {
        return ChatFileChunk.builder().id(id).roomId(room).fileId(file).content(content).embedding(embedding).build();
    }
}

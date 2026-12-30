package com.agent.aiagent.domain.file.service;

import com.agent.aiagent.domain.file.entity.ChatFile;
import com.agent.aiagent.domain.file.entity.ChatFileChunk;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.rag.model.ChatSource;
import com.agent.aiagent.domain.rag.model.RetrievedChunk;
import com.agent.aiagent.domain.rag.service.RagChunkRerankService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class FilePromptSourceReferenceTest {

    @Test
    void onlyCitesChunksWhoseTextReachedExistingPromptLimit() {
        ChatFile file = new ChatFile("room", "sample.txt", "stored.txt", "unused", "text/plain", "txt", 10);
        file.markCompleted();
        var first = new RetrievedChunk(ChatFileChunk.builder().id("chunk-first").fileId(file.getId())
                .roomId("room").chunkIndex(0).content("included ".repeat(3000)).build(), 1, 1, 1);
        var second = new RetrievedChunk(ChatFileChunk.builder().id("chunk-second").fileId(file.getId())
                .roomId("room").chunkIndex(1).content("NOT_SENT_TEXT").build(), 1, 1, 0.9);
        var files = mock(ChatFileRepository.class);
        var search = mock(EmbeddingFileChunkSearchService.class);
        var rerank = mock(RagChunkRerankService.class);
        when(files.findAllById(List.of(file.getId()))).thenReturn(List.of(file));
        when(search.searchQueries("room", List.of(file.getId()), List.of("question"), 6)).thenReturn(List.of(first, second));
        when(rerank.rerank(eq("question"), anyList(), eq(5))).thenReturn(List.of(first, second));

        var result = new FilePromptBuilder(files, search, rerank)
                .buildResult("room", List.of(file.getId()), "question", "question", List.of());

        assertThat(result.prompt()).contains("included").doesNotContain("NOT_SENT_TEXT");
        assertThat(result.sources()).extracting(ChatSource::chunkId).containsExactly("chunk-first");
        assertThat(result.sources().getFirst().chunkIndex()).isZero();
    }
}

package com.agent.aiagent.domain.file.service;

import com.agent.aiagent.domain.file.entity.ChatFileChunk;
import com.agent.aiagent.domain.file.repository.ChatFileChunkRepository;
import com.agent.aiagent.domain.rag.model.RetrievedChunk;
import com.agent.aiagent.provider.embedding.EmbeddingProvider;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RagSearchInspectorTest {

    private final ChatFileChunkRepository chunks = mock(ChatFileChunkRepository.class);
    private final EmbeddingProvider embedding = mock(EmbeddingProvider.class);
    private final EmbeddingJsonConverter converter = spy(new EmbeddingJsonConverter(new ObjectMapper()));
    private final EmbeddingFileChunkSearchService engine =
            new EmbeddingFileChunkSearchService(chunks, embedding, converter, new RagSearchProperties());

    private static final List<String> FILES = List.of("a", "b");
    private static final String QUESTION = "Java 25";

    @Test
    void hybridInspectorExactlyMatchesProductionSelectionAndScores() {
        corpus();
        when(embedding.embed(List.of(QUESTION))).thenReturn(List.of(List.of(1.0, 0.0)));
        for (int topK : List.of(1, 5, 20)) {
            List<RetrievedChunk> production = engine.search("room", FILES, QUESTION, topK);
            RagSearchInspection diagnostic = engine.inspect("room", FILES, QUESTION, topK, RagSearchMode.HYBRID);
            var selected = diagnostic.hits().stream().filter(RagSearchInspection.Hit::selected).toList();
            assertThat(selected).extracting(hit -> hit.chunk().getId())
                    .containsExactlyElementsOf(production.stream().map(hit -> hit.chunk().getId()).toList());
            assertThat(selected).extracting(RagSearchInspection.Hit::rrfScore)
                    .containsExactlyElementsOf(production.stream().map(RetrievedChunk::finalScore).toList());
            assertThat(diagnostic.diagnostics().fileCount()).isEqualTo(2);
            assertThat(diagnostic.diagnostics().chunkCount()).isEqualTo(6);
            assertThat(diagnostic.diagnostics().duplicatesRemoved()).isEqualTo(1);
            assertThat(diagnostic.diagnostics().returnedCount()).isEqualTo(production.size());
            assertThat(diagnostic.diagnostics().embeddingMillis()).isNotNull();
            assertThat(diagnostic.diagnostics().embeddingUnavailable()).isFalse();
            assertThat(diagnostic.hits()).extracting(hit -> hit.chunk().getId()).doesNotContain("z-duplicate", "foreign", "unselected");
            var exact = diagnostic.hits().getFirst();
            assertThat(exact.chunk().getId()).isEqualTo("exact");
            assertThat(exact.vectorSimilarity()).isEqualTo(1);
            assertThat(exact.keywordCoverage()).isEqualTo(1);
            assertThat(exact.vectorRank()).isEqualTo(1);
            assertThat(exact.keywordRank()).isEqualTo(1);
            assertThat(exact.rrfScore()).isEqualTo(2.0 / 61);
        }
        verify(embedding, times(6)).embed(List.of(QUESTION));
    }

    @Test
    void keywordOnlyDoesNotCallEmbeddingOrDeserializeStoredVectors() {
        corpus();
        var result = engine.inspect("room", FILES, "java 25", 1, RagSearchMode.KEYWORD);
        assertThat(result.diagnostics().embeddingMillis()).isNull();
        assertThat(result.diagnostics().vectorCandidates()).isNull();
        assertThat(result.diagnostics().keywordCandidates()).isEqualTo(3);
        assertThat(result.hits()).extracting(hit -> hit.chunk().getId()).containsExactly("exact", "video");
        assertThat(result.hits().getFirst().rrfScore()).isEqualTo(1.0 / 61);
        assertThat(result.hits().getLast().selected()).isFalse();
        assertThat(result.hits().getLast().vectorSimilarity()).isNull();
        assertThat(result.hits().getLast().vectorRank()).isNull();
        assertThat(result.hits().getLast().chunk().getStartMillis()).isEqualTo(1234L);
        verifyNoInteractions(embedding, converter);
    }

    @Test
    void vectorOnlyUsesSemanticEvidenceWithoutKeywordScores() {
        corpus();
        when(embedding.embed(List.of(QUESTION))).thenReturn(List.of(List.of(1.0, 0.0)));
        var result = engine.inspect("room", FILES, QUESTION, 5, RagSearchMode.VECTOR);
        assertThat(result.diagnostics().keywordCandidates()).isNull();
        assertThat(result.hits()).extracting(hit -> hit.chunk().getId())
                .containsExactly("exact", "semantic");
        assertThat(result.hits()).allSatisfy(hit -> {
            assertThat(hit.keywordCoverage()).isNull();
            assertThat(hit.keywordScore()).isNull();
            assertThat(hit.keywordRank()).isNull();
        });
        verify(embedding).embed(List.of(QUESTION));
    }

    @Test
    void failedEmbeddingFallsBackOnlyInHybridAndMissingChunkVectorIsNotZero() {
        corpus();
        when(embedding.embed(List.of(QUESTION))).thenThrow(new IllegalStateException("offline"));
        var hybrid = engine.inspect("room", FILES, QUESTION, 5, RagSearchMode.HYBRID);
        assertThat(hybrid.diagnostics().fallback()).isTrue();
        assertThat(hybrid.diagnostics().embeddingUnavailable()).isTrue();
        assertThat(hybrid.diagnostics().vectorCandidates()).isNull();
        assertThat(hybrid.hits()).extracting(hit -> hit.chunk().getId()).containsExactly("exact", "video");
        assertThat(hybrid.hits()).allSatisfy(hit -> assertThat(hit.vectorSimilarity()).isNull());
        var vector = engine.inspect("room", FILES, QUESTION, 5, RagSearchMode.VECTOR);
        assertThat(vector.hits()).isEmpty();
        assertThat(vector.diagnostics().embeddingUnavailable()).isTrue();
        assertThat(vector.diagnostics().fallback()).isFalse();
        verify(embedding, times(2)).embed(List.of(QUESTION));
    }

    @Test
    void keywordSupportsKoreanEnglishDatesCodesAndVersionsWithoutReturningNoise() {
        corpus();
        for (String query : List.of("2026-12-31", "ERR_CONNECTION_RESET", "Spring Boot 4.1.4", "김민수")) {
            var result = engine.inspect("room", FILES, query, 5, RagSearchMode.KEYWORD);
            assertThat(result.hits()).extracting(hit -> hit.chunk().getId()).containsExactly("metadata");
        }
        assertThat(engine.inspect("room", FILES, "unrelated query", 5, RagSearchMode.KEYWORD).hits()).isEmpty();
        verifyNoInteractions(embedding);
    }

    private void corpus() {
        when(chunks.findAllByRoomIdAndFileIdInOrderByFileIdAscChunkIndexAsc("room", FILES)).thenReturn(List.of(
                chunk("exact", "room", "a", 0, "Java 25", "[1,0]", null, null),
                chunk("z-duplicate", "room", "a", 1, "Java  25", "[0.9,0.1]", null, null),
                chunk("semantic", "room", "a", 2, "New runtime requires LTS", "[0.8,0.2]", null, null),
                chunk("metadata", "room", "a", 3, "2026-12-31 ERR_CONNECTION_RESET Spring Boot 4.1.4 김민수", "[0,1]", null, null),
                chunk("video", "room", "b", 4, "Java 25 영상 자막", "bad", 1234L, 5678L),
                chunk("noise", "room", "b", 5, "Tomato", "[0,1]", null, null),
                chunk("foreign", "other", "a", 0, "Java 25", "[1,0]", null, null),
                chunk("unselected", "room", "c", 0, "Java 25", "[1,0]", null, null)));
    }

    private static ChatFileChunk chunk(String id, String room, String file, int index, String content, String vector,
                                       Long start, Long end) {
        return ChatFileChunk.builder().id(id).roomId(room).fileId(file).chunkIndex(index)
                .content(content).embedding(vector).startMillis(start).endMillis(end).build();
    }
}

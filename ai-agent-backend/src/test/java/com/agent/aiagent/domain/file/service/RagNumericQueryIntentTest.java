package com.agent.aiagent.domain.file.service;

import com.agent.aiagent.domain.file.entity.ChatFileChunk;
import com.agent.aiagent.domain.file.repository.ChatFileChunkRepository;
import com.agent.aiagent.provider.embedding.EmbeddingProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RagNumericQueryIntentTest {

    private static final String REFUND = "환불 정책은 결제 후 일주일 이내에 신청 가능합니다.";
    private static final List<String> FILES = List.of("file");

    @ParameterizedTest
    @ValueSource(strings = {
            "환불 정책 3줄 요약", "환불 정책 핵심 3가지만 알려줘",
            "3줄로 요약해줘", "핵심 5가지만 알려줘", "장단점 3개씩 정리해줘",
            "100자 이내로 작성해줘", "5분짜리 영상으로 요약해줘", "하이라이트 3개 찾아줘",
            "summarize in 3 points", "give me 5 examples",
            "summarize refund policy in 3 points", "write the refund policy in 100 words",
            "refund policy summarize in 3 bullet points", "환불 정책 3 줄로 요약해줘",
            "영상을 5분으로 요약해줘", "영상을 5 분으로 요약해줘",
            "summarize the video into 5 minutes", "give me 10 examples",
            "3줄로 환불 정책 요약해줘", "100자 이내로 환불 정책 작성해줘", "영상을 5.5분으로 요약해줘"
    })
    void outputOnlyNumbersNeverBecomeRequiredLexicalEvidence(String question) {
        var query = RagKeywordMatcher.query(question);
        assertThat(query.strictNumeric()).isFalse();
        assertThat(query.numericLiterals()).isEmpty();
        assertThat(query.terms()).noneMatch(term -> term.chars().anyMatch(Character::isDigit));
        assertThat(RagKeywordMatcher.match(query, RagKeywordMatcher.document(REFUND)).numericCompatible()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"환불 정책", "환불 정책 3줄 요약", "환불 정책 핵심 3가지만 알려줘"})
    void exactReportedRegressionKeepsRelevantKeywordAndVectorCandidates(String question) {
        var query = RagKeywordMatcher.query(question);
        var match = RagKeywordMatcher.match(query, RagKeywordMatcher.document(REFUND));
        assertThat(match.numericCompatible()).isTrue();
        assertThat(match.coverage()).isGreaterThanOrEqualTo(0.5);
        var engine = fixture(question, List.of(chunk("refund", REFUND, "[1,0]")));
        assertThat(engine.service.search("room", FILES, question, 5)).extracting(hit -> hit.chunk().getId()).containsExactly("refund");
        verify(engine.embedding).embed(List.of(question));
        verify(engine.chunks).findAllByRoomIdAndFileIdInOrderByFileIdAscChunkIndexAsc("room", FILES);
    }

    @ParameterizedTest
    @MethodSource("actualAndMixedQuestions")
    void directNumericEvidenceSurvivesOutputSeparation(String question, String literal, String expected, String wrong) {
        var query = RagKeywordMatcher.query(question);
        assertThat(query.strictNumeric()).isTrue();
        assertThat(query.numericLiterals()).containsExactly(literal);
        assertThat(RagKeywordMatcher.match(query, RagKeywordMatcher.document(expected)).numericCompatible()).isTrue();
        assertThat(RagKeywordMatcher.match(query, RagKeywordMatcher.document(wrong)).numericCompatible()).isFalse();
        var engine = fixture(question, List.of(chunk("correct", expected, "[0.9,0.1]"), chunk("wrong", wrong, "[1,0]")));
        assertThat(engine.service.search("room", FILES, question, 5)).extracting(hit -> hit.chunk().getId()).containsExactly("correct");
        verify(engine.embedding).embed(List.of(question));
    }

    static Stream<Arguments> actualAndMixedQuestions() {
        return Stream.of(
                Arguments.of("Java 25", "25", "Java 25 LTS", "Java 21 LTS"),
                Arguments.of("Spring Boot 4.1.4", "4.1.4", "Spring Boot 4.1.4 릴리스", "Spring Boot 4.1.0 릴리스"),
                Arguments.of("HTTP 403", "403", "HTTP 403 forbidden", "HTTP 401 unauthorized"),
                Arguments.of("RTX 5070", "5070", "RTX 5070 Ti", "RTX 5090"),
                Arguments.of("2026년 매출", "2026년", "2026년 매출", "2025년 매출"),
                Arguments.of("500만원 계약", "500만원", "500만원 계약", "600만원 계약"),
                Arguments.of("Java 25 특징 3가지 알려줘", "25", "Java 25 LTS 특징", "Java 21 LTS 특징"),
                Arguments.of("Spring Boot 4.1.4 변경사항 5줄 요약", "4.1.4", "Spring Boot 4.1.4 릴리스", "Spring Boot 4.1.0 릴리스"),
                Arguments.of("2026년 매출을 3줄로 정리해줘", "2026년", "2026년 매출", "2025년 매출"),
                Arguments.of("HTTP 403 해결 방법 5개 알려줘", "403", "HTTP 403 해결 방법", "HTTP 401 해결 방법"),
                Arguments.of("give me 5 examples of HTTP 403", "403", "HTTP 403 forbidden", "HTTP 401 unauthorized"),
                Arguments.of("Java 25 버전 예시 25개 알려줘", "25", "Java 25 LTS", "Java 21 LTS"),
                Arguments.of("5분짜리 영상 찾아줘", "5분", "영상 길이 5분입니다", "영상 길이 15분입니다"),
                Arguments.of("find a 5-minute video", "5-minute", "video duration 5 minutes", "video duration 15 minutes"),
                Arguments.of("spring boot 9.9.9", "9.9.9", "Spring Boot 9.9.9", "Spring Boot 4.1.4"),
                Arguments.of("java 25 특징 3가지 알려줘", "25", "Java 25 LTS 특징", "Java 21 LTS 특징")
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "5분짜리 영상 요약해줘", "summarize the 5-minute video", "환불 정책 3가지",
            "환불 정책 100", "refund policy 100", "Refund Policy 100", "계약 3개 발생"
    })
    void ambiguousQuantitiesDoNotGateVectorCandidates(String question) {
        var query = RagKeywordMatcher.query(question);
        assertThat(query.strictNumeric()).isFalse();
        assertThat(RagKeywordMatcher.match(query, RagKeywordMatcher.document(REFUND)).numericCompatible()).isTrue();
        var engine = fixture(question, List.of(chunk("related", REFUND, "[1,0]")));
        assertThat(engine.service.search("room", FILES, question, 5)).extracting(hit -> hit.chunk().getId()).containsExactly("related");
    }

    @ParameterizedTest
    @ValueSource(strings = {"환불 정책 3줄 요약", "환불 정책 핵심 3가지만 알려줘", "영상을 5분으로 요약해줘", "summarize refund policy in 3 points"})
    void compareStillSharesOneScopedReadAndOneOriginalQuestionEmbedding(String question) {
        var engine = fixture(question, List.of(chunk("a", REFUND, "[1,0]"), chunk("b", "환불 정책 약관", "[0,1]")));
        var comparison = engine.service.compare("room", FILES, question, 5);
        assertThat(comparison.results().keySet()).containsExactly(RagSearchMode.HYBRID, RagSearchMode.VECTOR, RagSearchMode.KEYWORD);
        assertThat(comparison.results().get(RagSearchMode.HYBRID).hits()).extracting(hit -> hit.chunk().getId()).contains("a");
        verify(engine.embedding, times(1)).embed(List.of(question));
        verify(engine.chunks, times(1)).findAllByRoomIdAndFileIdInOrderByFileIdAscChunkIndexAsc("room", FILES);
        verify(engine.converter, times(2)).deserialize(anyString());
        for (RagSearchMode mode : comparison.results().keySet()) {
            assertThat(comparison.results().get(mode).hits())
                    .containsExactlyElementsOf(engine.service.inspect("room", FILES, question, 5, mode).hits());
        }
    }

    @Test
    void countBeforeANounIsNotMistakenForAnOutputCommand() {
        var query = RagKeywordMatcher.query("설비 3개 설명서 분실 내역");
        assertThat(query.terms()).contains("3개", "설명서");
        assertThat(query.strictNumeric()).isFalse();
        assertThat(RagKeywordMatcher.match(query, RagKeywordMatcher.document(REFUND)).numericCompatible()).isTrue();
    }

    @Test
    void keywordOnlyUsesOutputIndependentTermsAndWrongVersionDoesNotPass() {
        String question = "환불 정책 핵심 3가지만 알려줘";
        var engine = fixture(question, List.of(chunk("refund", REFUND, "[1,0]")));
        assertThat(engine.service.inspect("room", FILES, question, 5, RagSearchMode.KEYWORD).hits())
                .extracting(hit -> hit.chunk().getId()).containsExactly("refund");
        verifyNoInteractions(engine.embedding, engine.converter);

        var versions = fixture("Spring Boot 9.9.9 변경사항 5줄 요약",
                List.of(chunk("old", "Spring Boot 4.1.4 릴리스", "[1,0]")));
        assertThat(versions.service.search("room", FILES, "Spring Boot 9.9.9 변경사항 5줄 요약", 5)).isEmpty();
        var partial = RagKeywordMatcher.match(RagKeywordMatcher.query("ERR_CONNECTION 해결 방법 3가지 알려줘"),
                RagKeywordMatcher.document("ERR_CONNECTION_RESET 해결 방법"));
        assertThat(partial.coverage()).isGreaterThanOrEqualTo(0.5);
        assertThat(partial.numericCompatible()).isTrue();
    }

    private static Fixture fixture(String question, List<ChatFileChunk> data) {
        var chunks = mock(ChatFileChunkRepository.class);
        var embedding = mock(EmbeddingProvider.class);
        var converter = spy(new EmbeddingJsonConverter(new ObjectMapper()));
        when(chunks.findAllByRoomIdAndFileIdInOrderByFileIdAscChunkIndexAsc("room", FILES)).thenReturn(data);
        when(embedding.embed(List.of(question))).thenReturn(List.of(List.of(1.0, 0.0)));
        return new Fixture(new EmbeddingFileChunkSearchService(chunks, embedding, converter, new RagSearchProperties()), chunks, embedding, converter);
    }

    private static ChatFileChunk chunk(String id, String content, String vector) {
        return ChatFileChunk.builder().id(id).roomId("room").fileId("file").content(content).embedding(vector).build();
    }

    private record Fixture(EmbeddingFileChunkSearchService service, ChatFileChunkRepository chunks,
                           EmbeddingProvider embedding, EmbeddingJsonConverter converter) {
    }
}

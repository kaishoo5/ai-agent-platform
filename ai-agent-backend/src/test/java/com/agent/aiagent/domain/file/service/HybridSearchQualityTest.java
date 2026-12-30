package com.agent.aiagent.domain.file.service;

import com.agent.aiagent.domain.file.entity.ChatFileChunk;
import com.agent.aiagent.domain.file.repository.ChatFileChunkRepository;
import com.agent.aiagent.domain.rag.model.RetrievedChunk;
import com.agent.aiagent.provider.embedding.EmbeddingProvider;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.*;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

class HybridSearchQualityTest {

    private static final List<String> FILES = List.of("engineering", "people", "contracts", "release", "support", "video", "notes");
    private static final int K = 5;
    private static final LocalCorpus CORPUS = new LocalCorpus();

    private record Question(String text, int vector, Set<String> relevant) {
        Question(String text, int vector, String... ids) {
            this(text, vector, Set.of(ids));
        }
    }

    private static final List<Question> QUESTIONS = List.of(
            new Question("김민수는 어떤 업무를 담당하나요?", 1, "p1"),
            new Question("Who is the infrastructure owner?", 1, "p2"),
            new Question("박지영", 1, "p3"),
            new Question("Acme Robotics", 2, "c1"),
            new Question("Nimbus-X2 제품명 알려줘", 2, "c2"),
            new Question("2026-12-31", 3, "c3"),
            new Question("1,250,000원", 3, "c4"),
            new Question("ERR_CONNECTION_RESET", 4, "s1"),
            new Question("Java 25", 5, "r1"),
            new Question("Spring Boot 4.1.4", 5, "r2"),
            new Question("Gradle 9.9.4", 5, "r3"),
            new Question("Why does the connection drop unexpectedly?", 4, "s1", "s2"),
            new Question("저장 공간이 가득 차면 어떻게 되나요?", 6, "s3"),
            new Question("Redis 장애", 7, "e1", "n1"),
            new Question("deployment rollback", 8, "e2", "n2"),
            new Question("다른 문서의 회의 계획", 9, "n3"),
            new Question("C++", 10, "e3"),
            new Question("ChatInput.tsx", 10, "e4"),
            new Question("OAuth 2.0", 10, "e5"),
            new Question("사실 나 너한테 할 말이 있어", 11, "v1"),
            new Question("기차가 떠나는 장면", 11, "v2"),
            new Question("NIMBUS-X2", -1, "c2"),
            new Question("CSV-500", -1, "s4"),
            new Question("UFO 우주선 구매", 15),
            new Question("Quantum banana telescope", 15),
            new Question("존재하지않는제품 ZZZ-999", -1),
            new Question("2026-12-30", 3, "c5"),
            new Question("긴급 배포 승인", 8, "n2"),
            // Deliberately noisy vectors exercise the independent lexical channel.
            new Question("Spring Boot 4.1.4 버전", 4, "r2"),
            new Question("Nimbus-X2 제품", 5, "c2"),
            new Question("ChatInput", 2, "e4"),
            // Hard cases: partial technical identifier and a nonexistent but semantically close version.
            new Question("ERR_CONNECTION", 15, "s1"),
            new Question("Spring Boot 9.9.9", 5)
    );

    @Test
    void compareAgainstUnmodifiedMainAlgorithmOnSameMockCorpus() {
        ChatFileChunkRepository repo = mock(ChatFileChunkRepository.class);
        EmbeddingProvider embeddings = mock(EmbeddingProvider.class);
        EmbeddingJsonConverter converter = new EmbeddingJsonConverter(new ObjectMapper());

        when(repo.findAllByRoomIdAndFileIdInOrderByFileIdAscChunkIndexAsc("room", FILES))
                .thenReturn(CORPUS.chunks);
        when(embeddings.embed(anyList())).thenAnswer(invocation -> {
            String question = invocation.<List<String>>getArgument(0).getFirst();
            int group = QUESTIONS.stream().filter(q -> q.text().equals(question)).findFirst().orElseThrow().vector();
            if (group < 0) {
                throw new IllegalStateException("mock embedding unavailable");
            }
            return List.of(vector(group));
        });

        var baseline = new LegacyChunkSearchBaseline(repo, embeddings, converter);
        var hybrid = new EmbeddingFileChunkSearchService(repo, embeddings, converter, new RagSearchProperties());
        Function<Question, List<RetrievedChunk>> before = q -> {
            try {
                return baseline.search("room", FILES, q.text(), K);
            } catch (IllegalStateException ignored) {
                return List.of();
            }
        };
        Function<Question, List<RetrievedChunk>> after = q -> hybrid.search("room", FILES, q.text(), K);

        // Disable ranking diagnostics for the microbenchmark; the exact original algorithm stays intact.
        var logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(LegacyChunkSearchBaseline.class);
        var level = logger.getLevel();
        logger.setLevel(ch.qos.logback.classic.Level.OFF);
        try {
            double[] totals = new double[6];
            int answerable = 0;
            int degraded = 0;
            for (Question question : QUESTIONS) {
                List<String> oldIds = ids(before.apply(question));
                List<String> newIds = ids(after.apply(question));
                double oldRecall = recall(question, oldIds);
                double newRecall = recall(question, newIds);
                double oldMrr = mrr(question, oldIds);
                double newMrr = mrr(question, newIds);
                if (!question.relevant().isEmpty()) {
                    answerable++;
                    totals[0] += oldRecall;
                    totals[1] += newRecall;
                    totals[2] += oldMrr;
                    totals[3] += newMrr;
                }
                totals[4] += (question.relevant().isEmpty() == oldIds.isEmpty()) ? 1 : 0;
                totals[5] += (question.relevant().isEmpty() == newIds.isEmpty()) ? 1 : 0;
                if (newRecall < oldRecall || newMrr < oldMrr
                        || (question.relevant().isEmpty() && oldIds.isEmpty() && !newIds.isEmpty())) {
                    degraded++;
                }
                System.out.printf(Locale.ROOT, "RAG_CASE %s expected=%s old=%s new=%s recall=%.3f/%.3f mrr=%.3f/%.3f%n",
                        question.text(), question.relevant(), oldIds, newIds, oldRecall, newRecall, oldMrr, newMrr);
            }
            assertThat(QUESTIONS).hasSizeGreaterThanOrEqualTo(20);
            assertThat(answerable).isPositive();
            assertThat(totals[1]).isGreaterThanOrEqualTo(totals[0]);
            assertThat(totals[5]).isGreaterThanOrEqualTo(totals[4]);

            // Warm both paths, then alternate the measurement order on the same mock DB and embeddings.
            for (int i = 0; i < 3; i++) {
                QUESTIONS.forEach(before::apply);
                QUESTIONS.forEach(after::apply);
            }
            List<Long> oldTimes = new ArrayList<>();
            List<Long> newTimes = new ArrayList<>();
            for (int iteration = 0; iteration < 8; iteration++) {
                for (Question question : QUESTIONS) {
                    if (iteration % 2 == 0) {
                        oldTimes.add(elapsed(before, question));
                        newTimes.add(elapsed(after, question));
                    } else {
                        newTimes.add(elapsed(after, question));
                        oldTimes.add(elapsed(before, question));
                    }
                }
            }
            long noAnswer = QUESTIONS.stream().filter(q -> q.relevant().isEmpty()).count();
            long oldNoAnswer = QUESTIONS.stream().filter(q -> q.relevant().isEmpty() && before.apply(q).isEmpty()).count();
            long newNoAnswer = QUESTIONS.stream().filter(q -> q.relevant().isEmpty() && after.apply(q).isEmpty()).count();
            System.out.printf(Locale.ROOT,
                    "RAG_METRICS questions=%d corpus=%d answerable=%d recall=%.4f/%.4f mrr=%.4f/%.4f emptyDecision=%.4f/%.4f noAnswer=%d/%d/%d degraded=%d avgMs=%.4f/%.4f p95Ms=%.4f/%.4f%n",
                    QUESTIONS.size(), CORPUS.chunks.size(), answerable, totals[0] / answerable, totals[1] / answerable,
                    totals[2] / answerable, totals[3] / answerable, totals[4] / QUESTIONS.size(), totals[5] / QUESTIONS.size(),
                    oldNoAnswer, newNoAnswer, noAnswer, degraded, averageMs(oldTimes), averageMs(newTimes),
                    percentileMs(oldTimes), percentileMs(newTimes));
        } finally {
            logger.setLevel(level);
        }
    }

    private static long elapsed(Function<Question, List<RetrievedChunk>> search, Question question) {
        long start = System.nanoTime();
        search.apply(question);
        return System.nanoTime() - start;
    }

    private static double averageMs(List<Long> times) {
        return times.stream().mapToLong(Long::longValue).average().orElseThrow() / 1_000_000.0;
    }

    private static double percentileMs(List<Long> times) {
        return times.stream().sorted().toList().get((int) Math.ceil(times.size() * 0.95) - 1) / 1_000_000.0;
    }

    private static List<String> ids(List<RetrievedChunk> result) {
        return result.stream().map(chunk -> chunk.chunk().getId()).toList();
    }

    private static double recall(Question question, List<String> actual) {
        return question.relevant().isEmpty() ? 0 : (double) actual.stream().distinct().filter(question.relevant()::contains).count()
                / question.relevant().size();
    }

    private static double mrr(Question question, List<String> actual) {
        for (int index = 0; index < actual.size(); index++) {
            if (question.relevant().contains(actual.get(index))) {
                return 1.0 / (index + 1);
            }
        }
        return 0;
    }

    // Deterministic, deliberately coarse synthetic vectors; no semantic model evaluation.
    private static List<Double> vector(int group) {
        return java.util.stream.IntStream.range(0, 16).mapToObj(index -> index == group ? 1.0 : 0.0).toList();
    }

    private static final class LocalCorpus {
        private final List<ChatFileChunk> chunks = new ArrayList<>();

        private LocalCorpus() {
            add("p1", "people", "김민수는 검색 품질 개선과 데이터 검증 업무를 담당한다.", 1);
            add("p2", "people", "Infrastructure owner: Alex Morgan. Maintains servers.", 1);
            add("p3", "people", "박지영은 디자인 리뷰를 진행한다.", 1);
            add("c1", "contracts", "Acme Robotics signed the supply contract.", 2);
            add("c2", "contracts", "Nimbus-X2 제품명. 센서 모듈의 신규 모델.", 2);
            add("c3", "contracts", "최종 인도일은 2026-12-31 날짜로 확정.", 3);
            add("c4", "contracts", "계약 금액 1250000원 (부가세 별도).", 3);
            add("c5", "contracts", "2026-12-30 사전 승인 완료.", 3);
            add("s1", "support", "ERR_CONNECTION_RESET: connection is abruptly terminated by peer.", 4);
            add("s2", "support", "Unexpected network disconnect occurs during proxy timeout.", 4);
            add("s3", "support", "Disk capacity exhausted: writes fail until free space is available.", 6);
            add("s4", "support", "CSV-500 import fails on invalid quoted field.", 4);
            add("r1", "release", "Java 25 LTS is required.", 5);
            add("r2", "release", "Spring Boot 4.1.4 is deployed.", 5);
            add("r3", "release", "Gradle 9.9.4 wrapper checksum verified.", 5);
            add("r4", "release", "Java 21 is no longer supported.", 5);
            add("r5", "release", "Spring Boot 4.1.0 previous version.", 5);
            add("r6", "release", "Gradle 9.5.1 old distribution.", 5);
            add("e1", "engineering", "Redis 장애 복구 절차: 연결 재시도 및 알림.", 7);
            add("e1-copy", "engineering", "Redis 장애 복구 절차: 연결 재시도 및 알림.", 7);
            add("n1", "notes", "Redis 장애 발생 보고. 캐시 복구 완료.", 7);
            add("e2", "engineering", "Deployment rollback steps: restore previous release.", 8);
            add("n2", "notes", "긴급 배포 승인 및 deployment rollback 담당자.", 8);
            add("n3", "notes", "다른 문서의 회의 계획: 수요일 검토.", 9);
            add("e3", "engineering", "C++ native encoder module. C# adapter is separate.", 10);
            add("e4", "engineering", "SOURCE_PATH: src/components/ChatInput.tsx\nconst sendMessage = () => {};", 10);
            add("e5", "engineering", "OAuth 2.0 authorization flow.", 10);
            addVideo("v1", "사실 나 너한테 할 말이 있어", 11, 12000, 15000);
            addVideo("v2", "기차가 떠나는 장면. 역에서 작별한다.", 11, 44000, 49000);
            add("noise1", "notes", "Tomato soup ingredients and cooking method.", 12);
            add("noise2", "notes", "가정용 가구의 치수와 소재.", 13);
            add("noise3", "notes", "오류 보고 양식: 일반적인 첨부 항목.", 14);
        }

        private void add(String id, String file, String text, int group) {
            chunks.add(chunk(id, file, text, group).build());
        }

        private void addVideo(String id, String text, int group, long start, long end) {
            chunks.add(chunk(id, "video", text, group).startMillis(start).endMillis(end).build());
        }

        private ChatFileChunk.ChatFileChunkBuilder chunk(String id, String file, String text, int group) {
            return ChatFileChunk.builder().id(id).fileId(file).roomId("room")
                    .chunkIndex(chunks.size()).content(text)
                    .embedding(new ObjectMapper().writeValueAsString(vector(group)));
        }
    }
}

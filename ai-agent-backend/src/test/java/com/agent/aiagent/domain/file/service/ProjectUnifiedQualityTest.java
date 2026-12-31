package com.agent.aiagent.domain.file.service;

import com.agent.aiagent.domain.file.entity.ChatFileChunk;
import com.agent.aiagent.domain.file.entity.ProjectSharedChunk;
import com.agent.aiagent.domain.file.repository.ChatFileChunkRepository;
import com.agent.aiagent.domain.rag.model.RagChunk;
import com.agent.aiagent.provider.embedding.EmbeddingProvider;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProjectUnifiedQualityTest {
    private static final String[] ROOM = {"refundPolicy", "OAuth", "ERR_CONNECTION", "동영상압축", "클라우드보안",
            "MariaDB", "VideoFrameExtractor", "사이드바정렬", "invoice", "백업복원"};
    private static final String[] PROJECT = {"cancellation", "OpenTelemetry", "SSL_HANDSHAKE", "자막렌더링", "권한검증",
            "PostgreSQL", "ChatModelRequest", "프로젝트상속", "settlement", "스키마변경"};

    @Test
    void thirtySixFixedQuestionsCompareRoomProjectAndUnifiedRecallMrrAndFalsePositives() {
        var repo = mock(ChatFileChunkRepository.class);
        var embedding = mock(EmbeddingProvider.class);
        var converter = new EmbeddingJsonConverter(new ObjectMapper());
        var engine = new EmbeddingFileChunkSearchService(repo, embedding, converter, new RagSearchProperties());
        List<ChatFileChunk> rooms = new ArrayList<>();
        List<RagChunk> projects = new ArrayList<>();
        List<String> fileIds = new ArrayList<>();
        for (int i = 0; i < ROOM.length; i++) {
            String id = "r" + i;
            fileIds.add(id);
            rooms.add(ChatFileChunk.builder().id("room" + i).fileId(id).roomId("room").chunkIndex(0)
                    .content(ROOM[i]).embedding(converter.serialize(vector(i))).createdAt(LocalDateTime.now()).build());
            var project = new ProjectSharedChunk(id, 0, PROJECT[i], converter.serialize(vector(10 + i)), null, null);
            projects.add(new RagChunk.Project("project", project));
        }
        when(repo.findAllByRoomIdAndFileIdInOrderByFileIdAscChunkIndexAsc("room", fileIds)).thenReturn(rooms);
        var questions = new ArrayList<Question>();
        for (int i = 0; i < ROOM.length; i++) {
            questions.add(new Question(ROOM[i], Set.of(rooms.get(i).key()), vector(i)));
            questions.add(new Question(PROJECT[i], Set.of(projects.get(i).key()), vector(10 + i)));
            questions.add(new Question(ROOM[i] + " " + PROJECT[i],
                    Set.of(rooms.get(i).key(), projects.get(i).key()), vector(i, 10 + i)));
        }
        for (String text : List.of("quasar", "수박재배", "telescope", "펭귄생태", "violin", "비행기조종")) {
            questions.add(new Question(text, Set.of(), vector(20)));
        }
        double[][] totals = new double[3][3];
        long[][] durations = new long[3][questions.size()];
        for (int i = 0; i < questions.size(); i++) {
            Question q = questions.get(i);
            when(embedding.embed(List.of(q.text()))).thenReturn(List.of(q.vector()));
            for (int scope = 0; scope < 3; scope++) {
                long start = System.nanoTime();
                var results = engine.searchCombined("room", scope == 1 ? List.of() : fileIds,
                        scope == 0 ? List.of() : projects, List.of(q.text()), 5);
                durations[scope][i] = System.nanoTime() - start;
                List<String> hits = results.stream().map(r -> r.chunk().key()).toList();
                if (q.expected().isEmpty()) {
                    if (!hits.isEmpty()) totals[scope][2]++;
                } else {
                    totals[scope][0] += hits.stream().filter(q.expected()::contains).count() / (double) q.expected().size();
                    for (int rank = 0; rank < hits.size(); rank++) {
                        if (q.expected().contains(hits.get(rank))) {totals[scope][1] += 1.0 / (rank + 1);break;}
                    }
                }
            }
        }
        assertThat(questions).hasSize(36);
        for (int scope = 0; scope < 3; scope++) {
            double recall = totals[scope][0] / 30, mrr = totals[scope][1] / 30, falsePositive = totals[scope][2] / 6;
            long[] times = durations[scope].clone();
            Arrays.sort(times);
            System.out.printf(Locale.ROOT, "PROJECT-RAG scope=%d recall=%.6f mrr=%.6f FP=%.6f avgMs=%.3f p95Ms=%.3f%n",
                    scope, recall, mrr, falsePositive, Arrays.stream(times).average().orElse(0) / 1e6,
                    times[(int) Math.ceil(times.length * .95) - 1] / 1e6);
            assertThat(recall).isEqualTo(scope == 2 ? 1.0 : 0.5);
            assertThat(mrr).isEqualTo(scope == 2 ? 1.0 : 2.0 / 3);
            assertThat(falsePositive).isZero();
        }
        verify(embedding, times(108)).embed(anyList());
    }

    private record Question(String text, Set<String> expected, List<Double> vector) {}
    private List<Double> vector(int... active) {
        List<Double> result = new ArrayList<>(Collections.nCopies(21, 0.0));
        for (int i : active) result.set(i, 1.0);
        return result;
    }
}

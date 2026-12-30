package com.agent.aiagent.domain.file.service;

import com.agent.aiagent.domain.file.entity.ChatFileChunk;
import com.agent.aiagent.domain.file.repository.ChatFileChunkRepository;
import com.agent.aiagent.domain.rag.model.RetrievedChunk;
import com.agent.aiagent.provider.embedding.EmbeddingProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmbeddingFileChunkSearchService {

    private final ChatFileChunkRepository chatFileChunkRepository;
    private final EmbeddingProvider embeddingProvider;
    private final EmbeddingJsonConverter embeddingJsonConverter;
    private final RagSearchProperties properties;

    public List<RetrievedChunk> search(String roomId, List<String> fileIds, String question, int topK) {
        if (!StringUtils.hasText(question)) {
            return List.of();
        }
        return searchQueries(roomId, fileIds, List.of(question), topK);
    }

    /**
     * One scoped DB read and one deserialization per stored vector for all existing queries.
     * Question embedding calls remain at most one per distinct query.
     */
    public List<RetrievedChunk> searchQueries(String roomId, List<String> fileIds, List<String> questions, int topK) {
        return execute(roomId, fileIds, questions, topK, RagSearchMode.HYBRID, null);
    }

    public RagSearchInspection inspect(String roomId, List<String> fileIds, String question, int topK, RagSearchMode mode) {
        Trace trace = new Trace();
        List<RetrievedChunk> selected = execute(roomId, fileIds, List.of(question), topK, mode, trace);
        Set<String> selectedIds = new HashSet<>();
        List<RetrievedChunk> ordered = new ArrayList<>(selected);
        selected.forEach(result -> selectedIds.add(result.chunk().getId()));
        // Display the actual top-K order, then remaining eligible candidates (same diversity policy).
        List<RetrievedChunk> distinct = diverse(trace.fused, trace.fused.size());
        distinct.forEach(result -> {
            trace.duplicateIds.remove(result.chunk().getId());
            if (!selectedIds.contains(result.chunk().getId())) {
                ordered.add(result);
            }
        });
        int fusedDuplicates = trace.fused.size() - distinct.size();
        Set<String> fusedIds = new HashSet<>();
        trace.fused.forEach(result -> fusedIds.add(result.chunk().getId()));
        trace.duplicateIds.removeAll(fusedIds);
        List<RagSearchInspection.Hit> hits = new ArrayList<>();
        for (int index = 0; index < ordered.size(); index++) {
            RetrievedChunk result = ordered.get(index);
            String id = result.chunk().getId();
            Scores detail = trace.scores.get(id);
            hits.add(new RagSearchInspection.Hit(result.chunk(), index + 1, selectedIds.contains(id),
                    detail.vector(), detail.coverage(), detail.keyword(), trace.vectorRanks.get(id),
                    trace.keywordRanks.get(id), result.finalScore()));
        }
        return new RagSearchInspection(List.copyOf(hits), new RagSearchInspection.Diagnostics(
                new HashSet<>(fileIds).size(), trace.chunks,
                mode.vectorEnabled() && !trace.embeddingUnavailable ? trace.vectorCount : null,
                mode.keywordEnabled() ? trace.keywordCount : null,
                trace.fused.size(), trace.duplicateIds.size() + fusedDuplicates, selected.size(),
                trace.embeddingMillis, elapsedMillis(trace.started), trace.embeddingUnavailable, trace.fallback),
                new RagSearchInspection.Parameters(topK, properties.getMinVectorScore(), properties.getMinKeywordCoverage(),
                        properties.getRrfConstant(), Math.max(topK, properties.getCandidatesPerChannel()),
                        properties.getPreferredChunksPerFile(), properties.getDiversityScoreRatio()));
    }

    private List<RetrievedChunk> execute(String roomId, List<String> fileIds, List<String> questions, int topK,
                                         RagSearchMode mode, Trace trace) {
        if (!StringUtils.hasText(roomId) || fileIds == null || fileIds.isEmpty()
                || questions == null || topK <= 0) {
            return List.of();
        }
        List<String> queries = questions.stream().filter(StringUtils::hasText).distinct().toList();
        if (queries.isEmpty()) {
            return List.of();
        }
        long started = System.nanoTime();
        List<ChatFileChunk> chunks = chatFileChunkRepository
                .findAllByRoomIdAndFileIdInOrderByFileIdAscChunkIndexAsc(roomId, fileIds);
        Set<String> allowedFiles = new HashSet<>(fileIds);
        List<QueryCandidates> candidates = queries.stream().map(question -> prepare(question, mode, trace)).toList();
        boolean useVectors = candidates.stream().anyMatch(candidate -> candidate.vector != null);
        int invalidVectors = 0;

        // Existing LONGTEXT storage has no vector index; only the permitted room/files are scanned.
        for (ChatFileChunk chunk : chunks) {
            if (!roomId.equals(chunk.getRoomId()) || !allowedFiles.contains(chunk.getFileId())) {
                continue;
            }
            if (trace != null) {
                trace.chunks++;
            }
            if (!StringUtils.hasText(chunk.getContent())) {
                continue;
            }
            double[] vector = useVectors ? storedVector(chunk) : null;
            if (useVectors && vector == null) {
                invalidVectors++;
            }
            RagKeywordMatcher.Document document = mode.keywordEnabled() ? RagKeywordMatcher.document(chunk.getContent()) : null;
            for (QueryCandidates candidate : candidates) {
                boolean vectorComputed = candidate.vector != null && vector != null && candidate.vector.length == vector.length;
                double similarity = cosine(candidate.vector, vector);
                RagKeywordMatcher.Match match = document == null ? null : RagKeywordMatcher.match(candidate.query, document);
                RetrievedChunk scored = new RetrievedChunk(chunk, similarity, match == null ? 0 : match.score(), 0);
                boolean vectorMatch = vectorComputed && similarity >= properties.getMinVectorScore();
                boolean keywordMatch = match != null && match.coverage() > 0
                        && match.coverage() >= properties.getMinKeywordCoverage();
                if (vectorMatch) {
                    candidate.vectorMatches.add(scored);
                }
                if (keywordMatch) {
                    candidate.keywordMatches.add(scored);
                }
                if (trace != null && (vectorMatch || keywordMatch)) {
                    trace.scores.put(chunk.getId(), new Scores(vectorComputed ? similarity : null,
                            match == null ? null : match.coverage(), match == null ? null : match.score()));
                }
            }
        }

        Map<String, RetrievedChunk> merged = new LinkedHashMap<>();
        int vectorCount = 0;
        int keywordCount = 0;
        int combinedCount = 0;
        boolean fallback = false;
        for (QueryCandidates candidate : candidates) {
            vectorCount += candidate.vectorMatches.size();
            keywordCount += candidate.keywordMatches.size();
            fallback |= mode == RagSearchMode.HYBRID && (candidate.vector == null
                    || (candidate.vectorMatches.isEmpty() && !candidate.keywordMatches.isEmpty()));
            List<RetrievedChunk> fused = fuse(candidate, topK, trace);
            if (trace != null) {
                trace.fused = fused;
            }
            combinedCount += fused.size();
            // Across paraphrases keep the best fused rank, not extra votes for a repeated chunk.
            for (RetrievedChunk result : diverse(fused, topK)) {
                merged.merge(result.chunk().getId(), result,
                        (first, second) -> first.finalScore() >= second.finalScore() ? first : second);
            }
        }
        List<RetrievedChunk> result = diverse(new ArrayList<>(merged.values()), topK * queries.size());
        if (trace != null) {
            trace.vectorCount = vectorCount;
            trace.keywordCount = keywordCount;
            trace.fallback = fallback;
        }
        // A single-query caller receives precisely the original topK contract.
        log.debug("RAG hybrid search queries={}, scopedChunks={}, vectorCandidates={}, keywordCandidates={}, fusedCandidates={}, finalChunks={}, invalidStoredVectors={}, fallback={}, elapsedMs={}",
                queries.size(), chunks.size(), vectorCount, keywordCount, combinedCount, result.size(), invalidVectors, fallback,
                (System.nanoTime() - started) / 1_000_000.0);
        return result;
    }

    private QueryCandidates prepare(String question, RagSearchMode mode, Trace trace) {
        double[] vector = null;
        if (mode.vectorEnabled()) {
            long embeddingStarted = System.nanoTime();
            try {
                List<List<Double>> embeddings = embeddingProvider.embed(List.of(question));
                if (embeddings != null && !embeddings.isEmpty()) {
                    vector = unitVector(embeddings.getFirst());
                }
            } catch (RuntimeException exception) {
                // Do not log provider messages, query text or embeddings.
                log.debug("RAG question embedding unavailable ({})", exception.getClass().getSimpleName());
            }
            if (trace != null) {
                trace.embeddingMillis = elapsedMillis(embeddingStarted);
                trace.embeddingUnavailable = vector == null;
            }
        }
        return new QueryCandidates(mode.keywordEnabled() ? RagKeywordMatcher.query(question) : null, vector);
    }

    private double[] storedVector(ChatFileChunk chunk) {
        try {
            return unitVector(embeddingJsonConverter.deserialize(chunk.getEmbedding()));
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static double[] unitVector(List<Double> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        double[] result = new double[values.size()];
        double squaredNorm = 0;
        for (int index = 0; index < values.size(); index++) {
            Double value = values.get(index);
            if (value == null || !Double.isFinite(value)) {
                return null;
            }
            result[index] = value;
            squaredNorm += value * value;
        }
        if (!Double.isFinite(squaredNorm) || squaredNorm == 0) {
            return null;
        }
        double norm = Math.sqrt(squaredNorm);
        for (int index = 0; index < result.length; index++) {
            result[index] /= norm;
        }
        return result;
    }

    private static double cosine(double[] left, double[] right) {
        if (left == null || right == null || left.length != right.length) {
            return 0;
        }
        double score = 0;
        for (int index = 0; index < left.length; index++) {
            score += left[index] * right[index];
        }
        return Math.clamp(score, -1, 1);
    }

    private List<RetrievedChunk> fuse(QueryCandidates candidate, int topK, Trace trace) {
        int limit = Math.max(topK, properties.getCandidatesPerChannel());
        Map<String, RetrievedChunk> fused = new LinkedHashMap<>();
        contribute(candidate.vectorMatches, Comparator.comparingDouble(RetrievedChunk::embeddingScore), limit, fused,
                trace == null ? null : trace.vectorRanks, trace);
        contribute(candidate.keywordMatches, Comparator.comparingDouble(RetrievedChunk::keywordScore), limit, fused,
                trace == null ? null : trace.keywordRanks, trace);
        return new ArrayList<>(fused.values());
    }

    private void contribute(List<RetrievedChunk> ranked, Comparator<RetrievedChunk> score, int limit,
                            Map<String, RetrievedChunk> fused, Map<String, Integer> ranks, Trace trace) {
        ranked.sort(score.reversed().thenComparing(result -> result.chunk().getId()));
        Set<String> seen = new HashSet<>();
        Set<String> contentKeys = new HashSet<>();
        int rank = 0;
        for (RetrievedChunk result : ranked) {
            if (!seen.add(result.chunk().getId()) || !contentKeys.add(contentKey(result.chunk()))) {
                if (trace != null) {
                    trace.duplicateIds.add(result.chunk().getId());
                }
                continue;
            }
            if (++rank > limit) {
                break;
            }
            if (ranks != null) {
                ranks.put(result.chunk().getId(), rank);
            }
            double contribution = 1.0 / (Math.max(1, properties.getRrfConstant()) + rank);
            RetrievedChunk weighted = new RetrievedChunk(result.chunk(), result.embeddingScore(), result.keywordScore(), contribution);
            fused.merge(result.chunk().getId(), weighted, (first, second) -> new RetrievedChunk(first.chunk(),
                    first.embeddingScore(), first.keywordScore(), first.finalScore() + second.finalScore()));
        }
    }

    /**
     * Prefer a comparable candidate from another relevant file after the same-file soft quota.
     * No file is inserted without vector or keyword evidence. Preserve separate timed occurrences.
     */
    List<RetrievedChunk> diverse(List<RetrievedChunk> candidates, int topK) {
        List<RetrievedChunk> ranked = candidates.stream().sorted(Comparator
                .comparingDouble(RetrievedChunk::finalScore).reversed()
                .thenComparing(Comparator.comparingDouble(RetrievedChunk::keywordScore).reversed())
                .thenComparing(result -> result.chunk().getId())).toList();
        List<RetrievedChunk> remaining = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        Set<String> content = new HashSet<>();
        for (RetrievedChunk result : ranked) {
            if (ids.add(result.chunk().getId()) && content.add(contentKey(result.chunk()))) {
                remaining.add(result);
            }
        }
        List<RetrievedChunk> selected = new ArrayList<>();
        Map<String, Integer> fileCounts = new HashMap<>();
        while (!remaining.isEmpty() && selected.size() < topK) {
            RetrievedChunk best = remaining.getFirst();
            int next = 0;
            if (fileCounts.getOrDefault(best.chunk().getFileId(), 0) >= properties.getPreferredChunksPerFile()) {
                for (int index = 1; index < remaining.size(); index++) {
                    RetrievedChunk alternative = remaining.get(index);
                    if (alternative.finalScore() < best.finalScore() * properties.getDiversityScoreRatio()) {
                        break;
                    }
                    if (fileCounts.getOrDefault(alternative.chunk().getFileId(), 0) < properties.getPreferredChunksPerFile()) {
                        next = index;
                        break;
                    }
                }
            }
            RetrievedChunk result = remaining.remove(next);
            selected.add(result);
            fileCounts.merge(result.chunk().getFileId(), 1, Integer::sum);
        }
        return selected;
    }

    private static String contentKey(ChatFileChunk chunk) {
        return chunk.getFileId() + "\u0000" + chunk.getStartMillis() + "\u0000" + chunk.getEndMillis()
                + "\u0000" + chunk.getContent().strip().replaceAll("\\s+", " ");
    }

    private static double elapsedMillis(long started) {
        return (System.nanoTime() - started) / 1_000_000.0;
    }

    private record Scores(Double vector, Double coverage, Double keyword) {
    }

    private static final class Trace {
        private final long started = System.nanoTime();
        private final Map<String, Scores> scores = new HashMap<>();
        private final Map<String, Integer> vectorRanks = new HashMap<>();
        private final Map<String, Integer> keywordRanks = new HashMap<>();
        private final Set<String> duplicateIds = new HashSet<>();
        private List<RetrievedChunk> fused = List.of();
        private int chunks;
        private int vectorCount;
        private int keywordCount;
        private Double embeddingMillis;
        private boolean embeddingUnavailable;
        private boolean fallback;
    }

    private static final class QueryCandidates {
        private final RagKeywordMatcher.Query query;
        private final double[] vector;
        private final List<RetrievedChunk> vectorMatches = new ArrayList<>();
        private final List<RetrievedChunk> keywordMatches = new ArrayList<>();

        private QueryCandidates(RagKeywordMatcher.Query query, double[] vector) {
            this.query = query;
            this.vector = vector;
        }
    }
}

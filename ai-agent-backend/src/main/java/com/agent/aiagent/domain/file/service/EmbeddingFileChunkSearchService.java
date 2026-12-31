package com.agent.aiagent.domain.file.service;

import com.agent.aiagent.domain.file.repository.ChatFileChunkRepository;
import com.agent.aiagent.domain.rag.model.RetrievedChunk;
import com.agent.aiagent.domain.rag.model.RagChunk;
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
        if (!StringUtils.hasText(roomId) || fileIds == null || fileIds.isEmpty() || questions == null || topK <= 0) {
            return List.of();
        }
        List<String> queries = questions.stream().filter(StringUtils::hasText).distinct().toList();
        if (queries.isEmpty()) {
            return List.of();
        }
        long started = System.nanoTime();
        Prepared prepared = prepareData(roomId, fileIds, queries, true, true);
        double sharedMillis = elapsedMillis(started);
        List<RetrievedChunk> result = rank(prepared, topK, RagSearchMode.HYBRID, null);
        log.debug("RAG search sharedMillis={}, totalMillis={}, finalChunks={}", sharedMillis, elapsedMillis(started), result.size());
        return result;
    }

    public RagSearchInspection inspect(String roomId, List<String> fileIds, String question, int topK, RagSearchMode mode) {
        Trace trace = new Trace();
        Prepared prepared = prepareData(roomId, fileIds, List.of(question), mode.vectorEnabled(), mode.keywordEnabled());
        return inspectPrepared(prepared, topK, mode, trace);
    }

    public RagSearchComparison compare(String roomId, List<String> fileIds, String question, int topK) {
        long started = System.nanoTime();
        Prepared prepared = prepareData(roomId, fileIds, List.of(question), true, true);
        double sharedMillis = elapsedMillis(started);
        Map<RagSearchMode, RagSearchInspection> results = new LinkedHashMap<>();
        for (RagSearchMode mode : List.of(RagSearchMode.HYBRID, RagSearchMode.VECTOR, RagSearchMode.KEYWORD)) {
            results.put(mode, inspectPrepared(prepared, topK, mode, new Trace()));
        }
        return new RagSearchComparison(sharedMillis, prepared.queries().getFirst().embeddingMillis(),
                elapsedMillis(started), Collections.unmodifiableMap(results));
    }

    private RagSearchInspection inspectPrepared(Prepared prepared, int topK, RagSearchMode mode, Trace trace) {
        List<RetrievedChunk> selected = rank(prepared, topK, mode, trace);
        Set<String> selectedIds = new HashSet<>();
        List<RetrievedChunk> ordered = new ArrayList<>(selected);
        selected.forEach(result -> selectedIds.add(result.chunk().key()));
        // Display the actual top-K order, then remaining eligible candidates (same diversity policy).
        List<RetrievedChunk> distinct = diverse(trace.fused, trace.fused.size());
        distinct.forEach(result -> {
            trace.duplicateIds.remove(result.chunk().key());
            if (!selectedIds.contains(result.chunk().key())) {
                ordered.add(result);
            }
        });
        int fusedDuplicates = trace.fused.size() - distinct.size();
        Set<String> fusedIds = new HashSet<>();
        trace.fused.forEach(result -> fusedIds.add(result.chunk().key()));
        trace.duplicateIds.removeAll(fusedIds);
        List<RagSearchInspection.Hit> hits = new ArrayList<>();
        for (int index = 0; index < ordered.size(); index++) {
            RetrievedChunk result = ordered.get(index);
            String id = result.chunk().key();
            Scores detail = trace.scores.get(id);
            hits.add(new RagSearchInspection.Hit(result.chunk(), index + 1, selectedIds.contains(id),
                    detail.vector(), detail.coverage(), detail.keyword(), trace.vectorRanks.get(id),
                    trace.keywordRanks.get(id), result.finalScore()));
        }
        return new RagSearchInspection(List.copyOf(hits), new RagSearchInspection.Diagnostics(
                prepared.fileCount(), prepared.chunkCount(),
                mode.vectorEnabled() && !trace.embeddingUnavailable ? trace.vectorCount : null,
                mode.keywordEnabled() ? trace.keywordCount : null,
                trace.fused.size(), trace.duplicateIds.size() + fusedDuplicates, selected.size(),
                trace.embeddingMillis, elapsedMillis(trace.started), trace.embeddingUnavailable, trace.fallback),
                new RagSearchInspection.Parameters(topK, properties.getMinVectorScore(), properties.getMinKeywordCoverage(),
                        properties.getRrfConstant(), Math.max(topK, properties.getCandidatesPerChannel()),
                        properties.getPreferredChunksPerFile(), properties.getDiversityScoreRatio()));
    }

    /**
     * Shared immutable evidence for every mode. No additional DB access, embedding call or
     * vector deserialization occurs during rank(). Operational multi-query uses the same scan.
     */
    private Prepared prepareData(String roomId, List<String> fileIds, List<String> questions,
                                 boolean useVector, boolean useKeyword) {
        return prepareCandidates(roomId, fileIds, List.of(), questions, useVector, useKeyword);
    }

    public List<RetrievedChunk> searchCombined(String roomId, List<String> fileIds, List<RagChunk> projectChunks,
                                               List<String> questions, int topK) {
        var queries = questions.stream().filter(StringUtils::hasText).distinct().toList();
        if (queries.isEmpty() || topK <= 0 || (fileIds.isEmpty() && projectChunks.isEmpty())) return List.of();
        return rank(prepareCandidates(roomId, fileIds, projectChunks, queries, true, true), topK, RagSearchMode.HYBRID, null);
    }

    public RagSearchInspection inspectCombined(String roomId, List<String> fileIds, List<RagChunk> projectChunks,
                                               String question, int topK, RagSearchMode mode) {
        Prepared prepared = prepareCandidates(roomId, fileIds, projectChunks, List.of(question), mode.vectorEnabled(), mode.keywordEnabled());
        return inspectPrepared(prepared, topK, mode, new Trace());
    }

    public RagSearchComparison compareCombined(String roomId, List<String> fileIds, List<RagChunk> projectChunks,
                                               String question, int topK) {
        long started = System.nanoTime();
        Prepared prepared = prepareCandidates(roomId, fileIds, projectChunks, List.of(question), true, true);
        double sharedMillis = elapsedMillis(started);
        Map<RagSearchMode, RagSearchInspection> results = new LinkedHashMap<>();
        for (RagSearchMode mode : List.of(RagSearchMode.HYBRID, RagSearchMode.VECTOR, RagSearchMode.KEYWORD)) {
            results.put(mode, inspectPrepared(prepared, topK, mode, new Trace()));
        }
        return new RagSearchComparison(sharedMillis, prepared.queries().getFirst().embeddingMillis(),
                elapsedMillis(started), Collections.unmodifiableMap(results));
    }

    private Prepared prepareCandidates(String roomId, List<String> fileIds, List<RagChunk> projectChunks,
                                       List<String> questions, boolean useVector, boolean useKeyword) {
        Set<String> allowedFiles = new HashSet<>(fileIds);
        List<RagChunk> chunks = new ArrayList<>();
        if (!fileIds.isEmpty()) {
            chatFileChunkRepository.findAllByRoomIdAndFileIdInOrderByFileIdAscChunkIndexAsc(roomId, fileIds).stream()
                    .filter(chunk -> roomId.equals(chunk.getRoomId()) && allowedFiles.contains(chunk.getFileId()))
                    .forEach(chunks::add);
        }
        int roomCount = chunks.size();
        chunks.addAll(projectChunks);
        projectChunks.forEach(chunk -> allowedFiles.add(chunk.fileKey()));
        log.debug("RAG scoped candidates roomChunks={}, projectChunks={}, combined={}", roomCount, projectChunks.size(), chunks.size());
        List<PreparedQuery> queries = questions.stream()
                .map(question -> prepareQuestion(question, useVector, useKeyword)).toList();
        boolean hasVector = queries.stream().anyMatch(candidate -> candidate.vector() != null);
        int scopedChunks = 0;
        for (RagChunk chunk : chunks) {
            scopedChunks++;
            if (!StringUtils.hasText(chunk.getContent())) {
                continue;
            }
            double[] vector = hasVector ? storedVector(chunk) : null;
            RagKeywordMatcher.Document document = useKeyword ? RagKeywordMatcher.document(chunk.getContent()) : null;
            for (PreparedQuery query : queries) {
                Double similarity = query.vector() != null && vector != null && query.vector().length == vector.length
                        ? cosine(query.vector(), vector) : null;
                RagKeywordMatcher.Match match = document == null ? null : RagKeywordMatcher.match(query.query(), document);
                // Store only threshold-eligible evidence; retain both raw scores for mode-specific diagnostics.
                if ((similarity != null && similarity >= properties.getMinVectorScore())
                        || (match != null && match.coverage() > 0 && match.coverage() >= properties.getMinKeywordCoverage())) {
                    query.evidence().add(new Evidence(chunk, similarity, match));
                }
            }
        }
        return new Prepared(allowedFiles.size(), scopedChunks, queries);
    }

    private List<RetrievedChunk> rank(Prepared prepared, int topK, RagSearchMode mode, Trace trace) {
        long started = System.nanoTime();
        Map<String, RetrievedChunk> merged = new LinkedHashMap<>();
        int vectorCount = 0;
        int keywordCount = 0;
        int combinedCount = 0;
        boolean fallback = false;
        for (PreparedQuery query : prepared.queries()) {
            QueryCandidates candidates = new QueryCandidates();
            for (Evidence evidence : query.evidence()) {
                // Keep pure Vector Only as a diagnostic of semantic retrieval. Hybrid and Keyword
                // require direct evidence for a single explicit numeric lookup (not comparisons/ranges).
                RagKeywordMatcher.Match match = mode.keywordEnabled() ? evidence.keyword() : null;
                if (match != null && !match.numericCompatible()) {
                    continue;
                }
                Double similarity = mode.vectorEnabled() ? evidence.similarity() : null;
                // Uncomputed channels remain null in diagnostics, while RetrievedChunk retains its existing primitive API.
                RetrievedChunk scored = new RetrievedChunk(evidence.chunk(), similarity == null ? 0 : similarity,
                        match == null ? 0 : match.score(), 0);
                boolean vectorMatch = similarity != null && similarity >= properties.getMinVectorScore();
                boolean keywordMatch = match != null && match.coverage() > 0
                        && match.coverage() >= properties.getMinKeywordCoverage();
                if (vectorMatch) {
                    candidates.vectorMatches.add(scored);
                }
                if (keywordMatch) {
                    candidates.keywordMatches.add(scored);
                }
                if (trace != null && (vectorMatch || keywordMatch)) {
                    trace.scores.put(scored.chunk().key(), new Scores(similarity,
                            match == null ? null : match.coverage(), match == null ? null : match.score()));
                }
            }
            vectorCount += candidates.vectorMatches.size();
            keywordCount += candidates.keywordMatches.size();
            fallback |= mode == RagSearchMode.HYBRID && (query.vector() == null
                    || (candidates.vectorMatches.isEmpty() && !candidates.keywordMatches.isEmpty()));
            List<RetrievedChunk> fused = fuse(candidates, topK, trace);
            if (trace != null) {
                trace.fused = fused;
                trace.embeddingMillis = mode.vectorEnabled() ? query.embeddingMillis() : null;
                trace.embeddingUnavailable = mode.vectorEnabled() && query.vector() == null;
            }
            combinedCount += fused.size();
            for (RetrievedChunk result : diverse(fused, topK)) {
                merged.merge(result.chunk().key(), result,
                        (first, second) -> first.finalScore() >= second.finalScore() ? first : second);
            }
        }
        List<RetrievedChunk> result = diverse(new ArrayList<>(merged.values()), topK * prepared.queries().size());
        if (trace != null) {
            trace.vectorCount = vectorCount;
            trace.keywordCount = keywordCount;
            trace.fallback = fallback;
        }
        log.debug("RAG rank mode={}, queries={}, scopedChunks={}, vectorCandidates={}, keywordCandidates={}, fusedCandidates={}, finalChunks={}, fallback={}, rankMillis={}",
                mode, prepared.queries().size(), prepared.chunkCount(), vectorCount, keywordCount, combinedCount, result.size(), fallback, elapsedMillis(started));
        return result;
    }

    private PreparedQuery prepareQuestion(String question, boolean useVector, boolean useKeyword) {
        double[] vector = null;
        Double embeddingMillis = null;
        if (useVector) {
            long embeddingStarted = System.nanoTime();
            try {
                List<List<Double>> embeddings = embeddingProvider.embed(List.of(question));
                if (embeddings != null && !embeddings.isEmpty()) {
                    vector = unitVector(embeddings.getFirst());
                }
            } catch (RuntimeException exception) {
                log.debug("RAG question embedding unavailable ({})", exception.getClass().getSimpleName());
            }
            embeddingMillis = elapsedMillis(embeddingStarted);
        }
        return new PreparedQuery(useKeyword ? RagKeywordMatcher.query(question) : null, vector,
                embeddingMillis, new ArrayList<>());
    }

    private double[] storedVector(RagChunk chunk) {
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
        ranked.sort(score.reversed().thenComparing(result -> result.chunk().key()));
        Set<String> seen = new HashSet<>();
        Set<String> contentKeys = new HashSet<>();
        int rank = 0;
        for (RetrievedChunk result : ranked) {
            if (!seen.add(result.chunk().key()) || !contentKeys.add(contentKey(result.chunk()))) {
                if (trace != null) {
                    trace.duplicateIds.add(result.chunk().key());
                }
                continue;
            }
            if (++rank > limit) {
                break;
            }
            if (ranks != null) {
                ranks.put(result.chunk().key(), rank);
            }
            double contribution = 1.0 / (Math.max(1, properties.getRrfConstant()) + rank);
            RetrievedChunk weighted = new RetrievedChunk(result.chunk(), result.embeddingScore(), result.keywordScore(), contribution);
            fused.merge(result.chunk().key(), weighted, (first, second) -> new RetrievedChunk(first.chunk(),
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
                .thenComparing(result -> result.chunk().key())).toList();
        List<RetrievedChunk> remaining = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        Set<String> content = new HashSet<>();
        for (RetrievedChunk result : ranked) {
            if (ids.add(result.chunk().key()) && content.add(contentKey(result.chunk()))) {
                remaining.add(result);
            }
        }
        List<RetrievedChunk> selected = new ArrayList<>();
        Map<String, Integer> fileCounts = new HashMap<>();
        while (!remaining.isEmpty() && selected.size() < topK) {
            RetrievedChunk best = remaining.getFirst();
            int next = 0;
            if (fileCounts.getOrDefault(best.chunk().fileKey(), 0) >= properties.getPreferredChunksPerFile()) {
                for (int index = 1; index < remaining.size(); index++) {
                    RetrievedChunk alternative = remaining.get(index);
                    if (alternative.finalScore() < best.finalScore() * properties.getDiversityScoreRatio()) {
                        break;
                    }
                    if (fileCounts.getOrDefault(alternative.chunk().fileKey(), 0) < properties.getPreferredChunksPerFile()) {
                        next = index;
                        break;
                    }
                }
            }
            RetrievedChunk result = remaining.remove(next);
            selected.add(result);
            fileCounts.merge(result.chunk().fileKey(), 1, Integer::sum);
        }
        return selected;
    }

    private static String contentKey(RagChunk chunk) {
        return chunk.fileKey() + "\u0000" + chunk.getStartMillis() + "\u0000" + chunk.getEndMillis()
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
        private int vectorCount;
        private int keywordCount;
        private Double embeddingMillis;
        private boolean embeddingUnavailable;
        private boolean fallback;
    }

    private record Evidence(RagChunk chunk, Double similarity, RagKeywordMatcher.Match keyword) {
    }

    private record PreparedQuery(RagKeywordMatcher.Query query, double[] vector, Double embeddingMillis,
                                 List<Evidence> evidence) {
    }

    private record Prepared(int fileCount, int chunkCount, List<PreparedQuery> queries) {
    }

    private static final class QueryCandidates {
        private final List<RetrievedChunk> vectorMatches = new ArrayList<>();
        private final List<RetrievedChunk> keywordMatches = new ArrayList<>();
    }
}

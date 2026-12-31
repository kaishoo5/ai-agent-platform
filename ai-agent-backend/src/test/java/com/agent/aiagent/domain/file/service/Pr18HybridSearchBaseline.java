package com.agent.aiagent.domain.file.service;

import com.agent.aiagent.domain.file.entity.ChatFileChunk;
import com.agent.aiagent.domain.file.repository.ChatFileChunkRepository;
import com.agent.aiagent.domain.rag.model.RetrievedChunk;
import com.agent.aiagent.provider.embedding.EmbeddingProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;


import org.springframework.util.StringUtils;

import java.util.*;

class Pr18HybridSearchBaseline {

    private final ChatFileChunkRepository chatFileChunkRepository;
    private final EmbeddingProvider embeddingProvider;
    private final EmbeddingJsonConverter embeddingJsonConverter;
    private final RagSearchProperties properties;

    private static final Logger log = LoggerFactory.getLogger(Pr18HybridSearchBaseline.class);

    Pr18HybridSearchBaseline(ChatFileChunkRepository chatFileChunkRepository, EmbeddingProvider embeddingProvider,
                            EmbeddingJsonConverter embeddingJsonConverter, RagSearchProperties properties) {
        this.chatFileChunkRepository = chatFileChunkRepository;
        this.embeddingProvider = embeddingProvider;
        this.embeddingJsonConverter = embeddingJsonConverter;
        this.properties = properties;
    }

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
        List<QueryCandidates> candidates = queries.stream().map(this::prepare).toList();
        boolean useVectors = candidates.stream().anyMatch(candidate -> candidate.vector != null);
        int invalidVectors = 0;

        // Existing LONGTEXT storage has no vector index; only the permitted room/files are scanned.
        for (ChatFileChunk chunk : chunks) {
            if (!roomId.equals(chunk.getRoomId()) || !allowedFiles.contains(chunk.getFileId())
                    || !StringUtils.hasText(chunk.getContent())) {
                continue;
            }
            double[] vector = useVectors ? storedVector(chunk) : null;
            if (useVectors && vector == null) {
                invalidVectors++;
            }
            Pr18KeywordMatcher.Document document = Pr18KeywordMatcher.document(chunk.getContent());
            for (QueryCandidates candidate : candidates) {
                double similarity = cosine(candidate.vector, vector);
                Pr18KeywordMatcher.Match match = Pr18KeywordMatcher.match(candidate.query, document);
                RetrievedChunk scored = new RetrievedChunk(chunk, similarity, match.score(), 0);
                if (candidate.vector != null && vector != null && candidate.vector.length == vector.length
                        && similarity >= properties.getMinVectorScore()) {
                    candidate.vectorMatches.add(scored);
                }
                if (match.coverage() > 0 && match.coverage() >= properties.getMinKeywordCoverage()) {
                    candidate.keywordMatches.add(scored);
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
            fallback |= candidate.vector == null || (candidate.vectorMatches.isEmpty() && !candidate.keywordMatches.isEmpty());
            List<RetrievedChunk> fused = fuse(candidate, topK);
            combinedCount += fused.size();
            // Across paraphrases keep the best fused rank, not extra votes for a repeated chunk.
            for (RetrievedChunk result : diverse(fused, topK)) {
                merged.merge(result.chunk().getId(), result,
                        (first, second) -> first.finalScore() >= second.finalScore() ? first : second);
            }
        }
        List<RetrievedChunk> result = diverse(new ArrayList<>(merged.values()), topK * queries.size());
        // A single-query caller receives precisely the original topK contract.
        log.debug("RAG hybrid search queries={}, scopedChunks={}, vectorCandidates={}, keywordCandidates={}, fusedCandidates={}, finalChunks={}, invalidStoredVectors={}, fallback={}, elapsedMs={}",
                queries.size(), chunks.size(), vectorCount, keywordCount, combinedCount, result.size(), invalidVectors, fallback,
                (System.nanoTime() - started) / 1_000_000.0);
        return result;
    }

    private QueryCandidates prepare(String question) {
        double[] vector = null;
        try {
            List<List<Double>> embeddings = embeddingProvider.embed(List.of(question));
            if (embeddings != null && !embeddings.isEmpty()) {
                vector = unitVector(embeddings.getFirst());
            }
        } catch (RuntimeException exception) {
            // Do not log provider messages, query text or embeddings.
            log.debug("RAG question embedding unavailable; keyword fallback ({})", exception.getClass().getSimpleName());
        }
        return new QueryCandidates(Pr18KeywordMatcher.query(question), vector);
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

    private List<RetrievedChunk> fuse(QueryCandidates candidate, int topK) {
        int limit = Math.max(topK, properties.getCandidatesPerChannel());
        Map<String, RetrievedChunk> fused = new LinkedHashMap<>();
        contribute(candidate.vectorMatches, Comparator.comparingDouble(RetrievedChunk::embeddingScore), limit, fused);
        contribute(candidate.keywordMatches, Comparator.comparingDouble(RetrievedChunk::keywordScore), limit, fused);
        return new ArrayList<>(fused.values());
    }

    private void contribute(List<RetrievedChunk> ranked, Comparator<RetrievedChunk> score, int limit,
                            Map<String, RetrievedChunk> fused) {
        ranked.sort(score.reversed().thenComparing(result -> result.chunk().getId()));
        Set<String> seen = new HashSet<>();
        Set<String> contentKeys = new HashSet<>();
        int rank = 0;
        for (RetrievedChunk result : ranked) {
            if (!seen.add(result.chunk().getId()) || !contentKeys.add(contentKey(result.chunk()))) {
                continue;
            }
            if (++rank > limit) {
                break;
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

    private static String contentKey(com.agent.aiagent.domain.rag.model.RagChunk chunk) {
        return chunk.getFileId() + "\u0000" + chunk.getStartMillis() + "\u0000" + chunk.getEndMillis()
                + "\u0000" + chunk.getContent().strip().replaceAll("\\s+", " ");
    }

    private static final class QueryCandidates {
        private final Pr18KeywordMatcher.Query query;
        private final double[] vector;
        private final List<RetrievedChunk> vectorMatches = new ArrayList<>();
        private final List<RetrievedChunk> keywordMatches = new ArrayList<>();

        private QueryCandidates(Pr18KeywordMatcher.Query query, double[] vector) {
            this.query = query;
            this.vector = vector;
        }
    }
}

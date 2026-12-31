package com.agent.aiagent.domain.file.service;

import com.agent.aiagent.domain.chat.repository.ChatRoomRepository;
import com.agent.aiagent.domain.file.dto.RagSearchInspectorRequest;
import com.agent.aiagent.domain.file.dto.RagSearchComparisonResponse;
import com.agent.aiagent.domain.file.dto.RagSearchInspectorResponse;
import com.agent.aiagent.domain.file.entity.ChatFile;
import com.agent.aiagent.domain.file.entity.ProjectSharedFile;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.file.repository.ProjectSharedFileRepository;
import com.agent.aiagent.domain.file.repository.ProjectSharedChunkRepository;
import com.agent.aiagent.domain.rag.model.RagChunk;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional
public class RagSearchInspectorService {

    private final ChatRoomRepository rooms;
    private final ChatFileRepository files;
    private final EmbeddingFileChunkSearchService search;
    private final ProjectSharedFileRepository projectFiles;
    private final ProjectSharedChunkRepository projectChunks;

    public record ProjectFileOption(String id, String originalName, String extension, long size, String status) {}

    @Transactional(readOnly = true)
    public List<ProjectFileOption> projectOptions(String roomId) {
        var room = rooms.findById(roomId).orElseThrow(RagSearchInspectorService::missing);
        if (room.getProjectId() == null || !room.projectRagEnabled()) return List.of();
        return projectFiles.eligible(room.getProjectId()).stream()
                .map(f -> new ProjectFileOption(f.getId(), f.getOriginalName(), f.getExtension(), f.getSize(), f.getStatus().name())).toList();
    }

    public RagSearchInspectorResponse inspect(RagSearchInspectorRequest request) {
        int topK = request.topK() == null ? 5 : request.topK();
        RagSearchMode mode = request.mode() == null ? RagSearchMode.HYBRID : request.mode();
        Permitted permitted = validate(request, topK);
        return response(mode, permitted.projectChunks().isEmpty() ?
                search.inspect(request.roomId(), request.fileIds(), request.question().strip(), topK, mode)
                : search.inspectCombined(request.roomId(), request.fileIds(), permitted.projectChunks(), request.question().strip(), topK, mode), permitted);
    }

    public RagSearchComparisonResponse compare(RagSearchInspectorRequest request) {
        long started = System.nanoTime();
        int topK = request.topK() == null ? 5 : request.topK();
        Permitted permitted = validate(request, topK);
        double prefetchMillis = (System.nanoTime() - started) / 1_000_000.0;
        RagSearchComparison comparison = permitted.projectChunks().isEmpty()
                ? search.compare(request.roomId(), request.fileIds(), request.question().strip(), topK)
                : search.compareCombined(request.roomId(), request.fileIds(), permitted.projectChunks(), request.question().strip(), topK);
        return new RagSearchComparisonResponse(comparison.sharedMillis() + prefetchMillis, comparison.embeddingMillis(), comparison.totalMillis() + prefetchMillis,
                comparison.results().entrySet().stream().map(entry -> response(entry.getKey(), entry.getValue(), permitted)).toList());
    }

    private record Permitted(Map<String, ChatFile> roomFiles, Map<String, ProjectSharedFile> projectFiles, List<RagChunk> projectChunks) {}

    private Permitted validate(RagSearchInspectorRequest request, int topK) {
        if (topK < 1 || topK > 20 || request.fileIds().size() + request.projectFileIds().size() == 0
                || request.fileIds().size() + request.projectFileIds().size() > 1000
                || invalidIds(request.fileIds()) || invalidIds(request.projectFileIds())
                || request.question() == null || request.question().isBlank() || request.question().length() > 2000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "검색 질문, 파일 또는 Top K가 올바르지 않습니다.");
        }
        if (request.roomId() == null) throw missing();
        var room = rooms.findForTitleUpdate(request.roomId()).orElseThrow(RagSearchInspectorService::missing);
        Map<String, ChatFile> permitted = request.fileIds().isEmpty() ? Map.of() : files.findAllByRoomIdAndIdIn(request.roomId(), request.fileIds())
                .stream().collect(Collectors.toMap(ChatFile::getId, Function.identity()));
        if (permitted.size() != request.fileIds().size()) throw missing();
        if (request.projectFileIds().isEmpty()) return new Permitted(permitted, Map.of(), List.of());
        if (room.getProjectId() == null || !room.projectRagEnabled()) throw missing();
        Set<String> ids = new HashSet<>(request.projectFileIds());
        Map<String, ProjectSharedFile> project = projectFiles.eligible(room.getProjectId()).stream()
                .filter(f -> ids.contains(f.getId())).collect(Collectors.toMap(ProjectSharedFile::getId, Function.identity()));
        if (project.size() != ids.size()) throw missing();
        List<RagChunk> candidates = projectChunks.searchCandidates(room.getProjectId(), request.projectFileIds()).stream()
                .map(c -> (RagChunk) new RagChunk.Project(room.getProjectId(), c)).toList();
        return new Permitted(permitted, project, candidates);
    }

    private boolean invalidIds(List<String> ids) {
        return ids.stream().anyMatch(id -> id == null || id.isBlank()) || new HashSet<>(ids).size() != ids.size();
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "현재 채팅방에서 허용된 파일을 찾을 수 없습니다.");
    }

    private RagSearchInspectorResponse response(RagSearchMode mode, RagSearchInspection inspection, Permitted permitted) {
        var hits = inspection.hits().stream().map(hit -> {
            var chunk = hit.chunk();
            var project = "PROJECT".equals(chunk.scope()) ? permitted.projectFiles().get(chunk.getFileId()) : null;
            ChatFile file = project == null ? permitted.roomFiles().get(chunk.getFileId()) : null;
            return new RagSearchInspectorResponse.Hit(hit.rank(), chunk.getFileId(),
                    project == null ? file.getOriginalName() : project.getOriginalName(),
                    project == null ? file.getExtension() : project.getExtension(), chunk.getChunkIndex(),
                    hit.vectorSimilarity(), hit.keywordCoverage(), hit.keywordScore(), hit.vectorRank(), hit.keywordRank(),
                    hit.rrfScore(), hit.selected(), chunk.getStartMillis(), chunk.getEndMillis(), chunk.getContent(),
                    chunk.getId(), chunk.scope(), chunk.projectId());
        }).toList();
        return new RagSearchInspectorResponse(mode, inspection.diagnostics(), inspection.parameters(), hits);
    }
}

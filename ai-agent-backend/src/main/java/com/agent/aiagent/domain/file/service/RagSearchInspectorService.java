package com.agent.aiagent.domain.file.service;

import com.agent.aiagent.domain.chat.repository.ChatRoomRepository;
import com.agent.aiagent.domain.file.dto.RagSearchInspectorRequest;
import com.agent.aiagent.domain.file.dto.RagSearchComparisonResponse;
import com.agent.aiagent.domain.file.dto.RagSearchInspectorResponse;
import com.agent.aiagent.domain.file.entity.ChatFile;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashSet;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RagSearchInspectorService {

    private final ChatRoomRepository rooms;
    private final ChatFileRepository files;
    private final EmbeddingFileChunkSearchService search;

    public RagSearchInspectorResponse inspect(RagSearchInspectorRequest request) {
        int topK = request.topK() == null ? 5 : request.topK();
        RagSearchMode mode = request.mode() == null ? RagSearchMode.HYBRID : request.mode();
        Map<String, ChatFile> permitted = validate(request, topK);
        return response(mode, search.inspect(request.roomId(), request.fileIds(), request.question().strip(), topK, mode), permitted);
    }

    public RagSearchComparisonResponse compare(RagSearchInspectorRequest request) {
        int topK = request.topK() == null ? 5 : request.topK();
        Map<String, ChatFile> permitted = validate(request, topK);
        RagSearchComparison comparison = search.compare(request.roomId(), request.fileIds(), request.question().strip(), topK);
        return new RagSearchComparisonResponse(comparison.sharedMillis(), comparison.embeddingMillis(), comparison.totalMillis(),
                comparison.results().entrySet().stream().map(entry -> response(entry.getKey(), entry.getValue(), permitted)).toList());
    }

    private Map<String, ChatFile> validate(RagSearchInspectorRequest request, int topK) {
        if (topK < 1 || topK > 20 || request.fileIds() == null || request.fileIds().isEmpty()
                || request.fileIds().stream().anyMatch(id -> id == null || id.isBlank())
                || new HashSet<>(request.fileIds()).size() != request.fileIds().size()
                || request.question() == null || request.question().isBlank() || request.question().length() > 2000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "검색 질문, 파일 또는 Top K가 올바르지 않습니다.");
        }
        if (request.roomId() == null || !rooms.existsById(request.roomId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "채팅방을 찾을 수 없습니다.");
        }
        Map<String, ChatFile> permitted = files.findAllByRoomIdAndIdIn(request.roomId(), request.fileIds())
                .stream().collect(Collectors.toMap(ChatFile::getId, Function.identity()));
        if (permitted.size() != request.fileIds().size()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "현재 채팅방에서 선택한 파일을 찾을 수 없습니다.");
        }

        return permitted;
    }

    private RagSearchInspectorResponse response(RagSearchMode mode, RagSearchInspection inspection, Map<String, ChatFile> permitted) {
        var hits = inspection.hits().stream().map(hit -> {
            var chunk = hit.chunk();
            ChatFile file = permitted.get(chunk.getFileId());
            return new RagSearchInspectorResponse.Hit(hit.rank(), file.getId(), file.getOriginalName(),
                    file.getExtension(), chunk.getChunkIndex(), hit.vectorSimilarity(), hit.keywordCoverage(),
                    hit.keywordScore(), hit.vectorRank(), hit.keywordRank(), hit.rrfScore(), hit.selected(),
                    chunk.getStartMillis(), chunk.getEndMillis(), chunk.getContent(), chunk.getId());
        }).toList();
        return new RagSearchInspectorResponse(mode, inspection.diagnostics(), inspection.parameters(), hits);
    }
}

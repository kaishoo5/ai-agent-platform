package com.agent.aiagent.domain.memory.service;

import com.agent.aiagent.domain.chat.repository.ChatMessageRepository;
import com.agent.aiagent.domain.chat.repository.ChatRoomRepository;
import com.agent.aiagent.domain.memory.entity.ProjectMemory;
import com.agent.aiagent.domain.memory.repository.ProjectMemoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import java.util.*;

@Service
@RequiredArgsConstructor
public class ProjectMemoryReferenceService {
    public record Reference(String id, String projectId, boolean available, String topic, String content) {}
    private final ChatRoomRepository rooms;
    private final ChatMessageRepository messages;
    private final ProjectMemoryRepository memories;
    private final ObjectMapper mapper;

    @Transactional
    public List<Reference> resolve(String roomId, String messageId) {
        var room = rooms.findForTitleUpdate(roomId).orElseThrow(ProjectMemoryReferenceService::missing);
        var message = messages.findByIdAndRoomId(messageId, roomId).filter(m -> "assistant".equalsIgnoreCase(m.getRole()))
                .orElseThrow(ProjectMemoryReferenceService::missing);
        if (message.getSourceResult() == null) return List.of();
        tools.jackson.databind.JsonNode json;
        try { json = mapper.readTree(message.getSourceResult()); }
        catch (RuntimeException ex) { throw missing(); }
        if (!json.isArray()) return List.of();
        record Key(String id, String projectId) {}
        List<Key> keys = new ArrayList<>();
        for (var node : json) {
            if ("PROJECT_MEMORY".equals(node.path("sourceScope").asText()) && node.path("memoryId").isTextual()
                    && node.path("projectId").isTextual()) keys.add(new Key(node.path("memoryId").asText(), node.path("projectId").asText()));
        }
        var permitted = keys.stream().filter(k -> Objects.equals(room.getProjectId(), k.projectId())).map(Key::id).distinct().toList();
        Map<String, ProjectMemory> values = new HashMap<>();
        if (!permitted.isEmpty() && room.getProjectId() != null)
            memories.findAllByProjectIdAndIdIn(room.getProjectId(), permitted).forEach(m -> values.put(m.getId(), m));
        return keys.stream().map(k -> {
            ProjectMemory memory = Objects.equals(room.getProjectId(), k.projectId()) ? values.get(k.id()) : null;
            return new Reference(k.id(), k.projectId(), memory != null, memory == null ? null : memory.getTopic(),
                    memory == null ? null : memory.getContent());
        }).toList();
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "저장된 기억 참고 기록을 찾을 수 없습니다.");
    }
}

package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatRoomResponse;
import com.agent.aiagent.domain.chat.dto.ChatRoomModelSelection;
import com.agent.aiagent.domain.chat.entity.ChatProject;
import com.agent.aiagent.domain.chat.entity.ChatRoom;
import com.agent.aiagent.domain.chat.repository.ChatProjectRepository;
import com.agent.aiagent.domain.chat.repository.ChatRoomRepository;
import com.agent.aiagent.settings.service.ChatPersonaService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Supplier;

@Service
public class ChatProjectService {
    public record Request(String name, String description, String icon, String color, Boolean favorite) {}
    public record Response(String id, String name, String description, String icon, String color, boolean favorite,
                           long roomCount, LocalDateTime createdAt, LocalDateTime updatedAt, LocalDateTime lastActivityAt,
                           String defaultPersonaId, ChatRoomModelSelection modelSelection, long sharedFileCount, long memoryCount, boolean ragExternalConsent) {}
    private record Activity(long count, LocalDateTime last) {}

    private final ChatProjectRepository projects;
    private final ChatRoomRepository rooms;
    private final ChatPersonaService personas;
    private final TransactionTemplate tx;

    public ChatProjectService(ChatProjectRepository projects, ChatRoomRepository rooms, ChatPersonaService personas,
                              PlatformTransactionManager manager) {
        this.projects = projects;
        this.rooms = rooms;
        this.personas = personas;
        this.tx = new TransactionTemplate(manager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    private <T> T mutate(Supplier<T> action) {
        return personas.projectMutation(() -> tx.execute(status -> action.get()));
    }

    public List<Response> list() {
        return tx.execute(status -> {
            Map<String, Activity> stats = stats();
            Map<String, Long> counts = new HashMap<>();
            projects.sharedFileCounts().forEach(row -> counts.put((String) row[0], (Long) row[1]));
            Map<String, Long> memoryCounts = new HashMap<>();
            projects.memoryCounts().forEach(row -> memoryCounts.put((String) row[0], (Long) row[1]));
            return projects.findAll().stream().map(p -> response(p, stats.get(p.getId()), counts.getOrDefault(p.getId(), 0L), memoryCounts.getOrDefault(p.getId(), 0L)))
                    .sorted(Comparator.comparing(Response::favorite).reversed()
                            .thenComparing(Response::lastActivityAt, Comparator.reverseOrder())
                            .thenComparing(Response::id)).toList();
        });
    }

    public Response create(Request r) {
        validate(r);
        try {
            return mutate(() -> {
                String key = key(r.name());
                if (projects.existsByNameKey(key)) throw duplicate();
                ChatProject p = projects.saveAndFlush(new ChatProject(r.name().strip(), key,
                        text(r.description()).strip(), r.icon().strip(), r.color().toUpperCase(Locale.ROOT),
                        Boolean.TRUE.equals(r.favorite())));
                return response(p, null);
            });
        } catch (DataIntegrityViolationException conflict) { throw duplicate(); }
    }

    public Response update(String id, Request r) {
        validate(r);
        try {
            return mutate(() -> {
                ChatProject p = locked(id);
                String key = key(r.name());
                if (projects.existsByNameKeyAndIdNot(key, id)) throw duplicate();
                p.update(r.name().strip(), key, text(r.description()).strip(), r.icon().strip(),
                        r.color().toUpperCase(Locale.ROOT), Boolean.TRUE.equals(r.favorite()));
                projects.flush();
                return response(p, stats().get(id));
            });
        } catch (DataIntegrityViolationException conflict) { throw duplicate(); }
    }

    public Response favorite(String id, Boolean favorite) {
        if (favorite == null) throw bad("즐겨찾기 여부가 필요합니다.");
        return mutate(() -> {
            ChatProject p = locked(id);
            p.favorite(favorite);
            return response(p, stats().get(id));
        });
    }

    public ChatRoomResponse move(String roomId, String projectId) {
        return mutate(() -> {
            ChatProject target = projectId == null ? null : locked(projectId);
            ChatRoom room = rooms.findForTitleUpdate(roomId).orElseThrow(() ->
                    new ResponseStatusException(HttpStatus.NOT_FOUND, "채팅방을 찾을 수 없습니다."));
            personas.requireInactiveRooms(List.of(roomId));
            // Update only membership; no recreation, message reads or timestamp changes.
            if (Objects.equals(room.getProjectId(), projectId)) return ChatRoomResponse.from(room);
            rooms.moveProject(roomId, projectId);
            return new ChatRoomResponse(room.getId(), room.getTitle(), room.isPinned(), room.getCreatedAt(),
                    room.getUpdatedAt(), room.getTitleState(), room.getPersonaId(), room.modelSelection(), projectId, room.effectivePersonaMode(), room.projectRagEnabled(), target != null && target.ragConsent());
        });
    }

    public void delete(String id) {
        mutate(() -> {
            ChatProject project = locked(id);
            long count = projects.countSharedFiles(id);
            if (count > 0) throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "프로젝트에 공용 파일 " + count + "개가 등록되어 있습니다. 공용 파일을 먼저 삭제해 주세요.");
            long memoryCount = projects.countMemories(id);
            if (memoryCount > 0) throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "프로젝트 기억 " + memoryCount + "개가 등록되어 있습니다. 기억을 먼저 삭제해 주세요.");
            List<ChatRoom> linked = rooms.lockProjectRooms(id);
            personas.requireInactiveRooms(linked.stream().map(ChatRoom::getId).toList());
            rooms.clearProject(id);
            projects.delete(project);
            projects.flush();
            return null;
        });
    }

    private ChatProject locked(String id) {
        return projects.lock(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "프로젝트를 찾을 수 없습니다."));
    }

    private Map<String, Activity> stats() {
        Map<String, Activity> stats = new HashMap<>();
        for (Object[] row : rooms.projectActivity()) {
            stats.put((String) row[0], new Activity((Long) row[1], (LocalDateTime) row[2]));
        }
        return stats;
    }

    private Response response(ChatProject p, Activity a) {
        return response(p, a, projects.countSharedFiles(p.getId()), projects.countMemories(p.getId()));
    }

    private Response response(ChatProject p, Activity a, long sharedFileCount, long memoryCount) {
        LocalDateTime last = a != null && a.last().isAfter(p.getUpdatedAt()) ? a.last() : p.getUpdatedAt();
        return new Response(p.getId(), p.getName(), p.getDescription(), p.getIcon(), p.getColor(),
                p.isFavorite(), a == null ? 0 : a.count(), p.getCreatedAt(), p.getUpdatedAt(), last, p.getDefaultPersonaId(), p.modelSelection(), sharedFileCount, memoryCount, p.ragConsent());
    }

    private void validate(Request r) {
        if (r == null || blank(r.name()) || blank(r.icon()) || r.name().strip().length() > 100
                || key(r.name()).length() > 200 || text(r.description()).length() > 500
                || r.icon().strip().length() > 32 || r.color() == null || !r.color().matches("#[0-9a-fA-F]{6}")) {
            throw bad("이름(100자), 설명(500자), 아이콘(32자), 색상(#RRGGBB)을 확인해 주세요.");
        }
    }

    private static boolean blank(String s) {
        return s == null || s.codePoints().allMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c) || c == 0xFEFF);
    }

    private static String key(String s) {
        return java.text.Normalizer.normalize(s.strip(), java.text.Normalizer.Form.NFKC).strip().toLowerCase(Locale.ROOT);
    }

    private static String text(String s) { return s == null ? "" : s; }
    private static ResponseStatusException bad(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
    private static ResponseStatusException duplicate() { return new ResponseStatusException(HttpStatus.CONFLICT, "동일한 프로젝트 이름이 이미 존재합니다."); }
}

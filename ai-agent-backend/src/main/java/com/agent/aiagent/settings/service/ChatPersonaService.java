package com.agent.aiagent.settings.service;

import com.agent.aiagent.domain.chat.dto.ChatRoomResponse;
import com.agent.aiagent.domain.chat.dto.ChatRoomModelSelection;
import com.agent.aiagent.provider.chat.ChatModelSelection;
import com.agent.aiagent.provider.chat.ChatModelType;
import com.agent.aiagent.domain.chat.entity.ChatRoom;
import com.agent.aiagent.domain.chat.entity.ChatProject;
import com.agent.aiagent.domain.chat.repository.ChatProjectRepository;
import com.agent.aiagent.domain.chat.entity.ChatRoom.PersonaMode;
import com.agent.aiagent.domain.chat.repository.ChatRoomRepository;
import com.agent.aiagent.settings.dto.ChatPersonaRequest;
import com.agent.aiagent.settings.dto.ChatPersonaResponse;
import com.agent.aiagent.settings.entity.AppSetting;
import com.agent.aiagent.settings.entity.ChatPersona;
import com.agent.aiagent.settings.repository.AppSettingRepository;
import com.agent.aiagent.settings.repository.ChatPersonaRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

@Service
public class ChatPersonaService {

    public static final String DEFAULT_KEY = "CHAT_DEFAULT_PERSONA_ID";

    private final ChatPersonaRepository personas;
    private final ChatRoomRepository rooms;
    private final ChatProjectRepository projects;
    private final AppSettingRepository settings;
    private final TransactionTemplate transaction;
    private final ModelSettingsService modelSettings;
    // The existing backend runs as one JVM. Serialize admissions and mutations
    // until the short database transaction commits, not for the lifetime of SSE.
    private final Map<String, Integer> activeRooms = new HashMap<>();

    public ChatPersonaService(ChatPersonaRepository personas, ChatRoomRepository rooms,
                              AppSettingRepository settings, PlatformTransactionManager manager, ModelSettingsService modelSettings,
                              ChatProjectRepository projects) {
        this.personas = personas;
        this.rooms = rooms;
        this.projects = projects;
        this.settings = settings;
        this.modelSettings = modelSettings;
        this.transaction = new TransactionTemplate(manager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    private <T> T tx(Supplier<T> action) {
        return transaction.execute(status -> action.get());
    }

    public synchronized List<ChatPersonaResponse> list(String query) {
        String term = query == null ? "" : query.strip().toLowerCase(Locale.ROOT);
        if (term.length() > 200) throw badRequest("검색어는 200자 이하여야 합니다.");
        return tx(() -> {
            String defaultId = defaultId();
            Map<String, Long> counts = new HashMap<>();
            for (Object[] row : rooms.countPersonaLinks()) {
                counts.put((String) row[0], (Long) row[1]);
            }
            Map<String, Long> projectCounts = new HashMap<>();
            for (Object[] row : projects.countDefaultPersonaLinks()) {
                projectCounts.put((String) row[0], (Long) row[1]);
            }
            return personas.findAllByOrderByUpdatedAtDescIdAsc().stream()
                    .filter(p -> p.getName().toLowerCase(Locale.ROOT).contains(term)
                            || p.getDescription().toLowerCase(Locale.ROOT).contains(term)
                            || p.getInstructions().toLowerCase(Locale.ROOT).contains(term))
                    .map(p -> response(p, defaultId, counts.getOrDefault(p.getId(), 0L), projectCounts.getOrDefault(p.getId(), 0L)))
                    .sorted((a, b) -> Boolean.compare(b.defaultRole(), a.defaultRole()))
                    .toList();
        });
    }

    public synchronized ChatPersonaResponse detail(String id) {
        return tx(() -> response(find(id), defaultId(), rooms.countByPersonaId(id)));
    }

    public synchronized ChatPersonaResponse create(ChatPersonaRequest request) {
        validate(request);
        return tx(() -> {
            ChatPersona p = personas.save(new ChatPersona(request.name().strip(), text(request.description()),
                    request.icon().strip(), request.instructions()));
            if (Boolean.TRUE.equals(request.defaultRole())) setDefaultId(p.getId());
            return response(p, defaultId(), 0);
        });
    }

    public synchronized ChatPersonaResponse update(String id, ChatPersonaRequest request) {
        validate(request);
        return tx(() -> {
            ChatPersona p = find(id);
            p.update(request.name().strip(), text(request.description()), request.icon().strip(), request.instructions());
            if (request.defaultRole() != null) {
                if (request.defaultRole()) setDefaultId(id);
                else if (id.equals(defaultId())) setDefaultId("");
            }
            return response(p, defaultId(), rooms.countByPersonaId(id));
        });
    }

    public synchronized ChatPersonaResponse duplicate(String id) {
        return tx(() -> {
            ChatPersona p = find(id);
            String name = p.getName();
            String suffix = " (복사본)";
            int limit = 100 - suffix.length();
            if (name.length() > limit) {
                name = name.substring(0, Character.isHighSurrogate(name.charAt(limit - 1)) ? limit - 1 : limit);
            }
            ChatPersona copy = personas.save(new ChatPersona(name + suffix, p.getDescription(), p.getIcon(), p.getInstructions()));
            return response(copy, defaultId(), 0);
        });
    }

    public synchronized ChatPersonaResponse defaultRole(String id, Boolean selected) {
        if (selected == null) throw badRequest("기본 역할 여부가 필요합니다.");
        return tx(() -> {
            ChatPersona p = find(id);
            if (selected) setDefaultId(id);
            else if (id.equals(defaultId())) setDefaultId("");
            return response(p, defaultId(), rooms.countByPersonaId(id));
        });
    }

    public synchronized void delete(String id) {
        tx(() -> {
            // Lock the role before clearing project references. Project writes take
            // the same lock before assigning a default, preventing dangling links.
            ChatPersona p = personas.lock(id).orElseThrow(() ->
                    new ResponseStatusException(HttpStatus.NOT_FOUND, "AI 역할을 찾을 수 없습니다."));
            if (rooms.findRoomIdsByPersonaId(id).stream().anyMatch(activeRooms::containsKey)
                    || rooms.findInheritedPersonaRooms(id, PersonaMode.INHERIT, id.equals(defaultId()))
                    .stream().anyMatch(activeRooms::containsKey)) {
                throw conflict();
            }
            rooms.clearPersona(id, PersonaMode.NONE);
            projects.clearDefaultPersona(id);
            if (id.equals(defaultId())) setDefaultId("");
            personas.delete(p);
            return null;
        });
    }

    public synchronized ChatRoomResponse createRoom(String title) {
        return createRoom(title, null);
    }

    public synchronized ChatRoomResponse createRoom(String title, String projectId) {
        return tx(() -> {
            if (projectId != null && rooms.lockProjectId(projectId).isEmpty()) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "프로젝트를 찾을 수 없습니다.");
            }
            ChatRoom room = new ChatRoom(title);
            room.updateProject(projectId);
            if (projectId != null) {
                room.inheritPersona();
            } else {
                String id = defaultId();
                room.updatePersona(!id.isEmpty() && personas.existsById(id) ? id : null);
            }
            return ChatRoomResponse.from(rooms.save(room), projectId != null
                    && projects.findById(projectId).map(ChatProject::ragConsent).orElse(false));
        });
    }

    public synchronized ChatRoomResponse assign(String roomId, String id) {
        return assign(roomId, id, null);
    }

    public synchronized ChatRoomResponse assign(String roomId, String id, PersonaMode requestedMode) {
        PersonaMode mode = requestedMode == null ? (id == null ? PersonaMode.NONE : PersonaMode.DIRECT) : requestedMode;
        if ((mode == PersonaMode.DIRECT) != (id != null && !id.isBlank()) || (mode != PersonaMode.DIRECT && id != null)) {
            throw badRequest("역할 지정 방식과 선택된 역할을 확인해 주세요.");
        }
        if (activeRooms.containsKey(roomId)) throw conflict();
        return tx(() -> {
            ChatRoom room = room(roomId);
            if (id != null) find(id);
            if (mode == PersonaMode.INHERIT) room.inheritPersona();
            else room.updatePersona(id);
            return ChatRoomResponse.from(room);
        });
    }

    public synchronized ChatRoomResponse assignModels(String roomId, ChatRoomModelSelection selection) {
        if (activeRooms.containsKey(roomId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "응답 생성 중에는 해당 채팅방 모델을 변경할 수 없습니다.");
        }
        return tx(() -> {
            ChatRoom room = room(roomId);
            room.updateModels(selection);
            return ChatRoomResponse.from(room);
        });
    }

    // Share the SSE admission monitor with project mutations until their DB commit.
    public synchronized <T> T projectMutation(Supplier<T> mutation) {
        return mutation.get();
    }

    public synchronized void requireInactiveRooms(List<String> ids) {
        if (ids.stream().anyMatch(activeRooms::containsKey)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "응답 생성 중인 채팅방은 이동하거나 소속 프로젝트를 삭제할 수 없습니다.");
        }
    }

    // Resolve both model defaults and persona from server state before queueing work.
    public synchronized Lease begin(String roomId) {
        Snapshot snapshot = tx(() -> {
            ChatRoom room = room(roomId);
            ChatProject project = room.getProjectId() == null ? null : projects.findById(room.getProjectId()).orElse(null);
            String id = switch (room.effectivePersonaMode()) {
                case NONE -> null;
                case DIRECT -> room.getPersonaId();
                case INHERIT -> project != null && project.getDefaultPersonaId() != null
                        ? project.getDefaultPersonaId() : defaultId();
            };
            String instructions = id == null || id.isBlank() ? null : personas.findById(id).map(ChatPersona::getInstructions).orElse(null);
            ChatModelSelection defaults = modelSettings.chatDefaults();
            ChatRoomModelSelection selected = room.modelSelection();
            ChatRoomModelSelection projectModels = project == null
                    ? new ChatRoomModelSelection(null, null, null, null) : project.modelSelection();
            return new Snapshot(instructions, project == null ? null : project.getInstructions(), new ChatModelSelection(
                    selected.resolve(ChatModelType.TEXT, projectModels.resolve(ChatModelType.TEXT, defaults.textModelId())),
                    selected.resolve(ChatModelType.VISION, projectModels.resolve(ChatModelType.VISION, defaults.visionModelId()))),
                    room.getProjectId(), room.projectRagEnabled(), room.projectRagConsent(project != null && project.ragConsent()),
                    project == null ? null : new com.agent.aiagent.domain.memory.service.ProjectMemorySnapshot(room.getId(),
                            project.getId(), project.memoryRevision(), room.membershipRevision(), project.memoryEnabled(),
                            project.memoryAutomatic(), project.memoryConsent()));
        });
        activeRooms.merge(roomId, 1, Integer::sum);
        return new Lease(roomId, snapshot);
    }

    private record Snapshot(String instructions, String projectInstructions, ChatModelSelection models, String projectId, boolean ragEnabled, boolean ragConsent, com.agent.aiagent.domain.memory.service.ProjectMemorySnapshot memory) {
    }

    public final class Lease implements AutoCloseable {
        private final String roomId;
        private final Snapshot snapshot;
        private final AtomicBoolean closed = new AtomicBoolean();

        private Lease(String roomId, Snapshot snapshot) {
            this.roomId = roomId;
            this.snapshot = snapshot;
        }

        public String instructions() {
            return snapshot.instructions();
        }

        public String projectInstructions() {
            return snapshot.projectInstructions();
        }

        public String projectId() { return snapshot.projectId(); }
        public boolean projectRagEnabled() { return snapshot.ragEnabled(); }
        public boolean projectRagConsent() { return snapshot.ragConsent(); }
        public com.agent.aiagent.domain.memory.service.ProjectMemorySnapshot projectMemory() { return snapshot.memory(); }

        public String modelId(ChatModelType type) {
            return snapshot.models().modelId(type);
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) {
                synchronized (ChatPersonaService.this) {
                    activeRooms.computeIfPresent(roomId, (key, count) -> count == 1 ? null : count - 1);
                }
            }
        }
    }

    private ChatRoom room(String id) {
        return rooms.findById(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "채팅방을 찾을 수 없습니다."));
    }

    private ChatPersona find(String id) {
        return personas.findById(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "AI 역할을 찾을 수 없습니다."));
    }

    private String defaultId() {
        return settings.findById(DEFAULT_KEY).map(AppSetting::getValue).orElse("");
    }

    private void setDefaultId(String id) {
        AppSetting setting = settings.findById(DEFAULT_KEY).orElseGet(() -> new AppSetting(DEFAULT_KEY, ""));
        setting.updateValue(id);
        settings.save(setting);
    }

    private ChatPersonaResponse response(ChatPersona p, String defaultId, long count) {
        return response(p, defaultId, count, projects.countByDefaultPersonaId(p.getId()));
    }

    private ChatPersonaResponse response(ChatPersona p, String defaultId, long count, long projectCount) {
        return new ChatPersonaResponse(p.getId(), p.getName(), p.getDescription(), p.getIcon(), p.getInstructions(),
                p.getId().equals(defaultId), count, p.getCreatedAt(), p.getUpdatedAt(), projectCount);
    }

    private void validate(ChatPersonaRequest r) {
        if (r == null || blank(r.name()) || blank(r.icon()) || blank(r.instructions())) {
            throw badRequest("이름, 아이콘, 사용자 지정 지침을 입력해 주세요.");
        }
        if (r.name().length() > 100 || text(r.description()).length() > 500
                || r.icon().length() > 32 || r.instructions().length() > 8000) {
            throw badRequest("이름 100자, 설명 500자, 아이콘 32자, 지침 8000자 이하로 입력해 주세요.");
        }
    }

    private boolean blank(String value) {
        return value == null || value.codePoints().allMatch(c ->
                Character.isWhitespace(c) || Character.isSpaceChar(c) || c == 0xFEFF);
    }

    private String text(String value) {
        return value == null ? "" : value;
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private ResponseStatusException conflict() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "응답 생성 중에는 연결된 역할을 변경하거나 삭제할 수 없습니다.");
    }
}

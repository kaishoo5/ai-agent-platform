package com.agent.aiagent.domain.memory.service;

import com.agent.aiagent.domain.chat.entity.ChatProject;
import com.agent.aiagent.domain.chat.entity.ChatRoom;
import com.agent.aiagent.domain.chat.repository.ChatProjectRepository;
import com.agent.aiagent.domain.chat.repository.ChatRoomRepository;
import com.agent.aiagent.domain.file.service.ProjectMemoryMatching;
import com.agent.aiagent.domain.memory.entity.ProjectMemory;
import com.agent.aiagent.domain.memory.repository.ProjectMemoryRepository;
import com.agent.aiagent.domain.rag.service.ProjectRagAccess;
import com.agent.aiagent.domain.usage.UsageType;
import com.agent.aiagent.infra.ollama.OllamaClient;
import com.agent.aiagent.provider.chat.*;
import com.agent.aiagent.settings.service.ModelSettingsService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProjectMemoryService {
    public static final Set<String> CATEGORIES = Set.of("OVERVIEW", "TECH_STACK", "RULE", "DECISION", "PROGRESS", "PREFERENCE", "CAUTION", "OTHER");
    private static final int MAX_MEMORIES = 500;
    private static final int MAX_SELECTED = 5;
    private static final int MAX_PROMPT_CHARS = 3500;
    private static final Pattern SENSITIVE = Pattern.compile(
            "(?i)(api[ _-]*key|password|passwd|bearer\\s|access[ _-]*token|refresh[ _-]*token|secret[ _-]*key|비밀번호|비번|인증키|액세스 토큰|주민등록번호|계좌번호|카드번호|여권번호|연락처|생년월일|자택 주소|내 이름|실명|gh[pousr]_[a-z0-9]{12,}|github_pat_[a-z0-9_]{12,}|xox[baprs]-[a-z0-9-]{10,}|AIza[a-z0-9_-]{20,}|[\\w.+-]+@[\\w.-]+\\.[a-z]{2,}|(?<!\\d)01[016789][- ]?\\d{3,4}[- ]?\\d{4}(?!\\d)|(?<!\\d)\\d{6}-[1-4]\\d{6}(?!\\d)|sk-[a-z0-9]{12,}|(?:AKIA|ASIA)[A-Z0-9]{16}|eyJ[a-zA-Z0-9_-]{10,}\\.)");
    private final ChatProjectRepository projects;
    private final ChatRoomRepository rooms;
    private final com.agent.aiagent.domain.chat.repository.ChatMessageRepository chatMessages;
    private final ProjectMemoryRepository memories;
    private final AgentMemorySettingsService global;
    private final ModelSettingsService models;
    private final OllamaClient ollama;
    private final AgentMemoryEmbeddingConverter converter;
    private final ChatModelProvider model;
    private final ObjectMapper mapper;
    private final TransactionTemplate tx;

    public record Settings(boolean enabled, boolean automatic, boolean consent, boolean globalEnabled, long revision) {}
    public record SettingsRequest(Boolean enabled, Boolean automatic, Boolean consent, Long expectedRevision) {}
    public record Draft(String category, String topic, String content, Boolean pinned, LocalDateTime expectedUpdatedAt) {}
    public record Item(String id, String projectId, String category, String topic, String content, boolean pinned,
                       String sourceType, String sourceRoomId, String sourceRoomTitle, String sourceRoomStatus,
                       LocalDateTime createdAt, LocalDateTime updatedAt) {}
    public record State(Settings settings, long count, List<Item> items) {}
    public record Selection(String id, String projectId, String category, String topic, String content) {}
    public record SaveResult(Item item, boolean duplicate) {}
    private record Validated(String category, String topic, String topicHash, String content, String contentHash, boolean pinned) {}
    private record Vector(String model, String value) {}

    public State state(String projectId) {
        return tx.execute(status -> {
            ChatProject p = projects.findById(projectId).orElseThrow(ProjectMemoryService::missing);
            List<ProjectMemory> values = memories.findAllByProjectIdOrderByPinnedDescUpdatedAtDesc(projectId);
            Map<String, ChatRoom> sourceRooms = new HashMap<>();
            rooms.findAllById(values.stream().map(ProjectMemory::getSourceRoomId).filter(Objects::nonNull).distinct().toList())
                    .forEach(r -> sourceRooms.put(r.getId(), r));
            return new State(settings(p), values.size(), values.stream().map(m -> item(m, sourceRooms.get(m.getSourceRoomId()))).toList());
        });
    }

    public Settings updateSettings(String id, SettingsRequest request) {
        if (request == null || request.enabled() == null || request.automatic() == null || request.consent() == null || request.expectedRevision() == null)
            throw bad("기억 설정값을 확인해 주세요.");
        return tx.execute(status -> {
            ChatProject p = lock(id);
            if (p.memoryRevision() != request.expectedRevision())
                throw conflict("기억 설정이 변경되었습니다. 목록을 갱신하고 다시 선택해 주세요.");
            p.updateMemorySettings(request.enabled(), request.automatic(), request.consent());
            return settings(p);
        });
    }

    public SaveResult create(String id, Draft draft) {
        Validated value = validate(draft);
        return tx.execute(status -> insert(lock(id), null, value, "MANUAL"));
    }

    public Item update(String projectId, String id, Draft draft) {
        Validated value = validate(draft);
        return tx.execute(status -> {
            ChatProject p = lock(projectId);
            ProjectMemory memory = memories.findByIdAndProjectId(id, projectId).orElseThrow(ProjectMemoryService::missing);
            if (draft.expectedUpdatedAt() == null || !memory.getUpdatedAt().equals(draft.expectedUpdatedAt()))
                throw conflict("다른 요청에서 기억이 수정되었습니다. 목록을 갱신해 주세요.");
            ensureUnique(projectId, value, id);
            Vector vector = vector(p, value.content());
            memory.revise(value.category(), value.topic(), value.topicHash(), value.content(), value.contentHash(),
                    value.pinned(), vector.value(), vector.model());
            memory.manualEdit();
            memories.flush();
            p.incrementMemoryRevision();
            return item(memory, source(memory));
        });
    }

    public Item pin(String projectId, String id, boolean pinned) {
        return tx.execute(status -> {
            ChatProject p = lock(projectId);
            ProjectMemory memory = memories.findByIdAndProjectId(id, projectId).orElseThrow(ProjectMemoryService::missing);
            memory.pin(pinned);
            p.incrementMemoryRevision();
            return item(memory, source(memory));
        });
    }

    public void delete(String projectId, String id) {
        tx.executeWithoutResult(status -> {
            ChatProject p = lock(projectId);
            memories.delete(memories.findByIdAndProjectId(id, projectId).orElseThrow(ProjectMemoryService::missing));
            p.incrementMemoryRevision();
        });
    }

    public void clear(String projectId) {
        tx.executeWithoutResult(status -> {
            ChatProject p = lock(projectId);
            memories.deleteProjectMemories(projectId);
            // Always advance, even when already empty: an in-flight extractor is invalidated.
            p.incrementMemoryRevision();
        });
    }

    public SaveResult explicit(ProjectMemorySnapshot snapshot, String originalQuestion, String category, String topic) {
        String fact = ProjectMemoryIntent.fact(originalQuestion);
        if (fact == null || snapshot == null) throw bad("명시적인 프로젝트 기억 저장 요청이 필요합니다.");
        Validated value = validate(new Draft(category, topic, fact, false, null));
        return tx.execute(status -> {
            ChatProject p = lock(snapshot.projectId());
            requireCurrent(snapshot, p, false);
            return insert(p, snapshot.roomId(), value, "MANUAL");
        });
    }

    /** Selection uses only project memory data; no chat history from other rooms. */
    public List<Selection> select(ProjectMemorySnapshot snapshot, String question, String modelId) {
        if (snapshot == null || !snapshot.enabled() || !global.isEnabled() || question == null || question.isBlank()
                || ProjectMemoryIntent.explicitSave(question) || ProjectRagAccess.explicitlyNotRetrieval(question)) return List.of();
        try {
            return tx.execute(status -> {
                ChatProject p = projects.findById(snapshot.projectId()).orElse(null);
                ChatRoom room = rooms.findById(snapshot.roomId()).orElse(null);
                if (!current(snapshot, p, room, false) || !ProjectRagAccess.permitsModel(modelId, snapshot.consent() && p.memoryConsent()))
                    return List.of();
                List<ProjectMemory> values = memories.findAllByProjectIdOrderByPinnedDescUpdatedAtDesc(p.getId());
                String embeddingModel = localEmbeddingModel();
                List<Double> query = null;
                if (embeddingModel != null && values.stream().anyMatch(m -> embeddingModel.equals(m.getEmbeddingModel()))) {
                    query = MemoryQueryCache.get(question, embeddingModel);
                    if (query == null) query = embed(embeddingModel, question);
                }
                List<Double> vector = query;
                record Scored(ProjectMemory memory, double score) {}
                List<Scored> ranked = values.stream().map(m -> {
                    double lexical = Math.max(ProjectMemoryMatching.coverage(question, m.getTopic() + " " + m.getContent()),
                            ProjectMemoryMatching.recallCoverage(question, m.getTopic() + " " + m.getContent()));
                    double semantic = 0;
                    if (vector != null && embeddingModel.equals(m.getEmbeddingModel()) && m.getEmbedding() != null) {
                        try { semantic = AgentMemoryService.cosineSimilarity(vector, converter.deserialize(m.getEmbedding())); }
                        catch (RuntimeException ignored) { /* keyword fallback */ }
                    }
                    return new Scored(m, Math.max(lexical, semantic));
                }).filter(s -> s.memory().isPinned() || s.score() >= 0.50)
                        .sorted(Comparator.comparing((Scored s) -> s.memory().isPinned()).reversed()
                                .thenComparing(Scored::score, Comparator.reverseOrder())
                                .thenComparing(s -> s.memory().getId())).toList();
                List<Selection> selected = new ArrayList<>();
                int chars = 0;
                for (Scored scored : ranked) {
                    ProjectMemory m = scored.memory();
                    int length = m.getContent().length() + m.getTopic().length() + m.getCategory().length() + 20;
                    if (selected.size() >= MAX_SELECTED) break;
                    if (chars + length > MAX_PROMPT_CHARS) continue;
                    selected.add(new Selection(m.getId(), p.getId(), m.getCategory(), m.getTopic(), m.getContent()));
                    chars += length;
                }
                log.info("Project memory lookup completed. roomId={}, projectId={}, memoryCount={}, candidateCount={}, selectedCount={}",
                        snapshot.roomId(), snapshot.projectId(), values.size(), ranked.size(), selected.size());
                return List.copyOf(selected);
            });
        } catch (RuntimeException ex) {
            log.warn("Project memory lookup failed. roomId={}, projectId={}, type={}", snapshot.roomId(), snapshot.projectId(), ex.getClass().getSimpleName());
            return List.of();
        }
    }

    /** Called on a separate thread only after a successful response. No model call when disabled/stale. */
    public void autoExtract(ProjectMemorySnapshot snapshot, String user, String answer) {
        autoExtract(snapshot, user, answer, null);
    }

    public void autoExtract(ProjectMemorySnapshot snapshot, String user, String answer, String sourceMessageId) {
        if (snapshot == null || !snapshot.enabled() || !snapshot.automatic() || !global.isEnabled()
                || !ProjectMemoryIntent.automaticFact(user) || sensitive(user) || answer == null || answer.isBlank()
                || sensitive(answer)) return;
        try {
            ChatProject p = projects.findById(snapshot.projectId()).orElse(null);
            ChatRoom room = rooms.findById(snapshot.roomId()).orElse(null);
            if (!current(snapshot, p, room, true)) return;
            String modelId = models.getTextModel();
            if (!ProjectRagAccess.permitsModel(modelId, snapshot.consent() && p.memoryConsent())) return;
            String prompt = """
                    장기 프로젝트의 확정된 기술 스택, 개발 규칙, 결정사항, 진행사항만 추출하세요.
                    반드시 사용자 원문에 연속해서 존재하는 문구만 content에 넣으세요. AI 답변은 문맥 확인용이며,
                    추측, 제안, 질문, 임시 데이터, 코드, 자격증명, 개인/민감정보, 첨부파일 원문은 제외하세요.
                    새로운 사실을 만들거나 기존 기억을 수정하지 마세요. 최대 3개, 없으면 [].
                    JSON 배열만 반환: [{"category":"TECH_STACK","topic":"Java 버전","content":"사용자 원문 일부"}]
                    category: OVERVIEW, TECH_STACK, RULE, DECISION, PROGRESS, PREFERENCE, CAUTION, OTHER
                    [사용자 원문]
                    %s
                    [AI 답변 — 사실 생성에 사용 금지]
                    %s
                    """.formatted(user, answer.substring(0, Math.min(2000, answer.length())));
            String result = model.chatOnce(new ChatModelRequest(ChatModelType.TEXT,
                    List.of(new ChatModelMessage("system", "확정된 사용자 프로젝트 기억만 추출합니다. JSON 배열만 출력하세요."),
                            new ChatModelMessage("user", prompt)), List.of(), 600)
                    .withSelectedModelId(modelId).withUsageType(UsageType.MEMORY)).content();
            if (result == null || result.isBlank()) return;
            var root = mapper.readTree(result.strip());
            if (!root.isArray()) return;
            List<Validated> parsed = new ArrayList<>();
            for (var candidate : root) {
                if (parsed.size() >= 3) break;
                String content = candidate.path("content").asText("").strip();
                // The model cannot invent or rewrite facts, nor request an UPDATE or DELETE.
                if (content.length() < 6 || !user.contains(content) || sensitive(content)) continue;
                try {
                    parsed.add(validate(new Draft(candidate.path("category").asText("OTHER"),
                            candidate.path("topic").asText(""), content, false, null)));
                } catch (ResponseStatusException ignored) { /* invalid candidate */ }
            }
            if (parsed.isEmpty()) return;
            tx.executeWithoutResult(status -> {
                ChatProject locked = lock(snapshot.projectId());
                requireCurrent(snapshot, locked, true);
                var sourceMessage = sourceMessageId == null ? null : chatMessages.findByIdAndRoomId(sourceMessageId, snapshot.roomId())
                        .filter(m -> "user".equalsIgnoreCase(m.getRole()) && snapshot.projectId().equals(m.getProjectContextId())
                                && user.equals(m.getContent())).orElseThrow(() -> conflict("기억 출처 메시지가 변경되었습니다."));
                boolean saved = false;
                for (Validated value : parsed) {
                    try { insert(locked, snapshot.roomId(), value, "AUTO"); saved = true; }
                    catch (ResponseStatusException ignored) { /* preserve manual/conflicting/pinned records */ }
                }
                if (saved && sourceMessage != null) {
                    sourceMessage.markProjectMemoryInput();
                    rooms.findById(snapshot.roomId()).ifPresent(ChatRoom::clearSummary);
                }
            });
        } catch (RuntimeException ex) {
            log.debug("Project memory extraction skipped. type={}", ex.getClass().getSimpleName());
        }
    }

    private SaveResult insert(ChatProject p, String roomId, Validated value, String sourceType) {
        var existing = memories.findByProjectIdAndContentHash(p.getId(), value.contentHash());
        if (existing.isPresent()) return new SaveResult(item(existing.get(), source(existing.get())), true);
        if (memories.countByProjectId(p.getId()) >= MAX_MEMORIES) throw conflict("프로젝트 기억은 최대 500개입니다.");
        ensureUnique(p.getId(), value, null);
        Vector vector = vector(p, value.content());
        ProjectMemory m = memories.saveAndFlush(new ProjectMemory(p.getId(), roomId, value.category(), value.topic(),
                value.topicHash(), value.content(), value.contentHash(), value.pinned(), sourceType, vector.value(), vector.model()));
        p.incrementMemoryRevision();
        return new SaveResult(item(m, source(m)), false);
    }

    private void ensureUnique(String project, Validated value, String existingId) {
        if (memories.findByProjectIdAndContentHash(project, value.contentHash()).filter(m -> !m.getId().equals(existingId)).isPresent()
                || memories.findByProjectIdAndTopicHash(project, value.topicHash()).filter(m -> !m.getId().equals(existingId)).isPresent())
            throw conflict("동일하거나 충돌할 수 있는 기억이 있습니다. 기억 관리에서 기존 내용을 확인하고 직접 수정해 주세요.");
        String candidate = normalize(value.content()).replaceAll("[0-9]+(?:\\.[0-9]+)*", "");
        for (ProjectMemory m : memories.findAllByProjectIdOrderByPinnedDescUpdatedAtDesc(project)) {
            if (m.getId().equals(existingId)) continue;
            String old = normalize(m.getContent()).replaceAll("[0-9]+(?:\\.[0-9]+)*", "");
            if (candidate.equals(old) || (ProjectMemoryMatching.coverage(candidate, old) >= .8
                    && ProjectMemoryMatching.coverage(old, candidate) >= .8))
                throw conflict("서로 비슷하거나 충돌할 수 있는 기억이 있습니다. 기존 기억을 직접 수정해 주세요.");
        }
    }

    private Validated validate(Draft draft) {
        if (draft == null || draft.category() == null || !CATEGORIES.contains(draft.category())
                || draft.content() == null || draft.content().isBlank() || draft.content().length() > 1000
                || draft.topic() == null || draft.topic().isBlank() || draft.topic().length() > 120
                || sensitive(draft.content()) || sensitive(draft.topic()) || draft.content().contains("```"))
            throw bad("카테고리, 주제(120자), 내용(1000자)을 확인해 주세요. 자격증명·민감정보·코드 원문은 저장하지 않습니다.");
        String content = draft.content().strip(), topic = draft.topic().strip();
        return new Validated(draft.category(), topic, hash(canonicalTopic(topic, content)), content,
                hash(normalize(content)), Boolean.TRUE.equals(draft.pinned()));
    }

    static String canonicalTopic(String topic, String content) {
        String value = normalize(topic + " " + content);
        if (value.matches("(?s).*\\bjava\\s*\\d+.*") || value.contains("java 버전")) return "java-version";
        if (value.matches("(?s).*spring\\s*boot\\s*\\d+.*") || value.contains("spring boot 버전")) return "spring-boot-version";
        if (value.matches("(?s).*\\breact\\s*\\d+.*") || value.contains("react 버전")) return "react-version";
        if (value.contains("들여쓰기") || value.contains("indent")) return "indentation";
        if (normalize(topic).matches("(db|database|데이터베이스|mariadb|mysql|postgresql)( 종류| 엔진| 선택)?")
                || value.matches("(?s).*(?:\\bdb\\b|데이터베이스)(?:는|가|:| 종류)?\\s*(?:mariadb|mysql|postgresql).*")) return "database-engine";
        return normalize(topic);
    }

    public static boolean sensitive(String text) { return text != null && SENSITIVE.matcher(text).find(); }
    private static String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKC).strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }
    private static String hash(String text) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception ex) { throw new IllegalStateException("Hash unavailable", ex); }
    }

    private String localEmbeddingModel() {
        String id = models.getEmbeddingModel();
        return id != null && !id.isBlank() && ProjectRagAccess.permitsModel("ollama:" + id, false) ? id : null;
    }
    private List<Double> embed(String modelId, String content) {
        try {
            var result = ollama.embedForModel(modelId, List.of(content));
            List<Double> v = result == null || result.isEmpty() ? null : result.getFirst();
            return v == null || v.isEmpty() || v.stream().anyMatch(n -> n == null || !Double.isFinite(n)) ? null : v;
        } catch (RuntimeException ex) { return null; }
    }
    private Vector vector(ChatProject p, String content) {
        String id = global.isEnabled() && p.memoryEnabled() ? localEmbeddingModel() : null;
        List<Double> v = id == null ? null : embed(id, content);
        return v == null ? new Vector(null, null) : new Vector(id, converter.serialize(v));
    }
    private Settings settings(ChatProject p) {
        return new Settings(p.memoryEnabled(), p.memoryAutomatic(), p.memoryConsent(), global.isEnabled(), p.memoryRevision());
    }
    private ChatRoom source(ProjectMemory m) {
        return m.getSourceRoomId() == null ? null : rooms.findById(m.getSourceRoomId()).orElse(null);
    }
    private Item item(ProjectMemory m, ChatRoom room) {
        String state = m.getSourceRoomId() == null ? "NONE" : room == null ? "DELETED"
                : m.getProjectId().equals(room.getProjectId()) ? "AVAILABLE" : "MOVED";
        return new Item(m.getId(), m.getProjectId(), m.getCategory(), m.getTopic(), m.getContent(), m.isPinned(),
                m.getSourceType(), m.getSourceRoomId(), "AVAILABLE".equals(state) ? room.getTitle() : null,
                state, m.getCreatedAt(), m.getUpdatedAt());
    }
    private boolean current(ProjectMemorySnapshot s, ChatProject p, ChatRoom r, boolean automatic) {
        return p != null && r != null && s.projectId().equals(r.getProjectId()) && r.membershipRevision() == s.membershipRevision()
                && p.memoryRevision() == s.revision() && s.enabled() && p.memoryEnabled() && global.isEnabled()
                && (!automatic || (s.automatic() && p.memoryAutomatic()));
    }
    private void requireCurrent(ProjectMemorySnapshot snapshot, ChatProject project, boolean automatic) {
        ChatRoom room = rooms.findForTitleUpdate(snapshot.roomId()).orElse(null);
        if (!current(snapshot, project, room, automatic)) throw conflict("프로젝트 또는 기억 설정이 변경되었거나 기억 사용이 꺼져 있습니다.");
    }
    private ChatProject lock(String id) { return projects.lock(id).orElseThrow(ProjectMemoryService::missing); }
    private static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "프로젝트 또는 기억을 찾을 수 없습니다."); }
    private static ResponseStatusException bad(String text) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, text); }
    private static ResponseStatusException conflict(String text) { return new ResponseStatusException(HttpStatus.CONFLICT, text); }
}

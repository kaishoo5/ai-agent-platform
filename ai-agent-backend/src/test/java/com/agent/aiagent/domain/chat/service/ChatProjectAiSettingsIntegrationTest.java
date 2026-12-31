package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatRoomCreateRequest;
import com.agent.aiagent.domain.chat.dto.ChatRoomModelSelection;
import com.agent.aiagent.domain.chat.entity.ChatRoom;
import com.agent.aiagent.domain.chat.entity.ChatRoom.PersonaMode;
import com.agent.aiagent.domain.chat.repository.ChatProjectRepository;
import com.agent.aiagent.domain.chat.repository.ChatRoomRepository;
import com.agent.aiagent.infra.gemini.GeminiClient;
import com.agent.aiagent.provider.chat.ChatModelType;
import com.agent.aiagent.provider.chat.ModelProviderType;
import com.agent.aiagent.settings.dto.ChatPersonaRequest;
import com.agent.aiagent.settings.repository.AppSettingRepository;
import com.agent.aiagent.settings.repository.ChatPersonaRepository;
import com.agent.aiagent.settings.service.ChatPersonaService;
import com.agent.aiagent.settings.service.ChatRoomModelService;
import com.agent.aiagent.settings.service.ModelSettingsService;
import com.agent.aiagent.settings.service.RuntimeSettingsService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
class ChatProjectAiSettingsIntegrationTest {
    @Autowired private ChatProjectService projects;
    @Autowired private ChatProjectRepository projectRepository;
    @Autowired private ChatRoomService chatRooms;
    @Autowired private ChatRoomRepository rooms;
    @Autowired private ChatPersonaService roles;
    @Autowired private ChatPersonaRepository roleRepository;
    @Autowired private AppSettingRepository appSettings;
    @Autowired private ModelSettingsService modelSettings;
    @Autowired private PlatformTransactionManager manager;
    @Autowired private ProjectRagSettingsService ragSettings;

    private static final ChatRoomModelSelection INHERIT = new ChatRoomModelSelection(null, null, null, null);
    private static final String LOCAL_TEXT = "local-project-text:latest";
    private static final String LOCAL_VISION = "local-project-vision:latest";
    private static final String GEMINI = "gemini:fixture";

    private ChatProjectAiSettingsService service() {
        var runtime = mock(RuntimeSettingsService.class);
        when(runtime.getInstalledModels()).thenReturn(List.of(LOCAL_TEXT, LOCAL_VISION));
        when(runtime.getOllamaVisionSupport(LOCAL_VISION)).thenReturn(RuntimeSettingsService.VisionSupport.SUPPORTED);
        when(runtime.getOllamaVisionSupport(LOCAL_TEXT)).thenReturn(RuntimeSettingsService.VisionSupport.UNSUPPORTED);
        var modelCatalog = mock(ModelSettingsService.class);
        when(modelCatalog.geminiModelIds()).thenReturn(List.of(GEMINI));
        var gemini = mock(GeminiClient.class);
        when(gemini.isConfigured()).thenReturn(true);
        return new ChatProjectAiSettingsService(projectRepository, roleRepository, roles,
                new ChatRoomModelService(runtime, modelCatalog, roles, gemini), manager);
    }

    private ChatProjectAiSettingsService.Settings settings(String instructions, String role, ChatRoomModelSelection models) {
        return new ChatProjectAiSettingsService.Settings(instructions, role, models, false);
    }

    private String project(String name) {
        return projects.create(new ChatProjectService.Request(name, "", "📁", "#64748B", false)).id();
    }

    private String role(String name, String instructions, boolean global) {
        return roles.create(new ChatPersonaRequest(name, "", "🤖", instructions, global)).id();
    }

    @Test
    void projectConsentInheritanceOverridesRevocationAndMovement() {
        var service = service();
        String a = project("consent-a-" + UUID.randomUUID()), b = project("consent-b-" + UUID.randomUUID());
        List<String> ids = new ArrayList<>();
        try {
            String inherited = chatRooms.createRoom(new ChatRoomCreateRequest("inherit", a)).id();
            String explicit = chatRooms.createRoom(new ChatRoomCreateRequest("explicit", a)).id();
            String denied = chatRooms.createRoom(new ChatRoomCreateRequest("denied", a)).id();
            ids.addAll(List.of(inherited, explicit, denied));
            assertThat(ragSettings.get(inherited).externalConsent()).isFalse();
            assertThat(ragSettings.get(inherited).consentMode()).isEqualTo(ChatRoom.RagConsentMode.INHERIT);
            // Legacy boolean grant is still explicitly scoped to the current project.
            ragSettings.update(explicit, new ProjectRagSettingsService.Request(true, true, a));
            assertThat(ragSettings.get(explicit).consentMode()).isEqualTo(ChatRoom.RagConsentMode.ALLOW);
            ragSettings.update(denied, new ProjectRagSettingsService.Request(false, null, a, ChatRoom.RagConsentMode.DENY));
            service.save(a, new ChatProjectAiSettingsService.Settings("", null, INHERIT, true));
            assertThat(service.get(a).ragExternalConsent()).isTrue();
            assertThat(ragSettings.get(inherited).externalConsent()).isTrue();
            assertThat(ragSettings.get(denied).externalConsent()).isFalse();
            assertThat(ragSettings.get(denied).enabled()).isFalse();
            ragSettings.update(denied, new ProjectRagSettingsService.Request(true, null, a, null));
            assertThat(ragSettings.get(denied).consentMode()).isEqualTo(ChatRoom.RagConsentMode.DENY);
            ragSettings.update(denied, new ProjectRagSettingsService.Request(false, null, a, null));
            String newRoom = chatRooms.createRoom(new ChatRoomCreateRequest("new", a)).id();
            ids.add(newRoom);
            assertThat(chatRooms.getRoom(newRoom).projectRagConsent()).isTrue();
            // Old settings clients omitting the flag cannot revoke or grant consent.
            service.save(a, new ChatProjectAiSettingsService.Settings("updated", null, INHERIT));
            assertThat(service.get(a).ragExternalConsent()).isTrue();
            try (var admitted = roles.begin(inherited)) {
                assertThat(admitted.projectRagConsent()).isTrue();
                service.save(a, new ChatProjectAiSettingsService.Settings("", null, INHERIT, false));
                assertThat(admitted.projectRagConsent()).isTrue();
            }
            try (var next = roles.begin(inherited)) {
                assertThat(next.projectRagConsent()).isFalse();
            }
            assertThat(ragSettings.get(explicit).externalConsent()).isTrue();
            assertThat(ragSettings.get(inherited).externalConsent()).isFalse();
            assertThat(projectRepository.findById(a).orElseThrow().memoryConsent()).isFalse();
            projects.move(explicit, b);
            assertThat(ragSettings.get(explicit).consentMode()).isEqualTo(ChatRoom.RagConsentMode.INHERIT);
            assertThat(ragSettings.get(explicit).externalConsent()).isFalse();
            assertStatus(HttpStatus.CONFLICT, () -> ragSettings.update(explicit,
                    new ProjectRagSettingsService.Request(true, true, a)));
            service.save(b, new ChatProjectAiSettingsService.Settings("", null, INHERIT, true));
            assertThat(ragSettings.get(explicit).externalConsent()).isTrue();
            projects.move(denied, b);
            assertThat(ragSettings.get(denied).consentMode()).isEqualTo(ChatRoom.RagConsentMode.INHERIT);
            assertThat(ragSettings.get(denied).enabled()).isFalse();
            assertThat(ragSettings.get(denied).externalConsent()).isTrue();
        } finally {
            ids.forEach(chatRooms::deleteRoom);
            projects.delete(a);
            projects.delete(b);
        }
    }

    @Test
    void liveInheritanceSnapshotsMovementAndLegacyCompatibility() {
        var service = service();
        List<String> pids = new ArrayList<>(), rids = new ArrayList<>(), roleIds = new ArrayList<>();
        String previous = appSettings.findById(ChatPersonaService.DEFAULT_KEY).map(s -> s.getValue()).orElse("");
        String tag = "project-ai-" + UUID.randomUUID();
        try {
            String global = role(tag + "-global", "GLOBAL", true); roleIds.add(global);
            String roleA = role(tag + "-a", "ROLE_A", false); roleIds.add(roleA);
            String roleB = role(tag + "-b", "ROLE_B", false); roleIds.add(roleB);
            String a = project(tag + "-a"); pids.add(a);
            String b = project(tag + "-b"); pids.add(b);
            assertThat(service.get(a)).isEqualTo(settings("", null, INHERIT));
            String legacy = rooms.saveAndFlush(new ChatRoom("legacy")).getId(); rids.add(legacy);
            assertThat(chatRooms.getRoom(legacy).personaMode()).isEqualTo(PersonaMode.NONE);
            String inherited = chatRooms.createRoom(new ChatRoomCreateRequest("inherit", a)).id(); rids.add(inherited);
            String general = chatRooms.createRoom(new ChatRoomCreateRequest("general", null)).id(); rids.add(general);
            assertThat(chatRooms.getRoom(inherited).personaMode()).isEqualTo(PersonaMode.INHERIT);
            assertThat(chatRooms.getRoom(inherited).personaId()).isNull();
            assertThat(chatRooms.getRoom(general).personaMode()).isEqualTo(PersonaMode.DIRECT);
            assertThat(chatRooms.getRoom(general).personaId()).isEqualTo(global);
            try (var before = roles.begin(inherited)) {
                assertThat(before.instructions()).isEqualTo("GLOBAL");
                assertThat(before.projectInstructions()).isNull();
                assertThat(before.modelId(ChatModelType.TEXT)).isEqualTo(modelSettings.chatDefaults().textModelId());
            }

            var aModels = new ChatRoomModelSelection(ModelProviderType.OLLAMA, LOCAL_TEXT, null, null);
            var bModels = new ChatRoomModelSelection(ModelProviderType.GEMINI, "fixture", ModelProviderType.OLLAMA, LOCAL_VISION);
            assertThat(service.save(a, settings("PROJECT_A", roleA, aModels))).isEqualTo(settings("PROJECT_A", roleA, aModels));
            service.save(b, settings("PROJECT_B", roleB, bModels));
            assertThat(projects.list().stream().filter(p -> p.id().equals(a)).findFirst().orElseThrow().modelSelection()).isEqualTo(aModels);
            var roomDirect = new ChatRoomModelSelection(null, null, ModelProviderType.OLLAMA, LOCAL_VISION);
            roles.assignModels(inherited, roomDirect);
            try (var lease = roles.begin(inherited)) {
                assertThat(lease.instructions()).isEqualTo("ROLE_A");
                assertThat(lease.projectInstructions()).isEqualTo("PROJECT_A");
                assertThat(lease.modelId(ChatModelType.TEXT)).isEqualTo("ollama:" + LOCAL_TEXT);
                assertThat(lease.modelId(ChatModelType.VISION)).isEqualTo("ollama:" + LOCAL_VISION);
                service.save(a, settings("PROJECT_A_CHANGED", roleB, bModels)); // allowed during active SSE
                assertThat(lease.instructions()).isEqualTo("ROLE_A");
                assertThat(lease.projectInstructions()).isEqualTo("PROJECT_A");
                assertThat(lease.modelId(ChatModelType.TEXT)).isEqualTo("ollama:" + LOCAL_TEXT);
                assertStatus(HttpStatus.CONFLICT, () -> projects.move(inherited, b));
                assertStatus(HttpStatus.CONFLICT, () -> projects.delete(a));
            }
            try (var next = roles.begin(inherited)) {
                assertThat(next.instructions()).isEqualTo("ROLE_B");
                assertThat(next.projectInstructions()).isEqualTo("PROJECT_A_CHANGED");
                assertThat(next.modelId(ChatModelType.TEXT)).isEqualTo(GEMINI);
            }
            roles.assign(inherited, null, PersonaMode.NONE);
            try (var noRole = roles.begin(inherited)) {
                assertThat(noRole.instructions()).isNull();
                assertThat(noRole.projectInstructions()).isEqualTo("PROJECT_A_CHANGED");
            }
            roles.assign(inherited, roleA, PersonaMode.DIRECT);
            projects.move(inherited, b);
            try (var moved = roles.begin(inherited)) {
                assertThat(moved.instructions()).isEqualTo("ROLE_A");
                assertThat(moved.projectInstructions()).isEqualTo("PROJECT_B");
                assertThat(moved.modelId(ChatModelType.TEXT)).isEqualTo(GEMINI);
                assertThat(moved.modelId(ChatModelType.VISION)).isEqualTo("ollama:" + LOCAL_VISION);
            }
            roles.assign(inherited, null, PersonaMode.INHERIT);
            roles.assignModels(inherited, new ChatRoomModelSelection(ModelProviderType.OLLAMA, LOCAL_TEXT, null, null));
            try (var directText = roles.begin(inherited)) {
                assertThat(directText.instructions()).isEqualTo("ROLE_B");
                assertThat(directText.modelId(ChatModelType.TEXT)).isEqualTo("ollama:" + LOCAL_TEXT);
                assertThat(directText.modelId(ChatModelType.VISION)).isEqualTo("ollama:" + LOCAL_VISION);
            }
            projects.move(legacy, b);
            try (var unchangedLegacy = roles.begin(legacy)) {
                assertThat(unchangedLegacy.instructions()).isNull();
                assertThat(unchangedLegacy.projectInstructions()).isEqualTo("PROJECT_B");
            }
            projects.move(general, b);
            try (var unchangedGeneral = roles.begin(general)) {
                assertThat(unchangedGeneral.instructions()).isEqualTo("GLOBAL");
            }
            projects.delete(b); pids.remove(b);
            assertThat(chatRooms.getRoom(inherited).projectId()).isNull();
            assertThat(chatRooms.getRoom(inherited).personaMode()).isEqualTo(PersonaMode.INHERIT);
            try (var afterDelete = roles.begin(inherited)) {
                assertThat(afterDelete.instructions()).isEqualTo("GLOBAL");
                assertThat(afterDelete.projectInstructions()).isNull();
                assertThat(afterDelete.modelId(ChatModelType.TEXT)).isEqualTo("ollama:" + LOCAL_TEXT);
                assertThat(afterDelete.modelId(ChatModelType.VISION)).isEqualTo(modelSettings.chatDefaults().visionModelId());
            }
            assertThat(chatRooms.getRoom(general).personaId()).isEqualTo(global);
            assertThat(chatRooms.getRoom(legacy).personaMode()).isEqualTo(PersonaMode.NONE);
        } finally {
            rids.forEach(rooms::deleteById);
            pids.forEach(projects::delete);
            roleIds.forEach(id -> {if (roleRepository.existsById(id)) roles.delete(id);});
            if (!previous.isBlank() && roleRepository.existsById(previous)) roles.defaultRole(previous, true);
        }
    }

    @Test
    void validatesSettingsAndClearsDeletedRoleReferencesTransactionally() {
        var service = service();
        String a = project("project-ai-" + UUID.randomUUID());
        String role = role("role-" + UUID.randomUUID(), "role", false);
        String room = chatRooms.createRoom(new ChatRoomCreateRequest("fixture", a)).id();
        try {
            assertStatus(HttpStatus.BAD_REQUEST, () -> service.save(a, settings("x".repeat(12001), role, INHERIT)));
            assertStatus(HttpStatus.NOT_FOUND, () -> service.save(a, settings("", UUID.randomUUID().toString(), INHERIT)));
            assertStatus(HttpStatus.BAD_REQUEST, () -> service.save(a, settings("", role,
                    new ChatRoomModelSelection(null, LOCAL_TEXT, null, null))));
            assertStatus(HttpStatus.BAD_REQUEST, () -> service.save(a, settings("", role,
                    new ChatRoomModelSelection(null, null, ModelProviderType.OLLAMA, LOCAL_TEXT))));
            assertStatus(HttpStatus.BAD_REQUEST, () -> roles.assign(room, role, PersonaMode.NONE));
            service.save(a, settings("x".repeat(12000), role, INHERIT));
            assertThat(service.get(a).instructions()).hasSize(12000);
            assertThat(roles.detail(role).linkedProjectCount()).isEqualTo(1);
            assertThatThrownBy(() -> roleRepository.deleteById(role))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            try (var lease = roles.begin(room)) {
                assertStatus(HttpStatus.CONFLICT, () -> roles.delete(role));
            }
            roles.delete(role);
            assertThat(service.get(a).defaultPersonaId()).isNull();
            assertThat(service.get(a).instructions()).hasSize(12000);
            assertThat(chatRooms.getRoom(room).personaMode()).isEqualTo(PersonaMode.INHERIT);
            service.save(a, settings("", null, INHERIT));
            assertThat(service.get(a)).isEqualTo(settings("", null, INHERIT));
            assertStatus(HttpStatus.NOT_FOUND, () -> service.save(a, settings("", role, INHERIT)));
        } finally {
            rooms.deleteById(room);
            projects.delete(a);
            if (roleRepository.existsById(role)) roles.delete(role);
        }
    }

    @Test
    void roleDeleteAndProjectAssignmentCannotLeaveStaleReference() throws Exception {
        var service = service();
        String a = project("project-ai-" + UUID.randomUUID());
        String role = role("role-" + UUID.randomUUID(), "role", false);
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Future<?> assign = pool.submit(() -> {
                start.await();
                try {service.save(a, settings("concurrent", role, INHERIT));}
                catch (ResponseStatusException e) {assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);}
                return null;
            });
            Future<?> delete = pool.submit(() -> {start.await(); roles.delete(role); return null;});
            start.countDown();
            assign.get(15, TimeUnit.SECONDS);
            delete.get(15, TimeUnit.SECONDS);
            assertThat(roleRepository.existsById(role)).isFalse();
            assertThat(service.get(a).defaultPersonaId()).isNull();
        } finally {
            projects.delete(a);
            if (roleRepository.existsById(role)) roles.delete(role);
        }
    }

    private static void assertStatus(HttpStatus status, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(status));
    }
}

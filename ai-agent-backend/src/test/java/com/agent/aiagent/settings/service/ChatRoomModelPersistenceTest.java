package com.agent.aiagent.settings.service;

import com.agent.aiagent.domain.chat.dto.ChatRoomModelSelection;
import com.agent.aiagent.domain.chat.entity.ChatRoom;
import com.agent.aiagent.domain.chat.repository.ChatRoomRepository;
import com.agent.aiagent.provider.chat.ChatModelType;
import com.agent.aiagent.provider.chat.ModelProviderType;
import com.agent.aiagent.settings.dto.ChatPersonaRequest;
import com.agent.aiagent.settings.entity.AppSetting;
import com.agent.aiagent.settings.repository.AppSettingRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class ChatRoomModelPersistenceTest {

    @Autowired private ChatPersonaService service;
    @Autowired private ChatRoomRepository rooms;
    @Autowired private AppSettingRepository settings;

    @Test
    void inheritedAndExplicitPairsAreIndependentAndSnapshottedAcrossRoomAndDefaultChanges() {
        Optional<AppSetting> originalText = settings.findById("TEXT_MODEL");
        Optional<AppSetting> originalVision = settings.findById("VISION_MODEL");
        String first = rooms.save(new ChatRoom("legacy model room")).getId();
        String second = rooms.save(new ChatRoom("other model room")).getId();
        String persona = service.create(new ChatPersonaRequest("model role", "", "🤖", "saved role", false)).id();
        try {
            settings.saveAll(List.of(new AppSetting("TEXT_MODEL", "global-text:latest"),
                    new AppSetting("VISION_MODEL", "global-vision:latest")));
            assertThat(rooms.findById(first).orElseThrow().modelSelection())
                    .isEqualTo(new ChatRoomModelSelection(null, null, null, null));
            service.assign(first, persona);
            var explicit = new ChatRoomModelSelection(ModelProviderType.GEMINI, "gemini-3.8-flash",
                    ModelProviderType.OLLAMA, "vision-local:latest");
            service.assignModels(first, explicit);
            try (var active = service.begin(first); var inherited = service.begin(second)) {
                assertThat(active.instructions()).isEqualTo("saved role");
                assertThat(active.modelId(ChatModelType.TEXT)).isEqualTo("gemini:gemini-3.8-flash");
                assertThat(active.modelId(ChatModelType.VISION)).isEqualTo("ollama:vision-local:latest");
                assertThat(inherited.modelId(ChatModelType.TEXT)).isEqualTo("global-text:latest");
                assertThat(inherited.modelId(ChatModelType.VISION)).isEqualTo("global-vision:latest");
                assertThatThrownBy(() -> service.assignModels(first, new ChatRoomModelSelection(null, null, null, null)))
                        .isInstanceOfSatisfying(ResponseStatusException.class,
                                ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
                settings.saveAll(List.of(new AppSetting("TEXT_MODEL", "changed-text:latest"),
                        new AppSetting("VISION_MODEL", "gemini:changed-vision")));
                assertThat(inherited.modelId(ChatModelType.TEXT)).isEqualTo("global-text:latest");
                assertThat(active.modelId(ChatModelType.TEXT)).isEqualTo("gemini:gemini-3.8-flash");
            }
            try (var after = service.begin(second)) {
                assertThat(after.modelId(ChatModelType.TEXT)).isEqualTo("changed-text:latest");
                assertThat(after.modelId(ChatModelType.VISION)).isEqualTo("gemini:changed-vision");
            }
            try (var another = service.begin(first)) {
                service.assignModels(second, new ChatRoomModelSelection(null, null, ModelProviderType.OLLAMA, "vision2:latest"));
                assertThat(another.modelId(ChatModelType.VISION)).isEqualTo("ollama:vision-local:latest");
            }
            assertThat(rooms.findById(first).orElseThrow().getPersonaId()).isEqualTo(persona);
            assertThat(rooms.findById(first).orElseThrow().modelSelection()).isEqualTo(explicit);
            try (var mixed = service.begin(second)) {
                assertThat(mixed.modelId(ChatModelType.TEXT)).isEqualTo("changed-text:latest");
                assertThat(mixed.modelId(ChatModelType.VISION)).isEqualTo("ollama:vision2:latest");
            }
            service.assignModels(first, new ChatRoomModelSelection(null, null, null, null));
            try (var reset = service.begin(first)) {
                assertThat(reset.modelId(ChatModelType.VISION)).isEqualTo("gemini:changed-vision");
                assertThat(reset.instructions()).isEqualTo("saved role");
            }
        } finally {
            rooms.deleteById(first);
            rooms.deleteById(second);
            service.delete(persona);
            restore("TEXT_MODEL", originalText);
            restore("VISION_MODEL", originalVision);
        }
    }

    private void restore(String key, Optional<AppSetting> original) {
        if (original.isPresent()) settings.save(original.get());
        else settings.deleteById(key);
    }
}

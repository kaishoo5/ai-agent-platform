package com.agent.aiagent.settings.service;

import com.agent.aiagent.domain.chat.dto.ChatRoomModelSelection;
import com.agent.aiagent.infra.gemini.GeminiClient;
import com.agent.aiagent.provider.chat.ModelProviderType;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class ChatRoomModelServiceTest {

    private final RuntimeSettingsService runtime = mock(RuntimeSettingsService.class);
    private final ModelSettingsService settings = mock(ModelSettingsService.class);
    private final ChatPersonaService rooms = mock(ChatPersonaService.class);
    private final GeminiClient gemini = mock(GeminiClient.class);
    private final ChatRoomModelService service = new ChatRoomModelService(runtime, settings, rooms, gemini);

    @Test
    void mixedModelsAndResetUseCatalogAndUnknownVisionIsNotClaimedSupported() {
        when(runtime.getInstalledModels()).thenReturn(List.of("local:latest"));
        when(runtime.getOllamaVisionSupport("local:latest")).thenReturn(RuntimeSettingsService.VisionSupport.SUPPORTED);
        when(settings.geminiModelIds()).thenReturn(List.of("gemini:configured"));
        when(gemini.isConfigured()).thenReturn(true);
        var mixed = new ChatRoomModelSelection(ModelProviderType.GEMINI, "configured", ModelProviderType.OLLAMA, "local:latest");
        service.update("room", mixed);
        verify(rooms).assignModels("room", mixed);
        var geminiVision = new ChatRoomModelSelection(ModelProviderType.OLLAMA, "local:latest", ModelProviderType.GEMINI, "configured");
        service.update("room", geminiVision);
        verify(rooms).assignModels("room", geminiVision);
        var reset = new ChatRoomModelSelection(null, null, null, null);
        service.update("room", reset);
        verify(rooms).assignModels("room", reset);
    }

    @Test
    void rejectsBadCombinationMissingModelKnownVisionUnsupportedAndMissingKeyBeforeWrite() {
        when(runtime.getInstalledModels()).thenReturn(List.of("text:latest"));
        when(runtime.getOllamaVisionSupport("text:latest")).thenReturn(RuntimeSettingsService.VisionSupport.UNSUPPORTED);
        when(settings.geminiModelIds()).thenReturn(List.of("gemini:configured"));
        rejected(new ChatRoomModelSelection(null, "local", null, null), HttpStatus.BAD_REQUEST);
        rejected(new ChatRoomModelSelection(ModelProviderType.OLLAMA, "https://other", null, null), HttpStatus.BAD_REQUEST);
        rejected(new ChatRoomModelSelection(ModelProviderType.OLLAMA, "missing", null, null), HttpStatus.BAD_REQUEST);
        rejected(new ChatRoomModelSelection(null, null, ModelProviderType.OLLAMA, "text:latest"), HttpStatus.BAD_REQUEST);
        rejected(new ChatRoomModelSelection(ModelProviderType.GEMINI, "not-listed", null, null), HttpStatus.BAD_REQUEST);
        rejected(new ChatRoomModelSelection(ModelProviderType.GEMINI, "configured", null, null), HttpStatus.SERVICE_UNAVAILABLE);
        when(runtime.getInstalledModels()).thenReturn(null);
        rejected(new ChatRoomModelSelection(ModelProviderType.OLLAMA, "text:latest", null, null), HttpStatus.SERVICE_UNAVAILABLE);
        verifyNoInteractions(rooms);
    }

    private void rejected(ChatRoomModelSelection selection, HttpStatus status) {
        assertThatThrownBy(() -> service.update("room", selection))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(status));
    }
}

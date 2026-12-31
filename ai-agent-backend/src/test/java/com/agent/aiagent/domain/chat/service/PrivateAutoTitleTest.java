package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;
import com.agent.aiagent.domain.chat.entity.ChatRoom;
import com.agent.aiagent.domain.chat.entity.ChatProject;
import com.agent.aiagent.domain.chat.repository.ChatRoomRepository;
import com.agent.aiagent.domain.chat.repository.ChatProjectRepository;
import com.agent.aiagent.domain.memory.service.ProjectMemorySnapshot;
import com.agent.aiagent.domain.rag.model.ChatSource;
import com.agent.aiagent.provider.chat.*;
import com.agent.aiagent.settings.service.ChatTitleSettingsService;
import com.agent.aiagent.settings.service.ModelSettingsService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class PrivateAutoTitleTest {
    private final ChatRoomRepository rooms = mock(ChatRoomRepository.class);
    private final ChatProjectRepository projects = mock(ChatProjectRepository.class);
    private final ChatModelProvider provider = mock(ChatModelProvider.class);
    private final ModelSettingsService models = mock(ModelSettingsService.class);
    private final ChatTitleSettingsService settings = mock(ChatTitleSettingsService.class);
    private final List<Runnable> tasks = new ArrayList<>();
    private final ChatAutoTitleService titles = new ChatAutoTitleService(rooms, settings, provider, tasks::add, models, projects);
    private final ObjectMapper mapper = new ObjectMapper();

    private ChatRequest request(String question, boolean memory, boolean consent) {
        var request = mapper.readValue("{\"roomId\":\"room\",\"messages\":[{\"role\":\"user\",\"content\":"
                + mapper.writeValueAsString(question) + "}]}", ChatRequest.class);
        request.setProjectRagSnapshot("project", true, consent);
        request.setProjectMemorySnapshot(new ProjectMemorySnapshot("room", "project", 0, 0, true, false, consent));
        if (memory) request.markProjectMemoriesUsed(List.of(ChatSource.memory("project", "memory")));
        else request.recordProjectRagSources(List.of(ChatSource.project("project", "file", "private.txt", "txt", 0, null, null, "chunk")));
        return request;
    }

    private void admitted(String model, boolean consent) {
        var room = mock(ChatRoom.class);
        when(room.getTitleState()).thenReturn("RUNNING");
        when(room.getProjectId()).thenReturn("project");
        when(room.projectRagConsent(consent)).thenReturn(consent);
        when(rooms.claimAutoTitle("room")).thenReturn(1);
        when(rooms.findById("room")).thenReturn(Optional.of(room));
        var project = mock(ChatProject.class);
        when(project.ragConsent()).thenReturn(consent);
        when(project.memoryConsent()).thenReturn(consent);
        when(projects.findById("project")).thenReturn(Optional.of(project));
        when(settings.isEnabled()).thenReturn(true);
        when(models.getTextModel()).thenReturn(model);
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("안전 제목", true, List.of()));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void onlyOriginalQuestionReachesTitleProviderForRagAndMemory(boolean memory) {
        admitted("gemini:fixture", true);
        var request = request("개발 환경이 어떻게 되나요?", memory, true);
        titles.afterReply(request, "파일 원문 SECRET_DOC, 기억 SECRET_MEMORY, 도구 실행 SECRET_TOOL, AI 답변 SECRET_ANSWER, 지침 SECRET_INSTRUCTIONS");
        tasks.getFirst().run();
        var capture = ArgumentCaptor.forClass(ChatModelRequest.class);
        verify(provider).chatOnce(capture.capture());
        var sent = capture.getValue();
        assertThat(sent.messages()).hasSize(2);
        assertThat(sent.messages().getLast().getContent()).isEqualTo("Question:\n개발 환경이 어떻게 되나요?");
        assertThat(sent.messagesForProvider()).extracting(ChatModelMessage::getContent)
                .noneMatch(text -> text.contains("SECRET"));
        assertThat(sent.tools()).isEmpty();
        assertThat(sent.projectInstructions()).isNull();
        assertThat(sent.personaInstructions()).isNull();
        assertThat(sent.selectedModelId()).isEqualTo("gemini:fixture");
        verify(rooms).finishAutoTitle("room", "안전 제목");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void revokedConsentUsesLocalQuestionFallbackInsteadOfExternalModel(boolean memory) {
        admitted("gemini:fixture", false);
        titles.afterReply(request("개발 환경 확인", memory, true), "프로젝트 비밀");
        tasks.getFirst().run();
        verifyNoInteractions(provider);
        verify(rooms).finishAutoTitle("room", "개발 환경 확인");
    }

    @Test
    void explicitMemorySaveReceivesGenericTitleWithoutExposingTheFact() {
        admitted("gemini:fixture", true);
        titles.afterReply(request("프로젝트 코드명은 SECRET_ORCA라고 기억해줘.", true, true), "SECRET_ORCA 기억에 저장했습니다.");
        tasks.getFirst().run();
        verifyNoInteractions(provider);
        verify(rooms).finishAutoTitle("room", "프로젝트 기억 저장");
    }

    @Test
    void sensitiveQuestionDoesNotReachProviderOrBecomeTitle() {
        admitted("ollama:fixture", true);
        titles.afterReply(request("API Key=secret-example", false, true), "비밀");
        tasks.getFirst().run();
        verifyNoInteractions(provider);
        verify(rooms).finishAutoTitle("room", "대화 요약");
    }
}

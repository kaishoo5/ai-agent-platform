package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatRoomModelSelection;
import com.agent.aiagent.domain.chat.entity.ChatProject;
import com.agent.aiagent.domain.chat.repository.ChatProjectRepository;
import com.agent.aiagent.settings.repository.ChatPersonaRepository;
import com.agent.aiagent.settings.service.ChatPersonaService;
import com.agent.aiagent.settings.service.ChatRoomModelService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ChatProjectAiSettingsService {
    public record Settings(String instructions, String defaultPersonaId, ChatRoomModelSelection modelSelection, Boolean ragExternalConsent) {
        public Settings(String instructions, String defaultPersonaId, ChatRoomModelSelection modelSelection) {
            this(instructions, defaultPersonaId, modelSelection, null);
        }
    }

    private final ChatProjectRepository projects;
    private final ChatPersonaRepository roles;
    private final ChatPersonaService admissions;
    private final ChatRoomModelService models;
    private final TransactionTemplate tx;

    public ChatProjectAiSettingsService(ChatProjectRepository projects, ChatPersonaRepository roles,
                                        ChatPersonaService admissions, ChatRoomModelService models,
                                        PlatformTransactionManager manager) {
        this.projects = projects;
        this.roles = roles;
        this.admissions = admissions;
        this.models = models;
        tx = new TransactionTemplate(manager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public Settings get(String id) {
        return tx.execute(status -> response(projects.findById(id).orElseThrow(ChatProjectAiSettingsService::missing)));
    }

    public Settings save(String id, Settings request) {
        if (request == null || (request.instructions() != null && request.instructions().length() > 12_000)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "프로젝트 공통 지침은 12,000자 이하로 입력해 주세요.");
        }
        if (request.defaultPersonaId() != null && (request.defaultPersonaId().isBlank() || request.defaultPersonaId().length() > 36)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "프로젝트 기본 역할을 확인해 주세요.");
        }
        models.validate(request.modelSelection());
        return admissions.projectMutation(() -> tx.execute(status -> {
            // Lock the persona first, in the same order used when deleting it.
            if (request.defaultPersonaId() != null && roles.lock(request.defaultPersonaId()).isEmpty()) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "AI 역할을 찾을 수 없습니다.");
            }
            ChatProject project = projects.lock(id).orElseThrow(ChatProjectAiSettingsService::missing);
            project.updateAiSettings(request.instructions(), request.defaultPersonaId(), request.modelSelection());
            if (request.ragExternalConsent() != null) project.updateRagConsent(request.ragExternalConsent());
            return response(project);
        }));
    }

    private static Settings response(ChatProject project) {
        return new Settings(project.getInstructions() == null ? "" : project.getInstructions(),
                project.getDefaultPersonaId(), project.modelSelection(), project.ragConsent());
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "프로젝트를 찾을 수 없습니다.");
    }
}

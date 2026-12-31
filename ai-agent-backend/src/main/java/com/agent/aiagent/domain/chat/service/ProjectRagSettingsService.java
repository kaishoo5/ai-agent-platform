package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatRoomResponse;
import com.agent.aiagent.domain.chat.entity.ChatRoom.RagConsentMode;
import org.springframework.transaction.annotation.Transactional;
import com.agent.aiagent.domain.chat.repository.ChatRoomRepository;
import com.agent.aiagent.domain.file.repository.ProjectSharedFileRepository;
import com.agent.aiagent.settings.service.ChatPersonaService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ProjectRagSettingsService {
    public record State(String projectId, boolean enabled, boolean externalConsent, int searchableFiles, RagConsentMode consentMode, boolean projectExternalConsent) {}
    public record Request(Boolean enabled, Boolean externalConsent, String projectId, RagConsentMode consentMode) {
        public Request(Boolean enabled, Boolean externalConsent, String projectId) {
            this(enabled, externalConsent, projectId, null);
        }
    }

    private final ChatRoomRepository rooms;
    private final ProjectSharedFileRepository files;
    private final ChatPersonaService personas;
    private final TransactionTemplate tx;

    @Transactional(readOnly = true)
    public State get(String roomId) {
        var room = rooms.findById(roomId).orElseThrow(ProjectRagSettingsService::missing);
        return new State(room.getProjectId(), room.projectRagEnabled(), room.projectRagConsent(),
                room.getProjectId() == null ? 0 : files.eligible(room.getProjectId()).size(),
                room.ragConsentMode(), room.getProject() != null && room.getProject().ragConsent());
    }

    public ChatRoomResponse update(String roomId, Request request) {
        if (request == null || (request.enabled() == null && request.externalConsent() == null && request.consentMode() == null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "검색 설정을 확인해 주세요.");
        }
        return personas.projectMutation(() -> tx.execute(status -> {
            personas.requireInactiveRooms(List.of(roomId));
            var room = rooms.findForTitleUpdate(roomId).orElseThrow(ProjectRagSettingsService::missing);
            if (room.getProjectId() == null || !room.getProjectId().equals(request.projectId())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "현재 프로젝트가 변경되었습니다.");
            }
            RagConsentMode mode = request.consentMode() != null ? request.consentMode()
                    : request.externalConsent() == null ? room.ragConsentMode()
                    : Boolean.TRUE.equals(request.externalConsent()) ? RagConsentMode.ALLOW : RagConsentMode.DENY;
            room.updateProjectRag(request.enabled() == null ? room.projectRagEnabled() : request.enabled(), mode);
            return ChatRoomResponse.from(room);
        }));
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "채팅방을 찾을 수 없습니다.");
    }
}

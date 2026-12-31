package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;
import com.agent.aiagent.domain.chat.entity.ChatMessage;
import com.agent.aiagent.domain.chat.entity.ChatRoom;
import com.agent.aiagent.domain.chat.repository.ChatMessageRepository;
import com.agent.aiagent.domain.chat.repository.ChatRoomRepository;
import com.agent.aiagent.domain.file.service.GeneratedFileService;
import com.agent.aiagent.settings.service.ChatTitleSettingsService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChatPersistenceService {

    private static final String USER_ROLE = "user";
    private static final String ASSISTANT_ROLE = "assistant";

    private final ChatRoomRepository chatRoomRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final TransactionTemplate transactionTemplate;
    private final GeneratedFileService generatedFileService;
    private final ChatTitleSettingsService chatTitleSettingsService;

    public void validateRegenerationProject(String roomId) {
        ChatRoom room = findRoom(roomId);
        chatMessageRepository.findAllByRoomIdOrderByCreatedAtAsc(roomId).stream()
                .filter(message -> USER_ROLE.equalsIgnoreCase(message.getRole())).reduce((a, b) -> b)
                .ifPresent(message -> {
                    if (message.getProjectContextId() != null && !java.util.Objects.equals(message.getProjectContextId(), room.getProjectId()))
                        throw new ResponseStatusException(HttpStatus.CONFLICT, "이전 프로젝트의 질문입니다. 새 질문으로 전송해 주세요.");
                });
    }

    public void saveUserMessage(
            String roomId,
            String content
    ) {
        transactionTemplate.executeWithoutResult(status -> {
            ChatRoom chatRoom =
                    chatRoomRepository.findForTitleUpdate(roomId)
                            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "채팅방을 찾을 수 없습니다."));

            boolean isFirstUserMessage =
                    !chatMessageRepository.existsByRoomIdAndRole(
                            roomId,
                            USER_ROLE
                    );

            ChatMessage chatMessage =
                    new ChatMessage(
                            chatRoom,
                            USER_ROLE,
                            content
                    );

            chatMessageRepository.save(
                    chatMessage
            );

            if (
                    isFirstUserMessage
                            && "새 채팅".equals(chatRoom.getTitle())
                            && ("LEGACY".equals(chatRoom.getTitleState())
                            || ("ELIGIBLE".equals(chatRoom.getTitleState())
                            && !chatTitleSettingsService.isEnabled()))
            ) {
                chatRoom.changeTitle(
                        createRoomTitle(
                                content
                        )
                );
            }

            chatRoom.touch();
        });
    }

    public void saveAssistantMessage(
            String roomId,
            String content
    ) {
        saveAssistantMessage(
                roomId,
                content,
                null,
                null
        );
    }

    public void saveAssistantMessage(
            String roomId,
            String content,
            String videoResult
    ) {
        saveAssistantMessage(
                roomId,
                content,
                videoResult,
                null
        );
    }

    public void saveAssistantMessage(
            String roomId,
            String content,
            String videoResult,
            String sourceResult
    ) {
        if (
                content == null
                        || content.isBlank()
        ) {
            log.warn(
                    "저장할 AI 응답이 비어 있습니다. roomId={}",
                    roomId
            );

            return;
        }

        transactionTemplate.executeWithoutResult(status -> {
            ChatRoom chatRoom =
                    findRoom(
                            roomId
                    );

            ChatMessage chatMessage =
                    new ChatMessage(
                            chatRoom,
                            ASSISTANT_ROLE,
                            content,
                            videoResult,
                            sourceResult
                    );

            chatMessageRepository.save(
                    chatMessage
            );

            generatedFileService.attachPendingFilesToMessage(
                    roomId,
                    chatMessage.getId()
            );

            chatRoom.touch();
        });
    }

    public void replaceLastAssistantMessage(
            String roomId,
            String content
    ) {
        replaceLastAssistantMessage(
                roomId,
                content,
                null,
                null
        );
    }

    public void replaceLastAssistantMessage(
            String roomId,
            String content,
            String videoResult
    ) {
        replaceLastAssistantMessage(
                roomId,
                content,
                videoResult,
                null
        );
    }

    public void replaceLastAssistantMessage(
            String roomId,
            String content,
            String videoResult,
            String sourceResult
    ) {
        if (
                content == null
                        || content.isBlank()
        ) {
            log.warn(
                    "교체할 AI 응답이 비어 있습니다. roomId={}",
                    roomId
            );

            return;
        }

        transactionTemplate.executeWithoutResult(status -> {
            ChatRoom chatRoom =
                    findRoom(
                            roomId
                    );

            chatMessageRepository
                    .findFirstByRoomIdOrderByCreatedAtDesc(
                            roomId
                    )
                    .filter(message ->
                            ASSISTANT_ROLE.equalsIgnoreCase(
                                    message.getRole()
                            )
                    )
                    .ifPresent(
                            chatMessageRepository::delete
                    );

            ChatMessage newAssistantMessage =
                    new ChatMessage(
                            chatRoom,
                            ASSISTANT_ROLE,
                            content,
                            videoResult,
                            sourceResult
                    );

            chatMessageRepository.save(
                    newAssistantMessage
            );

            generatedFileService.attachPendingFilesToMessage(
                    roomId,
                    newAssistantMessage.getId()
            );

            chatRoom.touch();
        });
    }

    public void saveInterruptedAssistantMessage(
            ChatRequest request,
            String roomId,
            StringBuilder assistantContent,
            AtomicBoolean responseSaved
    ) {
        if (request.isRegenerate()) {
            return;
        }

        if (
                !responseSaved.compareAndSet(
                        false,
                        true
                )
        ) {
            return;
        }

        String content =
                assistantContent.length() > 0
                        ? assistantContent.toString()
                        : "응답이 중단되었습니다.";

        java.util.List<com.agent.aiagent.domain.rag.model.ChatSource> references = new java.util.ArrayList<>();
        if (request.usedProjectRag()) references.addAll(request.getProjectRagSources());
        if (request.usedProjectMemory()) references.addAll(request.getUsedProjectMemories());
        saveAssistantMessage(roomId, content, null, references.isEmpty() ? null : ProjectRagHistory.serialize(references));

        log.info(
                "중단된 AI 응답을 저장했습니다. roomId={}, contentLength={}",
                roomId,
                content.length()
        );
    }

    private ChatRoom findRoom(
            String roomId
    ) {
        return chatRoomRepository
                .findById(
                        roomId
                )
                .orElseThrow(() ->
                        new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "채팅방을 찾을 수 없습니다."
                        )
                );
    }

    private String createRoomTitle(
            String content
    ) {
        String normalizedContent =
                content
                        .replaceAll(
                                "\\s+",
                                " "
                        )
                        .trim();

        if (
                normalizedContent.length()
                        <= 25
        ) {
            return normalizedContent;
        }

        return normalizedContent.substring(
                0,
                25
        ) + "...";
    }
}
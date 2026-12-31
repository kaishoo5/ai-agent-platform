package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;
import com.agent.aiagent.domain.usage.UsageContext;
import com.agent.aiagent.domain.usage.UsageType;
import com.agent.aiagent.domain.file.entity.ChatFile;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.memory.service.AgentMemoryService;
import com.agent.aiagent.domain.rag.model.ChatSource;
import com.agent.aiagent.domain.video.model.VideoResult;
import com.agent.aiagent.provider.chat.ChatModelProvider;
import com.agent.aiagent.provider.chat.ChatModelRequest;
import com.agent.aiagent.provider.chat.ChatModelFailure;
import com.agent.aiagent.domain.usage.BudgetBlockedException;
import org.springframework.beans.factory.annotation.Autowired;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.Disposable;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Component
public class ChatStreamingExecutor {

    private static final long SSE_TIMEOUT = 3_600_000L; // 1시간

    private final ChatModelProvider chatModelProvider;
    private final ChatPersistenceService chatPersistenceService;
    private final AgentMemoryService agentMemoryService;
    private final ChatFileRepository chatFileRepository;
    private final ObjectMapper objectMapper;
    private final ChatAutoTitleService chatAutoTitleService;

    private final com.agent.aiagent.domain.memory.service.ProjectMemoryService projectMemory;

    public ChatStreamingExecutor(ChatModelProvider chatModelProvider, ChatPersistenceService chatPersistenceService,
                                 AgentMemoryService agentMemoryService, ChatFileRepository chatFileRepository,
                                 ObjectMapper objectMapper, ChatAutoTitleService chatAutoTitleService) {
        this(chatModelProvider, chatPersistenceService, agentMemoryService, chatFileRepository, objectMapper, chatAutoTitleService, null);
    }

    @Autowired
    public ChatStreamingExecutor(ChatModelProvider chatModelProvider, ChatPersistenceService chatPersistenceService,
                                 AgentMemoryService agentMemoryService, ChatFileRepository chatFileRepository,
                                 ObjectMapper objectMapper, ChatAutoTitleService chatAutoTitleService,
                                 com.agent.aiagent.domain.memory.service.ProjectMemoryService projectMemory) {
        this.chatModelProvider = chatModelProvider;
        this.chatPersistenceService = chatPersistenceService;
        this.agentMemoryService = agentMemoryService;
        this.chatFileRepository = chatFileRepository;
        this.objectMapper = objectMapper;
        this.chatAutoTitleService = chatAutoTitleService;
        this.projectMemory = projectMemory;
    }

    public SseEmitter createEmitter() {
        return new SseEmitter(
                SSE_TIMEOUT
        );
    }

    public SseEmitter execute(
            ChatRequest request,
            ChatModelRequest chatModelRequest,
            List<VideoResult> videoResults,
            List<ChatSource> sources
    ) {
        SseEmitter emitter =
                createEmitter();

        return execute(
                emitter,
                request,
                chatModelRequest,
                videoResults,
                sources
        );
    }

    public SseEmitter execute(
            SseEmitter emitter,
            ChatRequest request,
            ChatModelRequest chatModelRequest,
            List<VideoResult> videoResults,
            List<ChatSource> sources
    ) {
        String roomId =
                request.getRoomId();

        UsageContext usageContext = UsageContext.current().forRoom(roomId);
        StringBuilder assistantContent =
                new StringBuilder();

        AtomicBoolean completed =
                new AtomicBoolean(false);

        AtomicBoolean terminated =
                new AtomicBoolean(false);

        AtomicBoolean responseSaved =
                new AtomicBoolean(false);
        AtomicBoolean modelCompletedNormally = new AtomicBoolean(false);

        var prepared = com.agent.aiagent.domain.memory.service.ProjectMemoryPrompt.prepare(request, chatModelRequest, sources);
        List<ChatSource> safeSources = prepared.references();

        List<VideoResult> safeVideoResults =
                videoResults == null
                        ? List.of()
                        : List.copyOf(
                        videoResults
                );

        sendSources(
                emitter,
                safeSources,
                terminated
        );

        if (terminated.get()) {
            return emitter;
        }

        sendVideoResults(
                emitter,
                safeVideoResults,
                terminated
        );

        if (terminated.get()) {
            return emitter;
        }

        if (request.getToolRoutingPolicy() != null) request.getToolRoutingPolicy().modelCalled();
        Disposable disposable = chatModelProvider
                .chat(
                        prepared.request()
                )
                .subscribe(
                        response -> {
                            if (terminated.get()) {
                                return;
                            }

                            if (response.done()) {
                                if (response.completedNormally()) {
                                    modelCompletedNormally.set(true);
                                } else {
                                    request.suppressAutoTitle();
                                }
                            }
                            if (response.hasToolCalls()) {
                                request.suppressAutoTitle();
                            }

                            String chunk =
                                    response.content();

                            if (
                                    chunk == null
                                            || chunk.isEmpty()
                            ) {
                                return;
                            }

                            assistantContent.append(
                                    chunk
                            );

                            try {
                                emitter.send(
                                        SseEmitter.event()
                                                .name("message")
                                                .data(
                                                        objectMapper.writeValueAsString(
                                                                chunk
                                                        )
                                                )
                                );
                            } catch (
                                    AsyncRequestNotUsableException
                                    | IllegalStateException exception
                            ) {
                                if (
                                        terminated.compareAndSet(
                                                false,
                                                true
                                        )
                                ) {
                                    saveInterruptedResponse(
                                            request,
                                            roomId,
                                            assistantContent,
                                            responseSaved
                                    );
                                }

                                log.info(
                                        "클라이언트 SSE 연결이 이미 종료되었습니다. roomId={}",
                                        roomId
                                );
                            } catch (IOException exception) {
                                if (
                                        terminated.compareAndSet(
                                                false,
                                                true
                                        )
                                ) {
                                    saveInterruptedResponse(
                                            request,
                                            roomId,
                                            assistantContent,
                                            responseSaved
                                    );
                                }

                                log.info(
                                        "SSE 응답 전송 중 연결이 종료되었습니다. roomId={}",
                                        roomId
                                );
                            } catch (Exception exception) {
                                if (
                                        terminated.compareAndSet(
                                                false,
                                                true
                                        )
                                ) {
                                    log.error(
                                            "AI 응답 전송 중 오류가 발생했습니다. roomId={} type={}",
                                            roomId,
                                            exception.getClass().getSimpleName()
                                    );

                                    try {
                                        emitter.completeWithError(
                                                exception
                                        );
                                    } catch (IllegalStateException ignored) {
                                        // 이미 완료된 emitter
                                    }
                                }
                            }
                        },
                        error -> {
                            if (
                                    terminated.get()
                                            || !completed.compareAndSet(
                                            false,
                                            true
                                    )
                            ) {
                                return;
                            }

                            if (error instanceof ChatModelFailure failure) {
                                terminated.set(true);
                                request.suppressAutoTitle();
                                try {
                                    emitter.send(SseEmitter.event().name(failure instanceof BudgetBlockedException ? "budget_blocked" : "model_error")
                                            .data(objectMapper.writeValueAsString(failure.getMessage())));
                                    emitter.complete();
                                } catch (Exception disconnected) {
                                    emitter.completeWithError(disconnected);
                                }
                                return;
                            }

                            log.error(
                                    "AI 스트리밍 호출 중 오류가 발생했습니다. roomId={} type={}",
                                    roomId,
                                    error.getClass().getSimpleName()
                            );

                            terminated.set(
                                    true
                            );

                            try {
                                emitter.completeWithError(
                                        error
                                );
                            } catch (IllegalStateException ignored) {
                                // 이미 완료된 emitter
                            }
                        },
                        () -> {
                            if (
                                    terminated.get()
                                            || !completed.compareAndSet(
                                            false,
                                            true
                                    )
                            ) {
                                return;
                            }

                            try {
                                if (
                                        responseSaved.compareAndSet(
                                                false,
                                                true
                                        )
                                ) {
                                    String videoResultJson =
                                            safeVideoResults.isEmpty()
                                                    ? null
                                                    : objectMapper.writeValueAsString(
                                                    safeVideoResults
                                            );

                                    String sourceResultJson =
                                            safeSources.isEmpty()
                                                    ? null
                                                    : objectMapper.writeValueAsString(
                                                    safeSources
                                            );

                                    if (request.isRegenerate()) {
                                        chatPersistenceService
                                                .replaceLastAssistantMessage(
                                                        roomId,
                                                        assistantContent.toString(),
                                                        videoResultJson,
                                                        sourceResultJson
                                                );
                                    } else {
                                        chatPersistenceService
                                                .saveAssistantMessage(
                                                        roomId,
                                                        assistantContent.toString(),
                                                        videoResultJson,
                                                        sourceResultJson
                                                );
                                    }

                                    try (var ignored = usageContext.open()) {
                                        refreshAgentMemory(request, assistantContent.toString(), modelCompletedNormally.get() && !terminated.get());
                                    }
                                }

                                if (!modelCompletedNormally.get() || terminated.get()) {
                                    request.suppressAutoTitle();
                                }
                                String answer = assistantContent.toString();
                                boolean titleEligible = ChatAutoTitleService.eligibleResponse(request, answer);
                                emitter.send(
                                        SseEmitter.event()
                                                .name("done")
                                                .data(titleEligible ? "title" : "")
                                );

                                emitter.complete();
                                if (titleEligible) {
                                    try (var ignored = usageContext.open()) {
                                        chatAutoTitleService.afterReply(request, answer);
                                    }
                                }
                            } catch (
                                    AsyncRequestNotUsableException
                                    | IllegalStateException exception
                            ) {
                                terminated.set(
                                        true
                                );

                                log.info(
                                        "완료 응답 전송 전에 SSE 연결이 이미 종료되었습니다. roomId={}",
                                        roomId
                                );
                            } catch (IOException exception) {
                                terminated.set(
                                        true
                                );

                                log.info(
                                        "완료 응답 전송 중 연결이 종료되었습니다. roomId={}",
                                        roomId
                                );
                            } catch (Exception exception) {
                                terminated.set(
                                        true
                                );

                                log.error(
                                        "AI 응답 저장 또는 SSE 완료 처리 중 오류가 발생했습니다. roomId={} type={}",
                                        roomId,
                                        exception.getClass().getSimpleName()
                                );

                                try {
                                    emitter.completeWithError(
                                            exception
                                    );
                                } catch (IllegalStateException ignored) {
                                    // 이미 완료된 emitter
                                }
                            }
                        }
                );

        configureEmitterCallbacks(
                emitter,
                disposable,
                request,
                roomId,
                assistantContent,
                completed,
                terminated,
                responseSaved
        );

        return emitter;
    }

    public SseEmitter executeCompletedResponse(
            SseEmitter emitter,
            ChatRequest request,
            String content,
            List<VideoResult> videoResults,
            List<ChatSource> sources
    ) {
        String roomId =
                request.getRoomId();

        AtomicBoolean terminated =
                new AtomicBoolean(false);

        List<ChatSource> safeSources =
                sources == null
                        ? List.of()
                        : List.copyOf(
                        sources
                );

        List<VideoResult> safeVideoResults =
                videoResults == null
                        ? List.of()
                        : List.copyOf(
                        videoResults
                );

        String safeContent =
                content == null
                        ? ""
                        : content;

        String videoResultJson;
        String sourceResultJson;

        try {
            videoResultJson =
                    safeVideoResults.isEmpty()
                            ? null
                            : objectMapper.writeValueAsString(
                            safeVideoResults
                    );

            sourceResultJson =
                    safeSources.isEmpty()
                            ? null
                            : objectMapper.writeValueAsString(
                            safeSources
                    );

            if (request.isRegenerate()) {
                chatPersistenceService
                        .replaceLastAssistantMessage(
                                roomId,
                                safeContent,
                                videoResultJson,
                                sourceResultJson
                        );
            } else {
                chatPersistenceService
                        .saveAssistantMessage(
                                roomId,
                                safeContent,
                                videoResultJson,
                                sourceResultJson
                        );
            }

            refreshAgentMemory(
                    request,
                    safeContent, !request.isAutoTitleSuppressed()
            );

            log.debug(
                    "완료된 AI 응답 저장 완료. roomId={}, contentLength={}, videoCount={}",
                    roomId,
                    safeContent.length(),
                    safeVideoResults.size()
            );
        } catch (Exception exception) {
            log.error(
                    "완료된 AI 응답 저장 중 오류가 발생했습니다. roomId={} type={}",
                    roomId,
                    exception.getClass().getSimpleName()
            );

            try {
                emitter.completeWithError(
                        exception
                );
            } catch (Exception ignored) {
                // 이미 종료된 SSE일 수 있으므로 무시
            }

            return emitter;
        }

        sendSources(
                emitter,
                safeSources,
                terminated
        );

        if (terminated.get()) {
            return emitter;
        }

        sendVideoResults(
                emitter,
                safeVideoResults,
                terminated
        );

        if (terminated.get()) {
            return emitter;
        }

        try {
            if (!safeContent.isEmpty()) {
                emitter.send(
                        SseEmitter.event()
                                .name("message")
                                .data(
                                        objectMapper.writeValueAsString(
                                                safeContent
                                        )
                                )
                );
            }

            boolean titleEligible = ChatAutoTitleService.eligibleResponse(request, safeContent);
            emitter.send(
                    SseEmitter.event()
                            .name("done")
                            .data(titleEligible ? "title" : "")
            );

            emitter.complete();
            if (titleEligible) {
                chatAutoTitleService.afterReply(request, safeContent);
            }

            log.debug(
                    "완료된 AI 응답 SSE 전송 완료. roomId={}, contentLength={}, videoCount={}",
                    roomId,
                    safeContent.length(),
                    safeVideoResults.size()
            );
        } catch (
                AsyncRequestNotUsableException
                | IllegalStateException exception
        ) {
            terminated.set(
                    true
            );

            log.info(
                    "완료된 AI 응답은 저장되었지만 SSE 연결이 이미 종료되었습니다. roomId={}",
                    roomId
            );
        } catch (IOException exception) {
            terminated.set(
                    true
            );

            log.info(
                    "완료된 AI 응답은 저장되었지만 SSE 전송 중 연결이 종료되었습니다. roomId={}",
                    roomId
            );
        } catch (Exception exception) {
            terminated.set(
                    true
            );

            log.warn(
                    "완료된 AI 응답은 저장되었지만 SSE 처리 중 오류가 발생했습니다. roomId={} type={}",
                    roomId,
                    exception.getClass().getSimpleName()
            );
        }

        return emitter;
    }

    private void sendSources(
            SseEmitter emitter,
            List<ChatSource> sources,
            AtomicBoolean terminated
    ) {
        if (
                sources == null
                        || sources.isEmpty()
                        || terminated.get()
        ) {
            return;
        }

        try {
            emitter.send(
                    SseEmitter.event()
                            .name("source_result")
                            .data(
                                    objectMapper.writeValueAsString(
                                            sources
                                    )
                            )
            );

            log.info(
                    "RAG 출처 SSE 전송 완료. sourceCount={}",
                    sources.size()
            );
        } catch (
                AsyncRequestNotUsableException
                | IllegalStateException exception
        ) {
            terminated.set(
                    true
            );

            log.info(
                    "RAG 출처 전송 전에 SSE 연결이 이미 종료되었습니다."
            );
        } catch (IOException exception) {
            terminated.set(
                    true
            );

            log.info(
                    "RAG 출처 SSE 전송 중 연결이 종료되었습니다."
            );
        } catch (Exception exception) {
            terminated.set(
                    true
            );

            log.error(
                    "RAG 출처 SSE 전송 중 오류가 발생했습니다. type={}",
                    exception.getClass().getSimpleName()
            );

            try {
                emitter.completeWithError(
                        exception
                );
            } catch (IllegalStateException ignored) {
                // 이미 완료된 emitter
            }
        }
    }

    private void sendVideoResults(
            SseEmitter emitter,
            List<VideoResult> videoResults,
            AtomicBoolean terminated
    ) {
        if (
                videoResults == null
                        || videoResults.isEmpty()
                        || terminated.get()
        ) {
            return;
        }

        try {
            emitter.send(
                    SseEmitter.event()
                            .name("video_result")
                            .data(
                                    objectMapper.writeValueAsString(
                                            videoResults
                                    )
                            )
            );

            log.info(
                    "영상 결과 SSE 전송 완료. videoCount={}",
                    videoResults.size()
            );
        } catch (
                AsyncRequestNotUsableException
                | IllegalStateException exception
        ) {
            terminated.set(
                    true
            );

            log.info(
                    "영상 결과 전송 전에 SSE 연결이 이미 종료되었습니다. videoCount={}",
                    videoResults.size()
            );
        } catch (IOException exception) {
            terminated.set(
                    true
            );

            log.info(
                    "영상 결과 SSE 전송 중 연결이 종료되었습니다. videoCount={}",
                    videoResults.size()
            );
        } catch (Exception exception) {
            terminated.set(
                    true
            );

            log.error(
                    "영상 결과 SSE 전송 중 오류가 발생했습니다. videoCount={} type={}",
                    videoResults.size(),
                    exception.getClass().getSimpleName()
            );

            try {
                emitter.completeWithError(
                        exception
                );
            } catch (IllegalStateException ignored) {
                // 이미 완료된 emitter
            }
        }
    }

    private void configureEmitterCallbacks(
            SseEmitter emitter,
            Disposable disposable,
            ChatRequest request,
            String roomId,
            StringBuilder assistantContent,
            AtomicBoolean completed,
            AtomicBoolean terminated,
            AtomicBoolean responseSaved
    ) {
        emitter.onCompletion(() -> {
            if (
                    !completed.get()
                            && terminated.compareAndSet(
                            false,
                            true
                    )
            ) {
                saveInterruptedResponse(
                        request,
                        roomId,
                        assistantContent,
                        responseSaved
                );
            }

            dispose(
                    disposable
            );
        });

        emitter.onTimeout(() -> {
            if (
                    terminated.compareAndSet(
                            false,
                            true
                    )
            ) {
                saveInterruptedResponse(
                        request,
                        roomId,
                        assistantContent,
                        responseSaved
                );
            }

            completed.compareAndSet(
                    false,
                    true
            );

            log.warn(
                    "SSE 스트리밍 요청 시간이 초과되었습니다. roomId={}",
                    roomId
            );

            dispose(
                    disposable
            );

            try {
                emitter.complete();
            } catch (IllegalStateException ignored) {
                // 이미 완료된 emitter
            }
        });

        emitter.onError(error -> {
            if (
                    terminated.compareAndSet(
                            false,
                            true
                    )
            ) {
                saveInterruptedResponse(
                        request,
                        roomId,
                        assistantContent,
                        responseSaved
                );
            }

            dispose(
                    disposable
            );

            if (
                    error instanceof AsyncRequestNotUsableException
                            || error instanceof IOException
            ) {
                log.info(
                        "클라이언트 연결 종료로 SSE 오류가 발생했습니다. roomId={}",
                        roomId
                );

                return;
            }

            log.error(
                    "SSE 스트리밍 오류가 발생했습니다. roomId={} type={}",
                    roomId,
                    error.getClass().getSimpleName()
            );
        });
    }

    private void saveInterruptedResponse(
            ChatRequest request,
            String roomId,
            StringBuilder assistantContent,
            AtomicBoolean responseSaved
    ) {
        chatPersistenceService.saveInterruptedAssistantMessage(
                request,
                roomId,
                assistantContent,
                responseSaved
        );
    }

    private void dispose(
            Disposable disposable
    ) {
        if (!disposable.isDisposed()) {
            disposable.dispose();
        }
    }

    private void refreshAgentMemory(
            ChatRequest request,
            String assistantContent,
            boolean normal
    ) {
        String roomId =
                request.getRoomId();

        if (request.isMemoryExtractionSuppressed() || request.usedProjectRag() || request.usedProjectMemory()) return;
        if (hasZipAttachment(request)) {
            log.info(
                    "ZIP 프로젝트 분석 요청이므로 Agent Memory 갱신을 생략합니다. roomId={}",
                    roomId
            );
            return;
        }

        String userContent =
                request.getMessages()
                        .stream()
                        .filter(message ->
                                "user".equalsIgnoreCase(
                                        message.getRole()
                                )
                        )
                        .reduce((first, second) -> second)
                        .map(message ->
                                message.getContent()
                        )
                        .orElse(null);

        UsageContext context = UsageContext.current().forRoom(roomId).withType(UsageType.MEMORY);
        if (request.getProjectMemorySnapshot() != null || request.getRagProjectId() != null) {
            var snapshot = request.getProjectMemorySnapshot();
            if (projectMemory != null && snapshot != null && snapshot.automatic() && snapshot.enabled() && normal
                    && !request.isRegenerate() && !request.isMemoryExtractionSuppressed()
                    && (request.getFileIds() == null || request.getFileIds().isEmpty())) {
                Thread.startVirtualThread(context.wrap(() -> projectMemory.autoExtract(snapshot, userContent, assistantContent, request.getPersistedUserMessageId())));
            }
            return; // never extract a project conversation into global Memory
        }
        Thread.startVirtualThread(context.wrap(() ->
                agentMemoryService.refreshFromConversation(roomId, userContent, assistantContent)
        ));
    }
    private boolean hasZipAttachment(
            ChatRequest request
    ) {
        if (request == null) {
            return false;
        }

        List<String> fileIds =
                request.getFileIds();

        if (
                fileIds != null
                        && !fileIds.isEmpty()
        ) {
            List<ChatFile> requestFiles =
                    chatFileRepository.findAllById(
                            fileIds
                    );

            boolean requestHasZip =
                    requestFiles.stream()
                            .anyMatch(file ->
                                    "zip".equalsIgnoreCase(
                                            file.getExtension()
                                    )
                            );

            if (requestHasZip) {
                return true;
            }
        }

        String roomId =
                request.getRoomId();

        if (
                roomId == null
                        || roomId.isBlank()
        ) {
            return false;
        }

        /*
         * Tool Calling 단계에서는 documentFileIds가 별도로 전달되므로
         * 최종 응답 저장 시점의 ChatRequest.fileIds가 비어 있을 수 있다.
         * 이 경우 현재 room에 연결된 파일까지 확인해 ZIP 프로젝트 분석인지 판별한다.
         */
        return chatFileRepository
                .findAllByRoomIdOrderByCreatedAtAsc(
                        roomId
                )
                .stream()
                .anyMatch(file ->
                        "zip".equalsIgnoreCase(
                                file.getExtension()
                        )
                );
    }
}

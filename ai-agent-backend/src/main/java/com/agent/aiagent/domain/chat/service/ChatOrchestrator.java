package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;
import com.agent.aiagent.domain.usage.UsageContext;
import com.agent.aiagent.domain.chat.model.ChatExecutionContext;
import com.agent.aiagent.domain.tool.service.ToolCallingExecutor;
import com.agent.aiagent.settings.service.ChatPersonaService;
import com.agent.aiagent.provider.chat.ChatModelFailure;
import com.agent.aiagent.domain.usage.BudgetBlockedException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.ObjectMapper;

import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Service
public class ChatOrchestrator {

    private static final String USER_ROLE = "user";

    private final ConversationSummaryService conversationSummaryService;
    private final ChatPersistenceService chatPersistenceService;
    private final ChatModelRequestFactory chatModelRequestFactory;
    private final ToolCallingExecutor toolCallingExecutor;
    private final ChatStreamingExecutor chatStreamingExecutor;
    private final ObjectMapper objectMapper;
    private final Executor chatExecutor;
    private final ChatPersonaService chatPersonaService;
    private final com.agent.aiagent.domain.memory.service.ProjectMemoryService projectMemory;

    public ChatOrchestrator(
            ConversationSummaryService conversationSummaryService,
            ChatPersistenceService chatPersistenceService,
            ChatModelRequestFactory chatModelRequestFactory,
            ToolCallingExecutor toolCallingExecutor,
            ChatStreamingExecutor chatStreamingExecutor,
            ObjectMapper objectMapper,
            @Qualifier("chatExecutor") Executor chatExecutor,
            ChatPersonaService chatPersonaService
    ) {
        this(conversationSummaryService, chatPersistenceService, chatModelRequestFactory, toolCallingExecutor,
                chatStreamingExecutor, objectMapper, chatExecutor, chatPersonaService, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public ChatOrchestrator(
            ConversationSummaryService conversationSummaryService,
            ChatPersistenceService chatPersistenceService,
            ChatModelRequestFactory chatModelRequestFactory,
            ToolCallingExecutor toolCallingExecutor,
            ChatStreamingExecutor chatStreamingExecutor,
            ObjectMapper objectMapper,
            @Qualifier("chatExecutor") Executor chatExecutor,
            ChatPersonaService chatPersonaService,
            com.agent.aiagent.domain.memory.service.ProjectMemoryService projectMemory
    ) {
        this.conversationSummaryService =
                conversationSummaryService;

        this.chatPersistenceService =
                chatPersistenceService;

        this.chatModelRequestFactory =
                chatModelRequestFactory;

        this.toolCallingExecutor =
                toolCallingExecutor;

        this.chatStreamingExecutor =
                chatStreamingExecutor;

        this.objectMapper =
                objectMapper;

        this.chatExecutor =
                chatExecutor;
        this.chatPersonaService = chatPersonaService;
        this.projectMemory = projectMemory;
    }

    public SseEmitter stream(
            ChatRequest request
    ) {
        long requestStarted = System.nanoTime();
        ChatPersonaService.Lease lease = chatPersonaService.begin(request.getRoomId());
        request.setProjectRagSnapshot(lease.projectId(), lease.projectRagEnabled(), lease.projectRagConsent());
        request.setProjectMemorySnapshot(lease.projectMemory());
        SseEmitter emitter;
        try {
            emitter = chatStreamingExecutor.createEmitter();
        } catch (RuntimeException exception) {
            lease.close();
            throw exception;
        }

        SseHeartbeat heartbeat =
                SseHeartbeat.start(emitter, request.getRoomId());

        Runnable cleanup = () -> {
            heartbeat.stop();
            if (request.getToolRoutingPolicy() != null) request.getToolRoutingPolicy().logCompletion(request, requestStarted);
            lease.close();
        };
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(error -> cleanup.run());

        try {
            chatExecutor.execute(UsageContext.root(request.getRoomId()).wrap(() -> execute(emitter, request, lease)));
        } catch (RuntimeException exception) {
            cleanup.run();
            throw exception;
        }

        return emitter;
    }

    private void execute(
            SseEmitter emitter,
            ChatRequest request,
            ChatPersonaService.Lease lease
    ) {
        String roomId =
                request.getRoomId();

        AtomicBoolean progressTerminated =
                new AtomicBoolean(false);

        AgentProgressReporter progressReporter =
                new AgentProgressReporter(
                        emitter,
                        objectMapper,
                        progressTerminated
                );

        try {
            progressReporter.running(
                    "request_prepare",
                    "요청 준비 중..."
            );

            String userContent =
                    getLastUserMessageContent(
                            request
                    );

            if (!request.isRegenerate()) {
                request.recordPersistedUserMessage(chatPersistenceService.saveUserMessage(roomId, userContent));
            }

            if (request.getProjectMemorySnapshot() != null && com.agent.aiagent.domain.memory.service.ProjectMemoryIntent.explicitSave(userContent)) {
                toolCallingExecutor.executeProjectMemorySave(emitter, request, userContent);
                return;
            }
            com.agent.aiagent.domain.memory.service.MemoryQueryCache.clear();
            conversationSummaryService.refreshSummaryIfNeeded(
                    roomId,
                    request.isRegenerate()
            );

            ChatExecutionContext executionContext =
                    chatModelRequestFactory.createContext(
                            request,
                            progressReporter
                    );

            var routing = request.getToolRoutingPolicy();
            if (projectMemory != null && request.getProjectMemorySnapshot() != null
                    && (routing == null || !routing.memoryOnly() || routing.projectRecall(lease.projectId()))
                    && (executionContext.videoRequestPolicy() == null ||
                        (executionContext.videoRequestPolicy().preferredTool() == null && !executionContext.videoRequestPolicy().needsSource()))) {
                request.selectProjectMemories(projectMemory.select(request.getProjectMemorySnapshot(),
                        routing != null && routing.memoryLookup() ? routing.memoryQuery() : userContent,
                        lease.modelId(executionContext.modelRequest().modelType())));
            }
            com.agent.aiagent.domain.memory.service.MemoryQueryCache.clear();
            var modelRequest = executionContext.modelRequest().withProjectInstructions(lease.projectInstructions())
                    .withPersonaInstructions(lease.instructions())
                    .withSelectedModelId(lease.modelId(executionContext.modelRequest().modelType()));
            if (routing != null && routing.memoryOnly() && routing.projectRecall(lease.projectId())) {
                // Project recall never grants search capabilities. Missing project Memory alone
                // does not mean the existing, already-authorized context contains no evidence.
                routing.setAllowed(java.util.Set.of());
                modelRequest = modelRequest.withMessagesAndTools(modelRequest.messages(), java.util.List.of());
                if (lease.projectId() == null || !request.hasProjectMemorySelection()) {
                    request.suppressMemoryExtraction();
                    if (lease.projectId() == null
                            || !com.agent.aiagent.domain.memory.service.ProjectMemoryPrompt.hasOtherAllowedContext(modelRequest)) {
                        returnCompletedMemoryNotice(emitter, request, lease.projectId());
                        return;
                    }
                }
            }

            progressReporter.completed(
                    "request_prepare",
                    "요청 준비 완료"
            );

            log.info(
                    "채팅 실행 컨텍스트 생성 완료. roomId={}, sourceCount={}, documentFileIds={}",
                    roomId,
                    executionContext.sources().size(),
                    executionContext.documentFileIds()
            );

            toolCallingExecutor.execute(
                    emitter,
                    request,
                    modelRequest,
                    executionContext.sources(),
                    executionContext.documentFileIds(),
                    progressReporter,
                    executionContext.videoRequestPolicy()
            );
        } catch (Exception exception) {
            lease.close();
            if (exception instanceof ChatModelFailure failure) {
                try {
                    emitter.send(SseEmitter.event().name(failure instanceof BudgetBlockedException ? "budget_blocked" : "model_error")
                            .data(objectMapper.writeValueAsString(failure.getMessage())));
                    emitter.complete();
                } catch (Exception disconnected) {
                    emitter.completeWithError(disconnected);
                }
                return;
            }
            log.error("채팅 실행 중 오류가 발생했습니다. roomId={}, type={}", roomId, exception.getClass().getSimpleName());

            try {
                emitter.completeWithError(
                        exception
                );
            } catch (Exception completeException) {
                log.debug(
                        "SSE 오류 종료 처리 중 예외가 발생했습니다. roomId={}",
                        roomId,
                        completeException
                );
            }
        } finally {
            com.agent.aiagent.domain.memory.service.MemoryQueryCache.clear();
        }
    }

    private void returnCompletedMemoryNotice(SseEmitter emitter, ChatRequest request, String projectId) {
        chatStreamingExecutor.executeCompletedResponse(emitter, request,
                projectId == null
                        ? "현재 채팅방은 프로젝트에 소속되어 있지 않아 프로젝트 기억을 확인할 수 없습니다."
                        : "현재 프로젝트에서 질문과 관련된 기억을 확인할 수 없습니다. 기억 설정과 외부 전송 동의를 확인하거나 내용을 등록해 주세요.",
                java.util.List.of(), java.util.List.of());
    }

    private String getLastUserMessageContent(
            ChatRequest request
    ) {
        return request.getMessages()
                .stream()
                .filter(message ->
                        USER_ROLE.equalsIgnoreCase(
                                message.getRole()
                        )
                )
                .reduce((first, second) -> second)
                .map(message ->
                        message.getContent()
                )
                .filter(content ->
                        !content.isBlank()
                )
                .orElseThrow(() ->
                        new ResponseStatusException(
                                HttpStatus.BAD_REQUEST,
                                "사용자 메시지가 없습니다."
                        )
                );
    }
}
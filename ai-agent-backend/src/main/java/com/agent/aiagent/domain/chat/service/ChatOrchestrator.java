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
    }

    public SseEmitter stream(
            ChatRequest request
    ) {
        ChatPersonaService.Lease lease = chatPersonaService.begin(request.getRoomId());
        request.setProjectRagSnapshot(lease.projectId(), lease.projectRagEnabled(), lease.projectRagConsent());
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
                chatPersistenceService.saveUserMessage(
                        roomId,
                        userContent
                );
            }

            conversationSummaryService.refreshSummaryIfNeeded(
                    roomId,
                    request.isRegenerate()
            );

            ChatExecutionContext executionContext =
                    chatModelRequestFactory.createContext(
                            request,
                            progressReporter
                    );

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
                    executionContext.modelRequest().withProjectInstructions(lease.projectInstructions())
                            .withPersonaInstructions(lease.instructions())
                            .withSelectedModelId(lease.modelId(executionContext.modelRequest().modelType())),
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
            log.error(
                    "채팅 실행 중 오류가 발생했습니다. roomId={}",
                    roomId,
                    exception
            );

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
        }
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
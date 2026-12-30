package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;
import com.agent.aiagent.domain.chat.dto.ChatMessageRequest;
import com.agent.aiagent.domain.chat.service.ChatStreamingExecutor;
import com.agent.aiagent.domain.tool.model.ToolExecutionContext;
import com.agent.aiagent.domain.tool.model.ToolResult;
import com.agent.aiagent.domain.video.repository.VideoEditProjectRepository;
import com.agent.aiagent.domain.video.repository.VideoEditVersionRepository;
import com.agent.aiagent.domain.video.service.VideoSummaryFileService;
import com.agent.aiagent.provider.chat.ChatModelProvider;
import com.agent.aiagent.provider.chat.ChatModelRequest;
import com.agent.aiagent.provider.chat.ChatModelRequestBuilder;
import com.agent.aiagent.provider.chat.ChatModelResponse;
import com.agent.aiagent.provider.chat.ChatModelTool;
import com.agent.aiagent.provider.chat.ChatModelToolCall;
import com.agent.aiagent.provider.chat.ChatModelType;
import com.agent.aiagent.settings.service.ModelSettingsService;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class VideoPresetToolCallingExecutorTest {

    private static final String PRESET_LOOKUP = "video_style_preset_lookup";
    private static final String SHORTS_GENERATE = "video_shorts_generate";

    private final ChatModelProvider provider = mock(ChatModelProvider.class);
    private final ToolCallProcessor processor = mock(ToolCallProcessor.class);
    private final ChatStreamingExecutor streaming = mock(ChatStreamingExecutor.class);
    private final ToolCallingExecutor executor = new ToolCallingExecutor(
            provider,
            processor,
            mock(ChatModelRequestBuilder.class),
            streaming,
            mock(VideoSummaryFileService.class),
            mock(ModelSettingsService.class),
            mock(VideoEditProjectRepository.class),
            mock(VideoEditVersionRepository.class)
    );
    private final SseEmitter emitter = new SseEmitter();
    private final ChatRequest request = mock(ChatRequest.class);

    @Test
    void 프리셋_조회_성공과_실패는_실제_결과를_그대로_반환한다() {

        ChatModelToolCall call = new ChatModelToolCall(PRESET_LOOKUP, Map.of("presetName", "Drama"));
        ChatModelRequest modelRequest = modelRequest(PRESET_LOOKUP);

        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("", true, List.of(call)));
        when(processor.execute(eq(List.of(call)), any(ToolExecutionContext.class)))
                .thenReturn(List.of(ToolResult.success("Drama: 제목 Y 123")))
                .thenReturn(List.of(ToolResult.failure("프리셋 없음: 사용 가능한 이름 Drama")));

        executor.execute(emitter, request, modelRequest, List.of(), List.of(), null);
        executor.execute(emitter, request, modelRequest, List.of(), List.of(), null);

        verify(streaming).executeCompletedResponse(
                same(emitter), same(request), eq("Drama: 제목 Y 123"), eq(List.of()), eq(List.of())
        );
        verify(streaming).executeCompletedResponse(
                same(emitter), same(request), eq("프리셋 없음: 사용 가능한 이름 Drama"), eq(List.of()), eq(List.of())
        );
        verify(provider, times(2)).chatOnce(any());
        verify(processor, times(2)).execute(eq(List.of(call)), any(ToolExecutionContext.class));
        verifyNoMoreInteractions(provider, processor, streaming);
    }

    @Test
    void 조회_도구를_호출하지_않거나_생성_도구를_호출하면_실행하지_않는다() {

        ChatModelRequest modelRequest = modelRequest(PRESET_LOOKUP);

        when(provider.chatOnce(any()))
                .thenReturn(new ChatModelResponse("임의로 생성한 프리셋", true, List.of()))
                .thenReturn(new ChatModelResponse("", true,
                        List.of(new ChatModelToolCall(SHORTS_GENERATE, Map.of()))));

        executor.execute(emitter, request, modelRequest, List.of(), List.of(), null);
        executor.execute(emitter, request, modelRequest, List.of(), List.of(), null);

        verify(streaming, times(2)).executeCompletedResponse(
                same(emitter), same(request), eq("프리셋 조회 도구를 호출하지 못했습니다. 다시 조회해 주세요."),
                eq(List.of()), eq(List.of())
        );
        verify(provider, times(2)).chatOnce(any());
        verifyNoInteractions(processor);
        verifyNoMoreInteractions(provider, streaming);
    }

    @Test
    void 프리셋_생성_실패_시_모델에_추가_실행_기회를_주지_않는다() {

        ChatMessageRequest message = new ChatMessageRequest();
        message.setRole("user");
        message.setContent("missing 프리셋으로 쇼츠 만들어줘");
        when(request.getMessages()).thenReturn(List.of(message));

        ChatModelToolCall call = new ChatModelToolCall(SHORTS_GENERATE, Map.of("presetName", "missing"));
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("", true, List.of(call)));
        when(processor.execute(eq(List.of(call)), any(ToolExecutionContext.class)))
                .thenReturn(List.of(ToolResult.failure("프리셋 없음: 사용 가능한 이름 Drama")));

        executor.execute(emitter, request, modelRequest(SHORTS_GENERATE), List.of(), List.of(), null);

        verify(streaming).executeCompletedResponse(
                same(emitter), same(request), eq("영상 생성에 실패했습니다. 프리셋 없음: 사용 가능한 이름 Drama"),
                eq(List.of()), eq(List.of())
        );
        verify(provider).chatOnce(any());
        verify(processor).execute(eq(List.of(call)), any(ToolExecutionContext.class));
        verifyNoMoreInteractions(provider, processor, streaming);
    }

    @Test
    void 프리셋_생성_요청에_이름이_누락되거나_다른_이름이_전달되면_중단한다() {

        ChatMessageRequest message = new ChatMessageRequest();
        message.setRole("user");
        message.setContent("Drama 프리셋으로 쇼츠 만들어줘");
        when(request.getMessages()).thenReturn(List.of(message));
        when(provider.chatOnce(any()))
                .thenReturn(new ChatModelResponse("생성했습니다", true, List.of()))
                .thenReturn(new ChatModelResponse("", true,
                        List.of(new ChatModelToolCall(SHORTS_GENERATE, Map.of()))))
                .thenReturn(new ChatModelResponse("", true,
                        List.of(new ChatModelToolCall(SHORTS_GENERATE, Map.of("presetName", "Other")))));

        for (int index = 0; index < 3; index++) {
            executor.execute(emitter, request, modelRequest(SHORTS_GENERATE), List.of(), List.of(), null);
        }

        verify(streaming, times(3)).executeCompletedResponse(
                same(emitter), same(request),
                eq("지정한 프리셋 또는 변경할 폰트 이름을 확인하지 못했습니다. 정확한 이름을 지정해 다시 요청해 주세요."),
                eq(List.of()), eq(List.of())
        );
        verify(provider, times(3)).chatOnce(any());
        verifyNoInteractions(processor);
        verifyNoMoreInteractions(provider, streaming);
    }

    @Test
    void 이름이_없는_명시적_폰트_변경은_프리셋값으로_자동_생성하지_않는다() {

        ChatMessageRequest message = new ChatMessageRequest();
        message.setRole("user");
        message.setContent("예능 프리셋 적용하고 제목 폰트만 변경해서 만들어줘");
        when(request.getMessages()).thenReturn(List.of(message));
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("", true,
                List.of(new ChatModelToolCall(SHORTS_GENERATE, Map.of("presetName", "예능")))));

        executor.execute(emitter, request, modelRequest(SHORTS_GENERATE), List.of(), List.of(), null);

        verify(streaming).executeCompletedResponse(
                same(emitter), same(request),
                eq("지정한 프리셋 또는 변경할 폰트 이름을 확인하지 못했습니다. 정확한 이름을 지정해 다시 요청해 주세요."),
                eq(List.of()), eq(List.of())
        );
        verifyNoInteractions(processor);
    }

    @Test
    void 기본_설정_생성_요청에_모델이_임의로_프리셋을_추가하면_실행하지_않는다() {

        ChatMessageRequest message = new ChatMessageRequest();
        message.setRole("user");
        message.setContent("기본 설정으로 쇼츠 만들어줘");
        when(request.getMessages()).thenReturn(List.of(message));
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("", true,
                List.of(new ChatModelToolCall(SHORTS_GENERATE, Map.of("presetName", "예능")))));

        executor.execute(emitter, request, modelRequest(SHORTS_GENERATE), List.of(), List.of(), null);

        verify(streaming).executeCompletedResponse(
                same(emitter), same(request),
                eq("지정한 프리셋 또는 변경할 폰트 이름을 확인하지 못했습니다. 정확한 이름을 지정해 다시 요청해 주세요."),
                eq(List.of()), eq(List.of())
        );
        verifyNoInteractions(processor);
    }

    private ChatModelRequest modelRequest(String toolName) {

        return new ChatModelRequest(ChatModelType.TEXT, List.of(),
                List.of(new ChatModelTool(toolName, "", Map.of())));
    }
}

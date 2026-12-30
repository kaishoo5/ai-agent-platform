package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;
import com.agent.aiagent.domain.chat.dto.ChatMessageRequest;
import com.agent.aiagent.domain.chat.service.ChatStreamingExecutor;
import com.agent.aiagent.domain.tool.model.ToolExecutionContext;
import com.agent.aiagent.domain.tool.model.ToolResult;
import com.agent.aiagent.domain.video.model.VideoResult;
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
import com.agent.aiagent.settings.service.VideoStylePresetService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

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
    private static final String GENERATION_ERROR =
            "지정한 프리셋 또는 변경할 폰트 이름을 확인하지 못했습니다. 정확한 이름을 지정해 다시 요청해 주세요.";
    private static final String LOOKUP_ERROR =
            "프리셋 조회 도구를 호출하지 못했습니다. 다시 조회해 주세요.";

    private final ChatModelProvider provider = mock(ChatModelProvider.class);
    private final ToolCallProcessor processor = mock(ToolCallProcessor.class);
    private final ChatStreamingExecutor streaming = mock(ChatStreamingExecutor.class);
    private final VideoStylePresetService presetService = mock(VideoStylePresetService.class);
    private final ToolCallingExecutor executor = new ToolCallingExecutor(
            provider,
            processor,
            mock(ChatModelRequestBuilder.class),
            streaming,
            mock(VideoSummaryFileService.class),
            mock(ModelSettingsService.class),
            mock(VideoEditProjectRepository.class),
            mock(VideoEditVersionRepository.class),
            presetService
    );
    private final SseEmitter emitter = new SseEmitter();
    private final ChatRequest request = mock(ChatRequest.class);

    @Test
    void 프리셋_조회_성공과_실패는_실제_결과를_그대로_반환한다() {

        userMessage("Drama 프리셋의 설정값 알려줘");

        ChatModelToolCall call = new ChatModelToolCall(PRESET_LOOKUP, Map.of("presetName", "Drama"));
        ChatModelRequest modelRequest = modelRequest(PRESET_LOOKUP, SHORTS_GENERATE);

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

        userMessage("저장된 프리셋 목록 알려줘");
        ChatModelRequest modelRequest = modelRequest(PRESET_LOOKUP, SHORTS_GENERATE);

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

    @ParameterizedTest
    @MethodSource("invalidGenerationCalls")
    void 명시한_프리셋_이름과_폰트를_정확하게_검증한다(
            String question,
            List<ChatModelToolCall> calls
    ) {
        userMessage(question);
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("", true, calls));

        executor.execute(emitter, request, modelRequest(SHORTS_GENERATE, PRESET_LOOKUP),
                List.of(), List.of(), null);

        verify(streaming).executeCompletedResponse(
                same(emitter), same(request), eq(GENERATION_ERROR), eq(List.of()), eq(List.of())
        );
        verify(provider).chatOnce(any());
        verifyNoInteractions(processor);
        verifyNoMoreInteractions(provider, streaming);
    }

    private static Stream<Arguments> invalidGenerationCalls() {
        return Stream.of(
                Arguments.of("요약 영상 말고 드라마2 프리셋으로 쇼츠 만들어줘",
                        List.of(shorts(Map.of("presetName", "드라마")))),
                Arguments.of("이 영상에서 재밌는 장면 3개 뽑아서 예능 프리셋으로 쇼츠 만들어줘",
                        List.of(shorts(Map.of("presetName", "이 영상에서 재밌는 장면 3개 뽑아서 예능")))),
                Arguments.of("이 영상에서 예능 프리셋으로 쇼츠 만들어줘",
                        List.of(shorts(Map.of("presetName", "이 영상에서 예능")))),
                Arguments.of("이 영상에서 재밌는 장면 3개 뽑아서 드라마2 프리셋으로 쇼츠 만들어줘",
                        List.of(shorts(Map.of("presetName", "드라마")))),
                Arguments.of("이 영상에서 따뜻한 드라마 프리셋으로 쇼츠 만들어줘",
                        List.of(shorts(Map.of("presetName", "드라마")))),
                Arguments.of("예능 프리셋으로 쇼츠 뽑아줘",
                        List.of(shorts(Map.of()))),
                Arguments.of("드라마2 프리셋으로 쇼츠 만들어줘",
                        List.of(shorts(Map.of("presetName", "드라마")))),
                Arguments.of("Drama Night 프리셋으로 쇼츠 만들어줘",
                        List.of(shorts(Map.of("presetName", "Drama")))),
                Arguments.of("드라마 프리셋 말고 예능 프리셋으로 쇼츠 만들어줘",
                        List.of(shorts(Map.of("presetName", "드라마")))),
                Arguments.of("드라마2 프리셋으로 쇼츠 만들어줘",
                        List.of(shorts(Map.of()))),
                Arguments.of("드라마2 프리셋으로 쇼츠 만들어줘",
                        List.of(shorts(Map.of("presetName", "드라마2")),
                                shorts(Map.of("presetName", "드라마2")))),
                Arguments.of("드라마2 프리셋으로 쇼츠 만들어줘",
                        List.of(shorts(Map.of("presetName", "드라마2")),
                                lookup(Map.of()))),
                Arguments.of("예능 프리셋으로 쇼츠 만들어줘",
                        List.of(shorts(Map.of("presetName", "예능", "titleFont", "Arial")))),
                Arguments.of("예능 프리셋으로 제목 폰트를 Arial Bold로 변경해서 쇼츠 만들어줘",
                        List.of(shorts(Map.of("presetName", "예능", "titleFont", "Arial")))),
                Arguments.of("예능 프리셋으로 제목 폰트를 Arial Bold로 변경해서 쇼츠 만들어줘",
                        List.of(shorts(Map.of("presetName", "예능")))),
                Arguments.of("예능 프리셋으로 제목 폰트를 Arial Bold로 변경해서 쇼츠 만들어줘",
                        List.of(shorts(Map.of("presetName", "예능", "subtitleFont", "Arial Bold")))),
                Arguments.of("쇼츠 만들어줘",
                        List.of(shorts(Map.of("presetName", "예능")))),
                Arguments.of("프리셋 없이 쇼츠 만들어줘",
                        List.of(shorts(Map.of("presetName", "예능")))),
                Arguments.of("기본 설정으로 제목 폰트를 Arial Bold로 변경해서 쇼츠 만들어줘",
                        List.of(shorts(Map.of())))
        );
    }

    @ParameterizedTest
    @MethodSource("validGenerationCalls")
    void 올바른_프리셋과_폰트를_전달하고_실제_생성_결과를_반환한다(
            String question,
            Map<String, Object> args
    ) {
        userMessage(question);

        ChatModelToolCall call = shorts(args);
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("", true, List.of(call)));
        when(processor.execute(eq(List.of(call)), any(ToolExecutionContext.class)))
                .thenReturn(List.of(ToolResult.success("파일 생성 완료",
                        Map.of("generatedFiles", List.of("actual.mp4")))));

        executor.execute(emitter, request, modelRequest(SHORTS_GENERATE, PRESET_LOOKUP),
                List.of(), List.of(), null);

        VideoResult result = new VideoResult("video", "actual.mp4", 45L,
                "/api/videos/shorts/video/actual.mp4",
                "/api/videos/shorts/video/actual.mp4?download=true", "SHORTS");

        verify(streaming).executeCompletedResponse(
                same(emitter), same(request),
                eq("영상 생성이 완료되었습니다. 생성된 영상을 확인해 주세요."),
                eq(List.of(result)), eq(List.of())
        );
        verify(provider).chatOnce(any());
        verify(processor).execute(eq(List.of(call)), any(ToolExecutionContext.class));
        verifyNoMoreInteractions(provider, processor, streaming);
    }

    private static Stream<Arguments> validGenerationCalls() {
        return Stream.of(
                Arguments.of("요약 영상 말고 쇼츠 만들어줘", Map.of("fileId", "video")),
                Arguments.of("요약 영상 말고 드라마2 프리셋으로 쇼츠 만들어줘",
                        Map.of("fileId", "video", "presetName", "드라마2")),
                Arguments.of("이 영상에서 재밌는 장면 3개 뽑아서 예능 프리셋으로 쇼츠 만들어줘",
                        Map.of("fileId", "video", "presetName", "예능", "count", 3)),
                Arguments.of("이 영상에서 예능 프리셋으로 쇼츠 만들어줘",
                        Map.of("fileId", "video", "presetName", "예능")),
                Arguments.of("예능 프리셋으로 쇼츠 뽑아줘",
                        Map.of("fileId", "video", "presetName", "예능")),
                Arguments.of("드라마2 프리셋으로 쇼츠 만들어줘",
                        Map.of("fileId", "video", "presetName", "드라마2")),
                Arguments.of("Drama Night 프리셋으로 쇼츠 만들어줘",
                        Map.of("fileId", "video", "presetName", "drama night")),
                Arguments.of("드라마 프리셋 말고 예능 프리셋으로 쇼츠 만들어줘",
                        Map.of("fileId", "video", "presetName", "예능")),
                Arguments.of("예능 프리셋으로 제목 폰트를 Arial Bold로 변경해서 쇼츠 만들어줘",
                        Map.of("fileId", "video", "presetName", "예능", "titleFont", "Arial Bold")),
                Arguments.of("프리셋 없이 쇼츠 만들어줘",
                        Map.of("fileId", "video")),
                Arguments.of("기본 설정으로 제목 폰트를 Arial Bold로 변경해서 쇼츠 만들어줘",
                        Map.of("fileId", "video", "titleFont", "Arial Bold")),
                Arguments.of("쇼츠 만들어줘",
                        Map.of("fileId", "video"))
        );
    }

    @ParameterizedTest
    @MethodSource("invalidLookupCalls")
    void 목록과_상세_조회에서_누락되거나_다른_대상을_조회하지_않는다(
            String question,
            List<ChatModelToolCall> calls
    ) {
        userMessage(question);
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("", true, calls));

        executor.execute(emitter, request, modelRequest(PRESET_LOOKUP, SHORTS_GENERATE),
                List.of(), List.of(), null);

        verify(streaming).executeCompletedResponse(
                same(emitter), same(request), eq(LOOKUP_ERROR), eq(List.of()), eq(List.of())
        );
        verify(provider).chatOnce(any());
        verifyNoInteractions(processor);
        verifyNoMoreInteractions(provider, streaming);
    }

    private static Stream<Arguments> invalidLookupCalls() {
        return Stream.of(
                Arguments.of("저장된 프리셋 목록 알려줘",
                        List.of(lookup(Map.of("presetName", "드라마")))),
                Arguments.of("저장된 프리셋 목록 알려줘",
                        List.of(lookup(Map.of()), lookup(Map.of()))),
                Arguments.of("드라마2 프리셋의 설정값 알려줘",
                        List.of(lookup(Map.of("presetName", "드라마")))),
                Arguments.of("Drama Night 프리셋의 설정값 알려줘",
                        List.of(lookup(Map.of()))),
                Arguments.of("Drama Night 프리셋의 설정값 알려줘",
                        List.of(lookup(Map.of("presetName", "Drama Night")),
                                shorts(Map.of()))),
                Arguments.of("오늘 날짜 알려줘", List.of(lookup(Map.of())))
        );
    }

    @Test
    void 목록_조회는_이름_없는_실제_결과로_즉시_완료한다() {
        userMessage("저장된 프리셋 목록 알려줘");
        ChatModelToolCall call = lookup(Map.of());
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("추측", true, List.of(call)));
        when(processor.execute(eq(List.of(call)), any(ToolExecutionContext.class)))
                .thenReturn(List.of(ToolResult.success("실제 저장된 프리셋 2개")));

        executor.execute(emitter, request, modelRequest(PRESET_LOOKUP, SHORTS_GENERATE),
                List.of(), List.of(), null);

        verify(streaming).executeCompletedResponse(
                same(emitter), same(request), eq("실제 저장된 프리셋 2개"), eq(List.of()), eq(List.of())
        );
        verify(provider).chatOnce(any());
        verify(processor).execute(eq(List.of(call)), any(ToolExecutionContext.class));
        verifyNoMoreInteractions(provider, processor, streaming);
    }

    @ParameterizedTest
    @MethodSource("blockedIntents")
    void 모호한_요청이나_관리_요청은_모델과_도구_없이_안내한다(
            String question,
            String message
    ) {
        userMessage(question);

        executor.execute(emitter, request, modelRequest(PRESET_LOOKUP, SHORTS_GENERATE),
                List.of(), List.of(), null);

        verify(streaming).executeCompletedResponse(
                same(emitter), same(request), eq(message), eq(List.of()), eq(List.of())
        );
        verifyNoInteractions(provider, processor);
        verifyNoMoreInteractions(streaming);
    }

    private static Stream<Arguments> blockedIntents() {
        return Stream.of(
                Arguments.of("프리셋으로 쇼츠 만들어줘",
                        "사용할 프리셋 또는 요청 내용을 명확히 지정해 다시 요청해 주세요."),
                Arguments.of("드라마 프리셋 삭제해줘",
                        "프리셋 생성, 수정, 삭제는 Settings의 영상 스타일 프리셋에서 할 수 있습니다.")
        );
    }

    @ParameterizedTest
    @MethodSource("unavailableTools")
    void 명시적_요청에서_필요한_도구가_없으면_모델_답변을_추측하지_않는다(
            String question,
            String message
    ) {
        userMessage(question);

        executor.execute(emitter, request, modelRequest(), List.of(), List.of(), null);

        verify(streaming).executeCompletedResponse(
                same(emitter), same(request), eq(message), eq(List.of()), eq(List.of())
        );
        verifyNoInteractions(provider, processor);
        verifyNoMoreInteractions(streaming);
    }

    private static Stream<Arguments> unavailableTools() {
        return Stream.of(
                Arguments.of("드라마 프리셋으로 쇼츠 만들어줘",
                        "쇼츠 생성에 필요한 영상 파일을 확인하지 못했습니다. 영상을 첨부해 다시 요청해 주세요."),
                Arguments.of("프리셋 없이 쇼츠 만들어줘",
                        "쇼츠 생성에 필요한 영상 파일을 확인하지 못했습니다. 영상을 첨부해 다시 요청해 주세요."),
                Arguments.of("저장된 프리셋 목록 알려줘",
                        "프리셋 조회 도구를 사용할 수 없습니다. 다시 조회해 주세요.")
        );
    }

    @Test
    void 생성_도구가_파일_정보를_누락하면_재호출하지_않는다() {
        userMessage("드라마 프리셋으로 쇼츠 만들어줘");
        ChatModelToolCall call = shorts(Map.of("fileId", "video", "presetName", "드라마"));
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("", true, List.of(call)));
        when(processor.execute(eq(List.of(call)), any(ToolExecutionContext.class)))
                .thenReturn(List.of(ToolResult.success("생성 결과 없음")));

        executor.execute(emitter, request, modelRequest(SHORTS_GENERATE),
                List.of(), List.of(), null);

        verify(streaming).executeCompletedResponse(
                same(emitter), same(request), eq("영상 생성 도구 결과에서 생성 파일을 확인하지 못했습니다."),
                eq(List.of()), eq(List.of())
        );
        verify(provider).chatOnce(any());
        verify(processor).execute(eq(List.of(call)), any(ToolExecutionContext.class));
        verifyNoMoreInteractions(provider, processor, streaming);
    }

    @ParameterizedTest
    @MethodSource("summaryRequests")
    void 쇼츠가_아닌_요약_요청에서_모델이_쇼츠를_호출해도_실행하지_않는다(String question) {
        userMessage(question);
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("", true,
                List.of(shorts(Map.of("fileId", "video")))))
                .thenReturn(new ChatModelResponse("", true,
                        List.of(shorts(Map.of("fileId", "video", "presetName", "예능")))));

        for (int index = 0; index < 2; index++) {
            executor.execute(emitter, request, modelRequest("video_summary_generate", SHORTS_GENERATE),
                    List.of(), List.of(), null);
        }

        verify(streaming, times(2)).executeCompletedResponse(
                same(emitter), same(request), eq("쇼츠가 아닌 영상 생성 요청입니다. 요청한 영상 종류를 확인해 주세요."),
                eq(List.of()), eq(List.of())
        );
        verify(provider, times(2)).chatOnce(any());
        verifyNoInteractions(processor);
    }

    @ParameterizedTest
    @MethodSource("summaryRequests")
    void 요약_요청은_기존_요약_도구_실행_경로를_유지한다(String question) {
        userMessage(question);
        ChatModelToolCall call = new ChatModelToolCall("video_summary_generate", Map.of("fileId", "video"));
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("", true, List.of(call)));
        when(processor.execute(eq(List.of(call)), any(ToolExecutionContext.class)))
                .thenReturn(List.of(ToolResult.failure("mock summary result")));

        executor.execute(emitter, request, modelRequest("video_summary_generate", SHORTS_GENERATE),
                List.of(), List.of(), null);

        verify(processor).execute(eq(List.of(call)), any(ToolExecutionContext.class));
        verify(provider).chatOnce(any());
        verify(streaming).executeCompletedResponse(
                same(emitter), same(request), eq("영상 생성에 실패했습니다. mock summary result"),
                eq(List.of()), eq(List.of())
        );
        verifyNoMoreInteractions(provider, processor, streaming);
    }

    private static Stream<String> summaryRequests() {
        return Stream.of(
                "기본 설정으로 요약 영상 만들어줘",
                "예능 프리셋으로 쇼츠 만들지 말고 요약 영상 만들어줘",
                "기본 설정으로 쇼츠 만들지 말고 요약 영상 만들어줘",
                "예능 프리셋으로 쇼츠 말고 요약 영상 만들어줘",
                "쇼츠 대신 요약 영상 만들어줘",
                "쇼츠 만들지 말고 요약 영상 만들어줘"
        );
    }

    @ParameterizedTest
    @MethodSource("reverseOutputRequests")
    void 요약이_부정된_경우_요약_및_혼합_호출을_실행하지_않는다(String question) {
        userMessage(question);
        ChatModelToolCall summary = new ChatModelToolCall("video_summary_generate", Map.of("fileId", "video"));
        when(provider.chatOnce(any()))
                .thenReturn(new ChatModelResponse("", true, List.of(summary)))
                .thenReturn(new ChatModelResponse("", true,
                        List.of(shorts(Map.of("fileId", "video")), summary)));

        for (int index = 0; index < 2; index++) {
            executor.execute(emitter, request, modelRequest("video_summary_generate", SHORTS_GENERATE),
                    List.of(), List.of(), null);
        }

        verify(streaming, times(2)).executeCompletedResponse(
                same(emitter), same(request), eq("요청한 영상 종류의 생성 도구를 확인하지 못했습니다. 다시 요청해 주세요."),
                eq(List.of()), eq(List.of())
        );
        verify(provider, times(2)).chatOnce(any());
        verifyNoInteractions(processor);
    }

    private static Stream<String> reverseOutputRequests() {
        return Stream.of(
                "요약 영상 말고 쇼츠 만들어줘",
                "요약 영상 대신 쇼츠 뽑아줘",
                "요약 영상 말고 드라마2 프리셋으로 쇼츠 만들어줘"
        );
    }

    @ParameterizedTest
    @MethodSource("ambiguousOutputRequests")
    void 부정만_하거나_대체_대상이_불명확하면_모델과_인코딩을_호출하지_않는다(String question) {
        userMessage(question);
        executor.execute(emitter, request, modelRequest("video_summary_generate", SHORTS_GENERATE),
                List.of(), List.of(), null);

        verify(streaming).executeCompletedResponse(
                same(emitter), same(request), eq("생성할 영상 종류가 명확하지 않습니다. 원하는 영상 종류를 확인해 주세요."),
                eq(List.of()), eq(List.of())
        );
        verifyNoInteractions(provider, processor);
    }

    private static Stream<String> ambiguousOutputRequests() {
        return Stream.of(
                "쇼츠 만들지 마",
                "기본 설정으로 쇼츠 만들지 말아줘",
                "쇼츠 말고 만들어줘",
                "쇼츠 말고 쇼츠 만들어줘",
                "요약 영상 말고 쇼츠 말고 요약 영상 만들어줘"
        );
    }

    @Test
    void 요약_대신_명시한_프리셋의_쇼츠만_실행한다() {
        userMessage("요약 영상 말고 드라마2 프리셋으로 쇼츠 만들어줘");
        ChatModelToolCall call = shorts(Map.of("fileId", "video", "presetName", "드라마2"));
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("", true, List.of(call)));
        when(processor.execute(eq(List.of(call)), any(ToolExecutionContext.class)))
                .thenReturn(List.of(ToolResult.failure("mock shorts result")));

        executor.execute(emitter, request, modelRequest("video_summary_generate", SHORTS_GENERATE),
                List.of(), List.of(), null);

        verify(processor).execute(eq(List.of(call)), any(ToolExecutionContext.class));
        verify(provider).chatOnce(any());
        verify(streaming).executeCompletedResponse(
                same(emitter), same(request), eq("영상 생성에 실패했습니다. mock shorts result"),
                eq(List.of()), eq(List.of())
        );
        verifyNoMoreInteractions(provider, processor, streaming);
    }

    @Test
    void 저장된_이름과_문맥이_충돌하면_모델_호출_전_확인을_요청한다() {
        userMessage("이 영상에서 예능 프리셋으로 쇼츠 만들어줘");
        when(presetService.listNames()).thenReturn(List.of("예능", "이 영상에서 예능"));

        executor.execute(emitter, request, modelRequest(SHORTS_GENERATE),
                List.of(), List.of(), null);

        verify(presetService).listNames();
        verifyNoInteractions(provider, processor);
        verify(streaming).executeCompletedResponse(
                same(emitter), same(request), eq("사용할 프리셋 또는 요청 내용을 명확히 지정해 다시 요청해 주세요."),
                eq(List.of()), eq(List.of())
        );
    }

    @ParameterizedTest
    @MethodSource("selectedPresetCalls")
    void 선택_ID는_검증된_신규_쇼츠_호출에서만_실행_컨텍스트로_전달한다(
            String question, Map<String, Object> args, String expectedId
    ) {
        userMessage(question);
        when(request.getVideoStylePresetId()).thenReturn("selected-id");
        when(request.getRoomId()).thenReturn("room");
        ChatModelToolCall call = shorts(args);
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("", true, List.of(call)));
        when(processor.execute(eq(List.of(call)), any(ToolExecutionContext.class)))
                .thenReturn(List.of(ToolResult.failure("mock generation result")));

        executor.execute(emitter, request, modelRequest(SHORTS_GENERATE), List.of(), List.of("video"), null);

        verify(processor).execute(eq(List.of(call)),
                eq(new ToolExecutionContext("room", List.of("video"), expectedId)));
        verify(provider).chatOnce(any());
        verify(streaming).executeCompletedResponse(
                same(emitter), same(request), eq("영상 생성에 실패했습니다. mock generation result"),
                eq(List.of()), eq(List.of())
        );
        verifyNoInteractions(presetService);
        verifyNoMoreInteractions(provider, processor, streaming);
    }

    private static Stream<Arguments> selectedPresetCalls() {
        return Stream.of(
                Arguments.of("쇼츠 만들어줘", Map.of("fileId", "video"), "selected-id"),
                Arguments.of("이 영상으로 쇼츠 한 개 만들어줄래?",
                        Map.of("fileId", "video", "count", 1), "selected-id"),
                Arguments.of("쇼츠 한 개 만들어줄래?", Map.of("fileId", "video", "count", 1), "selected-id"),
                Arguments.of("쇼츠 30초짜리로 만들어줘", Map.of("fileId", "video", "durationSeconds", 30), "selected-id"),
                Arguments.of("30초짜리 쇼츠 1개 만들어줘",
                        Map.of("fileId", "video", "durationSeconds", 30, "count", 1), "selected-id"),
                Arguments.of("쇼츠에 GIF 넣어서 만들어줘",
                        Map.of("fileId", "video", "gifFileId", "gif"), "selected-id"),
                Arguments.of("이 영상에서 재밌는 장면 3개 골라서 쇼츠로 만들어줘",
                        Map.of("fileId", "video", "count", 3), "selected-id"),
                Arguments.of("이 영상 쇼츠로 뽑아줄 수 있어?", Map.of("fileId", "video"), "selected-id"),
                Arguments.of("이 영상에서 재밌는 장면 3개 뽑아서 쇼츠 만들어줘",
                        Map.of("fileId", "video", "count", 3), "selected-id"),
                Arguments.of("요약 영상 말고 쇼츠 뽑아줘", Map.of("fileId", "video"), "selected-id"),
                Arguments.of("제목 폰트를 Arial Bold로 변경해서 쇼츠 만들어줘",
                        Map.of("fileId", "video", "titleFont", "Arial Bold"), "selected-id"),
                Arguments.of("GIF 합성해서 쇼츠 만들어줘",
                        Map.of("fileId", "video", "gifFileId", "gif"), "selected-id"),
                Arguments.of("드라마2 프리셋으로 쇼츠 만들어줘",
                        Map.of("fileId", "video", "presetName", "드라마2"), null),
                Arguments.of("기본 설정으로 쇼츠 만들어줘", Map.of("fileId", "video"), null),
                Arguments.of("쇼츠 3개 기본 설정으로 만들어줘", Map.of("fileId", "video"), null),
                Arguments.of("이 영상에서 쇼츠 프리셋 없이 만들어줘", Map.of("fileId", "video"), null)
        );
    }

    @ParameterizedTest
    @MethodSource("unrelatedSelectedRequests")
    void 선택_ID가_있어도_요약과_편집은_기존_컨텍스트를_유지한다(String question, String toolName) {
        userMessage(question);
        when(request.getVideoStylePresetId()).thenReturn("deleted-id");
        when(request.getRoomId()).thenReturn("room");
        var call = new ChatModelToolCall(toolName, Map.of("fileId", "video"));
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("", true, List.of(call)));
        when(processor.execute(eq(List.of(call)), any(ToolExecutionContext.class)))
                .thenReturn(List.of(ToolResult.failure("mock unrelated result")));

        executor.execute(emitter, request, modelRequest(toolName), List.of(), List.of("video"), null);

        verify(processor).execute(eq(List.of(call)), eq(new ToolExecutionContext("room", List.of("video"))));
        verify(provider).chatOnce(any());
        verifyNoInteractions(presetService);
    }

    private static Stream<Arguments> unrelatedSelectedRequests() {
        return Stream.of(
                Arguments.of("요약 영상 만들어줘", "video_summary_generate"),
                Arguments.of("드라마 요약 영상 만들어줘", "drama_summary_generate"),
                Arguments.of("기존 쇼츠 제목 폰트를 바꿔줘", "video_edit")
        );
    }

    @Test
    void 일반_채팅에서는_선택_ID_조회_또는_생성을_시작하지_않는다() {
        userMessage("안녕하세요");
        when(request.getVideoStylePresetId()).thenReturn("deleted-id");
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("안녕하세요", false, List.of()));

        executor.execute(emitter, request, modelRequest(SHORTS_GENERATE), List.of(), List.of(), null);

        verify(provider).chatOnce(any());
        verifyNoInteractions(processor, presetService);
    }

    @Test
    void 선택만으로_일반_채팅에_잘못_제안된_쇼츠_호출을_실행하지_않는다() {
        userMessage("안녕하세요");
        when(request.getVideoStylePresetId()).thenReturn("selected-id");
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("", true,
                List.of(shorts(Map.of("fileId", "video")))));

        executor.execute(emitter, request, modelRequest(SHORTS_GENERATE), List.of(), List.of("video"), null);

        verify(streaming).executeCompletedResponse(
                same(emitter), same(request), eq("새 쇼츠를 생성하려는 요청인지 확인해 주세요."),
                eq(List.of()), eq(List.of())
        );
        verify(provider).chatOnce(any());
        verifyNoInteractions(processor, presetService);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "이 쇼츠를 GIF로 만들어줘",
            "쇼츠용 썸네일 만들어줘",
            "쇼츠에 쓸 제목 3개 만들어줘",
            "쇼츠를 위한 대본 만들어줘"
    })
    void 비쇼츠_요청에서_잘못_제안된_생성_도구는_원본_영상이_있어도_실행하지_않는다(String question) {
        userMessage(question);
        when(request.getVideoStylePresetId()).thenReturn("selected-id");
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("", true,
                List.of(shorts(Map.of("fileId", "video")))));

        executor.execute(emitter, request, modelRequest(SHORTS_GENERATE, "video_summary_generate"),
                List.of(), List.of("video"), null);

        verify(streaming).executeCompletedResponse(
                same(emitter), same(request), eq("새 쇼츠를 생성하려는 요청인지 확인해 주세요."),
                eq(List.of()), eq(List.of())
        );
        verify(provider).chatOnce(any());
        verifyNoInteractions(processor, presetService);
    }

    @Test
    void 실제_라우팅이_쇼츠가_아니면_선택_ID로_잘못된_쇼츠_호출을_허용하지_않는다() {
        userMessage("이 영상으로 쇼츠 한 개 만들어줄래?");
        when(request.getVideoStylePresetId()).thenReturn("selected-id");
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("", true,
                List.of(shorts(Map.of("fileId", "video")))));

        executor.execute(emitter, request, modelRequest(SHORTS_GENERATE, "video_summary_generate"),
                List.of(), List.of("video"), null);

        verify(streaming).executeCompletedResponse(
                same(emitter), same(request), eq("새 쇼츠를 생성하려는 요청인지 확인해 주세요."),
                eq(List.of()), eq(List.of())
        );
        verifyNoInteractions(processor, presetService);
    }

    @ParameterizedTest
    @MethodSource("invalidSelectedPresetCalls")
    void 선택_ID를_모델이_추측하거나_명시_옵션을_누락하면_실행하지_않는다(
            String question, Map<String, Object> args, String expectedMessage
    ) {
        userMessage(question);
        when(request.getVideoStylePresetId()).thenReturn("selected-id");
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("", true, List.of(shorts(args))));

        executor.execute(emitter, request, modelRequest(SHORTS_GENERATE), List.of(), List.of(), null);

        verify(streaming).executeCompletedResponse(
                same(emitter), same(request), eq(expectedMessage), eq(List.of()), eq(List.of())
        );
        verify(provider).chatOnce(any());
        verifyNoInteractions(processor, presetService);
    }

    private static Stream<Arguments> invalidSelectedPresetCalls() {
        return Stream.of(
                Arguments.of("쇼츠 만들어줘", Map.of("videoStylePresetId", "injected"),
                        "영상 프리셋 선택 정보를 확인하지 못했습니다. 다시 요청해 주세요."),
                Arguments.of("쇼츠 만들어줘", Map.of("presetName", "추측한 프리셋"), GENERATION_ERROR),
                Arguments.of("드라마2 프리셋으로 쇼츠 만들어줘", Map.of("presetName", "드라마"), GENERATION_ERROR),
                Arguments.of("제목 폰트를 Arial Bold로 변경해서 쇼츠 만들어줘", Map.of(), GENERATION_ERROR),
                Arguments.of("쇼츠 만들어줘", Map.of("titleFont", "임의 폰트"), GENERATION_ERROR)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "쇼츠 제목 추천해줘", "쇼츠에 쓸 제목 3개 만들어줘", "쇼츠를 위한 대본 만들어줘",
            "쇼츠용 썸네일 만들어줘", "이 쇼츠를 GIF로 만들어줘", "쇼츠 만드는 방법 알려줘",
            "쇼츠 만들지 말고 요약 영상 만들어줘", "기존 쇼츠 제목만 변경해줘"
    })
    void 선택_유무와_관계없이_잘못된_쇼츠_호출은_실행하지_않는다(String question) {
        userMessage(question);
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("", true,
                List.of(shorts(Map.of("fileId", "video")))));
        for (String id : new String[]{null, "selected-id"}) {
            when(request.getVideoStylePresetId()).thenReturn(id);
            executor.execute(emitter, request, modelRequest(SHORTS_GENERATE, "video_summary_generate", "video_edit"),
                    List.of(), List.of("video"), null);
        }
        verify(provider, times(2)).chatOnce(any());
        verifyNoInteractions(processor, presetService);
    }

    @ParameterizedTest
    @MethodSource("composedSummaryCalls")
    void 사전_힌트가_없어도_요약_출력에_맞는_모델_호출은_실행한다(
            String question, String toolName, Map<String, Object> args, List<String> fileIds
    ) {
        userMessage(question);
        when(request.getRoomId()).thenReturn("room");
        when(request.getVideoStylePresetId()).thenReturn("selected-id");
        ChatModelToolCall call = new ChatModelToolCall(toolName, args);
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("", true, List.of(call)));
        when(processor.execute(eq(List.of(call)), any(ToolExecutionContext.class)))
                .thenReturn(List.of(ToolResult.failure("mock summary result")));

        executor.execute(emitter, request, modelRequest(SHORTS_GENERATE, "video_summary_generate",
                "drama_summary_generate", "video_edit"), List.of(), fileIds, null);

        verify(processor).execute(eq(List.of(call)), eq(new ToolExecutionContext("room", fileIds)));
        verify(provider).chatOnce(any());
        verifyNoMoreInteractions(provider, processor);
        verifyNoInteractions(presetService);
    }

    private static Stream<Arguments> composedSummaryCalls() {
        return Stream.of(
                Arguments.of("이 영상 5분으로 요약해서 만들어줘", "video_summary_generate",
                        Map.of("fileId", "video", "durationSeconds", 300), List.of("video")),
                Arguments.of("드라마 1화부터 4화까지 요약해서 20분짜리 영상 만들어줘", "drama_summary_generate",
                        Map.of("episodeFileIds", List.of("e1", "e2", "e3", "e4"), "durationSeconds", 1200),
                        List.of("e1", "e2", "e3", "e4"))
        );
    }

    @ParameterizedTest
    @MethodSource("rejectedSummaryCalls")
    void 사전_힌트가_없어도_다른_결과물이나_중복_호출을_허용하지_않는다(
            String question, List<ChatModelToolCall> calls
    ) {
        userMessage(question);
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("", true, calls));
        executor.execute(emitter, request, modelRequest(SHORTS_GENERATE, "video_summary_generate",
                "drama_summary_generate", "video_edit"), List.of(), List.of("video"), null);
        verify(provider).chatOnce(any());
        verifyNoInteractions(processor, presetService);
    }

    private static Stream<Arguments> rejectedSummaryCalls() {
        var summary = new ChatModelToolCall("video_summary_generate", Map.of("fileId", "video"));
        var drama = new ChatModelToolCall("drama_summary_generate", Map.of("episodeFileIds", List.of("video")));
        return Stream.of(
                Arguments.of("이 영상 5분으로 요약해서 만들어줘", List.of(drama)),
                Arguments.of("드라마 1화부터 4화까지 요약해서 20분짜리 영상 만들어줘", List.of(summary)),
                Arguments.of("이 영상 5분으로 요약해서 만들어줘", List.of(summary, summary)),
                Arguments.of("이 영상 5분으로 요약해서 만들어줘", List.of(summary, drama)),
                Arguments.of("이 영상 글로 요약해줘", List.of(summary)),
                Arguments.of("이 영상 5분으로 요약해서 제목 만들어줘", List.of(summary)),
                Arguments.of("이 영상 요약해서 만들어줘", List.of(summary))
        );
    }

    @Test
    void 복합_요약에_해당하는_도구가_제공되지_않으면_모델이나_실행기를_호출하지_않는다() {
        userMessage("이 영상 5분으로 요약해서 만들어줘");
        executor.execute(emitter, request, modelRequest(SHORTS_GENERATE, "video_edit"),
                List.of(), List.of(), null);
        verifyNoInteractions(provider, processor, presetService);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "프로젝트 버전 변경 방법 알려줘", "쇼츠 제목 변경하는 방법 알려줘", "제목 수정 방법 알려줘",
            "영상 편집 방법 설명해줘", "자막 위치를 어떻게 변경할 수 있어?", "쇼츠 제목 어떻게 변경해?",
            "쇼츠 제목 변경하지 말아줘", "쇼츠 편집 이력 보여줘"
    })
    void 설명_또는_조회_요청에서_모델의_실제_편집_호출을_차단한다(String question) {
        userMessage(question);
        var call = new ChatModelToolCall("video_edit", Map.of("action", "change_title", "title", "new title"));
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("", true, List.of(call)));
        executor.execute(emitter, request, modelRequest("video_edit", "video_summary_generate"),
                List.of(), List.of("video"), null);
        verify(provider).chatOnce(any());
        verifyNoInteractions(processor, presetService);
    }

    @Test
    void 편집_사용법에_대한_일반_모델_답변은_그대로_전달한다() {
        userMessage("쇼츠 제목 변경하는 방법 알려줘");
        String answer = "기존 쇼츠의 편집 화면에서 제목을 변경하고 저장할 수 있습니다.";
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse(answer, true, List.of()));

        executor.execute(emitter, request, modelRequest("video_edit", "video_summary_generate"),
                List.of(), List.of(), null);

        verify(provider).chatOnce(any());
        verify(streaming).executeCompletedResponse(same(emitter), same(request), eq(answer), eq(List.of()), eq(List.of()));
        verifyNoInteractions(processor, presetService);
        verifyNoMoreInteractions(provider, streaming);
    }

    @ParameterizedTest
    @MethodSource("explicitEditCalls")
    void 실제_편집_및_조회_요청은_기존_실행_컨텍스트를_유지한다(String question, Map<String, Object> args) {
        userMessage(question);
        when(request.getRoomId()).thenReturn("room");
        when(request.getVideoStylePresetId()).thenReturn("selected-id");
        var call = new ChatModelToolCall("video_edit", args);
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse("", true, List.of(call)));
        when(processor.execute(eq(List.of(call)), any(ToolExecutionContext.class)))
                .thenReturn(List.of(ToolResult.failure("mock edit result")));
        executor.execute(emitter, request, modelRequest("video_edit"), List.of(), List.of(), null);
        verify(processor).execute(eq(List.of(call)), eq(new ToolExecutionContext("room", List.of())));
        verify(provider).chatOnce(any());
        verifyNoInteractions(presetService);
    }

    private static Stream<Arguments> explicitEditCalls() {
        return Stream.of(
                Arguments.of("방금 만든 쇼츠 제목 변경해줘", Map.of("action", "change_title", "target", "latest", "title", "new title")),
                Arguments.of("이전 버전으로 복원해줘", Map.of("action", "undo", "target", "latest")),
                Arguments.of("자막 위치를 위로 올려줘", Map.of("action", "subtitle_style", "subtitlePosition", "top")),
                Arguments.of("쇼츠 편집 이력 보여줘", Map.of("action", "history"))
        );
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void nonStreamingFinalAnswerKeepsOutputButOnlyNormalCompletionAllowsTitle(boolean normal) {
        userMessage("안녕하세요");
        String answer = "안녕하세요. 무엇을 도와드릴까요?";
        when(provider.chatOnce(any())).thenReturn(new ChatModelResponse(answer, true, List.of(), normal));
        executor.execute(emitter, request, modelRequest(SHORTS_GENERATE), List.of(), List.of(), null);
        verify(streaming).executeCompletedResponse(same(emitter), same(request), eq(answer), eq(List.of()), eq(List.of()));
        verify(request, times(normal ? 0 : 1)).suppressAutoTitle();
        verifyNoInteractions(processor, presetService);
    }

    private void userMessage(String question) {
        ChatMessageRequest message = new ChatMessageRequest();
        message.setRole("user");
        message.setContent(question);
        when(request.getMessages()).thenReturn(List.of(message));
    }

    private static ChatModelToolCall shorts(Map<String, Object> arguments) {
        return new ChatModelToolCall(SHORTS_GENERATE, arguments);
    }

    private static ChatModelToolCall lookup(Map<String, Object> arguments) {
        return new ChatModelToolCall(PRESET_LOOKUP, arguments);
    }

    private ChatModelRequest modelRequest(String... toolNames) {
        return new ChatModelRequest(ChatModelType.TEXT, List.of(),
                Stream.of(toolNames)
                        .map(name -> new ChatModelTool(name, "", Map.of()))
                        .toList());
    }
}

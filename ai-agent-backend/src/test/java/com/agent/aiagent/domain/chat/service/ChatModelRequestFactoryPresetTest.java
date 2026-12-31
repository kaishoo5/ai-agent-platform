package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatMessageRequest;
import com.agent.aiagent.domain.chat.dto.ChatRequest;
import com.agent.aiagent.domain.chat.model.ChatAttachmentContext;
import com.agent.aiagent.domain.chat.model.ChatMessageContext;
import com.agent.aiagent.domain.file.entity.ChatFile;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.tool.model.ToolSpecification;
import com.agent.aiagent.domain.tool.service.AgentTool;
import com.agent.aiagent.domain.tool.service.ToolRegistry;
import com.agent.aiagent.domain.tool.service.VideoStylePresetLookupTool;
import com.agent.aiagent.provider.chat.ChatModelMessage;
import com.agent.aiagent.provider.chat.ChatModelRequest;
import com.agent.aiagent.provider.chat.ChatModelTool;
import com.agent.aiagent.provider.chat.ChatModelToolMapper;
import com.agent.aiagent.provider.chat.ChatModelType;
import com.agent.aiagent.settings.service.VideoStylePresetService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ChatModelRequestFactoryPresetTest {

    private final ChatAttachmentContextFactory attachmentFactory =
            mock(ChatAttachmentContextFactory.class);
    private final ChatMessageContextFactory messageFactory =
            mock(ChatMessageContextFactory.class);
    private final ChatFileRepository fileRepository = mock(ChatFileRepository.class);

    private final VideoStylePresetService presetService = mock(VideoStylePresetService.class);
    private ChatModelRequestFactory factory;

    @BeforeEach
    void setUp() {

        AgentTool shortsTool = mock(AgentTool.class);
        when(shortsTool.getName()).thenReturn("video_shorts_generate");
        when(shortsTool.getSpecification()).thenReturn(new ToolSpecification(
                "video_shorts_generate", "shorts", Map.of()
        ));

        AgentTool fontTool = mock(AgentTool.class);
        when(fontTool.getName()).thenReturn("video_font_list");
        when(fontTool.getSpecification()).thenReturn(new ToolSpecification(
                "video_font_list", "fonts", Map.of()
        ));

        var lookup = new VideoStylePresetLookupTool(
                mock(VideoStylePresetService.class),
                JsonMapper.builder().build()
        );

        AgentTool summaryTool = mock(AgentTool.class);
        when(summaryTool.getName()).thenReturn("video_summary_generate");
        when(summaryTool.getSpecification()).thenReturn(new ToolSpecification(
                "video_summary_generate", "summary", Map.of()
        ));

        AgentTool dramaTool = mock(AgentTool.class);
        when(dramaTool.getName()).thenReturn("drama_summary_generate");
        when(dramaTool.getSpecification()).thenReturn(new ToolSpecification(
                "drama_summary_generate", "drama summary", Map.of()
        ));

        AgentTool editTool = mock(AgentTool.class);
        when(editTool.getName()).thenReturn("video_edit");
        when(editTool.getSpecification()).thenReturn(new ToolSpecification(
                "video_edit", "edit", Map.of()
        ));

        var registry = new ToolRegistry(List.of(shortsTool, fontTool, lookup, summaryTool, dramaTool, editTool));

        factory = new ChatModelRequestFactory(
                attachmentFactory, messageFactory, registry,
                fileRepository, new ChatModelToolMapper(), presetService
        );

        when(messageFactory.createContext(
                anyString(), eq(false), anyList(), anyList(), any()
        )).thenReturn(new ChatMessageContext(List.of(), List.of()));
    }

    @Test
    void 프리셋_조회는_기존_첨부파일_분석_없이_조회_도구만_제공한다() {

        for (String question : List.of(
                "저장된 프리셋 목록 보여줘",
                "드라마 프리셋 상세 알려줘",
                "드라마 프리셋 설정값 알려줘",
                "드라마2 프리셋의 폰트 설정 알려줘",
                "예능 프리셋 폰트 정보 조회해줘"
        )) {

            ChatModelRequest result = factory.create(request(question));

            assertThat(result.tools()).extracting(ChatModelTool::name)
                    .containsExactly("video_style_preset_lookup");
            assertThat(result.modelType()).isEqualTo(ChatModelType.TEXT);
            assertThat(systemPrompt(result)).contains(
                    "video_style_preset_lookup", "presetName", "실제 도구 결과"
            );
        }

        verifyNoInteractions(attachmentFactory, fileRepository);
    }

    @Test
    void 프리셋_쇼츠_생성은_조회_도구_없이_실제_생성_도구로_라우팅한다() {

        when(attachmentFactory.create(any())).thenReturn(
                new ChatAttachmentContext(List.of("video-id"), List.of())
        );

        ChatFile video = mock(ChatFile.class);
        when(video.getExtension()).thenReturn("mp4");
        when(fileRepository.findByIdAndRoomId("video-id", "room"))
                .thenReturn(Optional.of(video));

        for (String question : List.of(
                "뉴스 프리셋으로 30초 쇼츠 만들어줘",
                "드라마 프리셋으로 쇼츠 생성해줘",
                "드라마2 프리셋으로 쇼츠 만들어줘",
                "드라마 프리셋 말고 예능 프리셋으로 쇼츠 만들어줘",
                "예능 프리셋으로 쇼츠 만들어줘",
                "영화 프리셋으로 만들어줘",
                "예능 프리셋 적용해서 만들어줘",
                "이 영상으로 예능 프리셋 적용해서 쇼츠 3개 만들어줘",
                "예능 프리셋 적용하고 제목 폰트만 변경해서 만들어줘",
                "예능 프리셋 적용하고 제목 폰트만 나눔손글씨로 변경해서 만들어줘",
                "이 영상에서 재밌는 장면 3개 뽑아서 예능 프리셋으로 쇼츠 만들어줘",
                "이 영상에서 예능 프리셋으로 쇼츠 만들어줘",
                "예능 프리셋으로 쇼츠 뽑아줘"
        )) {

            ChatModelRequest result = factory.create(request(question));

            assertThat(result.tools()).extracting(ChatModelTool::name)
                    .containsExactly("video_shorts_generate");

            assertThat(systemPrompt(result)).contains(
                    "presetName을 원문 그대로 전달", "별도의 프리셋 목록 조회", "재시도하지 마세요"
            );
        }
    }

    @Test
    void 영상이_없거나_프리셋_변경_요청에는_위험한_도구를_제공하지_않는다() {

        when(attachmentFactory.create(any())).thenReturn(
                new ChatAttachmentContext(List.of(), List.of())
        );

        ChatModelRequest missingSource = factory.create(
                request("드라마 프리셋으로 쇼츠 만들어줘")
        );

        assertThat(missingSource.tools()).isEmpty();
        assertThat(systemPrompt(missingSource)).contains("원본 영상을 요청");

        ChatModelRequest ambiguous = factory.create(request("드라마 또는 예능 프리셋으로 만들어줘"));
        assertThat(ambiguous.tools()).isEmpty();
        assertThat(systemPrompt(ambiguous)).contains("명확하지 않습니다.");

        ChatModelRequest mutation = factory.create(request("프리셋 이름 변경해줘"));

        assertThat(mutation.tools()).isEmpty();
        assertThat(systemPrompt(mutation)).contains("설정 화면에서만");
    }

    @Test
    void 일반_쇼츠_및_프리셋_없이_생성하는_요청은_기존_생성을_유지한다() {

        when(attachmentFactory.create(any())).thenReturn(
                new ChatAttachmentContext(List.of("video-id"), List.of())
        );

        ChatFile video = mock(ChatFile.class);
        when(video.getExtension()).thenReturn("mp4");
        when(fileRepository.findByIdAndRoomId("video-id", "room"))
                .thenReturn(Optional.of(video));

        for (String question : List.of(
                "30초 쇼츠 만들어줘",
                "프리셋 없이 쇼츠 만들어줘",
                "프리셋 말고 기본 설정으로 쇼츠 만들어줘",
                "예능 프리셋 적용하지 말고 기본 설정으로 만들어줘",
                "프리셋 없이 만들어줘"
        )) {

            ChatRequest request = request(question);

            assertThat(ChatModelRequestFactory.requiresNamedVideoPreset(request)).isFalse();

            ChatModelRequest result = factory.create(request);

            assertThat(result.tools()).extracting(ChatModelTool::name)
                    .containsExactly("video_shorts_generate");
            assertThat(systemPrompt(result)).contains("presetName을 반드시 생략");
        }

        assertThat(ChatModelRequestFactory.requiresNamedVideoPreset(
                request("예능 프리셋으로 쇼츠 만들어줘")
        )).isTrue();

        ChatModelRequest mutation = factory.create(request("쇼츠 프리셋 만들어줘"));
        assertThat(mutation.tools()).isEmpty();
    }

    @Test
    void 코드와_빌드_프리셋_문의는_영상_도구_없이_일반_응답을_유지한다() {

        when(attachmentFactory.create(any())).thenReturn(
                new ChatAttachmentContext(List.of(), List.of())
        );

        ChatModelRequest result = factory.create(request("Vite 빌드 preset 설정 알려줘"));

        // The new context allow-list intentionally removes unrelated video capabilities;
        // a build preset explanation remains ordinary chat, not a video preset lookup.
        assertThat(result.tools()).isEmpty();
        assertThat(systemPrompt(result)).doesNotContain("현재 요청의 영상 스타일 프리셋 조회");
    }

    @Test
    void 추가_리뷰_요약_및_기존_영상_기능은_쇼츠_프리셋_경로로_가지_않는다() {
        when(attachmentFactory.create(any())).thenReturn(
                new ChatAttachmentContext(List.of("video-id"), List.of())
        );

        ChatFile video = mock(ChatFile.class);
        when(video.getExtension()).thenReturn("mp4");
        when(fileRepository.findByIdAndRoomId("video-id", "room"))
                .thenReturn(Optional.of(video));

        for (String question : List.of(
                "기본 설정으로 요약 영상 만들어줘",
                "예능 프리셋으로 쇼츠 만들지 말고 요약 영상 만들어줘",
                "요약 영상 만들어줘"
        )) {
            assertThat(factory.create(request(question)).tools()).extracting(ChatModelTool::name)
                    .as(question).containsExactly("video_summary_generate");
        }

        assertThat(factory.create(request("드라마 요약 영상 만들어줘")).tools())
                .extracting(ChatModelTool::name).containsExactly("drama_summary_generate");
        assertThat(factory.create(request("드라마 프리셋으로 쇼츠 만들지 말고 드라마 요약 영상 만들어줘")).tools())
                .extracting(ChatModelTool::name).containsExactly("drama_summary_generate");
        assertThat(factory.create(request("기존 쇼츠 제목 폰트를 바꿔줘")).tools())
                .extracting(ChatModelTool::name).containsExactly("video_edit");
    }

    @Test
    void 부정된_영상_종류가_아닌_최종_종류의_도구만_제공한다() {
        when(attachmentFactory.create(any())).thenReturn(
                new ChatAttachmentContext(List.of("video-id"), List.of())
        );
        ChatFile video = mock(ChatFile.class);
        when(video.getExtension()).thenReturn("mp4");
        when(fileRepository.findByIdAndRoomId("video-id", "room")).thenReturn(Optional.of(video));

        for (String question : List.of(
                "기본 설정으로 쇼츠 만들지 말고 요약 영상 만들어줘",
                "예능 프리셋으로 쇼츠 말고 요약 영상 만들어줘",
                "쇼츠 대신 요약 영상 만들어줘",
                "쇼츠 만들지 말고 요약 영상 만들어줘"
        )) {
            assertThat(factory.create(request(question)).tools()).extracting(ChatModelTool::name)
                    .as(question).containsExactly("video_summary_generate");
        }

        for (String question : List.of(
                "요약 영상 말고 쇼츠 만들어줘",
                "요약 영상 대신 쇼츠 뽑아줘",
                "요약 영상 말고 드라마2 프리셋으로 쇼츠 만들어줘"
        )) {
            assertThat(factory.create(request(question)).tools()).extracting(ChatModelTool::name)
                    .as(question).containsExactly("video_shorts_generate");
        }

        assertThat(factory.create(request("쇼츠 대신 드라마 요약 영상 만들어줘")).tools())
                .extracting(ChatModelTool::name).containsExactly("drama_summary_generate");
        assertThat(factory.create(request("쇼츠 말고 만들어줘")).tools()).isEmpty();
        assertThat(factory.create(request("쇼츠 만들지 마세요")).tools()).isEmpty();
    }

    @Test
    void 대체_요청에도_원본_영상이_없으면_생성_도구를_제공하지_않는다() {
        when(attachmentFactory.create(any())).thenReturn(new ChatAttachmentContext(List.of(), List.of()));
        assertThat(factory.create(request("요약 영상 말고 쇼츠 만들어줘")).tools()).isEmpty();
        assertThat(factory.create(request("쇼츠 대신 요약 영상 만들어줘")).tools()).isEmpty();
    }

    @Test
    void 문맥과_실제_저장된_이름이_충돌하면_도구를_제공하지_않는다() {
        when(presetService.listNames()).thenReturn(List.of("예능", "이 영상에서 예능"));
        assertThat(factory.create(request("이 영상에서 예능 프리셋으로 쇼츠 만들어줘")).tools())
                .isEmpty();
        verifyNoInteractions(attachmentFactory, fileRepository);
    }

    @Test
    void 채팅_선택_ID는_기존_메시지_원문과_독립적인_선택적_JSON_필드다() {
        JsonMapper mapper = JsonMapper.builder().build();
        ChatRequest withId = mapper.readValue("""
                {"roomId":"room","messages":[{"role":"user","content":"쇼츠 만들어줘"}],
                 "fileIds":["video-id"],"videoStylePresetId":"selected-id"}
                """, ChatRequest.class);
        ChatRequest legacy = mapper.readValue("""
                {"roomId":"room","messages":[{"role":"user","content":"쇼츠 만들어줘"}]}
                """, ChatRequest.class);

        assertThat(withId.getVideoStylePresetId()).isEqualTo("selected-id");
        assertThat(withId.getMessages().getFirst().getContent()).isEqualTo("쇼츠 만들어줘");
        assertThat(withId.getFileIds()).containsExactly("video-id");
        assertThat(legacy.getVideoStylePresetId()).isNull();
    }

    @Test
    void 채팅에서_선택한_프리셋은_쇼츠_생성에만_서버_옵션으로_제공한다() {
        when(attachmentFactory.create(any())).thenReturn(new ChatAttachmentContext(List.of("video-id"), List.of()));
        ChatFile video = mock(ChatFile.class);
        when(video.getExtension()).thenReturn("mp4");
        when(fileRepository.findByIdAndRoomId("video-id", "room")).thenReturn(Optional.of(video));

        for (String question : List.of(
                "쇼츠 만들어줘", "이 영상에서 재밌는 장면 3개 뽑아서 쇼츠 만들어줘",
                "쇼츠 뽑아줘", "요약 영상 말고 쇼츠 만들어줘",
                "제목 폰트를 Arial Bold로 변경해서 쇼츠 만들어줘",
                "이 영상으로 쇼츠 한 개 만들어줄래?", "GIF 합성해서 쇼츠 만들어줘"
        )) {
            ChatRequest request = selectedRequest(question);
            ChatModelRequest result = factory.create(request);
            assertThat(result.tools()).extracting(ChatModelTool::name).containsExactly("video_shorts_generate");
            assertThat(factory.create(request(question)).tools()).extracting(ChatModelTool::name)
                    .as(question).containsExactly("video_shorts_generate");
            assertThat(systemPrompt(result)).contains("채팅 화면에서 선택한 프리셋은 서버가 적용")
                    .doesNotContain("selected-id");
            assertThat(request.getMessages().getFirst().getContent()).isEqualTo(question);
        }

        for (String explicit : List.of(
                "드라마2 프리셋으로 쇼츠 만들어줘", "기본 설정으로 쇼츠 만들어줘",
                "쇼츠 3개 기본 설정으로 만들어줘", "이 영상에서 쇼츠 프리셋 없이 만들어줘"
        )) {
            ChatRequest request = selectedRequest(explicit);
            ChatModelRequest result = factory.create(request);
            assertThat(result.tools()).extracting(ChatModelTool::name).containsExactly("video_shorts_generate");
            assertThat(systemPrompt(result)).doesNotContain("채팅 화면에서 선택한 프리셋은 서버가 적용");
            assertThat(VideoPresetIntent.selectedPresetId(request, VideoPresetIntent.analyze(request))).isNull();
        }

        for (String ordinary : List.of(
                "안녕하세요", "요약 영상 만들어줘", "드라마 요약 영상 만들어줘",
                "기존 쇼츠 제목 폰트를 바꿔줘", "쇼츠 말고 요약 영상 만들어줘", "GIF 만들어줘",
                "쇼츠 제목 만들어줘", "쇼츠 만드는 방법 알려줘",
                "이 쇼츠를 GIF로 만들어줘", "쇼츠용 썸네일 만들어줘",
                "쇼츠에 쓸 제목 3개 만들어줘", "쇼츠를 위한 대본 만들어줘"
        )) {
            ChatRequest request = selectedRequest(ordinary);
            ChatModelRequest baseline = factory.create(request(ordinary));
            ChatModelRequest selected = factory.create(request);
            assertThat(selected.tools()).extracting(ChatModelTool::name)
                    .as(ordinary).containsExactlyElementsOf(baseline.tools().stream().map(ChatModelTool::name).toList());
            assertThat(systemPrompt(selected)).isEqualTo(systemPrompt(baseline));
            assertThat(VideoPresetIntent.selectedPresetId(request, VideoPresetIntent.analyze(request))).isNull();
        }

        verifyNoInteractions(presetService);
    }

    @Test
    void 쇼츠를_언급한_다른_결과물은_영상이_첨부되어도_쇼츠_전용_경로로_강제하지_않는다() {
        when(attachmentFactory.create(any())).thenReturn(new ChatAttachmentContext(List.of("video-id"), List.of()));
        ChatFile video = mock(ChatFile.class);
        when(video.getExtension()).thenReturn("mp4");
        when(fileRepository.findByIdAndRoomId("video-id", "room")).thenReturn(Optional.of(video));

        for (String question : List.of(
                "이 쇼츠를 GIF로 만들어줘",
                "쇼츠용 썸네일 만들어줘",
                "쇼츠에 쓸 제목 3개 만들어줘",
                "쇼츠를 위한 대본 만들어줘"
        )) {
            for (ChatRequest request : List.of(request(question), selectedRequest(question))) {
                ChatModelRequest result = factory.create(request);
                assertThat(result.tools()).extracting(ChatModelTool::name)
                        .as(question).contains("video_font_list", "video_summary_generate");
                assertThat(systemPrompt(result))
                        .doesNotContain("채팅 화면에서 선택한 프리셋은 서버가 적용");
            }
        }
    }

    @Test
    void 선택한_프리셋은_영상과_GIF가_첨부된_신규_쇼츠_오버레이_경로를_유지한다() {
        when(attachmentFactory.create(any()))
                .thenReturn(new ChatAttachmentContext(List.of("video-id", "gif-id"), List.of()));
        ChatFile video = mock(ChatFile.class);
        when(video.getExtension()).thenReturn("mp4");
        ChatFile gif = mock(ChatFile.class);
        when(gif.getExtension()).thenReturn("gif");
        when(fileRepository.findByIdAndRoomId("video-id", "room")).thenReturn(Optional.of(video));
        when(fileRepository.findByIdAndRoomId("gif-id", "room")).thenReturn(Optional.of(gif));

        String question = "GIF 합성해서 쇼츠 만들어줘";
        ChatModelRequest baseline = factory.create(request(question));
        ChatModelRequest selected = factory.create(selectedRequest(question));

        assertThat(baseline.tools()).extracting(ChatModelTool::name).containsExactly("video_shorts_generate");
        assertThat(selected.tools()).extracting(ChatModelTool::name).containsExactly("video_shorts_generate");
        assertThat(systemPrompt(selected)).contains("gifFileId", "채팅 화면에서 선택한 프리셋은 서버가 적용");
    }

    @Test
    void 선택_ID만_있거나_원본이_없어도_생성_도구를_강제로_실행하지_않는다() {
        when(attachmentFactory.create(any())).thenReturn(new ChatAttachmentContext(List.of(), List.of()));

        ChatModelRequest ordinary = factory.create(selectedRequest("안녕하세요"));
        assertThat(ordinary.tools()).extracting(ChatModelTool::name)
                .containsExactlyElementsOf(factory.create(request("안녕하세요")).tools().stream().map(ChatModelTool::name).toList());
        assertThat(systemPrompt(ordinary)).doesNotContain("채팅 화면에서 선택한 프리셋은 서버가 적용");
        assertThat(factory.create(selectedRequest("쇼츠 뽑아줘")).tools()).isEmpty();
        verifyNoInteractions(presetService);
    }

    @Test
    void 신규_쇼츠의_표현에_관계없이_선택_여부는_도구_라우팅에_영향을_주지_않는다() {
        when(attachmentFactory.create(any()))
                .thenReturn(new ChatAttachmentContext(List.of("video-id", "gif-id"), List.of()));
        ChatFile video = mock(ChatFile.class);
        when(video.getExtension()).thenReturn("mp4");
        ChatFile gif = mock(ChatFile.class);
        when(gif.getExtension()).thenReturn("gif");
        when(fileRepository.findByIdAndRoomId("video-id", "room")).thenReturn(Optional.of(video));
        when(fileRepository.findByIdAndRoomId("gif-id", "room")).thenReturn(Optional.of(gif));

        for (String question : List.of(
                "쇼츠 만들어줘", "쇼츠 한 개 만들어줄래?", "쇼츠 30초짜리로 만들어줘",
                "30초짜리 쇼츠 1개 만들어줘", "쇼츠에 GIF 넣어서 만들어줘",
                "GIF 합성해서 쇼츠 만들어줘", "이 영상에서 재밌는 장면 3개 골라서 쇼츠로 만들어줘",
                "이 영상 쇼츠로 뽑아줄 수 있어?"
        )) {
            ChatModelRequest baseline = factory.create(request(question));
            ChatModelRequest selected = factory.create(selectedRequest(question));
            assertThat(baseline.tools()).as(question).extracting(ChatModelTool::name)
                    .containsExactly("video_shorts_generate");
            assertThat(selected.tools()).as(question).isEqualTo(baseline.tools());
            assertThat(systemPrompt(selected)).contains("채팅 화면에서 선택한 프리셋은 서버가 적용");
        }

        for (String question : List.of(
                "쇼츠 제목 추천해줘", "쇼츠에 쓸 제목 3개 만들어줘", "쇼츠를 위한 대본 만들어줘",
                "쇼츠용 썸네일 만들어줘", "이 쇼츠를 GIF로 만들어줘", "쇼츠 만드는 방법 알려줘",
                "쇼츠 만들지 말고 요약 영상 만들어줘", "기존 쇼츠 제목만 변경해줘"
        )) {
            ChatModelRequest baseline = factory.create(request(question));
            ChatModelRequest selected = factory.create(selectedRequest(question));
            assertThat(selected.tools()).as(question).isEqualTo(baseline.tools());
            assertThat(selected.tools()).extracting(ChatModelTool::name)
                    .as(question).isNotEqualTo(List.of("video_shorts_generate"));
            assertThat(systemPrompt(selected)).isEqualTo(systemPrompt(baseline))
                    .doesNotContain("채팅 화면에서 선택한 프리셋은 서버가 적용");
        }
    }

    @Test
    void 복합_요약_요청은_영상이_있으면_일반_Function_Calling을_유지하고_없으면_생성하지_않는다() {
        when(attachmentFactory.create(any()))
                .thenReturn(new ChatAttachmentContext(List.of("video-id"), List.of()));
        ChatFile video = mock(ChatFile.class);
        when(video.getExtension()).thenReturn("mp4");
        when(fileRepository.findByIdAndRoomId("video-id", "room")).thenReturn(Optional.of(video));

        for (String question : List.of(
                "이 영상 5분으로 요약해서 만들어줘",
                "드라마 1화부터 4화까지 요약해서 20분짜리 영상 만들어줘"
        )) {
            ChatModelRequest baseline = factory.create(request(question));
            ChatModelRequest selected = factory.create(selectedRequest(question));
            assertThat(baseline.tools()).as(question).extracting(ChatModelTool::name)
                    .contains("video_summary_generate", "drama_summary_generate", "video_font_list");
            assertThat(selected.tools()).isEqualTo(baseline.tools());
            assertThat(systemPrompt(selected)).isEqualTo(systemPrompt(baseline));
        }

        when(attachmentFactory.create(any())).thenReturn(new ChatAttachmentContext(List.of(), List.of()));
        assertThat(factory.create(request("이 영상 5분으로 요약해서 만들어줘")).tools()).isEmpty();
        assertThat(factory.create(request("드라마 1화부터 4화까지 요약해서 20분짜리 영상 만들어줘")).tools()).isEmpty();
    }

    @Test
    void 사용법_질문은_편집_전용_라우팅을_하지_않고_명시적_편집은_기존_경로를_유지한다() {
        when(attachmentFactory.create(any())).thenReturn(new ChatAttachmentContext(List.of(), List.of()));
        for (String question : List.of(
                "프로젝트 버전 변경 방법 알려줘", "쇼츠 제목 변경하는 방법 알려줘", "제목 수정 방법 알려줘",
                "영상 편집 방법 설명해줘", "자막 위치를 어떻게 변경할 수 있어?"
        )) {
            ChatModelRequest baseline = factory.create(request(question));
            ChatModelRequest selected = factory.create(selectedRequest(question));
            if (question.contains("쇼츠") || question.contains("영상") || question.contains("자막")) {
                assertThat(baseline.tools()).as(question).extracting(ChatModelTool::name)
                        .contains("video_font_list", "video_summary_generate");
            } else {
                // Generic project/version/title questions no longer advertise unrelated Tools.
                assertThat(baseline.tools()).as(question).isEmpty();
            }
            assertThat(selected.tools()).isEqualTo(baseline.tools());
            assertThat(systemPrompt(selected)).contains("사용법이나 설명을 요청하면 편집 도구를 호출하지 말고 답변하세요");
        }
        for (String question : List.of("방금 만든 쇼츠 제목 변경해줘", "이전 버전으로 복원해줘", "자막 위치를 위로 올려줘")) {
            ChatModelRequest baseline = factory.create(request(question));
            assertThat(baseline.tools()).as(question).extracting(ChatModelTool::name).containsExactly("video_edit");
            assertThat(factory.create(selectedRequest(question)).tools()).isEqualTo(baseline.tools());
        }
    }

    private ChatRequest selectedRequest(String question) {
        ChatRequest request = request(question);
        when(request.getVideoStylePresetId()).thenReturn("selected-id");
        return request;
    }

    private ChatRequest request(String question) {

        ChatMessageRequest message = new ChatMessageRequest();
        message.setRole("user");
        message.setContent(question);

        ChatRequest request = mock(ChatRequest.class);
        when(request.getRoomId()).thenReturn("room");
        when(request.getMessages()).thenReturn(List.of(message));

        return request;
    }

    private String systemPrompt(ChatModelRequest request) {

        return request.messages().stream()
                .filter(message -> "system".equals(message.getRole()))
                .map(ChatModelMessage::getContent)
                .reduce("", String::concat);
    }
}

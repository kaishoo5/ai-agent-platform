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

        var registry = new ToolRegistry(List.of(shortsTool, fontTool, lookup));

        factory = new ChatModelRequestFactory(
                attachmentFactory, messageFactory, registry,
                fileRepository, new ChatModelToolMapper()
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
                "예능 프리셋 적용하고 제목 폰트만 나눔손글씨로 변경해서 만들어줘"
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
    void 코드와_빌드_프리셋_문의는_기존_도구_접근을_제한하지_않는다() {

        when(attachmentFactory.create(any())).thenReturn(
                new ChatAttachmentContext(List.of(), List.of())
        );

        ChatModelRequest result = factory.create(request("Vite 빌드 preset 설정 알려줘"));

        assertThat(result.tools()).extracting(ChatModelTool::name)
                .contains("video_shorts_generate", "video_font_list", "video_style_preset_lookup");

        assertThat(systemPrompt(result)).doesNotContain("현재 요청의 영상 스타일 프리셋 조회");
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

package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.domain.tool.model.ToolExecutionContext;
import com.agent.aiagent.domain.tool.model.ToolParameter;
import com.agent.aiagent.domain.tool.model.ToolResult;
import com.agent.aiagent.domain.video.service.VideoShortsGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class VideoShortsGenerateToolTest {

    private VideoShortsGenerator generator;
    private VideoShortsGenerateTool tool;

    @BeforeEach
    void setUp() {
        generator = mock(VideoShortsGenerator.class);
        tool = new VideoShortsGenerateTool(generator);
    }

    @Test
    void 프리셋_이름은_명시적인_요청에서만_사용하는_선택적_문자열이다() {
        ToolParameter parameter =
                tool.getSpecification().parameters().get("presetName");

        assertThat(parameter)
                .isNotNull();

        assertThat(parameter.type())
                .isEqualTo("string");

        assertThat(parameter.required())
                .isFalse();

        assertThat(parameter.description())
                .contains("명시적으로 지정한", "기본 스타일", "생략");

        assertThat(tool.getSpecification().description())
                .contains("프리셋 검증 오류 시 프리셋을 생략해 다시 호출하지 않습니다.");

        assertThat(tool.getSpecification().parameters())
                .doesNotContainKeys("titleStyle", "subtitleStyle", "videoStylePresetId", "presetId");
    }

    @Test
    void 신뢰된_컨텍스트_ID와_명시된_폰트만_생성기에_전달한다() {
        when(generator.generateByPresetId(
                "video", 45_000L, 1, null, null, 200, null,
                0L, 45L, true, "Title Font", null, "selected"
        )).thenReturn(List.of(Path.of("shorts.mp4")));

        ToolResult result = tool.execute(
                Map.of("fileId", "video", "videoStylePresetId", "injected",
                        "presetId", "also-injected", "titleFont", "Title Font"),
                new ToolExecutionContext("room", List.of("video"), "selected")
        );

        assertThat(result.success()).isTrue();
        verify(generator).generateByPresetId(
                "video", 45_000L, 1, null, null, 200, null,
                0L, 45L, true, "Title Font", null, "selected"
        );
        verifyNoMoreInteractions(generator);
    }

    @Test
    void 명시된_이름이_선택한_ID보다_우선한다() {
        when(generator.generate(
                "video", 45_000L, 1, null, null, 200, null,
                0L, 45L, true, null, null, "explicit"
        )).thenReturn(List.of(Path.of("shorts.mp4")));

        ToolResult result = tool.execute(
                Map.of("fileId", "video", "presetName", "explicit"),
                new ToolExecutionContext("room", List.of("video"), "selected")
        );

        assertThat(result.success()).isTrue();
        verify(generator).generate(
                "video", 45_000L, 1, null, null, 200, null,
                0L, 45L, true, null, null, "explicit"
        );
        verifyNoMoreInteractions(generator);
    }

    @Test
    void 모델_ID만_있으면_기존_기본값을_사용한다() {
        when(generator.generate(
                "video", 45_000L, 1, null, null, 200, null,
                0L, 45L, true, null, null
        )).thenReturn(List.of(Path.of("shorts.mp4")));

        ToolResult result = tool.execute(
                Map.of("fileId", "video", "videoStylePresetId", "injected"),
                new ToolExecutionContext("room", List.of("video"))
        );

        assertThat(result.success()).isTrue();
        verify(generator).generate(
                "video", 45_000L, 1, null, null, 200, null,
                0L, 45L, true, null, null
        );
        verifyNoMoreInteractions(generator);
    }

    @Test
    void 삭제된_선택_ID는_기본값으로_재시도하지_않는다() {
        when(generator.generateByPresetId(
                "video", 45_000L, 1, null, null, 200, null,
                0L, 45L, true, null, null, "deleted"
        )).thenThrow(new IllegalArgumentException("프리셋을 다시 선택해 주세요."));

        ToolResult result = tool.execute(
                Map.of("fileId", "video"),
                new ToolExecutionContext("room", List.of("video"), "deleted")
        );

        assertThat(result.success()).isFalse();
        assertThat(result.content()).contains("다시 선택");
        verify(generator).generateByPresetId(
                "video", 45_000L, 1, null, null, 200, null,
                0L, 45L, true, null, null, "deleted"
        );
        verifyNoMoreInteractions(generator);
    }

    @Test
    void 프리셋_이름을_앞뒤_공백만_제거하여_기존_옵션과_함께_전달한다() {
        when(generator.generate(
                "video",
                30_000L,
                2,
                "예시 제목",
                "gif",
                150,
                "BOTTOM_LEFT",
                1L,
                20L,
                false,
                null,
                null,
                "My 스타일 프리셋"
        )).thenReturn(List.of(Path.of("first.mp4"), Path.of("second.mp4")));

        ToolResult result = tool.execute(Map.ofEntries(
                Map.entry("fileId", "video"),
                Map.entry("durationSeconds", 30),
                Map.entry("count", 2),
                Map.entry("title", "예시 제목"),
                Map.entry("gifFileId", "gif"),
                Map.entry("gifWidth", 150),
                Map.entry("gifPosition", "BOTTOM_LEFT"),
                Map.entry("gifStartSeconds", 1),
                Map.entry("gifEndSeconds", 20),
                Map.entry("gifLoop", false),
                Map.entry("presetName", "  My 스타일 프리셋  ")
        ));

        assertThat(result.success()).isTrue();
        assertThat(result.metadata().get("generatedFiles"))
                .isEqualTo(List.of("first.mp4", "second.mp4"));

        verify(generator).generate(
                "video",
                30_000L,
                2,
                "예시 제목",
                "gif",
                150,
                "BOTTOM_LEFT",
                1L,
                20L,
                false,
                null,
                null,
                "My 스타일 프리셋"
        );
        verifyNoMoreInteractions(generator);
    }

    @Test
    void 프리셋을_생략하면_기존_생성_경로를_사용한다() {
        when(generator.generate(
                "video",
                45_000L,
                1,
                null,
                null,
                200,
                null,
                0L,
                45L,
                true,
                null,
                null
        )).thenReturn(List.of(Path.of("shorts.mp4")));

        ToolResult result = tool.execute(Map.of("fileId", "video"));

        assertThat(result.success()).isTrue();

        verify(generator).generate(
                "video",
                45_000L,
                1,
                null,
                null,
                200,
                null,
                0L,
                45L,
                true,
                null,
                null
        );
        verifyNoMoreInteractions(generator);
    }

    @Test
    void 프리셋과_명시된_제목_및_자막_폰트를_그대로_전달한다() {
        when(generator.generate(
                "video",
                45_000L,
                1,
                null,
                null,
                200,
                null,
                0L,
                45L,
                true,
                "Title Font",
                "Subtitle Font",
                "기본 프리셋"
        )).thenReturn(List.of(Path.of("shorts.mp4")));

        ToolResult result = tool.execute(Map.of(
                "fileId", "video",
                "titleFont", "Title Font",
                "subtitleFont", "Subtitle Font",
                "presetName", "기본 프리셋"
        ));

        assertThat(result.success()).isTrue();

        verify(generator).generate(
                "video",
                45_000L,
                1,
                null,
                null,
                200,
                null,
                0L,
                45L,
                true,
                "Title Font",
                "Subtitle Font",
                "기본 프리셋"
        );
        verifyNoMoreInteractions(generator);
    }

    @Test
    void 명시된_빈_프리셋_이름은_기본값으로_대체하지_않는다() {
        ToolResult result = tool.execute(Map.of(
                "fileId", "video",
                "presetName", "   "
        ));

        assertThat(result.success()).isFalse();
        assertThat(result.content()).contains("프리셋 이름", "문자열");

        verifyNoInteractions(generator);
    }

    @Test
    void 문자열이_아닌_프리셋_이름을_거부한다() {
        ToolResult result = tool.execute(Map.of(
                "fileId", "video",
                "presetName", 123
        ));

        assertThat(result.success()).isFalse();
        assertThat(result.content()).contains("프리셋 이름", "문자열");

        verifyNoInteractions(generator);
    }

    @Test
    void 프리셋_검증_오류를_그대로_전달하고_기본값으로_재시도하지_않는다() {
        when(generator.generate(
                "video",
                45_000L,
                1,
                null,
                null,
                200,
                null,
                0L,
                45L,
                true,
                null,
                null,
                "삭제된 프리셋"
        )).thenThrow(new IllegalArgumentException("존재하지 않는 프리셋: 삭제된 프리셋"));

        ToolResult result = tool.execute(Map.of(
                "fileId", "video",
                "presetName", "삭제된 프리셋"
        ));

        assertThat(result.success()).isFalse();
        assertThat(result.content()).contains("존재하지 않는 프리셋: 삭제된 프리셋");

        verify(generator).generate(
                "video",
                45_000L,
                1,
                null,
                null,
                200,
                null,
                0L,
                45L,
                true,
                null,
                null,
                "삭제된 프리셋"
        );
        verifyNoMoreInteractions(generator);
    }
}

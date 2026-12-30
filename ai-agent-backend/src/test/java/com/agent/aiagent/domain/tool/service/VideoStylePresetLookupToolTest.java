package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.domain.tool.model.ToolResult;
import com.agent.aiagent.domain.video.model.VideoSubtitleStyle;
import com.agent.aiagent.domain.video.model.VideoTitleStyle;
import com.agent.aiagent.infra.provider.gemini.GeminiToolMapper;
import com.agent.aiagent.infra.provider.ollama.OllamaToolMapper;
import com.agent.aiagent.provider.chat.ChatModelToolMapper;
import com.agent.aiagent.settings.dto.VideoStylePresetResponse;
import com.agent.aiagent.settings.service.VideoStylePresetService;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class VideoStylePresetLookupToolTest {

    private final VideoStylePresetService service = mock(VideoStylePresetService.class);
    private final JsonMapper objectMapper = JsonMapper.builder().build();
    private final VideoStylePresetLookupTool tool =
            new VideoStylePresetLookupTool(service, objectMapper);

    @Test
    void 프리셋_목록은_실제_폰트와_스타일을_반환한다() {

        when(service.list()).thenReturn(List.of(preset("뉴스", "")));
        ToolResult result = tool.execute(Map.of());

        assertThat(result.success()).isTrue();
        assertThat(result.content()).contains(
                "뉴스", "제목 폰트", "(시스템 기본 폰트)",
                "자막폰트PS", "\"fontSize\":68", "\"fontSize\":94"
        );
        assertThat(result.metadata()).containsEntry("presetCount", 1);
        verify(service).list();
        verifyNoMoreInteractions(service);
    }

    @Test
    void 특정_이름은_원문으로_정확_조회한다() {

        String name = "  Drama  ";
        when(service.requireByName(name)).thenReturn(preset("Drama", "TitleFontPS"));

        ToolResult result = tool.execute(Map.of("presetName", name));

        assertThat(result.success()).isTrue();
        assertThat(result.content()).contains("Drama", "TitleFontPS");
        verify(service).requireByName(name);
        verifyNoMoreInteractions(service);
    }

    @Test
    void 빈_목록과_존재하지_않는_프리셋은_구분한다() {

        when(service.list()).thenReturn(List.of());
        when(service.requireByName("Unknown"))
                .thenThrow(new IllegalArgumentException("사용할 수 있는 프리셋: 뉴스"));

        assertThat(tool.execute(Map.of()).content())
                .isEqualTo("저장된 영상 스타일 프리셋이 없습니다.");

        ToolResult missing = tool.execute(Map.of("presetName", "Unknown"));

        assertThat(missing.success()).isFalse();
        assertThat(missing.content()).contains("뉴스");
        assertThat(tool.execute(Map.of("presetName", 123)).success()).isFalse();

        verify(service).list();
        verify(service).requireByName("Unknown");
        verifyNoMoreInteractions(service);
    }

    @Test
    void 레지스트리와_양쪽_모델_도구_스키마에_선택_이름_인자가_노출된다() {

        ToolRegistry registry = new ToolRegistry(List.of(tool));

        assertThat(registry.find("video_style_preset_lookup")).contains(tool);

        var mapped = new ChatModelToolMapper().map(tool.getSpecification());

        assertThat(mapped.parameters().get("presetName").required()).isFalse();

        var ollama = new OllamaToolMapper().map(mapped).getFunction();
        assertThat(ollama.getName()).isEqualTo("video_style_preset_lookup");
        assertThat(ollama.getParameters().getRequired()).isEmpty();
        assertThat(ollama.getParameters().getProperties()).containsOnlyKeys("presetName");

        var gemini = objectMapper.valueToTree(
                new GeminiToolMapper().map(List.of(mapped))
        ).get(0).get("functionDeclarations").get(0);

        assertThat(gemini.get("name").asText()).isEqualTo("video_style_preset_lookup");
        assertThat(gemini.get("parameters").has("required")).isFalse();
        assertThat(gemini.get("parameters").get("properties")
                .get("presetName").get("type").asText()).isEqualTo("STRING");
    }

    private VideoStylePresetResponse preset(String name, String titleFont) {

        return new VideoStylePresetResponse(
                "id", name, titleFont, "자막폰트PS",
                VideoTitleStyle.defaults(), VideoSubtitleStyle.defaults(),
                LocalDateTime.of(2026, 12, 30, 0, 0),
                LocalDateTime.of(2026, 12, 30, 0, 0)
        );
    }
}

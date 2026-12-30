package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.domain.tool.model.ToolParameter;
import com.agent.aiagent.domain.tool.model.ToolResult;
import com.agent.aiagent.domain.tool.model.ToolSpecification;
import com.agent.aiagent.settings.dto.VideoStylePresetResponse;
import com.agent.aiagent.settings.service.VideoStylePresetService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class VideoStylePresetLookupTool implements AgentTool {

    private static final ToolSpecification SPECIFICATION = new ToolSpecification(
            "video_style_preset_lookup",
            """
            설정 화면에 실제 저장된 영상 스타일 프리셋을 읽기 전용으로 조회합니다.
            전체 목록과 각 프리셋의 제목/자막 폰트 및 스타일 값을 반환합니다.
            presetName이 있으면 저장된 이름과 정확하게 일치하는 프리셋만 조회합니다.
            사용자가 입력한 프리셋 이름을 그대로 전달하세요.
            존재하지 않는 이름을 부분 일치하거나 다른 이름으로 대체하지 않습니다.
            프리셋 생성, 수정, 삭제는 설정 화면에서만 가능하며 이 도구는 조회 전용입니다.
            특정 이름의 프리셋을 적용해 새 쇼츠를 생성하라는 요청에는
            별도로 이 도구를 호출하지 말고 video_shorts_generate의 presetName을 사용하세요.
            """,
            Map.of("presetName", new ToolParameter(
                    "string",
                    "정확한 프리셋 이름입니다. 전체 목록 조회 시 생략합니다.",
                    false
            ))
    );

    private final VideoStylePresetService presetService;
    private final ObjectMapper objectMapper;

    @Override
    public ToolSpecification getSpecification() {

        return SPECIFICATION;
    }

    @Override
    public ToolResult execute(Map<String, Object> arguments) {

        try {

            Object name = arguments == null ? null : arguments.get("presetName");

            if (name != null && !(name instanceof String)) {
                return ToolResult.failure("프리셋 이름은 문자열이어야 합니다.");
            }

            List<VideoStylePresetResponse> presets = name == null
                    ? presetService.list()
                    : List.of(presetService.requireByName((String) name));

            if (presets.isEmpty()) {
                return ToolResult.success(
                        "저장된 영상 스타일 프리셋이 없습니다.",
                        Map.of("presetCount", 0)
                );
            }

            StringBuilder content = new StringBuilder("저장된 영상 스타일 프리셋 조회 결과: ")
                    .append(presets.size())
                    .append("개\n");

            for (VideoStylePresetResponse preset : presets) {
                content.append("\n- 프리셋 이름: ")
                        .append(objectMapper.writeValueAsString(preset.name()))
                        .append("\n  - 제목 폰트: ")
                        .append(formatFont(preset.titleFont()))
                        .append("\n  - 제목 스타일: ")
                        .append(objectMapper.writeValueAsString(preset.titleStyle()))
                        .append("\n  - 자막 폰트: ")
                        .append(formatFont(preset.subtitleFont()))
                        .append("\n  - 자막 스타일: ")
                        .append(objectMapper.writeValueAsString(preset.subtitleStyle()))
                        .append("\n");
            }

            return ToolResult.success(
                    content.toString(),
                    Map.of("presetCount", presets.size())
            );

        } catch (IllegalArgumentException exception) {

            return ToolResult.failure(exception.getMessage());

        } catch (Exception exception) {

            log.error("영상 스타일 프리셋 조회 실패.", exception);

            return ToolResult.failure("영상 스타일 프리셋 조회 중 오류가 발생했습니다.");
        }
    }

    private String formatFont(String font) {

        return font.isEmpty()
                ? "(시스템 기본 폰트)"
                : objectMapper.writeValueAsString(font);
    }
}

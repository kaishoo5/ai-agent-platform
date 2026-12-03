package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.domain.tool.model.ToolResult;
import com.agent.aiagent.domain.tool.model.ToolSpecification;
import com.agent.aiagent.domain.video.model.VideoFont;
import com.agent.aiagent.domain.video.service.VideoFontService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class VideoFontListTool implements AgentTool {

    private static final ToolSpecification SPECIFICATION =
            new ToolSpecification(
                    "video_font_list",
                    """
                    영상 제목 및 자막에 사용할 수 있는 폰트 목록을 조회합니다.
                    로컬 폰트 저장소에 등록된 실제 폰트 정보를 반환합니다.
                    사용자가 사용 가능한 폰트 목록, 글꼴 목록,
                    쇼츠 제목이나 자막에 적용 가능한 폰트를 물어보면
                    반드시 이 도구를 사용하세요.
                    존재하지 않는 폰트를 임의로 만들어내지 마세요.
                    """,
                    Map.of()
            );

    private final VideoFontService videoFontService;

    @Override
    public ToolSpecification getSpecification() {
        return SPECIFICATION;
    }

    @Override
    public ToolResult execute(
            Map<String, Object> arguments
    ) {

        log.info("Video Font List Tool 실행 시작.");

        try {

            List<VideoFont> fonts =
                    videoFontService.listFonts();

            if (fonts.isEmpty()) {
                return ToolResult.success(
                        "사용 가능한 영상 폰트가 없습니다.",
                        Map.of(
                                "fontCount", 0
                        )
                );
            }

            StringBuilder content =
                    new StringBuilder();

            content.append("사용 가능한 영상 폰트 목록\n");
            content.append("전체 폰트 수: ")
                    .append(fonts.size())
                    .append("\n\n");

            for (int index = 0; index < fonts.size(); index++) {

                VideoFont font = fonts.get(index);

                content.append(index + 1)
                        .append(". ")
                        .append(font.fullName())
                        .append("\n");

                content.append("   - Family: ")
                        .append(font.family())
                        .append("\n");

                content.append("   - PostScript Name: ")
                        .append(font.postScriptName())
                        .append("\n");

                content.append("   - File Name: ")
                        .append(font.fileName())
                        .append("\n");

                content.append("   - Font ID: ")
                        .append(font.id())
                        .append("\n\n");
            }

            log.info(
                    "Video Font List Tool 실행 완료. fontCount={}",
                    fonts.size()
            );

            return ToolResult.success(
                    content.toString(),
                    Map.of(
                            "fontCount", fonts.size()
                    )
            );

        } catch (Exception exception) {

            log.error(
                    "Video Font List Tool 실행 실패.",
                    exception
            );

            return ToolResult.failure(
                    "영상 폰트 목록 조회 중 오류가 발생했습니다."
            );
        }
    }
}
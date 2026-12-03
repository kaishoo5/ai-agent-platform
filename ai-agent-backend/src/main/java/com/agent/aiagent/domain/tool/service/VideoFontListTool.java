package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.domain.tool.model.ToolParameter;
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

    private static final int DEFAULT_LIMIT = 50;

    private static final ToolSpecification SPECIFICATION =
            new ToolSpecification(
                    "video_font_list",
                    """
                    영상 제목 및 자막에 사용할 수 있는 폰트 목록을 조회합니다.
                    로컬 폰트 저장소에 등록된 실제 폰트 정보를 반환합니다.

                    사용자가 사용 가능한 폰트 목록, 글꼴 목록,
                    특정 폰트의 존재 여부 또는 폰트 계열을 물어보면
                    반드시 이 도구를 사용하세요.

                    특정 폰트 이름이나 계열을 요청하면 keyword를 지정하세요.
                    검색어는 사용자가 입력한 원문 그대로 전달하세요.
                    별칭 및 부분 일치 검색은 Backend에서 처리합니다.

                    전체 목록을 명시적으로 요청하면 limit을 0으로 지정하세요.
                    상세 폰트 정보를 요청한 경우에만 detail을 true로 지정하세요.

                    반환된 폰트 이름을 생략하거나 변경하지 마세요.
                    존재하지 않는 폰트를 임의로 만들어내지 마세요.
                    일부 목록만 반환된 경우 전체 목록이라고 안내하지 마세요.
                    """,
                    Map.of(
                            "keyword",
                            new ToolParameter(
                                    "string",
                                    "폰트 이름, 계열 또는 별칭 검색어입니다. "
                                            + "사용자가 지정한 원문을 그대로 전달합니다. "
                                            + "지정하지 않으면 전체 폰트를 대상으로 조회합니다.",
                                    false
                            ),
                            "limit",
                            new ToolParameter(
                                    "number",
                                    "최대 반환 개수입니다. 기본값은 50입니다. "
                                            + "전체 목록을 요청한 경우 0을 지정합니다.",
                                    false
                            ),
                            "detail",
                            new ToolParameter(
                                    "boolean",
                                    "상세 폰트 정보 포함 여부입니다. "
                                            + "기본값은 false입니다. "
                                            + "Font ID, Family, 파일명 등 상세 정보를 "
                                            + "요청한 경우에만 true로 지정합니다.",
                                    false
                            )
                    )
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

        try {

            String keyword = getStringArgument(
                    arguments,
                    "keyword"
            );

            int limit = getIntArgument(
                    arguments,
                    "limit",
                    DEFAULT_LIMIT
            );

            boolean detail = getBooleanArgument(
                    arguments,
                    "detail",
                    false
            );

            if (limit < 0) {
                return ToolResult.failure(
                        "폰트 조회 개수는 0 이상이어야 합니다."
                );
            }

            log.info(
                    "Video Font List Tool 실행 시작. keyword={}, limit={}, detail={}",
                    keyword,
                    limit,
                    detail
            );

            List<VideoFont> fonts =
                    videoFontService.searchFonts(keyword);

            int totalCount = fonts.size();

            if (fonts.isEmpty()) {

                String message = keyword == null
                        ? "사용 가능한 영상 폰트가 없습니다."
                        : "검색어와 일치하는 영상 폰트가 없습니다: "
                        + keyword;

                return ToolResult.success(
                        message,
                        Map.of(
                                "fontCount", 0,
                                "totalCount", 0,
                                "returnedCount", 0,
                                "hasMore", false
                        )
                );
            }

            List<VideoFont> result = limit == 0
                    ? fonts
                    : fonts.stream()
                    .limit(limit)
                    .toList();

            int returnedCount = result.size();

            boolean hasMore =
                    returnedCount < totalCount;

            StringBuilder content =
                    new StringBuilder();

            content.append("사용 가능한 영상 폰트 목록\n");

            if (keyword != null) {
                content.append("검색어: ")
                        .append(keyword)
                        .append("\n");
            }

            content.append("검색 결과 수: ")
                    .append(totalCount)
                    .append("\n");

            content.append("반환 폰트 수: ")
                    .append(returnedCount)
                    .append("\n\n");

            if (detail) {
                appendDetailedFonts(content, result);
            } else {
                appendCompactFonts(content, result);
            }

            if (hasMore) {

                content.append("\n검색 결과 중 ")
                        .append(returnedCount)
                        .append("개만 반환했습니다. ")
                        .append("나머지 ")
                        .append(totalCount - returnedCount)
                        .append("개는 생략되었습니다.\n");

                content.append(
                        "전체 목록을 조회하려면 limit=0으로 요청하세요.\n"
                );
            }

            log.info(
                    "Video Font List Tool 실행 완료. keyword={}, totalCount={}, returnedCount={}, detail={}, contentLength={}",
                    keyword,
                    totalCount,
                    returnedCount,
                    detail,
                    content.length()
            );

            return ToolResult.success(
                    content.toString(),
                    Map.of(
                            "fontCount", returnedCount,
                            "totalCount", totalCount,
                            "returnedCount", returnedCount,
                            "hasMore", hasMore,
                            "detail", detail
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

    private void appendCompactFonts(
            StringBuilder content,
            List<VideoFont> fonts
    ) {

        content.append("Full Name | PostScript Name\n\n");

        for (int index = 0; index < fonts.size(); index++) {

            VideoFont font = fonts.get(index);

            content.append(index + 1)
                    .append(". ")
                    .append(font.fullName())
                    .append(" | ")
                    .append(font.postScriptName())
                    .append("\n");
        }
    }

    private void appendDetailedFonts(
            StringBuilder content,
            List<VideoFont> fonts
    ) {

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
    }

    private String getStringArgument(
            Map<String, Object> arguments,
            String key
    ) {

        if (arguments == null) {
            return null;
        }

        Object value = arguments.get(key);

        if (value == null) {
            return null;
        }

        String result = value.toString().trim();

        return result.isBlank()
                ? null
                : result;
    }

    private int getIntArgument(
            Map<String, Object> arguments,
            String key,
            int defaultValue
    ) {

        String value = getStringArgument(
                arguments,
                key
        );

        if (value == null) {
            return defaultValue;
        }

        try {

            return new java.math.BigDecimal(value)
                    .intValueExact();

        } catch (NumberFormatException | ArithmeticException exception) {

            return defaultValue;
        }
    }

    private boolean getBooleanArgument(
            Map<String, Object> arguments,
            String key,
            boolean defaultValue
    ) {

        String value = getStringArgument(
                arguments,
                key
        );

        if (value == null) {
            return defaultValue;
        }

        if ("true".equalsIgnoreCase(value)) {
            return true;
        }

        if ("false".equalsIgnoreCase(value)) {
            return false;
        }

        return defaultValue;
    }
}
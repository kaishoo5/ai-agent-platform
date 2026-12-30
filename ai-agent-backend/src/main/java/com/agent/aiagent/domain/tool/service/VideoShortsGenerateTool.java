package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.domain.tool.model.ToolExecutionContext;
import com.agent.aiagent.domain.tool.model.ToolParameter;
import com.agent.aiagent.domain.tool.model.ToolResult;
import com.agent.aiagent.domain.tool.model.ToolSpecification;
import com.agent.aiagent.domain.video.service.VideoShortsGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
public class VideoShortsGenerateTool implements AgentTool {

    private static final long DEFAULT_DURATION_SECONDS =
            45L;

    private static final long DEFAULT_COUNT =
            1L;

    private static final long MAX_COUNT =
            10L;

    private static final ToolSpecification SPECIFICATION =
            new ToolSpecification(
                    "video_shorts_generate",
                    "첨부된 영상에서 짧은 세로형 쇼츠 MP4 파일을 생성합니다. "
                            + "사용자가 쇼츠 영상 제작 또는 세로형 짧은 동영상 파일 생성을 "
                            + "명시적으로 요청한 경우에만 사용합니다. "
                            + "제목 추천, 대본, 썸네일, 방법 설명, 기존 쇼츠의 GIF 변환과 편집 요청에는 사용하지 않습니다. "
                            + "단, 새 쇼츠 생성 중 GIF 오버레이 요청은 이 도구를 사용합니다. "
                            + "요청이 불명확하거나 쇼츠 생성이 부정되면 호출하지 말고 확인합니다. "
                            + "영상의 특정 시간대 내용을 설명하거나 분석해 달라는 요청에는 사용하지 않습니다. "
                            + "사용자가 여러 개의 쇼츠를 요청한 경우 반드시 count에 요청한 개수를 지정하고 "
                            + "이 도구를 한 번만 호출합니다. "
                            + "사용자가 첨부 GIF 합성을 요청하면 gifFileId와 "
                            + "GIF 크기, 위치, 표시 시간, 반복 재생 옵션을 지정합니다. "
                            + "영상 fileId와 GIF fileId를 혼동하지 않습니다. "
                            + "제목 폰트와 자막 폰트는 선택적 파라미터입니다. "
                            + "현재 사용자 요청에서 특정 폰트 이름을 명시한 경우에만 "
                            + "titleFont 또는 subtitleFont에 해당 이름을 전달합니다. "
                            + "폰트를 지정하지 않았거나 설정된 기본 폰트 사용을 요청한 경우 "
                            + "해당 폰트 파라미터를 반드시 생략합니다. "
                            + "이전 대화, 대화 요약, Agent Memory에 포함된 폰트를 "
                            + "현재 요청에 임의로 재사용하지 않습니다. "
                            + "사용자가 현재 요청에서 저장된 스타일 프리셋의 이름을 "
                            + "명시한 경우에만 presetName에 이름 원문을 전달합니다. "
                            + "기본 스타일 사용을 요청하거나 프리셋 이름을 지정하지 않으면 반드시 생략합니다. "
                            + "이전 대화나 Agent Memory에서 프리셋 이름을 추측하지 않습니다. "
                            + "프리셋의 스타일 JSON 또는 폰트 값을 임의로 재구성하지 않습니다. "
                            + "프리셋과 함께 특정 폰트를 명시적으로 요청한 경우에만 해당 폰트 파라미터를 전달합니다. "
                            + "프리셋 검증 오류 시 프리셋을 생략해 다시 호출하지 않습니다. "
                            + "프리셋 및 기본 스타일 선택은 Backend에서 처리합니다. "
                            + "제목 폰트와 자막 폰트를 서로 혼동하지 않습니다.",
                    Map.ofEntries(
                            Map.entry(
                                    "fileId",
                                    new ToolParameter(
                                            "string",
                                            "쇼츠 영상을 생성할 첨부 영상의 fileId입니다. "
                                                    + "현재 첨부 파일 정보에 제공된 fileId를 그대로 사용합니다.",
                                            true
                                    )
                            ),
                            Map.entry(
                                    "durationSeconds",
                                    new ToolParameter(
                                            "number",
                                            "각 쇼츠 영상의 목표 길이(초)입니다. "
                                                    + "사용자가 길이를 지정하지 않으면 45초를 사용합니다.",
                                            false
                                    )
                            ),
                            Map.entry(
                                    "count",
                                    new ToolParameter(
                                            "number",
                                            "생성할 쇼츠 영상의 개수입니다. "
                                                    + "사용자가 개수를 지정하지 않으면 1개를 생성합니다. "
                                                    + "여러 개를 요청한 경우 도구를 반복 호출하지 말고 "
                                                    + "이 값에 요청한 개수를 지정합니다.",
                                            false
                                    )
                            ),
                            Map.entry(
                                    "gifFileId",
                                    new ToolParameter(
                                            "string",
                                            "쇼츠 영상에 합성할 첨부 GIF 파일의 fileId입니다. "
                                                    + "사용자가 GIF 합성을 요청한 경우에만 지정합니다. "
                                                    + "현재 첨부 파일 정보에 제공된 GIF의 fileId를 사용합니다.",
                                            false
                                    )
                            ),
                            Map.entry(
                                    "gifWidth",
                                    new ToolParameter(
                                            "number",
                                            "GIF의 가로 크기(px)입니다. 기본값은 200입니다.",
                                            false
                                    )
                            ),
                            Map.entry(
                                    "gifPosition",
                                    new ToolParameter(
                                            "string",
                                            "GIF 표시 위치입니다. "
                                                    + "TOP_LEFT, TOP_CENTER, TOP_RIGHT, CENTER, "
                                                    + "BOTTOM_LEFT, BOTTOM_CENTER, BOTTOM_RIGHT 중 선택합니다. "
                                                    + "기본값은 TOP_RIGHT입니다.",
                                            false
                                    )
                            ),
                            Map.entry(
                                    "gifStartSeconds",
                                    new ToolParameter(
                                            "number",
                                            "생성되는 쇼츠 기준 GIF 표시 시작 시간(초)입니다. "
                                                    + "기본값은 0입니다.",
                                            false
                                    )
                            ),
                            Map.entry(
                                    "gifEndSeconds",
                                    new ToolParameter(
                                            "number",
                                            "생성되는 쇼츠 기준 GIF 표시 종료 시간(초)입니다. "
                                                    + "지정하지 않으면 쇼츠 목표 길이까지 표시합니다.",
                                            false
                                    )
                            ),
                            Map.entry(
                                    "gifLoop",
                                    new ToolParameter(
                                            "boolean",
                                            "GIF 애니메이션 반복 재생 여부입니다. 기본값은 true입니다.",
                                            false
                                    )
                            ),
                            Map.entry(
                                    "titleFont",
                                    new ToolParameter(
                                            "string",
                                            "현재 사용자 요청에서 명시적으로 지정한 제목 폰트 이름 원문. "
                                                    + "별칭 및 부분 이름도 그대로 전달한다. "
                                                    + "접두어 또는 접미어를 임의로 추가하지 않는다. "
                                                    + "현재 요청에 특정 폰트 이름이 없거나 "
                                                    + "설정된 기본 폰트 사용을 요청하면 반드시 생략한다. "
                                                    + "이전 대화 및 Agent Memory의 폰트를 재사용하지 않는다.",
                                            false
                                    )
                            ),
                            Map.entry(
                                    "presetName",
                                    new ToolParameter(
                                            "string",
                                            "현재 사용자 요청에서 명시적으로 지정한 저장된 스타일 프리셋 이름 원문. "
                                                    + "이름만 전달하며 스타일이나 폰트 값을 추측하지 않는다. "
                                                    + "이름이 없거나 기본 스타일 사용을 요청하면 생략한다. "
                                                    + "이전 대화 및 Agent Memory의 이름을 임의로 재사용하지 않는다.",
                                            false
                                    )
                            ),
                            Map.entry(
                                    "subtitleFont",
                                    new ToolParameter(
                                            "string",
                                            "현재 사용자 요청에서 명시적으로 지정한 자막 폰트 이름 원문. "
                                                    + "별칭 및 부분 이름도 그대로 전달한다. "
                                                    + "접두어 또는 접미어를 임의로 추가하지 않는다. "
                                                    + "현재 요청에 특정 폰트 이름이 없거나 "
                                                    + "설정된 기본 폰트 사용을 요청하면 반드시 생략한다. "
                                                    + "이전 대화 및 Agent Memory의 폰트를 재사용하지 않는다.",
                                            false
                                    )
                            )
                    )
            );

    private final VideoShortsGenerator videoShortsGenerator;

    @Override
    public ToolSpecification getSpecification() {
        return SPECIFICATION;
    }

    @Override
    public ToolResult execute(
            Map<String, Object> arguments
    ) {
        return execute(arguments, ToolExecutionContext.empty());
    }

    @Override
    public ToolResult execute(
            Map<String, Object> arguments,
            ToolExecutionContext context
    ) {
        String fileId =
                getStringArgument(
                        arguments,
                        "fileId"
                );

        if (fileId == null) {
            return ToolResult.failure(
                    "쇼츠로 만들 영상의 fileId가 없습니다."
            );
        }

        long durationSeconds =
                getLongArgument(
                        arguments,
                        "durationSeconds",
                        DEFAULT_DURATION_SECONDS
                );

        if (durationSeconds <= 0) {
            return ToolResult.failure(
                    "쇼츠 영상 길이는 0초보다 커야 합니다."
            );
        }

        long count =
                getLongArgument(
                        arguments,
                        "count",
                        DEFAULT_COUNT
                );

        if (
                count <= 0
                        || count > MAX_COUNT
        ) {
            return ToolResult.failure(
                    "쇼츠 생성 개수는 1개 이상 "
                            + MAX_COUNT
                            + "개 이하여야 합니다."
            );
        }

        String title =
                getStringArgument(
                        arguments,
                        "title"
                );

        String titleFont =
                getStringArgument(
                        arguments,
                        "titleFont"
                );

        String subtitleFont =
                getStringArgument(
                        arguments,
                        "subtitleFont"
                );

        Object presetNameValue =
                arguments.get("presetName");

        String presetName = null;

        if (presetNameValue != null) {
            if (!(presetNameValue instanceof String name) || name.trim().isBlank()) {
                return ToolResult.failure(
                        "프리셋 이름은 비어 있지 않은 문자열이어야 합니다."
                );
            }

            presetName = name.trim();
        }

        try {
            long targetDurationMillis =
                    Math.multiplyExact(
                            durationSeconds,
                            1_000L
                    );

            int targetCount =
                    Math.toIntExact(
                            count
                    );

            log.info(
                    "Video Shorts Generate Tool 실행 시작. fileId={}, durationSeconds={}, count={}, title={}, titleFont={}, subtitleFont={}, presetName={}",
                    fileId,
                    durationSeconds,
                    targetCount,
                    title,
                    titleFont,
                    subtitleFont,
                    presetName
            );

            String gifFileId =
                    getStringArgument(arguments, "gifFileId");

            int gifWidth =
                    Math.toIntExact(
                            getLongArgument(arguments, "gifWidth", 200L)
                    );

            String gifPosition =
                    getStringArgument(arguments, "gifPosition");

            long gifStartSeconds =
                    getLongArgument(arguments, "gifStartSeconds", 0L);

            long gifEndSeconds =
                    getLongArgument(
                            arguments,
                            "gifEndSeconds",
                            durationSeconds
                    );

            boolean gifLoop =
                    Boolean.parseBoolean(
                            String.valueOf(
                                    arguments.getOrDefault("gifLoop", true)
                            )
                    );

            List<Path> outputPaths;

            if (presetName != null) {
                outputPaths = videoShortsGenerator.generate(
                        fileId, targetDurationMillis, targetCount, title,
                        gifFileId, gifWidth, gifPosition, gifStartSeconds, gifEndSeconds,
                        gifLoop, titleFont, subtitleFont, presetName
                );
            } else if (context != null && context.videoStylePresetId() != null) {
                outputPaths = videoShortsGenerator.generateByPresetId(
                        fileId, targetDurationMillis, targetCount, title,
                        gifFileId, gifWidth, gifPosition, gifStartSeconds, gifEndSeconds,
                        gifLoop, titleFont, subtitleFont, context.videoStylePresetId()
                );
            } else {
                outputPaths = videoShortsGenerator.generate(
                        fileId, targetDurationMillis, targetCount, title,
                        gifFileId, gifWidth, gifPosition, gifStartSeconds, gifEndSeconds,
                        gifLoop, titleFont, subtitleFont
                );
            }

            log.info(
                    "Video Shorts Generate Tool 실행 완료. fileId={}, durationSeconds={}, count={}, outputPaths={}",
                    fileId,
                    durationSeconds,
                    outputPaths.size(),
                    outputPaths
            );

            List<String> generatedFileNames =
                    outputPaths.stream()
                            .map(
                                    outputPath ->
                                            outputPath
                                                    .getFileName()
                                                    .toString()
                            )
                            .toList();

            String generatedFiles =
                    generatedFileNames.stream()
                            .collect(
                                    Collectors.joining(
                                            System.lineSeparator()
                                    )
                            );

            return ToolResult.success(
                    "쇼츠 영상 생성이 완료되었습니다."
                            + System.lineSeparator()
                            + "목표 길이: "
                            + durationSeconds
                            + "초"
                            + System.lineSeparator()
                            + "생성 개수: "
                            + outputPaths.size()
                            + "개"
                            + System.lineSeparator()
                            + "생성 파일:"
                            + System.lineSeparator()
                            + generatedFiles,
                    Map.of(
                            "generatedFiles",
                            generatedFileNames
                    )
            );
        } catch (ArithmeticException exception) {
            return ToolResult.failure(
                    "쇼츠 영상 길이 또는 생성 개수 값이 너무 큽니다."
            );
        } catch (Exception exception) {
            log.error(
                    "Video Shorts Generate Tool 실행 실패. fileId={}, durationSeconds={}, count={}",
                    fileId,
                    durationSeconds,
                    count,
                    exception
            );

            return ToolResult.failure(
                    "쇼츠 영상을 생성하는 중 오류가 발생했습니다: "
                            + exception.getMessage()
            );
        }
    }

    private String getStringArgument(
            Map<String, Object> arguments,
            String name
    ) {
        if (arguments == null) {
            return null;
        }

        Object value =
                arguments.get(
                        name
                );

        if (value == null) {
            return null;
        }

        String normalizedValue =
                value.toString()
                        .trim();

        return normalizedValue.isBlank()
                ? null
                : normalizedValue;
    }

    private long getLongArgument(
            Map<String, Object> arguments,
            String name,
            long defaultValue
    ) {
        if (
                arguments == null
                        || arguments.get(name) == null
        ) {
            return defaultValue;
        }

        Object value =
                arguments.get(
                        name
                );

        if (value instanceof Number number) {
            return number.longValue();
        }

        String normalizedValue =
                value.toString()
                        .trim();

        if (normalizedValue.isBlank()) {
            return defaultValue;
        }

        try {
            return Long.parseLong(
                    normalizedValue
            );
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(
                    name
                            + " 값이 숫자가 아닙니다: "
                            + normalizedValue,
                    exception
            );
        }
    }
}
package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.domain.tool.model.ToolExecutionContext;
import com.agent.aiagent.domain.tool.model.ToolParameter;
import com.agent.aiagent.domain.tool.model.ToolResult;
import com.agent.aiagent.domain.tool.model.ToolSpecification;
import com.agent.aiagent.domain.video.entity.VideoEditVersion;
import com.agent.aiagent.domain.video.service.VideoEditService;
import com.agent.aiagent.domain.video.service.VideoEditTargetService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class VideoEditTool implements AgentTool {

    private static final ToolSpecification SPECIFICATION = new ToolSpecification(
            "video_edit",
            "현재 채팅방에서 이미 생성한 쇼츠 영상을 수정합니다. "
                    + "첫 번째/두 번째 쇼츠는 targetIndex=1/2, 방금 만든 쇼츠는 target=latest로 지정하세요. "
                    + "정확한 projectId를 알고 있다면 projectId를 사용할 수 있습니다. "
                    + "제목 변경은 change_title, "
                    + "제목 스타일 변경은 title_style, 변경할 속성만 전달하세요. 색상은 #RRGGBB, 불투명도는 0~1입니다. "
                    + "제목 및 자막 폰트 변경은 change_font, "
                    + "앞뒤 자르기는 trim_edges, "
                    + "직전 편집 취소는 undo, "
                    + "특정 버전 복원은 restore_version, "
                    + "편집 이력 조회는 history, "
                    + "자막 스타일 변경은 subtitle_style, "
                    + "자막 문구 교체는 subtitle_replace, "
                    + "자막 한 줄 삭제는 subtitle_delete, "
                    + "자막 시간 조정은 subtitle_shift, "
                    + "특정 자막만 수정하는 작업은 subtitle_selective입니다. "
                    + "폰트 변경 시 사용자가 변경을 요청한 폰트 인자만 전달하세요. "
                    + "설정 화면의 기본 폰트는 DEFAULT, 시스템 기본 폰트는 SYSTEM_DEFAULT를 사용하세요. "
                    + "새 쇼츠를 처음 생성하는 요청에는 사용하지 않습니다.",
            Map.ofEntries(
                    Map.entry("projectId", new ToolParameter(
                            "string", "알고 있는 경우에만 입력하는 편집 프로젝트 UUID", false)),
                    Map.entry("targetIndex", new ToolParameter(
                            "number", "채팅방 내 생성 순서(1부터 시작). 첫 번째 쇼츠는 1", false)),
                    Map.entry("target", new ToolParameter(
                            "string", "최근 생성한 쇼츠는 latest", false)),
                    Map.entry("action", new ToolParameter(
                            "string",
                            "change_title, change_font, title_style, trim_edges, undo, restore_version, history, subtitle_style, subtitle_replace, subtitle_delete, subtitle_shift, subtitle_selective 중 하나",
                            true)),
                    Map.entry("title", new ToolParameter(
                            "string", "change_title에서 사용할 새 제목", false)),
                    Map.entry("titleFont", new ToolParameter(
                            "string",
                            "change_font에서 사용할 제목 폰트 이름. 설정 기본 폰트는 DEFAULT, 시스템 기본 폰트는 SYSTEM_DEFAULT. 변경하지 않을 경우 생략",
                            false)),
                    Map.entry("titleFontSize", new ToolParameter(
                            "number", "제목 글자 크기 44~96px 정수. 변경하지 않으면 생략", false)),
                    Map.entry("titleColor", new ToolParameter(
                            "string", "제목 글자 색상 #RRGGBB. 변경하지 않으면 생략", false)),
                    Map.entry("titleOutlineColor", new ToolParameter(
                            "string", "제목 테두리 색상 #RRGGBB. 변경하지 않으면 생략", false)),
                    Map.entry("titleOutlineWidth", new ToolParameter(
                            "number", "제목 테두리 두께 0~12px. 변경하지 않으면 생략", false)),
                    Map.entry("titleOutlineOpacity", new ToolParameter(
                            "number", "제목 테두리 불투명도 0~1. 변경하지 않으면 생략", false)),
                    Map.entry("titlePositionY", new ToolParameter(
                            "number", "제목 상단 절대 Y 좌표 0~1680px 정수. 변경하지 않으면 생략", false)),
                    Map.entry("titleBackgroundColor", new ToolParameter(
                            "string", "제목 배경색 #RRGGBB. 변경하지 않으면 생략", false)),
                    Map.entry("titleBackgroundOpacity", new ToolParameter(
                            "number", "제목 배경 불투명도 0~1. 변경하지 않으면 생략", false)),
                    Map.entry("subtitleFont", new ToolParameter(
                            "string",
                            "change_font에서 사용할 자막 폰트 이름. 설정 기본 폰트는 DEFAULT, 시스템 기본 폰트는 SYSTEM_DEFAULT. 변경하지 않을 경우 생략",
                            false)),
                    Map.entry("trimStartSeconds", new ToolParameter(
                            "number", "앞부분에서 제거할 시간(초), 기본값 0", false)),
                    Map.entry("trimEndSeconds", new ToolParameter(
                            "number", "뒷부분에서 제거할 시간(초), 기본값 0", false)),
                    Map.entry("versionNumber", new ToolParameter(
                            "number", "restore_version에서 복원할 버전 번호", false)),
                    Map.entry("subtitleIndex", new ToolParameter(
                            "number", "수정할 자막의 순서(1부터 시작). subtitleAtSeconds와 동시에 사용하지 않음", false)),
                    Map.entry("subtitleAtSeconds", new ToolParameter(
                            "number", "수정할 자막이 나오는 쇼츠 재생 시점(초). subtitleIndex와 동시에 사용하지 않음", false)),
                    Map.entry("subtitleOffsetSeconds", new ToolParameter(
                            "number", "자막 시간 이동(초). 늦추기는 양수, 앞당기기는 음수", false)),
                    Map.entry("subtitleOldText", new ToolParameter(
                            "string", "교체할 기존 자막 문구 또는 삭제할 자막 한 줄의 전체 문장", false)),
                    Map.entry("subtitleNewText", new ToolParameter(
                            "string", "교체 후 새 자막 문구", false)),
                    Map.entry("subtitleColor", new ToolParameter(
                            "string", "자막 색상: yellow/red/white/blue/green/black/cyan/magenta 또는 #RRGGBB", false)),
                    Map.entry("subtitleFontSize", new ToolParameter(
                            "number", "자막 글자 크기 8~200, 절대값", false)),
                    Map.entry("subtitlePosition", new ToolParameter(
                            "string", "자막 위치: top, middle, bottom", false)),
                    Map.entry("subtitleOutlineWidth", new ToolParameter(
                            "number", "자막 테두리 두께 0~20", false))
            )
    );

    private final VideoEditService videoEditService;
    private final VideoEditTargetService videoEditTargetService;

    @Override
    public ToolSpecification getSpecification() {
        return SPECIFICATION;
    }

    @Override
    public ToolResult execute(Map<String, Object> arguments) {
        return ToolResult.failure("영상 편집에는 채팅방 실행 컨텍스트가 필요합니다.");
    }

    @Override
    public ToolResult execute(Map<String, Object> arguments, ToolExecutionContext context) {
        try {
            if (context == null || context.roomId() == null || context.roomId().isBlank()) {
                return ToolResult.failure("편집 대상 채팅방을 확인할 수 없습니다.");
            }
            String roomId = context.roomId();
            String projectId = resolveProjectId(roomId, arguments);
            String action = stringValue(arguments, "action");
            if (action == null) {
                return ToolResult.failure("action이 필요합니다.");
            }

            if ("history".equals(action)) {

                List<VideoEditVersion> history =
                        videoEditService.getHistory(projectId);

                StringBuilder message =
                        new StringBuilder("쇼츠 편집 이력 (최신순):\n");

                for (VideoEditVersion version : history) {

                    message.append("Version ")
                            .append(version.getVersionNumber())
                            .append(" | 제목: ")
                            .append(version.getTitle())
                            .append(" | 길이: ")
                            .append(
                                    (version.getEndMillis()
                                            - version.getStartMillis()) / 1000.0
                            )
                            .append("초")
                            .append(" | 제목 폰트: ")
                            .append(
                                    version.getTitleFont() == null
                                            ? "시스템 기본 또는 미기록"
                                            : version.getTitleFont()
                            )
                            .append(" | 자막 폰트: ")
                            .append(
                                    version.getSubtitleFont() == null
                                            ? "시스템 기본 또는 미기록"
                                            : version.getSubtitleFont()
                            )
                            .append(" | 제목 스타일: ")
                            .append(version.getTitleStyle() == null ? "기본값" : version.getTitleStyle())
                            .append("\n");
                }

                return ToolResult.success(
                        message.toString(),
                        Map.of(
                                "projectId", projectId,
                                "historyCount", history.size()
                        )
                );
            }

            VideoEditVersion result;
            switch (action) {
                case "change_title" -> {
                    String title = stringValue(arguments, "title");
                    if (title == null) {
                        return ToolResult.failure("변경할 제목이 필요합니다.");
                    }
                    result = videoEditService.changeTitle(projectId, title);
                }
                case "title_style" -> {
                    Integer titleFontSize = optionalInt(arguments, "titleFontSize");
                    String titleColor = stringValue(arguments, "titleColor");
                    String titleOutlineColor = stringValue(arguments, "titleOutlineColor");
                    Double titleOutlineWidth = optionalDouble(arguments, "titleOutlineWidth");
                    Double titleOutlineOpacity = optionalDouble(arguments, "titleOutlineOpacity");
                    Integer titlePositionY = optionalInt(arguments, "titlePositionY");
                    String titleBackgroundColor = stringValue(arguments, "titleBackgroundColor");
                    Double titleBackgroundOpacity = optionalDouble(arguments, "titleBackgroundOpacity");
                    if (titleFontSize == null
                            && titleColor == null
                            && titleOutlineColor == null
                            && titleOutlineWidth == null
                            && titleOutlineOpacity == null
                            && titlePositionY == null
                            && titleBackgroundColor == null
                            && titleBackgroundOpacity == null) {
                        return ToolResult.failure("변경할 제목 스타일이 필요합니다.");
                    }
                    result = videoEditService.changeTitleStyle(
                            projectId,
                            titleFontSize,
                            titleColor,
                            titleOutlineColor,
                            titleOutlineWidth,
                            titleOutlineOpacity,
                            titlePositionY,
                            titleBackgroundColor,
                            titleBackgroundOpacity
                    );
                }
                case "trim_edges" -> {
                    long start = secondsToMillis(arguments, "trimStartSeconds");
                    long end = secondsToMillis(arguments, "trimEndSeconds");
                    if (start == 0L && end == 0L) {
                        return ToolResult.failure("잘라낼 앞부분 또는 뒷부분 시간을 입력해야 합니다.");
                    }
                    result = videoEditService.trimEdges(projectId, start, end);
                }
                case "subtitle_style" -> {
                    String color = stringValue(arguments, "subtitleColor");
                    String position = stringValue(arguments, "subtitlePosition");
                    Integer fontSize = optionalInt(arguments, "subtitleFontSize");
                    Double outline = optionalDouble(arguments, "subtitleOutlineWidth");
                    result = videoEditService.changeSubtitleStyle(projectId, color, fontSize, position, outline);
                }
                case "subtitle_replace" -> {
                    String oldText = stringValue(arguments, "subtitleOldText");
                    String newText = stringValue(arguments, "subtitleNewText");
                    if (oldText == null || newText == null) {
                        return ToolResult.failure("subtitleOldText와 subtitleNewText가 필요합니다.");
                    }
                    result = videoEditService.replaceSubtitleText(projectId, oldText, newText);
                }
                case "subtitle_delete" -> {
                    String oldText = stringValue(arguments, "subtitleOldText");
                    if (oldText == null) {
                        return ToolResult.failure("삭제할 자막 문장(subtitleOldText)이 필요합니다.");
                    }
                    result = videoEditService.deleteSubtitleLine(projectId, oldText);
                }
                case "subtitle_selective" -> {
                    Integer index = optionalInt(arguments, "subtitleIndex");
                    Double atSeconds = optionalDouble(arguments, "subtitleAtSeconds");
                    if ((index == null) == (atSeconds == null)) {
                        return ToolResult.failure("subtitleIndex 또는 subtitleAtSeconds 중 하나만 지정해야 합니다.");
                    }
                    if (atSeconds != null && (atSeconds < 0 || atSeconds > Long.MAX_VALUE / 1000.0)) {
                        return ToolResult.failure("subtitleAtSeconds 값이 올바르지 않습니다.");
                    }
                    Double offset = optionalDouble(arguments, "subtitleOffsetSeconds");
                    if (offset != null && (Math.abs(offset) > 3600 || Math.round(offset * 1000) == 0)) {
                        return ToolResult.failure("subtitleOffsetSeconds는 0이 아닌 -3600~3600 범위여야 합니다.");
                    }
                    result = videoEditService.editSelectedSubtitle(projectId, index,
                            atSeconds == null ? null : Math.round(atSeconds * 1000),
                            offset == null ? null : Math.round(offset * 1000),
                            stringValue(arguments, "subtitleColor"), optionalInt(arguments, "subtitleFontSize"));
                }
                case "subtitle_shift" -> {
                    Double offset = optionalDouble(arguments, "subtitleOffsetSeconds");
                    if (offset == null || offset == 0 || Math.abs(offset) > 3600) {
                        return ToolResult.failure("subtitleOffsetSeconds는 0이 아닌 -3600~3600 범위의 초 단위 값이어야 합니다.");
                    }
                    long millis = Math.round(offset * 1000);
                    if (millis == 0) {
                        return ToolResult.failure("자막 이동은 최소 0.001초 이상이어야 합니다.");
                    }
                    result = videoEditService.shiftSubtitleTiming(projectId, millis);
                }
                case "undo" -> result = videoEditService.undo(projectId);
                case "restore_version" -> {
                    if (arguments == null || arguments.get("versionNumber") == null) {
                        return ToolResult.failure("복원할 versionNumber가 필요합니다.");
                    }
                    Object raw = arguments.get("versionNumber");
                    double number = raw instanceof Number n ? n.doubleValue() : Double.parseDouble(raw.toString());
                    if (!Double.isFinite(number) || number < 1 || number > Integer.MAX_VALUE
                            || number != Math.floor(number)) {
                        return ToolResult.failure("versionNumber는 1 이상의 정수여야 합니다.");
                    }
                    result = videoEditService.restoreVersion(projectId, (int) number);
                }
                case "change_font" -> {

                    String titleFont = stringValue(
                            arguments, "titleFont"
                    );

                    String subtitleFont = stringValue(
                            arguments, "subtitleFont"
                    );

                    if (titleFont == null && subtitleFont == null) {

                        return ToolResult.failure(
                                "변경할 제목 또는 자막 폰트가 필요합니다."
                        );
                    }

                    log.info(
                            "영상 폰트 변경 Tool 실행. projectId={}, titleFont={}, subtitleFont={}",
                            projectId,
                            titleFont,
                            subtitleFont
                    );

                    result = videoEditService.changeFont(
                            projectId,
                            titleFont,
                            subtitleFont
                    );
                }
                default -> {
                    return ToolResult.failure("지원하지 않는 편집 작업입니다: " + action);
                }
            }

            String fileName = Path.of(result.getOutputPath()).getFileName().toString();
            log.info("영상 편집 Tool 완료. roomId={}, projectId={}, version={}, outputFile={}",
                    roomId, projectId, result.getVersionNumber(), fileName);
            return ToolResult.success(
                    "영상 편집 완료. 버전=" + result.getVersionNumber() + ", 파일=" + fileName,
                    Map.of(
                            "generatedFiles", List.of(fileName),
                            "projectId", projectId,
                            "versionNumber", result.getVersionNumber(),
                            "outputFileName", fileName
                    )
            );
        } catch (Exception exception) {
            log.error("영상 편집 Tool 실패. arguments={}", arguments, exception);
            return ToolResult.failure("영상 편집 실패: " + exception.getMessage());
        }
    }

    private String resolveProjectId(String roomId, Map<String, Object> arguments) {
        String projectId = stringValue(arguments, "projectId");
        if (projectId != null) {
            return videoEditTargetService.getByProjectId(roomId, projectId).projectId();
        }

        if (arguments != null && arguments.get("targetIndex") != null) {
            Object raw = arguments.get("targetIndex");
            double number = raw instanceof Number n ? n.doubleValue() : Double.parseDouble(raw.toString());
            if (!Double.isFinite(number) || number < 1 || number > Integer.MAX_VALUE || number != Math.floor(number)) {
                throw new IllegalArgumentException("targetIndex는 1 이상의 정수여야 합니다.");
            }
            return videoEditTargetService.getByIndex(roomId, (int) number).projectId();
        }

        String target = stringValue(arguments, "target");
        if ("latest".equalsIgnoreCase(target)) {
            return videoEditTargetService.getLatest(roomId).projectId();
        }
        throw new IllegalArgumentException("편집 대상을 지정해야 합니다. targetIndex, target=latest 또는 projectId를 사용하세요.");
    }

    private String stringValue(Map<String, Object> arguments, String key) {
        if (arguments == null || arguments.get(key) == null) {
            return null;
        }
        String value = arguments.get(key).toString().trim();
        return value.isEmpty() ? null : value;
    }

    private Integer optionalInt(Map<String, Object> arguments, String key) {
        Double value = optionalDouble(arguments, key);
        if (value == null) return null;
        if (value != Math.floor(value) || value > Integer.MAX_VALUE || value < Integer.MIN_VALUE) {
            throw new IllegalArgumentException(key + "는 정수여야 합니다.");
        }
        return value.intValue();
    }

    private Double optionalDouble(Map<String, Object> arguments, String key) {
        if (arguments == null || arguments.get(key) == null) return null;
        Object raw = arguments.get(key);
        double value = raw instanceof Number n ? n.doubleValue() : Double.parseDouble(raw.toString());
        if (!Double.isFinite(value)) throw new IllegalArgumentException(key + " 값이 올바르지 않습니다.");
        return value;
    }

    private long secondsToMillis(Map<String, Object> arguments, String key) {
        if (arguments == null || arguments.get(key) == null) {
            return 0L;
        }
        Object raw = arguments.get(key);
        double seconds = raw instanceof Number number
                ? number.doubleValue() : Double.parseDouble(raw.toString().trim());
        if (!Double.isFinite(seconds) || seconds < 0 || seconds > Long.MAX_VALUE / 1000.0) {
            throw new IllegalArgumentException(key + " 값이 올바르지 않습니다.");
        }
        return Math.round(seconds * 1000.0);
    }
}

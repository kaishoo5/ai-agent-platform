package com.agent.aiagent.domain.video.service;

import com.agent.aiagent.domain.video.model.VideoFont;
import com.agent.aiagent.domain.video.model.VideoSubtitleStyle;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
public class VideoAssStyleService {

    private static final Pattern OVERRIDE_BLOCK = Pattern.compile("\\{([^{}]*)\\}");
    private static final Pattern INLINE_COLOR = Pattern.compile("\\\\(?:1c|c)\\s*&H[0-9a-fA-F]+&?", Pattern.CASE_INSENSITIVE);

    private static final int SHORTS_PLAY_RES_Y = 1920;
    private static final int BACKGROUND_PADDING = 4;

    private static final Pattern AUTO_CAPTION_COLOR = Pattern.compile(
            "\\{\\\\c&H00D8FF&\\}(.*?)\\{\\\\c&HFFFFFF&\\}",
            Pattern.CASE_INSENSITIVE
    );

    /**
     * 신규 쇼츠의 기본 ASS 스타일만 변경한다. 기존 기본값은 원본 ASS를 유지한다.
     */
    public Path applyDefaultStyle(
            Path source,
            VideoSubtitleStyle style
    ) {

        if (source == null || !Files.isRegularFile(source)) {
            throw new IllegalArgumentException("기존 ASS 자막 파일이 없습니다.");
        }

        if (VideoSubtitleStyle.defaults().equals(style)) {
            return source;
        }

        if (style == null) {
            throw new IllegalArgumentException("자막 기본 스타일이 없습니다.");
        }

        try {

            List<String> lines = Files.readAllLines(source, StandardCharsets.UTF_8);
            List<String> result = new ArrayList<>(lines.size());
            String[] fields = null;
            boolean inStyles = false;
            boolean inEvents = false;
            int changed = 0;

            for (String line : lines) {

                String trimmed = line.trim();

                if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                    inStyles = "[V4+ Styles]".equalsIgnoreCase(trimmed);
                    inEvents = "[Events]".equalsIgnoreCase(trimmed);
                }

                if (inStyles && trimmed.regionMatches(true, 0, "Format:", 0, 7)) {

                    fields = trimmed.substring(7).split(",", -1);

                    for (int i = 0; i < fields.length; i++) {
                        fields[i] = fields[i].trim();
                    }

                } else if (inStyles && trimmed.regionMatches(true, 0, "Style:", 0, 6)) {

                    if (fields == null) {
                        throw new IllegalArgumentException("ASS Styles Format이 없습니다.");
                    }

                    String[] values = line.substring(line.indexOf(':') + 1).split(",", -1);

                    if (values.length != fields.length) {
                        throw new IllegalArgumentException("ASS Style 필드 수가 일치하지 않습니다.");
                    }

                    values[0] = values[0].trim();

                    String textColor = toAssColor(style.color(), 1.0);
                    boolean hasBackground = style.backgroundOpacity() > 0;

                    set(fields, values, "Fontsize", Integer.toString(style.fontSize()));
                    set(fields, values, "PrimaryColour", textColor);
                    set(fields, values, "SecondaryColour", textColor);
                    set(fields, values, "OutlineColour", toAssColor(style.outlineColor(), style.outlineOpacity()));
                    set(fields, values, "Outline", Double.toString(style.outlineWidth()));

                    // libass BorderStyle 4는 글자 테두리와 별도 배경 박스를 지원한다.
                    set(fields, values, "BorderStyle", hasBackground ? "4" : "1");
                    set(fields, values, "BackColour", toAssColor(style.backgroundColor(), style.backgroundOpacity()));
                    set(fields, values, "Shadow", hasBackground ? Integer.toString(BACKGROUND_PADDING) : "0");

                    // 하단 중앙 정렬을 유지하며 위에서부터 측정한 Y 좌표를 MarginV로 변환한다.
                    set(fields, values, "Alignment", "2");
                    set(fields, values, "MarginV", Integer.toString(SHORTS_PLAY_RES_Y - style.positionY()));

                    result.add("Style: " + String.join(",", values));
                    changed++;
                    continue;

                } else if (inEvents && !VideoSubtitleStyle.defaults().color().equals(style.color())
                        && trimmed.regionMatches(true, 0, "Dialogue:", 0, 9)) {

                    // 사용자 지정 글자 색상이 기존 자동 강조 태그에 가려지지 않도록 한다.
                    result.add(removeInlineColors(line));
                    continue;
                }

                result.add(line);
            }

            if (changed == 0) {
                throw new IllegalArgumentException("ASS 스타일 정의를 찾지 못했습니다.");
            }

            return writeStyleFile(source, result);

        } catch (IOException exception) {

            throw new IllegalStateException("ASS 기본 자막 스타일 적용 실패: " + source, exception);
        }
    }

    /**
     * 기존 버전의 ASS 스타일 정의를 재사용할 ASS에 복사한다.
     * 두 입력 파일은 수정하지 않고 자막 이벤트와 시간 구간은 source의 것을 유지한다.
     */
    public Path inheritVersionStyle(
            Path source,
            Path reference
    ) {

        if (source == null || !Files.isRegularFile(source)
                || reference == null || !Files.isRegularFile(reference)) {
            throw new IllegalArgumentException("자막 스타일 복사에 필요한 ASS 파일이 없습니다.");
        }

        try {

            List<String> sourceLines = Files.readAllLines(source, StandardCharsets.UTF_8);
            List<String> referenceLines = Files.readAllLines(reference, StandardCharsets.UTF_8);

            StyleSection sourceSection = findStylesSection(sourceLines);
            StyleSection referenceSection = findStylesSection(referenceLines);

            List<String> result = new ArrayList<>(sourceLines.size());
            result.addAll(sourceLines.subList(0, sourceSection.start()));
            result.addAll(referenceLines.subList(referenceSection.start(), referenceSection.end()));
            result.addAll(sourceLines.subList(sourceSection.end(), sourceLines.size()));

            // 이전 버전의 사용자 지정 글자 색상이 새 자막의 자동 강조에 가려지지 않게 한다.
            // 기존 기본색이라면 원래 강조 동작을 유지하고, 다른 인라인 스타일은 보존한다.
            if (hasCustomPrimaryColor(referenceLines, referenceSection)) {
                for (int i = 0; i < result.size(); i++) {
                    String line = result.get(i);
                    if (isDialogue(line)) {
                        result.set(i, AUTO_CAPTION_COLOR.matcher(line).replaceAll("$1"));
                    }
                }
            }

            return result.equals(sourceLines) ? source : writeStyleFile(source, result);

        } catch (IOException exception) {

            throw new IllegalStateException("기존 ASS 버전 스타일 복사 실패: " + source, exception);
        }
    }

    private static StyleSection findStylesSection(List<String> lines) {

        int start = -1;

        for (int i = 0; i < lines.size(); i++) {

            String line = lines.get(i).trim();

            if ("[V4+ Styles]".equalsIgnoreCase(line)) {
                start = i;
            } else if (start >= 0 && line.startsWith("[") && line.endsWith("]")) {
                return new StyleSection(start, i);
            }
        }

        if (start >= 0) {
            return new StyleSection(start, lines.size());
        }

        throw new IllegalArgumentException("ASS 스타일 정의를 찾지 못했습니다.");
    }

    private static boolean hasCustomPrimaryColor(
            List<String> lines,
            StyleSection section
    ) {

        int colorIndex = -1;

        for (String line : lines.subList(section.start(), section.end())) {

            String trimmed = line.trim();

            if (trimmed.regionMatches(true, 0, "Format:", 0, 7)) {

                String[] fields = trimmed.substring(7).split(",", -1);

                for (int i = 0; i < fields.length; i++) {
                    if ("PrimaryColour".equalsIgnoreCase(fields[i].trim())) {
                        colorIndex = i;
                        break;
                    }
                }

            } else if (trimmed.regionMatches(true, 0, "Style:", 0, 6)
                    && colorIndex >= 0) {

                String[] values = trimmed.substring(6).split(",", -1);

                if (colorIndex < values.length) {
                    String color = values[colorIndex].trim();
                    return !color.equalsIgnoreCase("&H00FFFFFF")
                            && !color.equalsIgnoreCase("&HFFFFFF")
                            && !color.equalsIgnoreCase("&H00FFFFFF&")
                            && !color.equalsIgnoreCase("&HFFFFFF&");
                }
            }
        }

        return false;
    }

    private static boolean isDialogue(String line) {
        return line.trim().regionMatches(true, 0, "Dialogue:", 0, 9);
    }

    private static Path writeStyleFile(Path source, List<String> lines) throws IOException {

        Path output = source.resolveSibling("video_ass_style_" + UUID.randomUUID() + ".ass");
        Files.write(output, lines, StandardCharsets.UTF_8);
        return output;
    }

    private static String toAssColor(String color, double opacity) {

        // ASS는 RGBA가 아닌 AABBGGRR이며 알파값은 불투명도와 반대이다.
        int alpha = (int) Math.round((1.0 - opacity) * 255);
        return String.format(Locale.ROOT, "&H%02X%s%s%s",
                alpha, color.substring(5, 7), color.substring(3, 5), color.substring(1, 3));
    }

    private record StyleSection(int start, int end) {
    }

    public Path apply(Path source, String color, Integer fontSize, String position,
                      Double outlineWidth) {
        if (source == null || !Files.isRegularFile(source)) {
            throw new IllegalArgumentException("기존 ASS 자막 파일이 없습니다.");
        }
        String assColor = color == null ? null : toAssColor(color);
        if (fontSize != null && (fontSize < 8 || fontSize > 200)) {
            throw new IllegalArgumentException("자막 글자 크기는 8~200 사이여야 합니다.");
        }
        if (outlineWidth != null && (!Double.isFinite(outlineWidth)
                || outlineWidth < 0 || outlineWidth > 20)) {
            throw new IllegalArgumentException("테두리 두께는 0~20 사이여야 합니다.");
        }
        Integer alignment = position == null ? null : switch (position.toLowerCase(Locale.ROOT)) {
            case "top" -> 8;
            case "middle", "center" -> 5;
            case "bottom" -> 2;
            default -> throw new IllegalArgumentException("자막 위치는 top, middle, bottom 중 하나여야 합니다.");
        };
        if (assColor == null && fontSize == null && alignment == null && outlineWidth == null) {
            throw new IllegalArgumentException("변경할 자막 스타일 속성이 없습니다.");
        }
        try {
            List<String> lines = Files.readAllLines(source, StandardCharsets.UTF_8);
            List<String> result = new ArrayList<>(lines.size());
            boolean inStyles = false;
            boolean inEvents = false;
            int changedDialogues = 0;
            String[] fields = null;
            int changed = 0;
            for (String line : lines) {
                String trimmed = line.trim();
                if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                    inStyles = "[V4+ Styles]".equalsIgnoreCase(trimmed);
                    inEvents = "[Events]".equalsIgnoreCase(trimmed);
                    result.add(line);
                    continue;
                }
                if (inStyles && trimmed.regionMatches(true, 0, "Format:", 0, 7)) {
                    fields = trimmed.substring(7).split(",", -1);
                    for (int i = 0; i < fields.length; i++) fields[i] = fields[i].trim();
                    result.add(line);
                    continue;
                }
                if (inStyles && trimmed.regionMatches(true, 0, "Style:", 0, 6)) {
                    if (fields == null) throw new IllegalArgumentException("ASS Styles Format이 없습니다.");
                    String[] values = line.substring(line.indexOf(':') + 1).split(",", -1);
                    if (values.length != fields.length) throw new IllegalArgumentException("ASS Style 필드 수가 일치하지 않습니다.");
                    set(fields, values, "PrimaryColour", assColor);
                    set(fields, values, "Fontsize", fontSize == null ? null : fontSize.toString());
                    set(fields, values, "Alignment", alignment == null ? null : alignment.toString());
                    set(fields, values, "Outline", outlineWidth == null ? null : outlineWidth.toString());
                    result.add("Style: " + String.join(",", values));
                    changed++;
                } else if (inEvents && assColor != null
                        && trimmed.regionMatches(true, 0, "Dialogue:", 0, 9)) {
                    String updated = removeInlineColors(line);
                    if (!updated.equals(line)) changedDialogues++;
                    result.add(updated);
                } else {
                    result.add(line);
                }
            }
            if (changed == 0) throw new IllegalArgumentException("ASS 스타일 정의를 찾지 못했습니다.");
            Path output = source.resolveSibling("video_ass_style_" + UUID.randomUUID() + ".ass");
            Files.write(output, result, StandardCharsets.UTF_8);
            log.info("ASS 자막 스타일 변경 완료. source={}, output={}, styleCount={}, inlineColorCleanedDialogues={}, color={}, fontSize={}, position={}, outlineWidth={}",
                    source, output, changed, changedDialogues, color, fontSize, position, outlineWidth);
            return output;
        } catch (IOException e) {
            throw new IllegalStateException("ASS 자막 스타일 수정 실패: " + source, e);
        }
    }

    private static String removeInlineColors(String line) {
        Matcher matcher = OVERRIDE_BLOCK.matcher(line);
        StringBuffer buffer = new StringBuffer();
        while (matcher.find()) {
            String original = matcher.group(1);
            String cleaned = INLINE_COLOR.matcher(original).replaceAll("");
            String replacement = cleaned.isEmpty() ? "" : "{" + cleaned + "}";
            matcher.appendReplacement(buffer, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(buffer);
        return buffer.toString();
    }

    private static void set(String[] fields, String[] values, String key, String replacement) {
        if (replacement == null) return;
        for (int i = 0; i < fields.length; i++) {
            if (fields[i].equalsIgnoreCase(key)) {
                values[i] = replacement;
                return;
            }
        }
        throw new IllegalArgumentException("ASS Style 필드가 없습니다: " + key);
    }

    private static String toAssColor(String input) {
        String value = input.trim().toLowerCase(Locale.ROOT);
        value = switch (value) {
            case "white" -> "#ffffff";
            case "yellow" -> "#ffff00";
            case "red" -> "#ff0000";
            case "blue" -> "#0000ff";
            case "green" -> "#00ff00";
            case "black" -> "#000000";
            case "cyan" -> "#00ffff";
            case "magenta" -> "#ff00ff";
            default -> value;
        };
        if (!value.matches("#[0-9a-f]{6}")) {
            throw new IllegalArgumentException("자막 색상은 #RRGGBB 또는 white/yellow/red/blue/green/black/cyan/magenta로 입력하세요.");
        }
        return "&H00" + value.substring(5, 7).toUpperCase(Locale.ROOT)
                + value.substring(3, 5).toUpperCase(Locale.ROOT)
                + value.substring(1, 3).toUpperCase(Locale.ROOT);
    }

    public Path applyFont(Path source, VideoFont font) {

        if (font == null) {
            return source;
        }

        return applyFont(source, font.fullName(), false);
    }

    public Path applyFont(
            Path source,
            String fontName,
            boolean preserveStyle
    ) {

        if (source == null || !Files.isRegularFile(source)) {
            throw new IllegalArgumentException(
                    "기존 ASS 자막 파일이 없습니다."
            );
        }

        if (fontName == null
                || fontName.isBlank()
                || fontName.contains(",")
                || fontName.contains("\r")
                || fontName.contains("\n")) {

            throw new IllegalArgumentException(
                    "유효하지 않은 ASS 폰트 이름입니다."
            );
        }

        try {

            List<String> lines = Files.readAllLines(
                    source,
                    StandardCharsets.UTF_8
            );

            List<String> result =
                    new ArrayList<>(lines.size());

            boolean inStyles = false;

            String[] fields = null;

            int changed = 0;

            for (String line : lines) {

                String trimmed = line.trim();

                if (trimmed.startsWith("[")
                        && trimmed.endsWith("]")) {

                    inStyles = "[V4+ Styles]"
                            .equalsIgnoreCase(trimmed);

                    result.add(line);

                    continue;
                }

                if (inStyles
                        && trimmed.regionMatches(
                        true, 0, "Format:", 0, 7
                )) {

                    fields = trimmed.substring(7)
                            .split(",", -1);

                    for (int i = 0; i < fields.length; i++) {
                        fields[i] = fields[i].trim();
                    }

                    result.add(line);

                    continue;
                }

                if (inStyles
                        && trimmed.regionMatches(
                        true, 0, "Style:", 0, 6
                )) {

                    if (fields == null) {
                        throw new IllegalArgumentException(
                                "ASS Styles Format이 없습니다."
                        );
                    }

                    String[] values = line
                            .substring(line.indexOf(':') + 1)
                            .split(",", -1);

                    if (values.length != fields.length) {

                        throw new IllegalArgumentException(
                                "ASS Style 필드 수가 일치하지 않습니다."
                        );
                    }

                    set(fields, values, "Fontname", fontName);

                    if (!preserveStyle) {

                        set(fields, values, "Bold", "0");

                        set(fields, values, "Italic", "0");
                    }

                    result.add(
                            "Style: " + String.join(",", values)
                    );

                    changed++;

                } else {

                    result.add(line);
                }
            }

            if (changed == 0) {

                throw new IllegalArgumentException(
                        "ASS 스타일 정의를 찾지 못했습니다."
                );
            }

            Path output = source.resolveSibling(
                    "video_ass_font_"
                            + UUID.randomUUID()
                            + ".ass"
            );

            Files.write(
                    output,
                    result,
                    StandardCharsets.UTF_8
            );

            log.info(
                    "ASS 자막 폰트 변경 완료. source={}, output={}, font={}, preserveStyle={}, styleCount={}",
                    source,
                    output,
                    fontName,
                    preserveStyle,
                    changed
            );

            return output;

        } catch (IOException exception) {

            throw new IllegalStateException(
                    "ASS 자막 폰트 변경 실패: " + source,
                    exception
            );
        }
    }
}

package com.agent.aiagent.domain.video.service;

import com.agent.aiagent.domain.video.model.VideoFont;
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

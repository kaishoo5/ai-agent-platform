package com.agent.aiagent.domain.video.service;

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
public class VideoAssSelectiveEditService {

    private static final Pattern ASS_TIME = Pattern.compile("(\\d+):(\\d{2}):(\\d{2})\\.(\\d{2})");
    private static final Pattern INLINE_COLOR = Pattern.compile("\\\\(?:1c|c)\\s*&H[0-9a-fA-F]+&?", Pattern.CASE_INSENSITIVE);
    private static final Pattern INLINE_SIZE = Pattern.compile("\\\\fs\\d+(?:\\.\\d+)?", Pattern.CASE_INSENSITIVE);

    /** index는 1부터 시작, atMillis는 쇼츠 재생 시작 기준. 둘 중 하나만 지정한다. */
    public Path edit(Path source, Integer index, Long atMillis, Long offsetMillis,
                     String color, Integer fontSize, long durationMillis) {
        if (source == null || !Files.isRegularFile(source)) {
            throw new IllegalArgumentException("기존 ASS 자막 파일이 없습니다.");
        }
        if ((index == null) == (atMillis == null)) {
            throw new IllegalArgumentException("자막 순서 또는 시점 중 하나만 지정하세요.");
        }
        if (index != null && index < 1) throw new IllegalArgumentException("자막 순서는 1 이상이어야 합니다.");
        if (atMillis != null && (atMillis < 0 || atMillis >= durationMillis)) {
            throw new IllegalArgumentException("자막 선택 시점이 영상 범위를 벗어났습니다.");
        }
        if (durationMillis <= 0) throw new IllegalArgumentException("영상 길이가 올바르지 않습니다.");
        if (fontSize != null && (fontSize < 8 || fontSize > 200)) {
            throw new IllegalArgumentException("글자 크기는 8~200이어야 합니다.");
        }
        if (offsetMillis == null && color == null && fontSize == null) {
            throw new IllegalArgumentException("수정할 자막 속성이 없습니다.");
        }
        if (offsetMillis != null && offsetMillis == 0) throw new IllegalArgumentException("이동 시간이 0입니다.");
        String assColor = color == null ? null : toAssColor(color);

        try {
            List<String> lines = Files.readAllLines(source, StandardCharsets.UTF_8);
            List<String> output = new ArrayList<>(lines);
            boolean inEvents = false;
            int columnCount = -1, startIndex = -1, endIndex = -1, textIndex = -1;
            int dialogueIndex = 0, chosenLine = -1, chosenDialogueIndex = -1;
            int nearestDialogueIndex = -1;
            long nearestStart = -1, nearestEnd = -1, nearestDistance = Long.MAX_VALUE;
            long chosenStart = -1;
            String[] chosenFields = null;
            int chosenColon = -1;
            for (int lineNumber = 0; lineNumber < lines.size(); lineNumber++) {
                String line = lines.get(lineNumber);
                String trimmed = line.trim();
                if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                    inEvents = "[Events]".equalsIgnoreCase(trimmed);
                    continue;
                }
                if (inEvents && trimmed.regionMatches(true, 0, "Format:", 0, 7)) {
                    String[] columns = trimmed.substring(7).split(",", -1);
                    columnCount = columns.length;
                    startIndex = endIndex = textIndex = -1;
                    for (int i = 0; i < columns.length; i++) {
                        switch (columns[i].trim().toLowerCase(Locale.ROOT)) {
                            case "start" -> startIndex = i;
                            case "end" -> endIndex = i;
                            case "text" -> textIndex = i;
                        }
                    }
                    continue;
                }
                if (!inEvents || !trimmed.regionMatches(true, 0, "Dialogue:", 0, 9)) continue;
                if (columnCount < 1 || startIndex < 0 || endIndex < 0 || textIndex < 0
                        || textIndex != columnCount - 1) {
                    throw new IllegalArgumentException("ASS Events Format이 올바르지 않습니다.");
                }
                int colon = line.indexOf(':');
                String[] fields = line.substring(colon + 1).split(",", columnCount);
                if (fields.length != columnCount) throw new IllegalArgumentException("ASS Dialogue 필드 오류: " + line);
                dialogueIndex++;
                long start = parseTime(fields[startIndex].trim());
                long end = parseTime(fields[endIndex].trim());
                if (atMillis != null) {
                    long distance = atMillis < start ? start - atMillis
                            : atMillis >= end ? atMillis - end : 0;
                    if (distance < nearestDistance) {
                        nearestDistance = distance;
                        nearestDialogueIndex = dialogueIndex;
                        nearestStart = start;
                        nearestEnd = end;
                    }
                }
                boolean match = index != null ? dialogueIndex == index : start <= atMillis && atMillis < end;
                // 겹치는 Dialogue가 있다면 해당 시점에 가장 최근 시작한 한 개만 선택한다.
                if (match && (index != null || start >= chosenStart)) {
                    chosenLine = lineNumber;
                    chosenDialogueIndex = dialogueIndex;
                    chosenStart = start;
                    chosenFields = fields;
                    chosenColon = colon;
                    if (index != null) break;
                }
            }
            if (chosenLine < 0) {
                if (atMillis != null && nearestDialogueIndex > 0) {
                    throw new IllegalArgumentException(String.format(Locale.ROOT,
                            "%.2f초에 표시 중인 자막이 없습니다. 가장 가까운 자막은 %d번째 (%.2f~%.2f초)입니다. 자막 순서나 해당 구간의 시간을 지정해 주세요.",
                            atMillis / 1000.0, nearestDialogueIndex,
                            nearestStart / 1000.0, nearestEnd / 1000.0));
                }
                throw new IllegalArgumentException("지정한 순서/시점에 해당하는 자막이 없습니다.");
            }

            long start = parseTime(chosenFields[startIndex].trim());
            long end = parseTime(chosenFields[endIndex].trim());
            if (offsetMillis != null) {
                start = Math.addExact(start, offsetMillis);
                end = Math.addExact(end, offsetMillis);
                if (end <= 0 || start >= durationMillis) {
                    throw new IllegalArgumentException("이동 후 자막이 영상 범위를 완전히 벗어납니다.");
                }
                start = Math.max(0, start);
                end = Math.min(durationMillis, end);
                long startCs = start / 10;
                long endCs = (end + 9) / 10;
                if (endCs <= startCs) throw new IllegalArgumentException("이동 후 자막 길이가 0입니다.");
                chosenFields[startIndex] = formatTime(startCs);
                chosenFields[endIndex] = formatTime(endCs);
            }
            if (assColor != null || fontSize != null) {
                String content = chosenFields[textIndex];
                // 선택된 Dialogue에만 인라인 스타일을 적용한다. 기존 강조 색상/크기 태그는 제거한다.
                if (assColor != null) content = INLINE_COLOR.matcher(content).replaceAll("");
                if (fontSize != null) content = INLINE_SIZE.matcher(content).replaceAll("");
                StringBuilder tags = new StringBuilder();
                if (assColor != null) tags.append("\\c").append(assColor).append("&");
                if (fontSize != null) tags.append("\\fs").append(fontSize);
                chosenFields[textIndex] = "{" + tags + "}" + content;
            }
            String original = lines.get(chosenLine);
            output.set(chosenLine, original.substring(0, chosenColon + 1) + String.join(",", chosenFields));
            Path result = source.toAbsolutePath().normalize().resolveSibling(
                    "video_ass_selective_" + UUID.randomUUID() + ".ass");
            Files.write(result, output, StandardCharsets.UTF_8);
            log.info("ASS 선택 자막 수정 완료. source={}, output={}, dialogueIndex={}, atMillis={}, offsetMillis={}, color={}, fontSize={}",
                    source, result, chosenDialogueIndex, atMillis, offsetMillis, color, fontSize);
            return result;
        } catch (IOException e) {
            throw new IllegalStateException("ASS 선택 자막 수정 실패: " + source, e);
        }
    }

    private static long parseTime(String value) {
        Matcher matcher = ASS_TIME.matcher(value);
        if (!matcher.matches()) throw new IllegalArgumentException("ASS 시간 형식 오류: " + value);
        long h = Long.parseLong(matcher.group(1));
        long m = Long.parseLong(matcher.group(2));
        long s = Long.parseLong(matcher.group(3));
        long cs = Long.parseLong(matcher.group(4));
        if (m >= 60 || s >= 60) throw new IllegalArgumentException("ASS 시간 범위 오류: " + value);
        return Math.addExact(Math.multiplyExact(Math.addExact(Math.addExact(Math.multiplyExact(h, 3600), m * 60), s), 1000), cs * 10);
    }

    private static String formatTime(long cs) {
        return String.format(Locale.ROOT, "%d:%02d:%02d.%02d", cs / 360000, cs / 6000 % 60, cs / 100 % 60, cs % 100);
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
        if (!value.matches("#[0-9a-f]{6}")) throw new IllegalArgumentException("지원하지 않는 자막 색상: " + input);
        return "&H00" + value.substring(5, 7).toUpperCase(Locale.ROOT)
                + value.substring(3, 5).toUpperCase(Locale.ROOT)
                + value.substring(1, 3).toUpperCase(Locale.ROOT);
    }
}

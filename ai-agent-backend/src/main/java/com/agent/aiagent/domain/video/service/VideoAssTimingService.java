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
public class VideoAssTimingService {

    private static final Pattern ASS_TIME = Pattern.compile("(\\d+):(\\d{2}):(\\d{2})\\.(\\d{2})");

    public Path shift(Path source, long offsetMillis, long durationMillis) {
        if (source == null || !Files.isRegularFile(source)) {
            throw new IllegalArgumentException("기존 ASS 자막 파일이 없습니다.");
        }
        if (offsetMillis == 0) {
            throw new IllegalArgumentException("자막 이동 시간이 0입니다.");
        }
        if (durationMillis <= 0) {
            throw new IllegalArgumentException("영상 길이가 올바르지 않습니다.");
        }
        try {
            List<String> lines = Files.readAllLines(source, StandardCharsets.UTF_8);
            List<String> output = new ArrayList<>(lines.size());
            boolean inEvents = false;
            int startIndex = -1;
            int endIndex = -1;
            int columnCount = -1;
            int changed = 0;
            int removed = 0;
            for (String line : lines) {
                String trimmed = line.trim();
                if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                    inEvents = "[Events]".equalsIgnoreCase(trimmed);
                    output.add(line);
                    continue;
                }
                if (inEvents && trimmed.regionMatches(true, 0, "Format:", 0, 7)) {
                    String[] columns = trimmed.substring(7).split(",", -1);
                    columnCount = columns.length;
                    startIndex = -1;
                    endIndex = -1;
                    for (int i = 0; i < columns.length; i++) {
                        String name = columns[i].trim().toLowerCase(Locale.ROOT);
                        if ("start".equals(name)) startIndex = i;
                        if ("end".equals(name)) endIndex = i;
                    }
                    output.add(line);
                    continue;
                }
                if (!inEvents || !trimmed.regionMatches(true, 0, "Dialogue:", 0, 9)
                        || columnCount < 1 || startIndex < 0 || endIndex < 0) {
                    output.add(line);
                    continue;
                }
                int colon = line.indexOf(':');
                String[] fields = line.substring(colon + 1).split(",", columnCount);
                if (fields.length != columnCount) {
                    throw new IllegalArgumentException("ASS Dialogue 필드 형식이 올바르지 않습니다: " + line);
                }
                long start = parseTime(fields[startIndex].trim()) + offsetMillis;
                long end = parseTime(fields[endIndex].trim()) + offsetMillis;
                if (end <= 0 || start >= durationMillis) {
                    removed++;
                    continue;
                }
                start = Math.max(0, start);
                end = Math.min(durationMillis, end);
                // ASS는 10ms(centisecond) 단위이므로 반올림 대신 버림/올림으로 표시 구간을 보존한다.
                long startCs = start / 10;
                long endCs = (end + 9) / 10;
                if (endCs <= startCs) {
                    removed++;
                    continue;
                }
                fields[startIndex] = formatTime(startCs);
                fields[endIndex] = formatTime(endCs);
                output.add(line.substring(0, colon + 1) + String.join(",", fields));
                changed++;
            }
            if (changed == 0 && removed == 0) {
                throw new IllegalArgumentException("변경할 ASS Dialogue 자막이 없습니다.");
            }
            Path result = source.toAbsolutePath().normalize().resolveSibling(
                    "video_ass_timing_" + UUID.randomUUID() + ".ass");
            Files.write(result, output, StandardCharsets.UTF_8);
            log.info("ASS 자막 타이밍 조정 완료. source={}, output={}, offsetMillis={}, changedDialogues={}, removedDialogues={}",
                    source, result, offsetMillis, changed, removed);
            return result;
        } catch (IOException exception) {
            throw new IllegalStateException("ASS 자막 타이밍 조정 실패: " + source, exception);
        }
    }

    private long parseTime(String value) {
        Matcher matcher = ASS_TIME.matcher(value);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("ASS 시간 형식 오류: " + value);
        }
        long hours = Long.parseLong(matcher.group(1));
        long minutes = Long.parseLong(matcher.group(2));
        long seconds = Long.parseLong(matcher.group(3));
        long centiseconds = Long.parseLong(matcher.group(4));
        if (minutes >= 60 || seconds >= 60) {
            throw new IllegalArgumentException("ASS 시간 범위 오류: " + value);
        }
        return Math.addExact(Math.multiplyExact(hours * 3600 + minutes * 60 + seconds, 1000), centiseconds * 10);
    }

    private String formatTime(long centiseconds) {
        long hours = centiseconds / 360000;
        long minutes = centiseconds / 6000 % 60;
        long seconds = centiseconds / 100 % 60;
        long cs = centiseconds % 100;
        return String.format(Locale.ROOT, "%d:%02d:%02d.%02d", hours, minutes, seconds, cs);
    }
}

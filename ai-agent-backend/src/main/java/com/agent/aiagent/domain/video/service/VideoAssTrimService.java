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

@Slf4j
@Service
public class VideoAssTrimService {

    /**
     * ASS 이벤트 시간은 이전 영상 구간의 시작점을 0으로 하는 상대 시간이다.
     * 새 구간이 이전 구간 안에 있을 때만 호출해야 한다.
     */
    public Path trim(Path sourceAss, long previousStartMillis,
                     long newStartMillis, long newEndMillis) {
        if (sourceAss == null || !Files.isRegularFile(sourceAss)) {
            throw new IllegalArgumentException("기존 ASS 파일이 없습니다.");
        }
        if (newStartMillis < previousStartMillis || newEndMillis <= newStartMillis) {
            throw new IllegalArgumentException("ASS 자막 편집 구간이 올바르지 않습니다.");
        }

        long offset = newStartMillis - previousStartMillis;
        long duration = newEndMillis - newStartMillis;
        Path destination = sourceAss.resolveSibling(
                "video_ass_trim_" + UUID.randomUUID() + ".ass");

        try {
            List<String> lines = Files.readAllLines(sourceAss, StandardCharsets.UTF_8);
            List<String> result = new ArrayList<>(lines.size());
            boolean inEvents = false;
            int fieldCount = -1;
            int startIndex = -1;
            int endIndex = -1;
            int changed = 0;

            for (String line : lines) {
                String trimmed = line.trim();
                if (trimmed.startsWith("[" ) && trimmed.endsWith("]")) {
                    inEvents = "[Events]".equalsIgnoreCase(trimmed);
                    result.add(line);
                    continue;
                }
                if (inEvents && trimmed.regionMatches(true, 0, "Format:", 0, 7)) {
                    String[] columns = trimmed.substring(7).split(",", -1);
                    fieldCount = columns.length;
                    for (int i = 0; i < columns.length; i++) {
                        String name = columns[i].trim().toLowerCase(Locale.ROOT);
                        if ("start".equals(name)) startIndex = i;
                        if ("end".equals(name)) endIndex = i;
                    }
                    if (fieldCount < 3 || startIndex < 0 || endIndex < 0) {
                        throw new IllegalArgumentException("ASS Events Format에 Start/End가 없습니다.");
                    }
                    result.add(line);
                    continue;
                }
                if (!inEvents || !trimmed.regionMatches(true, 0, "Dialogue:", 0, 9)) {
                    result.add(line);
                    continue;
                }
                if (fieldCount < 0) {
                    throw new IllegalArgumentException("ASS Dialogue 이전에 Format 선언이 없습니다.");
                }
                int colon = line.indexOf(':');
                String[] values = line.substring(colon + 1).split(",", fieldCount);
                if (values.length != fieldCount) {
                    throw new IllegalArgumentException("ASS Dialogue 필드 개수가 올바르지 않습니다.");
                }
                long start = parseTimestamp(values[startIndex]);
                long end = parseTimestamp(values[endIndex]);
                if (end <= start) {
                    throw new IllegalArgumentException("ASS Dialogue 시간이 올바르지 않습니다.");
                }
                long clippedStart = Math.max(start, offset);
                long clippedEnd = Math.min(end, offset + duration);
                if (clippedEnd <= clippedStart) continue;
                values[startIndex] = formatTimestamp(clippedStart - offset);
                values[endIndex] = formatTimestamp(clippedEnd - offset);
                result.add(line.substring(0, colon + 1) + " " + String.join(",", values));
                changed++;
            }
            if (fieldCount < 0) {
                throw new IllegalArgumentException("ASS Events Format을 찾을 수 없습니다.");
            }
            Files.write(destination, result, StandardCharsets.UTF_8);
            log.info("ASS 자막 타임스탬프 조정 완료. source={}, output={}, dialogueCount={}, offsetMillis={}, durationMillis={}",
                    sourceAss, destination, changed, offset, duration);
            return destination;
        } catch (IOException exception) {
            try { Files.deleteIfExists(destination); } catch (IOException ignored) { }
            throw new IllegalStateException("ASS 자막 구간 편집에 실패했습니다.", exception);
        } catch (RuntimeException exception) {
            try { Files.deleteIfExists(destination); } catch (IOException ignored) { }
            throw exception;
        }
    }

    private long parseTimestamp(String value) {
        String[] parts = value.trim().split("[:.]", -1);
        if (parts.length != 4 || parts[3].length() != 2) {
            throw new IllegalArgumentException("ASS 타임스탬프 형식이 잘못되었습니다: " + value);
        }
        try {
            long hours = Long.parseLong(parts[0]);
            long minutes = Long.parseLong(parts[1]);
            long seconds = Long.parseLong(parts[2]);
            long centiseconds = Long.parseLong(parts[3]);
            if (hours < 0 || minutes < 0 || minutes > 59 || seconds < 0 || seconds > 59
                    || centiseconds < 0 || centiseconds > 99) {
                throw new IllegalArgumentException("ASS 타임스탬프 범위가 잘못되었습니다: " + value);
            }
            return Math.addExact(Math.addExact(Math.multiplyExact(hours, 3600000L),
                    minutes * 60000L + seconds * 1000L), centiseconds * 10L);
        } catch (NumberFormatException | ArithmeticException exception) {
            throw new IllegalArgumentException("ASS 타임스탬프를 읽을 수 없습니다: " + value, exception);
        }
    }

    private String formatTimestamp(long millis) {
        long cs = Math.max(0, millis) / 10;
        return "%d:%02d:%02d.%02d".formatted(
                cs / 360000, (cs / 6000) % 60, (cs / 100) % 60, cs % 100);
    }
}

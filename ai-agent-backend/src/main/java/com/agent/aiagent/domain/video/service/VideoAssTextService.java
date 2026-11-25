package com.agent.aiagent.domain.video.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
public class VideoAssTextService {

    private static final Pattern OVERRIDE = Pattern.compile("\\{[^{}]*}");

    public Path replace(Path source, String oldText, String newText) {
        if (oldText == null || oldText.isBlank() || newText == null || newText.isBlank()) {
            throw new IllegalArgumentException("변경할 원문과 새 자막을 모두 입력해야 합니다.");
        }
        return modify(source, oldText, newText, false);
    }

    public Path delete(Path source, String targetText) {
        if (targetText == null || targetText.isBlank()) {
            throw new IllegalArgumentException("삭제할 자막 문장을 입력해야 합니다.");
        }
        return modify(source, targetText, null, true);
    }

    private Path modify(Path source, String target, String replacement, boolean delete) {
        if (source == null || !Files.isRegularFile(source)) {
            throw new IllegalArgumentException("기존 ASS 자막 파일이 없습니다.");
        }
        try {
            List<String> lines = Files.readAllLines(source, StandardCharsets.UTF_8);
            List<String> output = new ArrayList<>(lines.size());
            boolean inEvents = false;
            int textColumn = -1;
            int columnCount = -1;
            int changed = 0;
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
                    textColumn = -1;
                    for (int i = 0; i < columns.length; i++) {
                        if ("Text".equalsIgnoreCase(columns[i].trim())) textColumn = i;
                    }
                    output.add(line);
                    continue;
                }
                if (!inEvents || !trimmed.regionMatches(true, 0, "Dialogue:", 0, 9)
                        || textColumn < 0 || textColumn != columnCount - 1) {
                    output.add(line);
                    continue;
                }
                int colon = line.indexOf(':');
                String prefix = line.substring(0, colon + 1);
                String[] fields = line.substring(colon + 1).split(",", columnCount);
                if (fields.length != columnCount) {
                    output.add(line);
                    continue;
                }
                String original = fields[textColumn];
                String plain = OVERRIDE.matcher(original).replaceAll("")
                        .replace("\\N", " ").replace("\\n", " ").trim();
                if (delete) {
                    if (plain.equals(target.trim())) {
                        changed++;
                        continue;
                    }
                } else {
                    String modified = replaceOutsideOverrides(original, target, replacement);
                    if (!modified.equals(original)) {
                        fields[textColumn] = modified;
                        changed++;
                        output.add(prefix + String.join(",", fields));
                        continue;
                    }
                }
                output.add(line);
            }
            if (changed == 0) {
                throw new IllegalArgumentException("일치하는 자막을 찾지 못했습니다: " + target);
            }
            Path result = source.toAbsolutePath().normalize().resolveSibling(
                    "video_ass_text_" + UUID.randomUUID() + ".ass");
            Files.write(result, output, StandardCharsets.UTF_8);
            log.info("ASS 자막 내용 수정 완료. source={}, output={}, action={}, changedDialogues={}",
                    source, result, delete ? "delete" : "replace", changed);
            return result;
        } catch (IOException exception) {
            throw new IllegalStateException("ASS 자막 내용 수정 실패: " + source, exception);
        }
    }

    // ASS 스타일 태그 내부는 보존하고 실제 대사 텍스트만 변경한다.
    private String replaceOutsideOverrides(String text, String target, String replacement) {
        Matcher matcher = OVERRIDE.matcher(text);
        StringBuilder result = new StringBuilder();
        int offset = 0;
        while (matcher.find()) {
            result.append(text.substring(offset, matcher.start()).replace(target, replacement));
            result.append(matcher.group());
            offset = matcher.end();
        }
        result.append(text.substring(offset).replace(target, replacement));
        return result.toString();
    }
}

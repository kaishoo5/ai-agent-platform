package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.domain.chat.service.VideoRequestPolicy;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.tool.model.ToolExecutionContext;
import com.agent.aiagent.domain.tool.model.ToolSpecification;
import com.agent.aiagent.provider.chat.ChatModelToolCall;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Validate the concrete server-side execution conditions before encoding. */
@Component
@RequiredArgsConstructor
class VideoToolArgumentsGuard {

    private static final Set<String> VIDEO_EXTENSIONS = Set.of("mp4", "mkv", "mov", "avi", "webm", "m4v");
    private static final Set<String> GIF_POSITIONS = Set.of("TOP_LEFT", "TOP_CENTER", "TOP_RIGHT", "CENTER",
            "BOTTOM_LEFT", "BOTTOM_CENTER", "BOTTOM_RIGHT");

    private final ChatFileRepository files;
    private final ToolRegistry registry;

    String validate(ChatModelToolCall call, ToolExecutionContext context) {
        if (call.name() == null || !VideoRequestPolicy.VIDEO_MUTATIONS.contains(call.name())) {
            return null;
        }
        if (context.roomId() == null || context.roomId().isBlank()) {
            return "영상 작업의 채팅방을 확인할 수 없습니다.";
        }

        ToolSpecification spec = registry.find(call.name()).map(AgentTool::getSpecification).orElse(null);
        if (spec == null) {
            return "등록되지 않은 영상 도구입니다.";
        }
        Map<String, Object> args = call.arguments();
        if (!validSchema(spec, args)) {
            return "영상 도구의 필수 인자 또는 인자 형식이 올바르지 않습니다.";
        }

        try {
            if (VideoRequestPolicy.EDIT.equals(call.name())) {
                // VideoEditTool resolves project/index in this same room and
                // validates its action-specific style/version arguments.
                return null;
            }
            if (VideoRequestPolicy.DRAMA.equals(call.name())) {
                List<?> ids = (List<?>) args.get("episodeFileIds");
                if (ids.isEmpty() || ids.size() > 20 || new HashSet<>(ids).size() != ids.size()
                        || ids.stream().anyMatch(id -> !allowedFile(id, context, VIDEO_EXTENSIONS))) {
                    return "현재 채팅방의 첨부 영상만 중복 없이 지정해 주세요.";
                }
                long duration = integer(args, "durationSeconds", 1200);
                if (duration < 30 || duration > 7200
                        || !Set.of("STORY", "NARRATION").contains(
                                String.valueOf(args.getOrDefault("mode", "STORY")).toUpperCase(Locale.ROOT))) {
                    return "드라마 요약 길이 또는 모드가 올바르지 않습니다.";
                }
                return null;
            }
            if (!allowedFile(args.get("fileId"), context, VIDEO_EXTENSIONS)) {
                return "현재 채팅방에서 제공된 영상 파일을 확인할 수 없습니다.";
            }
            long duration = integer(args, "durationSeconds",
                    VideoRequestPolicy.SHORTS.equals(call.name()) ? 45 : 180);
            if (duration <= 0 || duration > Long.MAX_VALUE / 1000) {
                return "영상 길이는 올바른 양의 정수여야 합니다.";
            }
            if (VideoRequestPolicy.SHORTS.equals(call.name())) {
                long count = integer(args, "count", 1);
                if (count < 1 || count > 10) {
                    return "쇼츠 생성 개수는 1~10개여야 합니다.";
                }
                if (args.containsKey("gifFileId")) {
                    if (!allowedFile(args.get("gifFileId"), context, Set.of("gif"))) {
                        return "현재 채팅방에서 제공된 GIF 파일을 확인할 수 없습니다.";
                    }
                    long width = integer(args, "gifWidth", 200);
                    long start = integer(args, "gifStartSeconds", 0);
                    long end = integer(args, "gifEndSeconds", duration);
                    String position = String.valueOf(args.getOrDefault("gifPosition", "TOP_RIGHT"))
                            .toUpperCase(Locale.ROOT);
                    if (width < 32 || width > 1000 || start < 0 || end <= start
                            || !GIF_POSITIONS.contains(position)) {
                        return "GIF 합성 크기, 위치 또는 표시 시간이 올바르지 않습니다.";
                    }
                }
            }
            return null;
        } catch (ArithmeticException | NumberFormatException exception) {
            return "영상 길이, 생성 개수 또는 GIF 수치는 정수여야 합니다.";
        }
    }

    private boolean allowedFile(Object value, ToolExecutionContext context, Set<String> extensions) {
        if (!(value instanceof String id) || id.isBlank() || !context.fileIds().contains(id)) {
            return false;
        }
        return files.findByIdAndRoomId(id, context.roomId())
                .filter(file -> file.getExtension() != null
                        && extensions.contains(file.getExtension().trim().toLowerCase(Locale.ROOT)))
                .filter(file -> readableFile(file.getStoredPath()))
                .isPresent();
    }

    private boolean readableFile(String storedPath) {
        if (storedPath == null || storedPath.isBlank()) {
            return false;
        }
        try {
            Path path = Path.of(storedPath);
            return Files.isRegularFile(path) && Files.isReadable(path);
        } catch (RuntimeException exception) {
            return false;
        }
    }

    private boolean validSchema(ToolSpecification spec, Map<String, Object> args) {
        if (!spec.parameters().keySet().containsAll(args.keySet())) {
            return false;
        }
        return spec.parameters().entrySet().stream().allMatch(entry -> {
            Object value = args.get(entry.getKey());
            if (value == null) {
                return !entry.getValue().required();
            }
            return switch (entry.getValue().type()) {
                case "string" -> value instanceof String string && !string.isBlank();
                case "array" -> value instanceof List<?>;
                case "number" -> validNumber(value);
                case "boolean" -> value instanceof Boolean
                        || "true".equalsIgnoreCase(value.toString()) || "false".equalsIgnoreCase(value.toString());
                default -> false;
            };
        });
    }

    private boolean validNumber(Object value) {
        if (!(value instanceof Number || value instanceof String)) {
            return false;
        }
        try {
            new BigDecimal(value.toString());
            return true;
        } catch (NumberFormatException exception) {
            return false;
        }
    }

    private long integer(Map<String, Object> args, String name, long fallback) {
        return args.containsKey(name) ? new BigDecimal(args.get(name).toString()).longValueExact() : fallback;
    }
}

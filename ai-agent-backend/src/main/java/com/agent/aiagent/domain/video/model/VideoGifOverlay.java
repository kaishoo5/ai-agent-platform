package com.agent.aiagent.domain.video.model;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;

public record VideoGifOverlay(
        Path gifPath,
        int width,
        String position,
        double startSeconds,
        double endSeconds,
        boolean loop
) {

    public VideoGifOverlay {
        Objects.requireNonNull(gifPath, "GIF 경로가 없습니다.");

        if (width < 32 || width > 1000) {
            throw new IllegalArgumentException(
                    "GIF 너비는 32~1000px 사이여야 합니다."
            );
        }

        if (!Double.isFinite(startSeconds)
                || !Double.isFinite(endSeconds)
                || startSeconds < 0
                || endSeconds <= startSeconds) {
            throw new IllegalArgumentException(
                    "GIF 표시 시간이 올바르지 않습니다."
            );
        }

        position = position == null
                ? "TOP_RIGHT"
                : position.toUpperCase(Locale.ROOT);

        switch (position) {
            case "TOP_LEFT",
                 "TOP_CENTER",
                 "TOP_RIGHT",
                 "CENTER",
                 "BOTTOM_LEFT",
                 "BOTTOM_CENTER",
                 "BOTTOM_RIGHT" -> {
            }

            default -> throw new IllegalArgumentException(
                    "지원하지 않는 GIF 위치입니다: " + position
            );
        }
    }

    public String x() {
        return switch (position) {
            case "TOP_LEFT", "BOTTOM_LEFT" -> "40";
            case "TOP_RIGHT", "BOTTOM_RIGHT" -> "W-w-40";
            default -> "(W-w)/2";
        };
    }

    public String y() {
        return switch (position) {
            case "TOP_LEFT",
                 "TOP_CENTER",
                 "TOP_RIGHT" -> "340";

            case "BOTTOM_LEFT",
                 "BOTTOM_CENTER",
                 "BOTTOM_RIGHT" -> "H-h-200";

            default -> "(H-h)/2";
        };
    }
}
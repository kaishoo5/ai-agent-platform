package com.agent.aiagent.domain.video.model;

import java.util.Locale;

public record VideoTitleStyle(
        int fontSize,
        String color,
        String outlineColor,
        double outlineWidth,
        double outlineOpacity,
        int positionY,
        String backgroundColor,
        double backgroundOpacity
) {

    public VideoTitleStyle {

        if (fontSize < 44 || fontSize > 96) {
            throw new IllegalArgumentException(
                    "제목 글자 크기는 44~96px 사이여야 합니다."
            );
        }

        color = normalizeColor(color);
        outlineColor = normalizeColor(outlineColor);
        backgroundColor = normalizeColor(backgroundColor);

        if (!Double.isFinite(outlineWidth)
                || outlineWidth < 0
                || outlineWidth > 12) {

            throw new IllegalArgumentException(
                    "제목 테두리 두께는 0~12px 사이여야 합니다."
            );
        }

        if (positionY < 0 || positionY > 1680) {
            throw new IllegalArgumentException(
                    "제목 위치는 0~1680px 사이여야 합니다."
            );
        }

        validateOpacity(outlineOpacity);
        validateOpacity(backgroundOpacity);
    }

    public static VideoTitleStyle defaults() {

        return new VideoTitleStyle(
                68,
                "#FFFFFF",
                "#000000",
                4.0,
                0.86,
                80,
                "#000000",
                0.0
        );
    }

    public VideoTitleStyle merge(
            Integer fontSize,
            String color,
            String outlineColor,
            Double outlineWidth,
            Double outlineOpacity,
            Integer positionY,
            String backgroundColor,
            Double backgroundOpacity
    ) {

        return new VideoTitleStyle(
                fontSize != null
                        ? fontSize
                        : this.fontSize,

                color != null
                        ? color
                        : this.color,

                outlineColor != null
                        ? outlineColor
                        : this.outlineColor,

                outlineWidth != null
                        ? outlineWidth
                        : this.outlineWidth,

                outlineOpacity != null
                        ? outlineOpacity
                        : this.outlineOpacity,

                positionY != null
                        ? positionY
                        : this.positionY,

                backgroundColor != null
                        ? backgroundColor
                        : this.backgroundColor,

                backgroundOpacity != null
                        ? backgroundOpacity
                        : this.backgroundOpacity
        );
    }

    private static String normalizeColor(String value) {

        if (value == null
                || !value.matches("#[0-9a-fA-F]{6}")) {

            throw new IllegalArgumentException(
                    "색상은 #RRGGBB 형식이어야 합니다."
            );
        }

        return value.toUpperCase(Locale.ROOT);
    }

    private static void validateOpacity(double value) {

        if (!Double.isFinite(value)
                || value < 0
                || value > 1) {

            throw new IllegalArgumentException(
                    "불투명도는 0~1 사이여야 합니다."
            );
        }
    }
}
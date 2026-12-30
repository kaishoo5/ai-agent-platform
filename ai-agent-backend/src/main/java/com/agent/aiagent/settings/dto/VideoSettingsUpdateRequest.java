package com.agent.aiagent.settings.dto;

import com.agent.aiagent.domain.video.model.VideoSubtitleStyle;
import com.agent.aiagent.domain.video.model.VideoTitleStyle;

public record VideoSettingsUpdateRequest(
        String titleFont,
        String subtitleFont,
        TitleStyleRequest titleStyle,
        SubtitleStyleRequest subtitleStyle
) {

    public VideoSettingsUpdateRequest(
            String titleFont,
            String subtitleFont,
            TitleStyleRequest titleStyle
    ) {
        this(titleFont, subtitleFont, titleStyle, null);
    }

    public record TitleStyleRequest(
            Integer fontSize,
            String color,
            String outlineColor,
            Double outlineWidth,
            Double outlineOpacity,
            Integer positionY,
            String backgroundColor,
            Double backgroundOpacity
    ) {

        public VideoTitleStyle toVideoTitleStyle() {

            if (fontSize == null
                    || color == null
                    || outlineColor == null
                    || outlineWidth == null
                    || outlineOpacity == null
                    || positionY == null
                    || backgroundColor == null
                    || backgroundOpacity == null) {

                throw new IllegalArgumentException(
                        "영상 제목 스타일의 모든 항목을 입력해야 합니다."
                );
            }

            return new VideoTitleStyle(
                    fontSize,
                    color,
                    outlineColor,
                    outlineWidth,
                    outlineOpacity,
                    positionY,
                    backgroundColor,
                    backgroundOpacity
            );
        }
    }

    public record SubtitleStyleRequest(
            Number fontSize,
            String color,
            String outlineColor,
            Double outlineWidth,
            Double outlineOpacity,
            Number positionY,
            String backgroundColor,
            Double backgroundOpacity
    ) {

        public VideoSubtitleStyle toVideoSubtitleStyle() {

            if (fontSize == null
                    || color == null
                    || outlineColor == null
                    || outlineWidth == null
                    || outlineOpacity == null
                    || positionY == null
                    || backgroundColor == null
                    || backgroundOpacity == null) {

                throw new IllegalArgumentException(
                        "영상 자막 스타일의 모든 항목을 입력해야 합니다."
                );
            }

            return new VideoSubtitleStyle(
                    toInteger(fontSize, "자막 글자 크기는 정수여야 합니다."),
                    color,
                    outlineColor,
                    outlineWidth,
                    outlineOpacity,
                    toInteger(positionY, "자막 위치는 정수여야 합니다."),
                    backgroundColor,
                    backgroundOpacity
            );
        }

        private static int toInteger(
                Number value,
                String message
        ) {

            double number = value.doubleValue();

            if (!Double.isFinite(number)
                    || number != Math.rint(number)
                    || number < Integer.MIN_VALUE
                    || number > Integer.MAX_VALUE) {

                throw new IllegalArgumentException(message);
            }

            return (int) number;
        }
    }
}

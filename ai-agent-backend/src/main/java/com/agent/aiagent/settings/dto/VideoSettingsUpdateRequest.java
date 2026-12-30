package com.agent.aiagent.settings.dto;

import com.agent.aiagent.domain.video.model.VideoTitleStyle;

public record VideoSettingsUpdateRequest(
        String titleFont,
        String subtitleFont,
        TitleStyleRequest titleStyle
) {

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
}

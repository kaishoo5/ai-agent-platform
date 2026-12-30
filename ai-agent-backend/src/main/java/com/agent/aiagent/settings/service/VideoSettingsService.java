package com.agent.aiagent.settings.service;

import com.agent.aiagent.domain.video.model.VideoFont;
import com.agent.aiagent.domain.video.model.VideoSubtitleStyle;
import com.agent.aiagent.domain.video.model.VideoTitleStyle;
import com.agent.aiagent.domain.video.service.VideoFontService;
import com.agent.aiagent.settings.dto.VideoSettingsUpdateRequest;
import com.agent.aiagent.settings.entity.AppSetting;
import com.agent.aiagent.settings.repository.AppSettingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class VideoSettingsService {

    private static final String TITLE_FONT_KEY =
            "VIDEO_TITLE_FONT";

    private static final String SUBTITLE_FONT_KEY =
            "VIDEO_SUBTITLE_FONT";

    private static final String TITLE_STYLE_KEY =
            "VIDEO_TITLE_STYLE";

    private static final String SUBTITLE_STYLE_KEY =
            "VIDEO_SUBTITLE_STYLE";

    private final AppSettingRepository appSettingRepository;
    private final VideoFontService videoFontService;
    private final ObjectMapper objectMapper;

    public String getTitleFont() {
        return getValue(TITLE_FONT_KEY);
    }

    public String getSubtitleFont() {
        return getValue(SUBTITLE_FONT_KEY);
    }

    public VideoTitleStyle getTitleStyle() {

        String value = getValue(TITLE_STYLE_KEY);

        if (value.isBlank()) {
            return VideoTitleStyle.defaults();
        }

        try {

            VideoSettingsUpdateRequest.TitleStyleRequest style =
                    objectMapper.readValue(
                            value,
                            VideoSettingsUpdateRequest.TitleStyleRequest.class
                    );

            if (style != null) {
                return style.toVideoTitleStyle();
            }

        } catch (JacksonException | IllegalArgumentException exception) {

            log.warn("저장된 영상 제목 스타일이 잘못되어 기본값을 사용합니다.");
            return VideoTitleStyle.defaults();
        }

        log.warn("저장된 영상 제목 스타일이 비어 있어 기본값을 사용합니다.");
        return VideoTitleStyle.defaults();
    }

    public VideoSubtitleStyle getSubtitleStyle() {

        String value = getValue(SUBTITLE_STYLE_KEY);

        if (value.isBlank()) {
            return VideoSubtitleStyle.defaults();
        }

        try {

            VideoSettingsUpdateRequest.SubtitleStyleRequest style =
                    objectMapper.readValue(
                            value,
                            VideoSettingsUpdateRequest.SubtitleStyleRequest.class
                    );

            if (style != null) {
                return style.toVideoSubtitleStyle();
            }

        } catch (JacksonException | IllegalArgumentException exception) {

            log.warn("저장된 영상 자막 스타일이 잘못되어 기본값을 사용합니다.");
            return VideoSubtitleStyle.defaults();
        }

        log.warn("저장된 영상 자막 스타일이 비어 있어 기본값을 사용합니다.");
        return VideoSubtitleStyle.defaults();
    }

    @Transactional
    public void updateVideoSettings(
            VideoSettingsUpdateRequest request
    ) {

        if (request == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "영상 설정이 필요합니다."
            );
        }

        List<VideoFont> fonts =
                videoFontService.listFonts();

        String titleFont = validateFont(
                request.titleFont(),
                fonts
        );

        String subtitleFont = validateFont(
                request.subtitleFont(),
                fonts
        );

        String titleStyleJson = request.titleStyle() == null
                ? null
                : objectMapper.writeValueAsString(validateTitleStyle(request.titleStyle()));

        String subtitleStyleJson = request.subtitleStyle() == null
                ? null
                : objectMapper.writeValueAsString(validateSubtitleStyle(request.subtitleStyle()));

        saveValue(TITLE_FONT_KEY, titleFont);
        saveValue(SUBTITLE_FONT_KEY, subtitleFont);

        if (titleStyleJson != null) {
            saveValue(TITLE_STYLE_KEY, titleStyleJson);
        }

        if (subtitleStyleJson != null) {
            saveValue(SUBTITLE_STYLE_KEY, subtitleStyleJson);
        }
    }

    private VideoTitleStyle validateTitleStyle(
            VideoSettingsUpdateRequest.TitleStyleRequest titleStyle
    ) {

        try {

            return titleStyle.toVideoTitleStyle();

        } catch (IllegalArgumentException exception) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    exception.getMessage(),
                    exception
            );
        }
    }

    private VideoSubtitleStyle validateSubtitleStyle(
            VideoSettingsUpdateRequest.SubtitleStyleRequest subtitleStyle
    ) {

        try {

            return subtitleStyle.toVideoSubtitleStyle();

        } catch (IllegalArgumentException exception) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    exception.getMessage(),
                    exception
            );
        }
    }

    private String validateFont(
            String fontName,
            List<VideoFont> fonts
    ) {

        if (fontName == null || fontName.isBlank()) {
            return "";
        }

        String normalized = fontName.trim();

        return fonts.stream()
                .filter(font ->
                        font.postScriptName()
                                .equalsIgnoreCase(normalized)
                )
                .findFirst()
                .map(VideoFont::postScriptName)
                .orElseThrow(() ->
                        new ResponseStatusException(
                                HttpStatus.BAD_REQUEST,
                                "사용할 수 없는 영상 폰트입니다: "
                                        + normalized
                        )
                );
    }

    private String getValue(String key) {

        return appSettingRepository.findById(key)
                .map(AppSetting::getValue)
                .orElse("");
    }

    private void saveValue(
            String key,
            String value
    ) {

        AppSetting setting = appSettingRepository
                .findById(key)
                .orElseGet(() ->
                        new AppSetting(key, value)
                );

        setting.updateValue(value);

        appSettingRepository.save(setting);
    }
}
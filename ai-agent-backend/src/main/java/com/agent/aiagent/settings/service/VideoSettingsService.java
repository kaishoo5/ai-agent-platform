package com.agent.aiagent.settings.service;

import com.agent.aiagent.domain.video.model.VideoFont;
import com.agent.aiagent.domain.video.service.VideoFontService;
import com.agent.aiagent.settings.dto.VideoSettingsUpdateRequest;
import com.agent.aiagent.settings.entity.AppSetting;
import com.agent.aiagent.settings.repository.AppSettingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class VideoSettingsService {

    private static final String TITLE_FONT_KEY =
            "VIDEO_TITLE_FONT";

    private static final String SUBTITLE_FONT_KEY =
            "VIDEO_SUBTITLE_FONT";

    private final AppSettingRepository appSettingRepository;
    private final VideoFontService videoFontService;

    public String getTitleFont() {
        return getValue(TITLE_FONT_KEY);
    }

    public String getSubtitleFont() {
        return getValue(SUBTITLE_FONT_KEY);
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

        saveValue(TITLE_FONT_KEY, titleFont);
        saveValue(SUBTITLE_FONT_KEY, subtitleFont);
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
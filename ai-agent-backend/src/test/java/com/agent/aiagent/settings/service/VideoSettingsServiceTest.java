package com.agent.aiagent.settings.service;

import com.agent.aiagent.domain.video.model.VideoFont;
import com.agent.aiagent.domain.video.model.VideoSubtitleStyle;
import com.agent.aiagent.domain.video.model.VideoTitleStyle;
import com.agent.aiagent.domain.video.service.VideoFontService;
import com.agent.aiagent.settings.dto.VideoSettingsUpdateRequest;
import com.agent.aiagent.settings.entity.AppSetting;
import com.agent.aiagent.settings.repository.AppSettingRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class VideoSettingsServiceTest {

    private static final String TITLE_STYLE_KEY = "VIDEO_TITLE_STYLE";
    private static final String SUBTITLE_STYLE_KEY = "VIDEO_SUBTITLE_STYLE";

    private final ObjectMapper objectMapper = JsonMapper.builder().build();
    private final AppSettingRepository repository = mock(AppSettingRepository.class);
    private final VideoFontService fontService = mock(VideoFontService.class);
    private final Map<String, AppSetting> settings = new HashMap<>();

    private VideoSettingsService service;

    @BeforeEach
    void setUp() {

        when(repository.findById(anyString()))
                .thenAnswer(invocation -> Optional.ofNullable(
                        settings.get(invocation.getArgument(0))
                ));

        when(repository.save(any(AppSetting.class)))
                .thenAnswer(invocation -> {
                    AppSetting setting = invocation.getArgument(0);
                    settings.put(setting.getKey(), setting);
                    return setting;
                });

        when(fontService.listFonts()).thenReturn(List.of());

        service = new VideoSettingsService(
                repository,
                fontService,
                objectMapper
        );
    }

    @Test
    void 제목_스타일_설정이_없으면_기본값을_사용한다() {

        assertThat(service.getTitleStyle())
                .isEqualTo(VideoTitleStyle.defaults());

        assertThat(settings).isEmpty();
    }

    @Test
    void 사용자_제목_스타일과_기본값을_저장하고_조회한다() {

        VideoTitleStyle customStyle = new VideoTitleStyle(
                84,
                "#abcd12",
                "#123456",
                6.5,
                0.5,
                120,
                "#abcdef",
                0.75
        );

        saveStyle(customStyle);

        assertThat(service.getTitleStyle()).isEqualTo(customStyle);
        assertThat(settings.get(TITLE_STYLE_KEY).getValue().length())
                .isLessThanOrEqualTo(500);

        saveStyle(VideoTitleStyle.defaults());

        assertThat(service.getTitleStyle())
                .isEqualTo(VideoTitleStyle.defaults());
    }

    @Test
    void 기존_폰트_전용_요청은_제목_스타일을_유지한다() {

        VideoTitleStyle style = VideoTitleStyle.defaults().merge(
                80, null, null, null, null, null, null, null
        );

        saveStyle(style);

        String stored = settings.get(TITLE_STYLE_KEY).getValue();

        for (String json : List.of(
                "{\"titleFont\":\"\",\"subtitleFont\":\"\"}",
                "{\"titleFont\":\"\",\"subtitleFont\":\"\",\"titleStyle\":null}"
        )) {

            VideoSettingsUpdateRequest request = objectMapper.readValue(
                    json,
                    VideoSettingsUpdateRequest.class
            );

            service.updateVideoSettings(request);

            assertThat(settings.get(TITLE_STYLE_KEY).getValue())
                    .isEqualTo(stored);
            assertThat(service.getTitleStyle()).isEqualTo(style);
        }
    }

    @Test
    void 기존_제목과_자막_폰트_설정도_함께_저장하고_조회한다() {

        VideoFont titleFont = new VideoFont(
                "title",
                "Title Family",
                "Title Family Regular",
                "Title-Regular",
                "title.ttf",
                Path.of("title.ttf")
        );

        VideoFont subtitleFont = new VideoFont(
                "subtitle",
                "Subtitle Family",
                "Subtitle Family Regular",
                "Subtitle-Regular",
                "subtitle.ttf",
                Path.of("subtitle.ttf")
        );

        when(fontService.listFonts())
                .thenReturn(List.of(titleFont, subtitleFont));

        VideoTitleStyle defaults = VideoTitleStyle.defaults();

        service.updateVideoSettings(new VideoSettingsUpdateRequest(
                "title-regular",
                "subtitle-regular",
                new VideoSettingsUpdateRequest.TitleStyleRequest(
                        defaults.fontSize(),
                        defaults.color(),
                        defaults.outlineColor(),
                        defaults.outlineWidth(),
                        defaults.outlineOpacity(),
                        defaults.positionY(),
                        defaults.backgroundColor(),
                        defaults.backgroundOpacity()
                )
        ));

        assertThat(service.getTitleFont()).isEqualTo("Title-Regular");
        assertThat(service.getSubtitleFont()).isEqualTo("Subtitle-Regular");
        assertThat(service.getTitleStyle()).isEqualTo(defaults);
    }

    @Test
    void 잘못_저장된_제목_스타일은_기본값을_사용하고_원본을_유지한다() {

        for (String invalid : List.of("{", "null", "{\"fontSize\":68}")) {

            settings.put(
                    TITLE_STYLE_KEY,
                    new AppSetting(TITLE_STYLE_KEY, invalid)
            );

            assertThat(service.getTitleStyle())
                    .isEqualTo(VideoTitleStyle.defaults());

            assertThat(settings.get(TITLE_STYLE_KEY).getValue())
                    .isEqualTo(invalid);
        }
    }

    @Test
    void 제목_스타일_일부가_누락되면_설정을_저장하지_않는다() {

        VideoSettingsUpdateRequest request = objectMapper.readValue(
                """
                {
                  "titleFont": "",
                  "subtitleFont": "",
                  "titleStyle": {
                    "fontSize": 68,
                    "color": "#FFFFFF",
                    "outlineColor": "#000000",
                    "outlineWidth": 4.0,
                    "outlineOpacity": 0.86,
                    "backgroundColor": "#000000",
                    "backgroundOpacity": 0.0
                  }
                }
                """,
                VideoSettingsUpdateRequest.class
        );

        assertInvalidStyle(request);
    }

    @Test
    void 제목_스타일의_범위나_색상이_잘못되면_설정을_저장하지_않는다() {

        assertInvalidStyle(new VideoSettingsUpdateRequest(
                "",
                "",
                new VideoSettingsUpdateRequest.TitleStyleRequest(
                        97, "#FFFFFF", "#000000", 4.0, 0.86, 80, "#000000", 0.0
                )
        ));

        assertInvalidStyle(new VideoSettingsUpdateRequest(
                "",
                "",
                new VideoSettingsUpdateRequest.TitleStyleRequest(
                        68, "WHITE", "#000000", 4.0, 0.86, 80, "#000000", 0.0
                )
        ));
    }

    @Test
    void 자막_스타일_설정이_없으면_기존_렌더링_기본값을_사용한다() {

        assertThat(service.getSubtitleStyle())
                .isEqualTo(new VideoSubtitleStyle(
                        94, "#FFFFFF", "#101010", 2.5, 0.396, 1480, "#000000", 0.0
                ));

        assertThat(settings).isEmpty();
    }

    @Test
    void 사용자_자막_스타일과_기본값을_저장하고_조회한다() {

        VideoSubtitleStyle customStyle = new VideoSubtitleStyle(
                110, "#abcdef", "#010203", 6.5, 0.5, 1280, "#aabbcc", 0.75
        );

        saveSubtitleStyle(customStyle);

        assertThat(service.getSubtitleStyle()).isEqualTo(customStyle);
        assertThat(service.getSubtitleStyle().color()).isEqualTo("#ABCDEF");
        assertThat(settings.get(SUBTITLE_STYLE_KEY).getValue().length())
                .isLessThanOrEqualTo(500);

        saveSubtitleStyle(VideoSubtitleStyle.defaults());

        assertThat(service.getSubtitleStyle())
                .isEqualTo(VideoSubtitleStyle.defaults());
    }

    @Test
    void 기존_폰트와_제목_전용_요청은_자막_스타일을_유지한다() {

        VideoSubtitleStyle subtitle = VideoSubtitleStyle.defaults().merge(
                100, null, null, null, null, null, null, null
        );
        saveSubtitleStyle(subtitle);

        String stored = settings.get(SUBTITLE_STYLE_KEY).getValue();

        for (String json : List.of(
                "{\"titleFont\":\"\",\"subtitleFont\":\"\"}",
                "{\"titleFont\":\"\",\"subtitleFont\":\"\",\"subtitleStyle\":null}"
        )) {

            service.updateVideoSettings(objectMapper.readValue(
                    json,
                    VideoSettingsUpdateRequest.class
            ));

            assertThat(settings.get(SUBTITLE_STYLE_KEY).getValue())
                    .isEqualTo(stored);
        }

        VideoTitleStyle title = VideoTitleStyle.defaults().merge(
                90, null, null, null, null, null, null, null
        );
        saveStyle(title);

        assertThat(service.getTitleStyle()).isEqualTo(title);
        assertThat(service.getSubtitleStyle()).isEqualTo(subtitle);
        assertThat(settings.get(SUBTITLE_STYLE_KEY).getValue())
                .isEqualTo(stored);

        saveSubtitleStyle(VideoSubtitleStyle.defaults());

        assertThat(service.getTitleStyle()).isEqualTo(title);
    }

    @Test
    void 잘못_저장된_자막_스타일은_기본값을_사용하고_원본을_유지한다() {

        for (String invalid : List.of("{", "null", "{\"fontSize\":94}")) {

            settings.put(
                    SUBTITLE_STYLE_KEY,
                    new AppSetting(SUBTITLE_STYLE_KEY, invalid)
            );

            assertThat(service.getSubtitleStyle())
                    .isEqualTo(VideoSubtitleStyle.defaults());

            assertThat(settings.get(SUBTITLE_STYLE_KEY).getValue())
                    .isEqualTo(invalid);
        }
    }

    @Test
    void 자막_스타일_일부가_누락되거나_소수_크기를_입력하면_설정을_저장하지_않는다() {

        String json = """
                {
                  "titleFont": "",
                  "subtitleFont": "",
                  "subtitleStyle": {
                    "fontSize": 94.5,
                    "color": "#FFFFFF",
                    "outlineColor": "#101010",
                    "outlineWidth": 2.5,
                    "outlineOpacity": 0.396,
                    "positionY": 1480,
                    "backgroundColor": "#000000",
                    "backgroundOpacity": 0.0
                  }
                }
                """;

        assertInvalidStyle(objectMapper.readValue(
                json,
                VideoSettingsUpdateRequest.class
        ));

        assertInvalidStyle(objectMapper.readValue(
                json.replace("94.5", "94")
                        .replace("\"positionY\": 1480,", ""),
                VideoSettingsUpdateRequest.class
        ));
    }

    @Test
    void 자막_스타일의_범위나_색상이_잘못되면_설정을_저장하지_않는다() {

        for (VideoSettingsUpdateRequest.SubtitleStyleRequest style : List.of(
                new VideoSettingsUpdateRequest.SubtitleStyleRequest(
                        201, "#FFFFFF", "#101010", 2.5, 0.396, 1480, "#000000", 0.0
                ),
                new VideoSettingsUpdateRequest.SubtitleStyleRequest(
                        94, "WHITE", "#101010", 2.5, 0.396, 1480, "#000000", 0.0
                ),
                new VideoSettingsUpdateRequest.SubtitleStyleRequest(
                        94, "#FFFFFF", "#101010", 20.1, 0.396, 1480, "#000000", 0.0
                ),
                new VideoSettingsUpdateRequest.SubtitleStyleRequest(
                        94, "#FFFFFF", "#101010", 2.5, 1.1, 1480, "#000000", 0.0
                ),
                new VideoSettingsUpdateRequest.SubtitleStyleRequest(
                        94, "#FFFFFF", "#101010", 2.5, 0.396, 1921, "#000000", 0.0
                ),
                new VideoSettingsUpdateRequest.SubtitleStyleRequest(
                        94, "#FFFFFF", "#101010", 2.5, 0.396, 1480, "#000000", -0.1
                )
        )) {

            assertInvalidStyle(new VideoSettingsUpdateRequest("", "", null, style));
        }
    }

    private void saveSubtitleStyle(VideoSubtitleStyle style) {

        service.updateVideoSettings(new VideoSettingsUpdateRequest(
                "",
                "",
                null,
                new VideoSettingsUpdateRequest.SubtitleStyleRequest(
                        style.fontSize(),
                        style.color(),
                        style.outlineColor(),
                        style.outlineWidth(),
                        style.outlineOpacity(),
                        style.positionY(),
                        style.backgroundColor(),
                        style.backgroundOpacity()
                )
        ));
    }

    private void saveStyle(VideoTitleStyle style) {

        service.updateVideoSettings(new VideoSettingsUpdateRequest(
                "",
                "",
                new VideoSettingsUpdateRequest.TitleStyleRequest(
                        style.fontSize(),
                        style.color(),
                        style.outlineColor(),
                        style.outlineWidth(),
                        style.outlineOpacity(),
                        style.positionY(),
                        style.backgroundColor(),
                        style.backgroundOpacity()
                )
        ));
    }

    private void assertInvalidStyle(VideoSettingsUpdateRequest request) {

        assertThatThrownBy(() -> service.updateVideoSettings(request))
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode())
                                .isEqualTo(HttpStatus.BAD_REQUEST)
                );

        verifyNoInteractions(repository);

        assertThat(settings).isEmpty();
    }
}

package com.agent.aiagent.domain.video.service;

import com.agent.aiagent.domain.video.model.VideoSubtitleStyle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class VideoAssStyleServiceTest {

    static final String DEFAULT_ASS = """
            [Script Info]
            ScriptType: v4.00+
            PlayResX: 1080
            PlayResY: 1920
            WrapStyle: 2
            ScaledBorderAndShadow: yes

            [V4+ Styles]
            Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
            Style: Shorts,Malgun Gothic,94,&H00FFFFFF,&H00FFFFFF,&H9A101010,&H00000000,-1,0,0,0,100,100,0,0,1,2.5,0,2,85,85,440,1

            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:00.00,0:00:02.00,Shorts,,0,0,0,,hello {\\c&H00D8FF&}world{\\c&HFFFFFF&}
            """;

    static final VideoSubtitleStyle CUSTOM_STYLE = new VideoSubtitleStyle(
            100,
            "#112233",
            "#445566",
            3.5,
            0.5,
            1300,
            "#778899",
            0.25
    );

    @TempDir
    Path tempDirectory;

    private final VideoAssStyleService service = new VideoAssStyleService();

    @Test
    void 설정이_기본값이면_기존_ASS를_그대로_유지한다() throws Exception {

        Path source = tempDirectory.resolve("default.ass");
        Files.writeString(source, DEFAULT_ASS, StandardCharsets.UTF_8);

        assertThat(service.applyDefaultStyle(source, VideoSubtitleStyle.defaults()))
                .isEqualTo(source);
        assertThat(Files.readString(source)).isEqualTo(DEFAULT_ASS);
    }

    @Test
    void 자막_8개_설정값을_ASS에_적용하고_기존_폰트와_시간을_유지한다() throws Exception {

        Path source = tempDirectory.resolve("custom.ass");
        Files.writeString(source, DEFAULT_ASS, StandardCharsets.UTF_8);

        Path output = service.applyDefaultStyle(source, CUSTOM_STYLE);
        String content = Files.readString(output);

        assertThat(output).isNotEqualTo(source);
        assertThat(content).contains(
                "Style: Shorts,Malgun Gothic,100,&H00332211,&H00332211,&H80665544,&HBF998877,-1,0,0,0,100,100,0,0,4,3.5,4,2,85,85,620,1"
        );
        assertThat(content).contains("Dialogue: 0,0:00:00.00,0:00:02.00,Shorts,,0,0,0,,hello world");
        assertThat(content).doesNotContain("\\c&H00D8FF&", "\\c&HFFFFFF&");
        assertThat(Files.readString(source)).isEqualTo(DEFAULT_ASS);
    }

    @Test
    void 배경이_없으면_테두리를_유지하고_기본색_자동강조를_보존한다() throws Exception {

        Path source = tempDirectory.resolve("no-background.ass");
        Files.writeString(source, DEFAULT_ASS, StandardCharsets.UTF_8);

        VideoSubtitleStyle style = VideoSubtitleStyle.defaults().merge(
                90, null, null, null, null, null, null, null
        );

        String content = Files.readString(service.applyDefaultStyle(source, style));

        assertThat(content).contains(
                "Style: Shorts,Malgun Gothic,90,&H00FFFFFF,&H00FFFFFF,&H9A101010,&HFF000000,-1,0,0,0,100,100,0,0,1,2.5,0,2,85,85,440,1"
        );
        assertThat(content).contains("{\\c&H00D8FF&}world{\\c&HFFFFFF&}");
    }

    @Test
    void 재생성된_ASS에_이전_버전_스타일을_복사하고_원본은_변경하지_않는다() throws Exception {

        Path previous = tempDirectory.resolve("previous.ass");
        Files.writeString(previous, DEFAULT_ASS, StandardCharsets.UTF_8);
        Path previousStyled = service.applyDefaultStyle(previous, CUSTOM_STYLE);
        String previousContent = Files.readString(previousStyled);

        Path regenerated = tempDirectory.resolve("regenerated.ass");
        String regeneratedContent = DEFAULT_ASS
                .replace("0:00:00.00,0:00:02.00", "0:00:03.00,0:00:05.00")
                .replace("hello ", "{\\fs120}new ");
        Files.writeString(regenerated, regeneratedContent, StandardCharsets.UTF_8);

        Path output = service.inheritVersionStyle(regenerated, previousStyled);
        String content = Files.readString(output);

        assertThat(content).contains(previousContent.lines()
                .filter(line -> line.startsWith("Style: "))
                .findFirst()
                .orElseThrow());
        assertThat(content).contains("0:00:03.00,0:00:05.00,Shorts,,0,0,0,,{\\fs120}new world");
        assertThat(content).doesNotContain("\\c&H00D8FF&");
        assertThat(Files.readString(previousStyled)).isEqualTo(previousContent);
        assertThat(Files.readString(regenerated)).isEqualTo(regeneratedContent);
    }

    @Test
    void 기존_기본색_버전을_상속하면_새_자막의_자동강조를_유지한다() throws Exception {

        Path previous = tempDirectory.resolve("legacy.ass");
        Files.writeString(previous, DEFAULT_ASS.replace(
                "{\\c&H00D8FF&}world{\\c&HFFFFFF&}", "a"
        ), StandardCharsets.UTF_8);

        Path regenerated = tempDirectory.resolve("legacy-regenerated.ass");
        Files.writeString(regenerated, DEFAULT_ASS, StandardCharsets.UTF_8);

        assertThat(service.inheritVersionStyle(regenerated, previous))
                .isEqualTo(regenerated);
        assertThat(Files.readString(regenerated)).isEqualTo(DEFAULT_ASS);
    }
}

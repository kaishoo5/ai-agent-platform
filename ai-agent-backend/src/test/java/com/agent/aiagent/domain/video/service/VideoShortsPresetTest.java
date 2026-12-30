package com.agent.aiagent.domain.video.service;

import com.agent.aiagent.domain.file.entity.ChatFile;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.video.entity.VideoEditVersion;
import com.agent.aiagent.domain.video.model.VideoFont;
import com.agent.aiagent.domain.video.model.VideoHighlightSegment;
import com.agent.aiagent.domain.video.model.VideoSubtitleStyle;
import com.agent.aiagent.domain.video.model.VideoTitleStyle;
import com.agent.aiagent.domain.video.repository.VideoEditProjectRepository;
import com.agent.aiagent.domain.video.repository.VideoEditVersionRepository;
import com.agent.aiagent.settings.dto.VideoStylePresetResponse;
import com.agent.aiagent.settings.service.VideoSettingsService;
import com.agent.aiagent.settings.service.VideoStylePresetService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class VideoShortsPresetTest {

    @TempDir
    Path tempDirectory;

    private final ChatFileRepository files = mock(ChatFileRepository.class);
    private final VideoShortsHighlightSelector highlights = mock(VideoShortsHighlightSelector.class);
    private final VideoShortsSubtitleGenerator subtitles = mock(VideoShortsSubtitleGenerator.class);
    private final VideoShortsClipGenerator clips = mock(VideoShortsClipGenerator.class);
    private final VideoShortsTitleGenerator titles = mock(VideoShortsTitleGenerator.class);
    private final VideoEditProjectRepository projects = mock(VideoEditProjectRepository.class);
    private final VideoEditVersionRepository versions = mock(VideoEditVersionRepository.class);
    private final VideoFontService fonts = mock(VideoFontService.class);
    private final VideoSettingsService settings = mock(VideoSettingsService.class);
    private final VideoStylePresetService presets = mock(VideoStylePresetService.class);
    private final ObjectMapper objectMapper = new ObjectMapper();

    private VideoShortsGenerator generator;
    private ChatFile file;
    private Path videoPath;

    private final VideoTitleStyle titleStyle = new VideoTitleStyle(
            80, "#F1E2D3", "#123456", 6.5, 0.7, 140, "#ABCDEF", 0.4
    );
    private final VideoSubtitleStyle subtitleStyle = VideoAssStyleServiceTest.CUSTOM_STYLE;

    @BeforeEach
    void setUp() {
        PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any()))
                .thenAnswer(invocation -> new SimpleTransactionStatus());
        when(projects.saveAndFlush(any()))
                .thenAnswer(invocation -> invocation.getArgument(0));

        generator = new VideoShortsGenerator(
                files, highlights, subtitles, clips, titles, projects, versions,
                new TransactionTemplate(manager), fonts, new VideoAssStyleService(),
                settings, presets, objectMapper
        );
        videoPath = tempDirectory.resolve("source.mp4");
        file = new ChatFile("room", "source.mp4", "source.mp4", videoPath.toString(),
                "video/mp4", "mp4", 100L);
        when(files.findById(file.getId())).thenReturn(Optional.of(file));
    }

    @Test
    void 프리셋을_요청_단위로_읽어_모든_쇼츠와_최초_버전에_적용한다() throws Exception {
        VideoFont titleFont = font("title-ps");
        VideoFont subtitleFont = font("subtitle-ps");
        when(presets.requireByName("news"))
                .thenReturn(preset("title-ps", "subtitle-ps"));
        when(fonts.listFonts()).thenReturn(List.of(titleFont, subtitleFont));

        mockRendering(2, titleFont, subtitleFont);

        assertThat(generate(2, null, null)).hasSize(2);

        verify(presets).requireByName("news");
        verify(fonts).listFonts();
        verify(clips, times(2)).generate(
                eq(videoPath), any(VideoHighlightSegment.class), any(Path.class),
                eq("source.mp4"), eq("title"), isNull(), eq(titleFont.id()),
                eq(subtitleFont), eq(titleStyle)
        );
        ArgumentCaptor<VideoEditVersion> captor = ArgumentCaptor.forClass(VideoEditVersion.class);
        verify(versions, times(2)).saveAndFlush(captor.capture());
        for (VideoEditVersion version : captor.getAllValues()) {
            assertThat(version.getTitleFont()).isEqualTo(titleFont.postScriptName());
            assertThat(version.getSubtitleFont()).isEqualTo(subtitleFont.postScriptName());
            assertThat(objectMapper.readValue(version.getTitleStyle(), VideoTitleStyle.class))
                    .isEqualTo(titleStyle);
            assertThat(Files.readString(Path.of(version.getSubtitlePath())))
                    .contains("&H00332211", "&H80665544", "&HBF998877",
                            subtitleFont.fullName());
        }
        verifyNoMoreInteractions(presets);
        verifyNoInteractions(settings);
    }

    @Test
    void 명시_폰트가_누락된_프리셋_폰트를_대체하고_빈_폰트는_시스템_기본값이다() throws Exception {
        VideoFont override = font("override-ps");
        when(presets.requireByName("news")).thenReturn(preset("missing", ""));
        when(fonts.requireFont("override")).thenReturn(override);
        mockRendering(1, override, null);

        assertThat(generate(1, "override", null)).hasSize(1);

        verify(fonts).requireFont("override");
        verify(fonts, never()).listFonts();
        ArgumentCaptor<VideoEditVersion> captor = ArgumentCaptor.forClass(VideoEditVersion.class);
        verify(versions).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getTitleFont()).isEqualTo("override-ps");
        assertThat(captor.getValue().getSubtitleFont()).isNull();
        verifyNoInteractions(settings);
        verify(presets).requireByName("news");
        verifyNoMoreInteractions(presets);
    }

    @Test
    void 존재하지_않는_프리셋은_영상_분석_전에_실패한다() {
        when(presets.requireByName("news"))
                .thenThrow(new IllegalArgumentException("사용 가능한 프리셋: other"));

        assertThatThrownBy(() -> generate(1, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("other");
        verifyNoInteractions(highlights, titles, subtitles, clips, projects, versions, settings);
        verify(presets).requireByName("news");
        verifyNoMoreInteractions(presets);
    }

    @Test
    void 저장된_폰트가_설치되지_않으면_유사_폰트로_대체하지_않는다() {
        when(presets.requireByName("news")).thenReturn(preset("missing", ""));
        when(fonts.listFonts()).thenReturn(List.of(font("missing-similar")));

        assertThatThrownBy(() -> generate(1, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("제목")
                .hasMessageContaining("missing");
        verify(fonts, never()).requireFont(anyString());
        verifyNoInteractions(highlights, titles, subtitles, clips, projects, versions, settings);
        verify(presets).requireByName("news");
        verifyNoMoreInteractions(presets);
    }

    @Test
    void 선택한_ID_프리셋은_모든_쇼츠와_버전에_한번_조회한_스타일을_적용한다() throws Exception {
        VideoFont titleFont = font("title-ps");
        VideoFont subtitleFont = font("subtitle-ps");
        when(presets.requireById("preset-id"))
                .thenReturn(preset("title-ps", "subtitle-ps"));
        when(fonts.listFonts()).thenReturn(List.of(titleFont, subtitleFont));
        mockRendering(2, titleFont, subtitleFont);

        assertThat(generateById(2, null, null)).hasSize(2);

        verify(presets).requireById("preset-id");
        verify(fonts).listFonts();
        verify(clips, times(2)).generate(
                eq(videoPath), any(VideoHighlightSegment.class), any(Path.class),
                eq("source.mp4"), eq("title"), isNull(), eq(titleFont.id()),
                eq(subtitleFont), eq(titleStyle)
        );
        ArgumentCaptor<VideoEditVersion> captor = ArgumentCaptor.forClass(VideoEditVersion.class);
        verify(versions, times(2)).saveAndFlush(captor.capture());
        for (VideoEditVersion version : captor.getAllValues()) {
            assertThat(version.getTitleFont()).isEqualTo(titleFont.postScriptName());
            assertThat(version.getSubtitleFont()).isEqualTo(subtitleFont.postScriptName());
            assertThat(objectMapper.readValue(version.getTitleStyle(), VideoTitleStyle.class))
                    .isEqualTo(titleStyle);
            assertThat(Files.readString(Path.of(version.getSubtitlePath())))
                    .contains("&H00332211", "&H80665544", "&HBF998877",
                            subtitleFont.fullName());
        }
        verifyNoMoreInteractions(presets);
        verifyNoInteractions(settings);
    }

    @Test
    void 선택한_ID_프리셋도_명시_폰트_및_빈_시스템_기본_폰트를_유지한다() throws Exception {
        VideoFont override = font("override-ps");
        when(presets.requireById("preset-id")).thenReturn(preset("missing", ""));
        when(fonts.requireFont("override")).thenReturn(override);
        mockRendering(1, override, null);

        assertThat(generateById(1, "override", null)).hasSize(1);

        verify(fonts).requireFont("override");
        verify(fonts, never()).listFonts();
        ArgumentCaptor<VideoEditVersion> captor = ArgumentCaptor.forClass(VideoEditVersion.class);
        verify(versions).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getTitleFont()).isEqualTo("override-ps");
        assertThat(captor.getValue().getSubtitleFont()).isNull();
        verifyNoInteractions(settings);
        verify(presets).requireById("preset-id");
        verifyNoMoreInteractions(presets);
    }

    @Test
    void 삭제된_ID는_분석_전에_실패한다() {
        when(presets.requireById("preset-id"))
                .thenThrow(new IllegalArgumentException("프리셋을 다시 선택해 주세요."));

        assertThatThrownBy(() -> generateById(1, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("다시 선택");
        verifyNoInteractions(highlights, titles, subtitles, clips, projects, versions, settings);
        verify(presets).requireById("preset-id");
        verifyNoMoreInteractions(presets);
    }

    @Test
    void 선택한_ID의_누락된_폰트는_분석_전에_실패한다() {
        when(presets.requireById("preset-id")).thenReturn(preset("missing", ""));
        when(fonts.listFonts()).thenReturn(List.of(font("missing-similar")));

        assertThatThrownBy(() -> generateById(1, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("제목")
                .hasMessageContaining("missing");
        verifyNoInteractions(highlights, titles, subtitles, clips, projects, versions, settings);
        verify(presets).requireById("preset-id");
        verifyNoMoreInteractions(presets);
    }

    private List<Path> generateById(int count, String titleFont, String subtitleFont) {
        return generator.generateByPresetId(
                file.getId(), 30_000, count, null, null,
                200, "TOP_RIGHT", 0, 30, true,
                titleFont, subtitleFont, "preset-id"
        );
    }

    private List<Path> generate(int count, String titleFont, String subtitleFont) {
        return generator.generate(
                file.getId(), 30_000, count, null, null,
                200, "TOP_RIGHT", 0, 30, true,
                titleFont, subtitleFont, "news"
        );
    }

    private VideoStylePresetResponse preset(String titleFont, String subtitleFont) {
        return new VideoStylePresetResponse(
                "preset-id", "news", titleFont, subtitleFont,
                titleStyle, subtitleStyle, null, null
        );
    }

    private VideoFont font(String postScriptName) {
        return new VideoFont(
                postScriptName, postScriptName, postScriptName, postScriptName,
                postScriptName + ".ttf", tempDirectory.resolve(postScriptName + ".ttf")
        );
    }

    private void mockRendering(int count, VideoFont titleFont, VideoFont subtitleFont)
            throws Exception {
        List<VideoHighlightSegment> segments = count == 1
                ? List.of(new VideoHighlightSegment(0, 30_000, "first"))
                : List.of(
                        new VideoHighlightSegment(0, 30_000, "first"),
                        new VideoHighlightSegment(40_000, 70_000, "second")
                );
        when(highlights.selectCandidates(file.getId())).thenReturn(segments);
        when(highlights.selectFromCandidates(
                eq(file.getId()), eq(30_000L), anyList(), anyList()
        )).thenAnswer(invocation -> {
            List<VideoHighlightSegment> selected = invocation.getArgument(3);
            return segments.get(selected.size());
        });
        when(titles.generate(any(VideoHighlightSegment.class))).thenReturn("title");

        for (VideoHighlightSegment segment : segments) {
            Path ass = Files.writeString(
                    tempDirectory.resolve("source-" + segment.startMillis() + ".ass"),
                    VideoAssStyleServiceTest.DEFAULT_ASS
            );
            when(subtitles.prepare(
                    file.getId(), videoPath, segment.startMillis(), segment.endMillis()
            )).thenReturn(new VideoShortsSubtitleGenerator.PreparedShorts(
                    segment.startMillis(), segment.endMillis(), ass
            ));
        }
        when(clips.generate(
                eq(videoPath), any(VideoHighlightSegment.class), any(Path.class),
                eq("source.mp4"), eq("title"), isNull(),
                eq(titleFont == null ? null : titleFont.id()), eq(subtitleFont), eq(titleStyle)
        )).thenAnswer(invocation -> {
            VideoHighlightSegment segment = invocation.getArgument(1);
            return tempDirectory.resolve("output-" + segment.startMillis() + ".mp4");
        });
    }
}

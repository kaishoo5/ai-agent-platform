package com.agent.aiagent.domain.video.service;

import com.agent.aiagent.domain.file.entity.ChatFile;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.video.entity.VideoEditVersion;
import com.agent.aiagent.domain.video.model.VideoHighlightSegment;
import com.agent.aiagent.domain.video.model.VideoSubtitleStyle;
import com.agent.aiagent.domain.video.model.VideoTitleStyle;
import com.agent.aiagent.domain.video.repository.VideoEditProjectRepository;
import com.agent.aiagent.domain.video.repository.VideoEditVersionRepository;
import com.agent.aiagent.settings.service.VideoSettingsService;
import com.agent.aiagent.settings.service.VideoStylePresetService;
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
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class VideoShortsGeneratorTest {

    @TempDir
    Path tempDirectory;

    @Test
    void 신규_쇼츠_렌더링과_최초_버전에_저장된_기본_제목_스타일을_적용한다() {
        ChatFileRepository chatFileRepository = mock(ChatFileRepository.class);
        VideoShortsHighlightSelector highlightSelector = mock(VideoShortsHighlightSelector.class);
        VideoShortsSubtitleGenerator subtitleGenerator = mock(VideoShortsSubtitleGenerator.class);
        VideoShortsClipGenerator clipGenerator = mock(VideoShortsClipGenerator.class);
        VideoShortsTitleGenerator titleGenerator = mock(VideoShortsTitleGenerator.class);
        VideoEditProjectRepository projectRepository = mock(VideoEditProjectRepository.class);
        VideoEditVersionRepository versionRepository = mock(VideoEditVersionRepository.class);
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        VideoSettingsService videoSettingsService = mock(VideoSettingsService.class);

        VideoStylePresetService presetService = mock(VideoStylePresetService.class);
        ObjectMapper objectMapper = new ObjectMapper();

        VideoShortsGenerator generator = new VideoShortsGenerator(
                chatFileRepository,
                highlightSelector,
                subtitleGenerator,
                clipGenerator,
                titleGenerator,
                projectRepository,
                versionRepository,
                new TransactionTemplate(transactionManager),
                mock(VideoFontService.class),
                mock(VideoAssStyleService.class),
                videoSettingsService,
                presetService,
                objectMapper
        );

        Path videoPath = tempDirectory.resolve("source.mp4");
        Path firstOutput = tempDirectory.resolve("shorts-1.mp4");
        Path secondOutput = tempDirectory.resolve("shorts-2.mp4");

        ChatFile file = new ChatFile(
                "room",
                "source.mp4",
                "source.mp4",
                videoPath.toString(),
                "video/mp4",
                "mp4",
                100L
        );

        VideoHighlightSegment firstSegment =
                new VideoHighlightSegment(0, 30_000, "first");
        VideoHighlightSegment secondSegment =
                new VideoHighlightSegment(40_000, 70_000, "second");

        VideoTitleStyle savedStyle = new VideoTitleStyle(
                80,
                "#F1E2D3",
                "#123456",
                6.5,
                0.7,
                140,
                "#ABCDEF",
                0.4
        );

        when(chatFileRepository.findById(file.getId()))
                .thenReturn(Optional.of(file));
        when(videoSettingsService.getTitleStyle())
                .thenReturn(savedStyle, VideoTitleStyle.defaults());
        when(highlightSelector.selectCandidates(file.getId()))
                .thenReturn(List.of(firstSegment, secondSegment));
        when(highlightSelector.selectFromCandidates(
                eq(file.getId()), eq(30_000L), anyList(), anyList()
        )).thenReturn(firstSegment, secondSegment);
        when(titleGenerator.generate(any(VideoHighlightSegment.class)))
                .thenReturn("shorts title");
        when(subtitleGenerator.prepare(file.getId(), videoPath, 0L, 30_000L))
                .thenReturn(new VideoShortsSubtitleGenerator.PreparedShorts(0, 30_000, null));
        when(subtitleGenerator.prepare(file.getId(), videoPath, 40_000L, 70_000L))
                .thenReturn(new VideoShortsSubtitleGenerator.PreparedShorts(40_000, 70_000, null));
        when(clipGenerator.generate(
                eq(videoPath),
                any(VideoHighlightSegment.class),
                isNull(),
                eq("source.mp4"),
                eq("shorts title"),
                isNull(),
                isNull(),
                isNull(),
                eq(savedStyle)
        )).thenReturn(firstOutput, secondOutput);
        when(transactionManager.getTransaction(any()))
                .thenAnswer(invocation -> new SimpleTransactionStatus());
        when(projectRepository.saveAndFlush(any()))
                .thenAnswer(invocation -> invocation.getArgument(0));

        assertThat(generator.generate(file.getId(), 30_000, 2))
                .containsExactly(firstOutput, secondOutput);

        verify(videoSettingsService, times(1)).getTitleStyle();
        verifyNoInteractions(presetService);
        verify(clipGenerator, times(2)).generate(
                eq(videoPath),
                any(VideoHighlightSegment.class),
                isNull(),
                eq("source.mp4"),
                eq("shorts title"),
                isNull(),
                isNull(),
                isNull(),
                eq(savedStyle)
        );

        ArgumentCaptor<VideoEditVersion> captor =
                ArgumentCaptor.forClass(VideoEditVersion.class);
        verify(versionRepository, times(2)).saveAndFlush(captor.capture());

        for (VideoEditVersion version : captor.getAllValues()) {
            assertThat(version.getVersionNumber()).isEqualTo(1);
            assertThat(objectMapper.readValue(
                    version.getTitleStyle(),
                    VideoTitleStyle.class
            )).isEqualTo(savedStyle);
        }
    }

    @Test
    void 신규_쇼츠에_자막_기본_스타일을_적용하고_렌더링한_ASS를_버전에_보관한다() throws Exception {

        ChatFileRepository chatFileRepository = mock(ChatFileRepository.class);
        VideoShortsHighlightSelector highlightSelector = mock(VideoShortsHighlightSelector.class);
        VideoShortsSubtitleGenerator subtitleGenerator = mock(VideoShortsSubtitleGenerator.class);
        VideoShortsClipGenerator clipGenerator = mock(VideoShortsClipGenerator.class);
        VideoShortsTitleGenerator titleGenerator = mock(VideoShortsTitleGenerator.class);
        VideoEditProjectRepository projectRepository = mock(VideoEditProjectRepository.class);
        VideoEditVersionRepository versionRepository = mock(VideoEditVersionRepository.class);
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        VideoSettingsService videoSettingsService = mock(VideoSettingsService.class);

        VideoShortsGenerator generator = new VideoShortsGenerator(
                chatFileRepository,
                highlightSelector,
                subtitleGenerator,
                clipGenerator,
                titleGenerator,
                projectRepository,
                versionRepository,
                new TransactionTemplate(transactionManager),
                mock(VideoFontService.class),
                new VideoAssStyleService(),
                videoSettingsService,
                mock(VideoStylePresetService.class),
                new ObjectMapper()
        );

        Path videoPath = tempDirectory.resolve("source.mp4");
        Path generatedAss = Files.writeString(
                tempDirectory.resolve("source.ass"),
                VideoAssStyleServiceTest.DEFAULT_ASS
        );
        Path output = tempDirectory.resolve("shorts.mp4");

        ChatFile file = new ChatFile(
                "room",
                "source.mp4",
                "source.mp4",
                videoPath.toString(),
                "video/mp4",
                "mp4",
                100L
        );

        VideoHighlightSegment segment =
                new VideoHighlightSegment(0, 30_000, "segment");

        VideoSubtitleStyle subtitleStyle = VideoAssStyleServiceTest.CUSTOM_STYLE;

        when(chatFileRepository.findById(file.getId())).thenReturn(Optional.of(file));
        when(videoSettingsService.getTitleStyle()).thenReturn(VideoTitleStyle.defaults());
        when(videoSettingsService.getSubtitleStyle()).thenReturn(subtitleStyle);
        when(highlightSelector.selectCandidates(file.getId())).thenReturn(List.of(segment));
        when(highlightSelector.selectFromCandidates(
                eq(file.getId()), eq(30_000L), anyList(), anyList()
        )).thenReturn(segment);
        when(titleGenerator.generate(any(VideoHighlightSegment.class))).thenReturn("title");
        when(subtitleGenerator.prepare(file.getId(), videoPath, 0L, 30_000L))
                .thenReturn(new VideoShortsSubtitleGenerator.PreparedShorts(0, 30_000, generatedAss));
        when(transactionManager.getTransaction(any()))
                .thenAnswer(invocation -> new SimpleTransactionStatus());
        when(projectRepository.saveAndFlush(any()))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AtomicReference<String> renderedAss = new AtomicReference<>();
        AtomicReference<Path> renderedPath = new AtomicReference<>();

        when(clipGenerator.generate(
                eq(videoPath), any(VideoHighlightSegment.class), any(Path.class),
                eq("source.mp4"), eq("title"), isNull(), isNull(), isNull(),
                eq(VideoTitleStyle.defaults())
        )).thenAnswer(invocation -> {
            Path path = invocation.getArgument(2);
            renderedPath.set(path);
            renderedAss.set(Files.readString(path));
            return output;
        });

        assertThat(generator.generate(file.getId(), 30_000L, 1)).containsExactly(output);

        verify(videoSettingsService).getSubtitleStyle();

        ArgumentCaptor<VideoEditVersion> captor =
                ArgumentCaptor.forClass(VideoEditVersion.class);
        verify(versionRepository).saveAndFlush(captor.capture());

        Path archivedAss = Path.of(captor.getValue().getSubtitlePath());

        assertThat(renderedAss.get()).contains(
                "Style: Shorts,Malgun Gothic,100,&H00332211,&H00332211,&H80665544,&HBF998877,-1,0,0,0,100,100,0,0,4,3.5,4,2,85,85,620,1"
        );
        assertThat(Files.readString(archivedAss)).isEqualTo(renderedAss.get());
        assertThat(archivedAss).isNotEqualTo(renderedPath.get());
        assertThat(renderedPath.get()).doesNotExist();
        verify(subtitleGenerator).cleanup(generatedAss);
    }

}

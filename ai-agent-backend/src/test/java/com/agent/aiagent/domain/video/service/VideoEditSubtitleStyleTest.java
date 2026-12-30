package com.agent.aiagent.domain.video.service;

import com.agent.aiagent.domain.file.entity.ChatFile;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.video.entity.VideoEditProject;
import com.agent.aiagent.domain.video.entity.VideoEditVersion;
import com.agent.aiagent.domain.video.model.VideoHighlightSegment;
import com.agent.aiagent.domain.video.model.VideoTitleStyle;
import com.agent.aiagent.domain.video.repository.VideoEditProjectRepository;
import com.agent.aiagent.domain.video.repository.VideoEditVersionRepository;
import com.agent.aiagent.settings.service.VideoSettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class VideoEditSubtitleStyleTest {

    @TempDir
    Path tempDirectory;

    private VideoEditProjectRepository projectRepository;
    private VideoEditVersionRepository versionRepository;
    private ChatFileRepository chatFileRepository;
    private VideoShortsSubtitleGenerator subtitleGenerator;
    private VideoShortsClipGenerator clipGenerator;
    private VideoAssStyleService assStyleService;
    private VideoSettingsService videoSettingsService;

    private VideoEditService service;
    private VideoEditProject project;
    private Path sourcePath;
    private Path previousSubtitle;
    private Path previousVideo;

    @BeforeEach
    void setUp() throws IOException {
        projectRepository = mock(VideoEditProjectRepository.class);
        versionRepository = mock(VideoEditVersionRepository.class);
        chatFileRepository = mock(ChatFileRepository.class);
        subtitleGenerator = mock(VideoShortsSubtitleGenerator.class);
        clipGenerator = mock(VideoShortsClipGenerator.class);
        assStyleService = mock(VideoAssStyleService.class);
        videoSettingsService = mock(VideoSettingsService.class);
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);

        when(transactionManager.getTransaction(any()))
                .thenReturn(new SimpleTransactionStatus());
        when(versionRepository.saveAndFlush(any(VideoEditVersion.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service = new VideoEditService(
                projectRepository,
                versionRepository,
                chatFileRepository,
                subtitleGenerator,
                clipGenerator,
                mock(VideoAssTrimService.class),
                assStyleService,
                mock(VideoAssTextService.class),
                mock(VideoAssTimingService.class),
                mock(VideoAssSelectiveEditService.class),
                new TransactionTemplate(transactionManager),
                mock(VideoFontService.class),
                videoSettingsService,
                new ObjectMapper()
        );

        sourcePath = Files.createFile(tempDirectory.resolve("source.mp4"));
        previousVideo = Files.createFile(tempDirectory.resolve("previous.mp4"));
        previousSubtitle = Files.writeString(
                tempDirectory.resolve("previous.ass"),
                "previous version style"
        );

        ChatFile source = new ChatFile(
                "room", "source.mp4", "source.mp4", sourcePath.toString(),
                "video/mp4", "mp4", 100L
        );

        project = new VideoEditProject("room", source.getId());

        when(projectRepository.findById(project.getId())).thenReturn(Optional.of(project));
        when(chatFileRepository.findById(source.getId())).thenReturn(Optional.of(source));
        when(versionRepository.findFirstByProjectIdOrderByVersionNumberDesc(project.getId()))
                .thenReturn(Optional.of(version(
                        2, previousVideo, previousSubtitle, 10_000L, 20_000L
                )));
    }

    @Test
    void 재생성한_자막에_현재_버전_스타일을_보존한다() throws IOException {
        Path generated = Files.writeString(tempDirectory.resolve("generated.ass"), "new events");
        Path inherited = Files.writeString(tempDirectory.resolve("inherited.ass"), "styled new events");
        Path output = Files.createFile(tempDirectory.resolve("edited.mp4"));

        when(versionRepository.findAllByProjectIdOrderByVersionNumberDesc(project.getId()))
                .thenReturn(List.of());
        when(subtitleGenerator.generate(project.getSourceFileId(), sourcePath, 0L, 30_000L))
                .thenReturn(generated);
        when(assStyleService.inheritVersionStyle(generated, previousSubtitle))
                .thenReturn(inherited);
        mockRender(inherited, output);

        VideoEditVersion saved = service.trim(project.getId(), 0L, 30_000L);

        assertThat(saved.getVersionNumber()).isEqualTo(3);
        assertThat(Files.readString(Path.of(saved.getSubtitlePath())))
                .isEqualTo("styled new events");
        assertThat(Files.readString(previousSubtitle)).isEqualTo("previous version style");
        verify(assStyleService).inheritVersionStyle(generated, previousSubtitle);
        verify(subtitleGenerator).cleanup(generated);
        verify(subtitleGenerator).cleanup(inherited);
        verify(subtitleGenerator, never()).cleanup(previousSubtitle);
        verifyNoInteractions(videoSettingsService);
    }

    @Test
    void 다른_구간_이전_버전의_ASS를_재사용해도_보관된_파일은_수정하지_않는다() throws IOException {
        Path candidate = Files.writeString(tempDirectory.resolve("candidate.ass"), "candidate events");
        Path inherited = Files.writeString(tempDirectory.resolve("inherited.ass"), "styled candidate events");
        Path output = Files.createFile(tempDirectory.resolve("edited.mp4"));

        when(versionRepository.findAllByProjectIdOrderByVersionNumberDesc(project.getId()))
                .thenReturn(List.of(version(1, previousVideo, candidate, 0L, 30_000L)));
        when(assStyleService.inheritVersionStyle(candidate, previousSubtitle))
                .thenReturn(inherited);
        mockRender(inherited, output);

        VideoEditVersion saved = service.trim(project.getId(), 0L, 30_000L);

        assertThat(Files.readString(Path.of(saved.getSubtitlePath())))
                .isEqualTo("styled candidate events");
        assertThat(Files.readString(candidate)).isEqualTo("candidate events");
        assertThat(Files.readString(previousSubtitle)).isEqualTo("previous version style");
        verify(subtitleGenerator).cleanup(inherited);
        verify(subtitleGenerator, never()).cleanup(candidate);
        verify(subtitleGenerator, never()).cleanup(previousSubtitle);
        verify(subtitleGenerator, never()).generate(anyString(), any(Path.class), anyLong(), anyLong());
        verifyNoInteractions(videoSettingsService);
    }

    @Test
    void 버전_복원은_당시_보관된_ASS를_그대로_사용한다() throws IOException {
        Path historicalSubtitle =
                Files.writeString(tempDirectory.resolve("historic.ass"), "historic style");
        Path historicalVideo = Files.createFile(tempDirectory.resolve("historic.mp4"));

        when(versionRepository.findByProjectIdAndVersionNumber(project.getId(), 1))
                .thenReturn(Optional.of(version(1, historicalVideo, historicalSubtitle, 0L, 30_000L)));

        VideoEditVersion restored = service.restoreVersion(project.getId(), 1);

        assertThat(restored.getVersionNumber()).isEqualTo(3);
        assertThat(restored.getSubtitlePath()).isEqualTo(historicalSubtitle.toString());
        assertThat(Files.readString(historicalSubtitle)).isEqualTo("historic style");
        verifyNoInteractions(assStyleService, subtitleGenerator, clipGenerator, videoSettingsService);
    }

    private VideoEditVersion version(
            int number,
            Path output,
            Path subtitle,
            long startMillis,
            long endMillis
    ) {
        return new VideoEditVersion(
                project.getId(), number, output.toString(),
                startMillis, endMillis, "title", subtitle.toString(), null, null, null
        );
    }

    private void mockRender(Path subtitle, Path output) {
        when(clipGenerator.generate(
                eq(sourcePath), any(VideoHighlightSegment.class), eq(subtitle),
                eq("source.mp4"), eq("title"), isNull(), isNull(), isNull(),
                eq(VideoTitleStyle.defaults())
        )).thenReturn(output);
    }
}

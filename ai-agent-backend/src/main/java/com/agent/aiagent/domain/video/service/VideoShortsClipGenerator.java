package com.agent.aiagent.domain.video.service;

import com.agent.aiagent.domain.video.model.VideoFont;
import com.agent.aiagent.domain.video.model.VideoHighlightSegment;
import com.agent.aiagent.domain.video.model.VideoGifOverlay;
import com.agent.aiagent.domain.video.model.VideoTitleStyle;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class VideoShortsClipGenerator {

    private final VideoShortsTitleRenderer videoShortsTitleRenderer;

    public Path generate(
            Path videoPath,
            VideoHighlightSegment segment,
            Path subtitlePath,
            String originalFileName
    ) {
        return generate(
                videoPath,
                segment,
                subtitlePath,
                originalFileName,
                null
        );
    }

    public Path generate(
            Path videoPath,
            VideoHighlightSegment segment,
            Path subtitlePath,
            String originalFileName,
            String title
    ) {
        return generate(videoPath, segment, subtitlePath, originalFileName, title, null);
    }

    public Path generate(
            Path videoPath,
            VideoHighlightSegment segment,
            Path subtitlePath,
            String originalFileName,
            String title,
            VideoGifOverlay gifOverlay
    ) {
        return generate(
                videoPath,
                segment,
                subtitlePath,
                originalFileName,
                title,
                gifOverlay,
                null,
                null
        );
    }

    public Path generate(
            Path videoPath,
            VideoHighlightSegment segment,
            Path subtitlePath,
            String originalFileName,
            String title,
            VideoGifOverlay gifOverlay,
            String titleFont,
            VideoFont subtitleFont
    ) {
        return generate(
                videoPath,
                segment,
                subtitlePath,
                originalFileName,
                title,
                gifOverlay,
                titleFont,
                subtitleFont,
                VideoTitleStyle.defaults()
        );
    }

    public Path generate(
            Path videoPath,
            VideoHighlightSegment segment,
            Path subtitlePath,
            String originalFileName,
            String title,
            VideoGifOverlay gifOverlay,
            String titleFont,
            VideoFont subtitleFont,
            VideoTitleStyle titleStyle
    ) {
        validate(videoPath, segment);

        VideoTitleStyle resolvedTitleStyle =
                titleStyle == null
                        ? VideoTitleStyle.defaults()
                        : titleStyle;

        Path normalizedVideoPath = videoPath.toAbsolutePath().normalize();
        Path normalizedSubtitlePath = normalizeSubtitlePath(subtitlePath);
        Path outputPath = createOutputPath(normalizedVideoPath, originalFileName);

        double startSeconds = segment.startMillis() / 1000.0;
        double durationSeconds =
                (segment.endMillis() - segment.startMillis()) / 1000.0;

        Path titleImagePath = null;
        Path subtitleFontDirectory = null;
        Path subtitleFontFile = null;

        try {

            if (subtitleFont != null && normalizedSubtitlePath != null) {

                subtitleFontDirectory = Files.createTempDirectory(
                        normalizedVideoPath.getParent(),
                        "shorts_fonts_"
                );

                subtitleFontFile = subtitleFontDirectory.resolve(
                        subtitleFont.path().getFileName()
                );

                Files.copy(
                        subtitleFont.path(),
                        subtitleFontFile
                );

                log.info(
                        "쇼츠 자막 폰트 준비 완료. font={}, path={}",
                        subtitleFont.fullName(),
                        subtitleFontFile
                );
            }

            if (title != null && !title.isBlank()) {
                titleImagePath = videoShortsTitleRenderer.render(
                        title,
                        normalizedVideoPath.getParent(),
                        titleFont,
                        resolvedTitleStyle
                );

                log.info(
                        "쇼츠 제목 오버레이 설정 완료. positionY={}, style={}",
                        resolvedTitleStyle.positionY(),
                        resolvedTitleStyle
                );
            }

            List<String> command = new ArrayList<>();
            command.add("ffmpeg");
            command.add("-y");
            command.add("-ss");
            command.add(String.valueOf(startSeconds));
            command.add("-i");
            command.add(normalizedVideoPath.toString());

            int nextInputIndex = 1;
            int titleInputIndex = -1;
            int gifInputIndex = -1;

            if (titleImagePath != null) {
                titleInputIndex = nextInputIndex++;
                command.add("-loop");
                command.add("1");
                command.add("-i");
                command.add(titleImagePath.toString());
            }

            if (gifOverlay != null && gifOverlay.startSeconds() < durationSeconds) {
                gifInputIndex = nextInputIndex++;
                if (gifOverlay.loop()) {
                    command.add("-stream_loop");
                    command.add("-1");
                }
                command.add("-ignore_loop");
                command.add("1");
                command.add("-i");
                command.add(gifOverlay.gifPath().toString());
            }

            if (titleInputIndex < 0 && gifInputIndex < 0) {

                command.add("-vf");

                command.add(
                        createVideoFilter(
                                normalizedSubtitlePath,
                                subtitleFontDirectory
                        )
                );

            } else {

                command.add("-filter_complex");

                command.add(
                        createOverlayFilter(
                                normalizedSubtitlePath,
                                titleInputIndex,
                                gifInputIndex,
                                gifOverlay,
                                subtitleFontDirectory,
                                resolvedTitleStyle.positionY()
                        )
                );

                command.add("-map");
                command.add("[v]");
                command.add("-map");
                command.add("0:a?");
            }

            // 입력 파일이 모두 지정된 뒤 출력 구간 길이를 제한한다.
            command.add("-t");
            command.add(String.valueOf(durationSeconds));
            command.add("-c:v");
            command.add("libx264");
            command.add("-preset");
            command.add("veryfast");
            command.add("-c:a");
            command.add("aac");
            command.add("-movflags");
            command.add("+faststart");
            command.add(outputPath.toString());

            log.info(
                    "쇼츠 영상 생성 시작. videoPath={}, originalFileName={}, "
                            + "startMillis={}, endMillis={}, durationMillis={}, "
                            + "subtitlePath={}, title={}, titleImagePath={}, outputPath={}",
                    normalizedVideoPath,
                    originalFileName,
                    segment.startMillis(),
                    segment.endMillis(),
                    segment.endMillis() - segment.startMillis(),
                    normalizedSubtitlePath,
                    title,
                    titleImagePath,
                    outputPath
            );

            log.info("쇼츠 FFmpeg 명령어: {}", command);
            executeCommand(command);

            if (!Files.exists(outputPath)) {
                throw new IllegalStateException(
                        "FFmpeg 실행은 완료됐지만 쇼츠 영상이 생성되지 않았습니다."
                );
            }

            log.info(
                    "쇼츠 영상 생성 완료. outputPath={}, size={}, subtitles={}, titleOverlay={}",
                    outputPath,
                    Files.size(outputPath),
                    normalizedSubtitlePath != null,
                    titleImagePath != null
            );

            return outputPath;
        } catch (IOException exception) {
            deleteIfExists(outputPath);
            throw new IllegalStateException(
                    "쇼츠 영상 생성 중 파일 처리 오류가 발생했습니다.",
                    exception
            );
        } catch (RuntimeException exception) {
            deleteIfExists(outputPath);
            throw exception;
        } finally {
            deleteIfExists(titleImagePath);
            deleteIfExists(subtitleFontFile);
            deleteIfExists(subtitleFontDirectory);
        }
    }

    private String createOverlayFilter(
            Path subtitlePath,
            int titleInputIndex,
            int gifInputIndex,
            VideoGifOverlay gifOverlay,
            Path subtitleFontDirectory,
            int titlePositionY
    ) {
        StringBuilder filter = new StringBuilder("[0:v]")
                .append(
                        createVideoFilter(
                                subtitlePath,
                                subtitleFontDirectory
                        )
                )
                .append("[base];");

        String currentLabel = "base";

        if (titleInputIndex >= 0) {

            filter.append("[").append(currentLabel).append("][")
                    .append(titleInputIndex).append(":v]")
                    .append("overlay=(W-w)/2:")
                    .append(titlePositionY)
                    .append(":shortest=1[withTitle];");

            currentLabel = "withTitle";
        }

        if (gifInputIndex >= 0 && gifOverlay != null) {

            filter.append("[").append(gifInputIndex).append(":v]")
                    .append("format=rgba,scale=")
                    .append(gifOverlay.width())
                    .append(":-1,setpts=PTS-STARTPTS+")
                    .append(gifOverlay.startSeconds())
                    .append("/TB[gif];");

            filter.append("[").append(currentLabel).append("][gif]")
                    .append("overlay=x=").append(gifOverlay.x())
                    .append(":y=").append(gifOverlay.y())
                    .append(":shortest=0:eof_action=pass:repeatlast=0")
                    .append(":enable='gte(t,")
                    .append(gifOverlay.startSeconds())
                    .append(")*lt(t,")
                    .append(gifOverlay.endSeconds())
                    .append(")'[withGif];");

            currentLabel = "withGif";
        }

        return filter.append("[")
                .append(currentLabel)
                .append("]format=yuv420p[v]")
                .toString();
    }

    private String createVideoFilter(
            Path subtitlePath,
            Path subtitleFontDirectory
    ) {
        StringBuilder filter =
                new StringBuilder(
                        "scale=1080:1920:force_original_aspect_ratio=increase,"
                                + "crop=1080:1920"
                );

        if (subtitlePath == null) {
            return filter.toString();
        }

        filter.append(",subtitles='")
                .append(
                        escapeSubtitlePath(subtitlePath)
                )
                .append("'");

        if (subtitleFontDirectory != null) {

            filter.append(":fontsdir='")
                    .append(
                            escapeSubtitlePath(subtitleFontDirectory)
                    )
                    .append("'");
        }

        return filter.toString();
    }

    private String escapeSubtitlePath(
            Path subtitlePath
    ) {
        String path =
                subtitlePath
                        .toAbsolutePath()
                        .normalize()
                        .toString()
                        .replace(
                                "\\",
                                "/"
                        );

        path =
                path.replace(
                        ":",
                        "\\:"
                );

        path =
                path.replace(
                        "'",
                        "\\'"
                );

        return path;
    }

    private Path normalizeSubtitlePath(
            Path subtitlePath
    ) {
        if (subtitlePath == null) {
            return null;
        }

        Path normalizedPath =
                subtitlePath
                        .toAbsolutePath()
                        .normalize();

        if (!Files.exists(normalizedPath)) {
            throw new IllegalArgumentException(
                    "쇼츠 자막 파일을 찾을 수 없습니다: "
                            + normalizedPath
            );
        }

        if (!Files.isRegularFile(normalizedPath)) {
            throw new IllegalArgumentException(
                    "유효한 쇼츠 자막 파일이 아닙니다: "
                            + normalizedPath
            );
        }

        return normalizedPath;
    }

    private void executeCommand(
            List<String> command
    ) {
        ProcessBuilder processBuilder =
                new ProcessBuilder(
                        command
                );

        processBuilder.redirectErrorStream(
                true
        );

        try {
            Process process =
                    processBuilder.start();

            String output =
                    readProcessOutput(
                            process
                    );

            int exitCode = process.waitFor();

            output.lines()
                    .filter(line ->
                            line.contains("fontselect:")
                                    || line.contains("Loading font file")
                                    || line.contains("Using font provider")
                    )
                    .distinct()
                    .forEach(line ->
                            log.info("FFmpeg 자막 폰트: {}", line)
                    );

            if (exitCode != 0) {
                throw new IllegalStateException(
                        "FFmpeg 쇼츠 영상 생성에 실패했습니다."
                                + System.lineSeparator()
                                + output
                );
            }
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "FFmpeg 실행 중 오류가 발생했습니다.",
                    exception
            );
        } catch (InterruptedException exception) {
            Thread.currentThread()
                    .interrupt();

            throw new IllegalStateException(
                    "FFmpeg 실행이 중단되었습니다.",
                    exception
            );
        }
    }

    private Path createOutputPath(
            Path videoPath,
            String originalFileName
    ) {
        String fileName =
                originalFileName;

        if (
                fileName == null
                        || fileName.isBlank()
        ) {
            fileName =
                    videoPath
                            .getFileName()
                            .toString();
        }

        int extensionIndex =
                fileName.lastIndexOf(
                        "."
                );

        String baseName =
                extensionIndex > 0
                        ? fileName.substring(
                        0,
                        extensionIndex
                )
                        : fileName;

        String uniqueId =
                java.util.UUID
                        .randomUUID()
                        .toString()
                        .substring(
                                0,
                                8
                        );

        return videoPath
                .getParent()
                .resolve(
                        baseName
                                + "_shorts_"
                                + uniqueId
                                + ".mp4"
                )
                .normalize();
    }

    private String readProcessOutput(
            Process process
    ) throws IOException {
        StringBuilder builder =
                new StringBuilder();

        try (
                BufferedReader reader =
                        new BufferedReader(
                                new InputStreamReader(
                                        process.getInputStream(),
                                        StandardCharsets.UTF_8
                                )
                        )
        ) {
            String line;

            while (
                    (
                            line =
                                    reader.readLine()
                    ) != null
            ) {
                builder
                        .append(
                                line
                        )
                        .append(
                                System.lineSeparator()
                        );
            }
        }

        return builder.toString();
    }

    private void validate(
            Path videoPath,
            VideoHighlightSegment segment
    ) {
        if (videoPath == null) {
            throw new IllegalArgumentException(
                    "영상 파일 경로가 없습니다."
            );
        }

        Path normalizedPath =
                videoPath
                        .toAbsolutePath()
                        .normalize();

        if (!Files.exists(normalizedPath)) {
            throw new IllegalArgumentException(
                    "영상 파일을 찾을 수 없습니다: "
                            + normalizedPath
            );
        }

        if (!Files.isRegularFile(normalizedPath)) {
            throw new IllegalArgumentException(
                    "유효한 영상 파일이 아닙니다: "
                            + normalizedPath
            );
        }

        if (segment == null) {
            throw new IllegalArgumentException(
                    "쇼츠 구간이 없습니다."
            );
        }

        if (
                segment.startMillis() < 0
                        || segment.endMillis()
                        <= segment.startMillis()
        ) {
            throw new IllegalArgumentException(
                    "유효하지 않은 쇼츠 구간입니다."
            );
        }
    }

    private void deleteIfExists(
            Path path
    ) {
        if (path == null) {
            return;
        }

        try {
            Files.deleteIfExists(
                    path
            );
        } catch (IOException exception) {
            log.warn(
                    "쇼츠 결과 파일 삭제 실패. path={}",
                    path,
                    exception
            );
        }
    }
}
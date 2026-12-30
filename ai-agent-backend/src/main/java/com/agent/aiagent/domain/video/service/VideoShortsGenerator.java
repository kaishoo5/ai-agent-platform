package com.agent.aiagent.domain.video.service;

import com.agent.aiagent.domain.file.entity.ChatFile;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.video.entity.VideoEditProject;
import com.agent.aiagent.domain.video.entity.VideoEditVersion;
import com.agent.aiagent.domain.video.model.VideoTitleStyle;
import com.agent.aiagent.domain.video.model.VideoSubtitleStyle;
import com.agent.aiagent.domain.video.repository.VideoEditProjectRepository;
import com.agent.aiagent.domain.video.repository.VideoEditVersionRepository;
import com.agent.aiagent.domain.video.model.VideoHighlightSegment;
import com.agent.aiagent.domain.video.model.VideoGifOverlay;
import com.agent.aiagent.domain.video.model.VideoFont;
import com.agent.aiagent.settings.dto.VideoStylePresetResponse;
import com.agent.aiagent.settings.service.VideoSettingsService;
import com.agent.aiagent.settings.service.VideoStylePresetService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.nio.file.Files;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class VideoShortsGenerator {

    private final ChatFileRepository chatFileRepository;
    private final VideoShortsHighlightSelector videoShortsHighlightSelector;
    private final VideoShortsSubtitleGenerator videoShortsSubtitleGenerator;
    private final VideoShortsClipGenerator videoShortsClipGenerator;
    private final VideoShortsTitleGenerator videoShortsTitleGenerator;
    private final VideoEditProjectRepository videoEditProjectRepository;
    private final VideoEditVersionRepository videoEditVersionRepository;
    private final TransactionTemplate transactionTemplate;

    private final VideoFontService videoFontService;
    private final VideoAssStyleService videoAssStyleService;
    private final VideoSettingsService videoSettingsService;
    private final VideoStylePresetService videoStylePresetService;

    private final ObjectMapper objectMapper;

    private Path archiveSubtitle(
            Path subtitlePath,
            Path outputPath
    ) {
        if (subtitlePath == null || !Files.isRegularFile(subtitlePath)) {
            return null;
        }

        String outputName = outputPath.getFileName().toString();

        int dot = outputName.lastIndexOf('.');

        String baseName = dot > 0
                ? outputName.substring(0, dot)
                : outputName;

        Path archived = outputPath
                .resolveSibling(baseName + ".ass")
                .toAbsolutePath()
                .normalize();

        try {

            Files.copy(subtitlePath, archived);

            return archived;

        } catch (IOException exception) {

            throw new IllegalStateException(
                    "쇼츠 ASS 자막 보존에 실패했습니다: " + archived,
                    exception
            );
        }
    }

    public Path generate(
            String fileId,
            long targetDurationMillis
    ) {
        List<Path> outputPaths =
                generate(
                        fileId,
                        targetDurationMillis,
                        1
                );

        return outputPaths.get(0);
    }

    public List<Path> generate(
            String fileId,
            long targetDurationMillis,
            int count
    ) {
        return generate(
                fileId,
                targetDurationMillis,
                count,
                null
        );
    }

    public List<Path> generate(
            String fileId,
            long targetDurationMillis,
            int count,
            String title
    ) {
        return generate(
                fileId,
                targetDurationMillis,
                count,
                title,
                null,
                200,
                "TOP_RIGHT",
                0,
                targetDurationMillis / 1000.0,
                true
        );
    }

    public List<Path> generate(
            String fileId,
            long targetDurationMillis,
            int count,
            String title,
            String gifFileId,
            int gifWidth,
            String gifPosition,
            double gifStartSeconds,
            double gifEndSeconds,
            boolean gifLoop
    ) {
        return generate(
                fileId,
                targetDurationMillis,
                count,
                title,
                gifFileId,
                gifWidth,
                gifPosition,
                gifStartSeconds,
                gifEndSeconds,
                gifLoop,
                null,
                null
        );
    }

    public List<Path> generate(
            String fileId,
            long targetDurationMillis,
            int count,
            String title,
            String gifFileId,
            int gifWidth,
            String gifPosition,
            double gifStartSeconds,
            double gifEndSeconds,
            boolean gifLoop,
            String titleFont,
            String subtitleFont
    ) {
        return generate(
                fileId,
                targetDurationMillis,
                count,
                title,
                gifFileId,
                gifWidth,
                gifPosition,
                gifStartSeconds,
                gifEndSeconds,
                gifLoop,
                titleFont,
                subtitleFont,
                null
        );
    }

    public List<Path> generate(
            String fileId,
            long targetDurationMillis,
            int count,
            String title,
            String gifFileId,
            int gifWidth,
            String gifPosition,
            double gifStartSeconds,
            double gifEndSeconds,
            boolean gifLoop,
            String titleFont,
            String subtitleFont,
            String presetName
    ) {
        return generateWithPreset(
                fileId, targetDurationMillis, count, title,
                gifFileId, gifWidth, gifPosition, gifStartSeconds, gifEndSeconds,
                gifLoop, titleFont, subtitleFont, presetName, null
        );
    }

    public List<Path> generateByPresetId(
            String fileId,
            long targetDurationMillis,
            int count,
            String title,
            String gifFileId,
            int gifWidth,
            String gifPosition,
            double gifStartSeconds,
            double gifEndSeconds,
            boolean gifLoop,
            String titleFont,
            String subtitleFont,
            String presetId
    ) {
        if (!StringUtils.hasText(presetId)) {
            throw new IllegalArgumentException("선택한 영상 스타일 프리셋 ID가 없습니다.");
        }

        return generateWithPreset(
                fileId, targetDurationMillis, count, title,
                gifFileId, gifWidth, gifPosition, gifStartSeconds, gifEndSeconds,
                gifLoop, titleFont, subtitleFont, null, presetId
        );
    }

    private List<Path> generateWithPreset(
            String fileId,
            long targetDurationMillis,
            int count,
            String title,
            String gifFileId,
            int gifWidth,
            String gifPosition,
            double gifStartSeconds,
            double gifEndSeconds,
            boolean gifLoop,
            String titleFont,
            String subtitleFont,
            String presetName,
            String presetId
    ) {
        if (!StringUtils.hasText(fileId)) {
            throw new IllegalArgumentException(
                    "fileId가 없습니다."
            );
        }

        if (targetDurationMillis <= 0) {
            throw new IllegalArgumentException(
                    "targetDurationMillis는 0보다 커야 합니다."
            );
        }

        if (count <= 0) {
            throw new IllegalArgumentException(
                    "count는 0보다 커야 합니다."
            );
        }

        ChatFile chatFile =
                chatFileRepository.findById(fileId)
                        .orElseThrow(() ->
                                new IllegalArgumentException(
                                        "영상 파일 정보를 찾을 수 없습니다. fileId="
                                                + fileId
                                )
                        );

        VideoGifOverlay gifOverlay = resolveGifOverlay(
                chatFile,
                gifFileId,
                gifWidth,
                gifPosition,
                gifStartSeconds,
                gifEndSeconds,
                gifLoop
        );

        // 생성 요청 단위로 스타일과 폰트를 확정하여 모든 쇼츠에 동일하게 적용한다.
        final VideoFont selectedTitleFont;
        final VideoFont selectedSubtitleFont;
        final VideoTitleStyle initialTitleStyle;
        final VideoSubtitleStyle initialSubtitleStyle;

        if (presetName != null || presetId != null) {

            VideoStylePresetResponse preset = presetName != null
                    ? videoStylePresetService.requireByName(presetName)
                    : videoStylePresetService.requireById(presetId);

            List<VideoFont> availableFonts = (
                    !StringUtils.hasText(titleFont)
                            && StringUtils.hasText(preset.titleFont())
                    || !StringUtils.hasText(subtitleFont)
                            && StringUtils.hasText(preset.subtitleFont())
            )
                    ? videoFontService.listFonts()
                    : List.of();

            selectedTitleFont = resolvePresetFont(
                    titleFont,
                    preset.titleFont(),
                    "제목",
                    availableFonts
            );

            selectedSubtitleFont = resolvePresetFont(
                    subtitleFont,
                    preset.subtitleFont(),
                    "자막",
                    availableFonts
            );

            initialTitleStyle = preset.titleStyle();
            initialSubtitleStyle = preset.subtitleStyle();

        } else {

            selectedTitleFont = resolveFont(
                    titleFont,
                    videoSettingsService.getTitleFont()
            );

            selectedSubtitleFont = resolveFont(
                    subtitleFont,
                    videoSettingsService.getSubtitleFont()
            );

            initialTitleStyle = videoSettingsService.getTitleStyle();
            initialSubtitleStyle = videoSettingsService.getSubtitleStyle();
        }

        final String initialTitleStyleJson =
                objectMapper.writeValueAsString(initialTitleStyle);

        log.info(
                "쇼츠 폰트 설정 완료. titleFont={}, subtitleFont={}",
                selectedTitleFont == null
                        ? "DEFAULT"
                        : selectedTitleFont.fullName(),
                selectedSubtitleFont == null
                        ? "DEFAULT"
                        : selectedSubtitleFont.fullName()
        );

        if (!StringUtils.hasText(chatFile.getStoredPath())) {
            throw new IllegalStateException(
                    "저장된 영상 파일 경로가 없습니다. fileId="
                            + fileId
            );
        }

        Path videoPath =
                Path.of(chatFile.getStoredPath())
                        .toAbsolutePath()
                        .normalize();

        log.info(
                "AI 쇼츠 영상 생성 시작. fileId={}, fileName={}, targetDurationMillis={}, count={}, videoPath={}",
                fileId,
                chatFile.getOriginalName(),
                targetDurationMillis,
                count,
                videoPath
        );

        List<VideoHighlightSegment> candidates =
                videoShortsHighlightSelector.selectCandidates(
                        fileId
                );

        log.info(
                "AI 쇼츠 전체 하이라이트 후보 조회 완료. fileId={}, candidateCount={}",
                fileId,
                candidates.size()
        );

        List<VideoHighlightSegment> selectedSegments =
                new ArrayList<>();

        List<Path> outputPaths =
                new ArrayList<>();

        for (
                int index = 0;
                index < count;
                index++
        ) {
            log.info(
                    "AI 쇼츠 개별 생성 시작. fileId={}, currentIndex={}, count={}",
                    fileId,
                    index + 1,
                    count
            );

            VideoHighlightSegment segment =
                    videoShortsHighlightSelector.selectFromCandidates(
                            fileId,
                            targetDurationMillis,
                            candidates,
                            selectedSegments
                    );

            log.info(
                    "AI 쇼츠 구간 선정 결과. fileId={}, currentIndex={}, startMillis={}, endMillis={}, durationMillis={}, reason={}",
                    fileId,
                    index + 1,
                    segment.startMillis(),
                    segment.endMillis(),
                    segment.endMillis()
                            - segment.startMillis(),
                    segment.reason()
            );

            String generatedTitle =
                    videoShortsTitleGenerator.generate(segment);

            log.info(
                    "AI 쇼츠 제목 자동 생성 완료. fileId={}, currentIndex={}, title={}",
                    fileId,
                    index + 1,
                    generatedTitle
            );

            Path subtitlePath = null;

            Path styledSubtitlePath = null;
            Path defaultStyledSubtitlePath = null;

            try {

                VideoShortsSubtitleGenerator.PreparedShorts prepared =
                        videoShortsSubtitleGenerator.prepare(
                                fileId,
                                videoPath,
                                segment.startMillis(),
                                segment.endMillis()
                        );

                subtitlePath = prepared.subtitlePath();

                VideoHighlightSegment adjustedSegment =
                        new VideoHighlightSegment(
                                prepared.startMillis(),
                                prepared.endMillis(),
                                segment.reason(),
                                segment.suggestedTitle()
                        );

                // 다음 쇼츠는 실제 편집된 시간 구간을 기준으로 중복을 피한다.
                selectedSegments.add(adjustedSegment);

                log.info(
                        "AI 쇼츠 자막 준비 완료. fileId={}, currentIndex={}, subtitlePath={}, hasSubtitle={}",
                        fileId,
                        index + 1,
                        subtitlePath,
                        subtitlePath != null
                );

                // 사용자 지정 자막 폰트 적용
                if (subtitlePath != null
                        && selectedSubtitleFont != null) {

                    styledSubtitlePath =
                            videoAssStyleService.applyFont(
                                    subtitlePath,
                                    selectedSubtitleFont
                            );

                    log.info(
                            "쇼츠 사용자 지정 자막 폰트 적용 완료. fileId={}, font={}, subtitlePath={}",
                            fileId,
                            selectedSubtitleFont.fullName(),
                            styledSubtitlePath
                    );
                }

                Path renderSubtitlePath =
                        styledSubtitlePath != null
                                ? styledSubtitlePath
                                : subtitlePath;

                if (renderSubtitlePath != null) {

                    defaultStyledSubtitlePath =
                            videoAssStyleService.applyDefaultStyle(
                                    renderSubtitlePath,
                                    initialSubtitleStyle
                            );

                    renderSubtitlePath = defaultStyledSubtitlePath;
                }

                Path outputPath =
                        videoShortsClipGenerator.generate(
                                videoPath,
                                adjustedSegment,
                                renderSubtitlePath,
                                chatFile.getOriginalName(),
                                generatedTitle,
                                gifOverlay,
                                selectedTitleFont == null
                                        ? null
                                        : selectedTitleFont.id(),
                                selectedSubtitleFont,
                                initialTitleStyle
                        );

                // 실제 렌더링에 사용한 ASS 파일을 보존한다.
                Path archivedSubtitle =
                        archiveSubtitle(
                                renderSubtitlePath,
                                outputPath
                        );

                try {

                    // 영상 생성이 성공한 후에만 편집 프로젝트와 최초 버전을 저장한다.
                    // 두 INSERT는 하나의 트랜잭션으로 처리한다.
                    VideoEditProject editProject =
                            transactionTemplate.execute(status -> {

                                VideoEditProject project =
                                        videoEditProjectRepository.saveAndFlush(
                                                new VideoEditProject(
                                                        chatFile.getRoomId(),
                                                        fileId
                                                )
                                        );

                                videoEditVersionRepository.saveAndFlush(
                                        new VideoEditVersion(
                                                project.getId(),
                                                1,
                                                outputPath.toAbsolutePath()
                                                        .normalize()
                                                        .toString(),
                                                adjustedSegment.startMillis(),
                                                adjustedSegment.endMillis(),
                                                generatedTitle,
                                                archivedSubtitle == null
                                                        ? null
                                                        : archivedSubtitle.toString(),
                                                selectedTitleFont == null
                                                        ? null
                                                        : selectedTitleFont.postScriptName(),
                                                selectedSubtitleFont == null
                                                        ? null
                                                        : selectedSubtitleFont.postScriptName(),
                                                initialTitleStyleJson
                                        )
                                );

                                return project;
                            });

                    if (editProject == null) {
                        throw new IllegalStateException(
                                "영상 편집 프로젝트 저장에 실패했습니다."
                        );
                    }

                    log.info(
                            "쇼츠 편집 프로젝트 최초 버전 저장 완료. projectId={}, sourceFileId={}, outputPath={}",
                            editProject.getId(),
                            fileId,
                            outputPath
                    );

                    outputPaths.add(outputPath);

                    log.info(
                            "AI 쇼츠 개별 영상 생성 완료. fileId={}, currentIndex={}, outputPath={}",
                            fileId,
                            index + 1,
                            outputPath
                    );

                } catch (RuntimeException exception) {

                    deleteIfExists(archivedSubtitle);

                    throw exception;
                }

            } finally {

                // 기본 스타일이 적용된 별도 임시 ASS 정리
                if (defaultStyledSubtitlePath != null
                        && !defaultStyledSubtitlePath.equals(styledSubtitlePath)
                        && !defaultStyledSubtitlePath.equals(subtitlePath)) {

                    deleteIfExists(defaultStyledSubtitlePath);
                }

                // 사용자 지정 폰트가 적용된 임시 ASS 정리
                if (styledSubtitlePath != null
                        && !styledSubtitlePath.equals(subtitlePath)) {

                    deleteIfExists(styledSubtitlePath);
                }

                // 기존 자막 생성 과정에서 생성한 임시 파일 정리
                videoShortsSubtitleGenerator.cleanup(
                        subtitlePath
                );
            }
        }

        log.info(
                "AI 쇼츠 영상 생성 전체 완료. fileId={}, requestedCount={}, generatedCount={}, outputPaths={}",
                fileId,
                count,
                outputPaths.size(),
                outputPaths
        );

        return outputPaths;
    }

    private VideoFont resolvePresetFont(
            String requestedFont,
            String presetFont,
            String fontType,
            List<VideoFont> availableFonts
    ) {

        if (StringUtils.hasText(requestedFont)) {

            return videoFontService.requireFont(requestedFont.trim());
        }

        // 프리셋의 빈 폰트는 시스템 기본 폰트이며 Settings로 대체하지 않는다.
        if (!StringUtils.hasText(presetFont)) {

            return null;
        }

        String postScriptName = presetFont.trim();

        return availableFonts.stream()
                .filter(font ->
                        postScriptName.equalsIgnoreCase(font.postScriptName())
                )
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "프리셋 " + fontType + " 폰트가 설치되어 있지 않습니다: "
                                + postScriptName
                ));
    }

    private VideoFont resolveFont(
            String requestedFont,
            String defaultFont
    ) {

        // 1. 사용자가 직접 지정한 폰트
        if (StringUtils.hasText(requestedFont)) {

            VideoFont font = videoFontService.requireFont(
                    requestedFont.trim()
            );

            log.info(
                    "사용자 지정 영상 폰트 적용. font={}",
                    font.fullName()
            );

            return font;
        }

        // 2. 설정 화면에서 지정한 기본 폰트
        if (StringUtils.hasText(defaultFont)) {

            try {

                VideoFont font = videoFontService
                        .findFont(defaultFont.trim())
                        .orElse(null);

                if (font != null) {

                    log.info(
                            "영상 기본 설정 폰트 적용. font={}",
                            font.fullName()
                    );

                    return font;
                }

            } catch (IllegalArgumentException e) {

                log.warn(
                        "영상 기본 설정 폰트 검색 실패. font={}, message={}",
                        defaultFont,
                        e.getMessage()
                );
            }

            log.warn(
                    "설정된 영상 폰트를 사용할 수 없어 시스템 기본 폰트를 적용합니다. font={}",
                    defaultFont
            );
        }

        // 3. 기존 시스템 기본 폰트
        return null;
    }

    private VideoGifOverlay resolveGifOverlay(
            ChatFile videoFile,
            String gifFileId,
            int gifWidth,
            String gifPosition,
            double gifStartSeconds,
            double gifEndSeconds,
            boolean gifLoop
    ) {
        if (!StringUtils.hasText(gifFileId)) {
            return null;
        }

        ChatFile gifFile =
                chatFileRepository
                        .findByIdAndRoomId(
                                gifFileId,
                                videoFile.getRoomId()
                        )
                        .orElseThrow(() ->
                                new IllegalArgumentException(
                                        "첨부 GIF 파일을 찾을 수 없습니다."
                                )
                        );

        if (!"gif".equalsIgnoreCase(gifFile.getExtension())) {
            throw new IllegalArgumentException(
                    "GIF 파일만 합성할 수 있습니다."
            );
        }

        if (!StringUtils.hasText(gifFile.getStoredPath())) {
            throw new IllegalArgumentException(
                    "저장된 GIF 경로가 없습니다."
            );
        }

        Path gifPath =
                Path.of(gifFile.getStoredPath())
                        .toAbsolutePath()
                        .normalize();

        if (!Files.isRegularFile(gifPath)
                || !Files.isReadable(gifPath)) {

            throw new IllegalArgumentException(
                    "저장된 GIF 파일을 읽을 수 없습니다."
            );
        }

        log.info(
                "GIF 오버레이 준비 완료. fileId={}, width={}, position={}, start={}, end={}, loop={}",
                gifFileId,
                gifWidth,
                gifPosition,
                gifStartSeconds,
                gifEndSeconds,
                gifLoop
        );

        return new VideoGifOverlay(
                gifPath,
                gifWidth,
                gifPosition,
                gifStartSeconds,
                gifEndSeconds,
                gifLoop
        );
    }

    private void deleteIfExists(Path path) {

        if (path == null) {
            return;
        }

        try {

            Files.deleteIfExists(path);

        } catch (IOException exception) {

            log.warn(
                    "쇼츠 임시 파일 정리 실패. path={}",
                    path,
                    exception
            );
        }
    }
}
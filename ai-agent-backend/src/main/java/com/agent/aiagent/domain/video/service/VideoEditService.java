package com.agent.aiagent.domain.video.service;

import com.agent.aiagent.domain.file.entity.ChatFile;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.video.entity.VideoEditProject;
import com.agent.aiagent.domain.video.entity.VideoEditVersion;
import com.agent.aiagent.domain.video.model.VideoFont;
import com.agent.aiagent.domain.video.model.VideoHighlightSegment;
import com.agent.aiagent.domain.video.model.VideoTitleStyle;
import com.agent.aiagent.domain.video.repository.VideoEditProjectRepository;
import com.agent.aiagent.domain.video.repository.VideoEditVersionRepository;
import com.agent.aiagent.settings.service.VideoSettingsService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class VideoEditService {

    private static final String DEFAULT_FONT = "DEFAULT";

    private static final String SYSTEM_DEFAULT_FONT =
            "SYSTEM_DEFAULT";

    private static final String SYSTEM_SUBTITLE_FONT =
            "Malgun Gothic";

    private final VideoEditProjectRepository projectRepository;
    private final VideoEditVersionRepository versionRepository;
    private final ChatFileRepository chatFileRepository;
    private final VideoShortsSubtitleGenerator subtitleGenerator;
    private final VideoShortsClipGenerator clipGenerator;
    private final VideoAssTrimService assTrimService;
    private final VideoAssStyleService assStyleService;
    private final VideoAssTextService assTextService;
    private final VideoAssTimingService assTimingService;
    private final VideoAssSelectiveEditService assSelectiveEditService;
    private final TransactionTemplate transactionTemplate;

    private final VideoFontService videoFontService;
    private final VideoSettingsService videoSettingsService;

    private final ObjectMapper objectMapper;

    /**
     * 기존 영상의 제목만 변경한다.
     */
    public VideoEditVersion changeTitle(
            String projectId,
            String title
    ) {

        if (!StringUtils.hasText(title)) {
            throw new IllegalArgumentException(
                    "변경할 제목이 없습니다."
            );
        }

        return renderNextVersion(
                projectId, null, null, title
        );
    }

    /**
     * 제목 및 자막 폰트를 변경한다.
     * null은 기존 폰트를 유지한다.
     */
    public VideoEditVersion changeFont(
            String projectId,
            String titleFont,
            String subtitleFont
    ) {

        if (!StringUtils.hasText(titleFont)
                && !StringUtils.hasText(subtitleFont)) {

            throw new IllegalArgumentException(
                    "변경할 제목 또는 자막 폰트가 없습니다."
            );
        }

        return renderNextVersion(
                projectId,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                new FontChange(titleFont, subtitleFont)
        );
    }

    /**
     * 제목 스타일을 변경한다.
     * null인 속성은 기존 버전의 스타일을 유지한다.
     */
    public VideoEditVersion changeTitleStyle(
            String projectId,
            Integer fontSize,
            String color,
            String outlineColor,
            Double outlineWidth,
            Double outlineOpacity,
            Integer positionY,
            String backgroundColor,
            Double backgroundOpacity
    ) {

        if (fontSize == null
                && color == null
                && outlineColor == null
                && outlineWidth == null
                && outlineOpacity == null
                && positionY == null
                && backgroundColor == null
                && backgroundOpacity == null) {

            throw new IllegalArgumentException(
                    "변경할 제목 스타일이 없습니다."
            );
        }

        return renderNextVersion(
                projectId,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                new TitleStyleChange(
                        fontSize,
                        color,
                        outlineColor,
                        outlineWidth,
                        outlineOpacity,
                        positionY,
                        backgroundColor,
                        backgroundOpacity
                )
        );
    }

    /**
     * 원본 영상 기준 절대 시간으로 구간을 변경한다.
     */
    public VideoEditVersion trim(
            String projectId,
            long startMillis,
            long endMillis
    ) {

        return renderNextVersion(
                projectId,
                startMillis,
                endMillis,
                null
        );
    }

    /**
     * 현재 편집본의 앞뒤 구간을 자른다.
     */
    public synchronized VideoEditVersion trimEdges(
            String projectId,
            long trimStartMillis,
            long trimEndMillis
    ) {

        if (trimStartMillis < 0
                || trimEndMillis < 0
                || (trimStartMillis == 0
                && trimEndMillis == 0)) {

            throw new IllegalArgumentException(
                    "앞/뒤 자르기 시간은 0 이상이며, 하나 이상은 양수여야 합니다."
            );
        }

        VideoEditVersion latest =
                getLatestVersion(projectId);

        return trim(
                projectId,
                latest.getStartMillis() + trimStartMillis,
                latest.getEndMillis() - trimEndMillis
        );
    }

    /**
     * 기존 ASS 스타일을 변경한다.
     */
    public VideoEditVersion changeSubtitleStyle(
            String projectId,
            String color,
            Integer fontSize,
            String position,
            Double outlineWidth
    ) {

        return renderNextVersion(
                projectId,
                null,
                null,
                null,
                new SubtitleStyleChange(
                        color,
                        fontSize,
                        position,
                        outlineWidth
                ),
                null,
                null,
                null
        );
    }

    /**
     * 기존 ASS 자막 문구를 교체한다.
     */
    public VideoEditVersion replaceSubtitleText(
            String projectId,
            String oldText,
            String newText
    ) {

        return renderNextVersion(
                projectId,
                null,
                null,
                null,
                null,
                new SubtitleTextChange(
                        oldText,
                        newText,
                        false
                ),
                null,
                null
        );
    }

    /**
     * 자막 한 줄을 제거한다.
     */
    public VideoEditVersion deleteSubtitleLine(
            String projectId,
            String targetText
    ) {

        return renderNextVersion(
                projectId,
                null,
                null,
                null,
                null,
                new SubtitleTextChange(
                        targetText,
                        null,
                        true
                ),
                null,
                null
        );
    }

    /**
     * 자막 표시 시간을 이동한다.
     */
    public VideoEditVersion shiftSubtitleTiming(
            String projectId,
            long offsetMillis
    ) {

        if (offsetMillis == 0) {

            throw new IllegalArgumentException(
                    "자막 이동 시간이 0입니다."
            );
        }

        return renderNextVersion(
                projectId,
                null,
                null,
                null,
                null,
                null,
                offsetMillis,
                null
        );
    }

    /**
     * 특정 자막만 수정한다.
     */
    public VideoEditVersion editSelectedSubtitle(
            String projectId,
            Integer index,
            Long atMillis,
            Long offsetMillis,
            String color,
            Integer fontSize
    ) {

        return renderNextVersion(
                projectId,
                null,
                null,
                null,
                null,
                null,
                null,
                new SelectiveSubtitleChange(
                        index,
                        atMillis,
                        offsetMillis,
                        color,
                        fontSize
                )
        );
    }

    private record FontChange(
            String titleFont,
            String subtitleFont
    ) {}

    private record SelectiveSubtitleChange(
            Integer index,
            Long atMillis,
            Long offsetMillis,
            String color,
            Integer fontSize
    ) {}

    private record SubtitleTextChange(
            String target,
            String replacement,
            boolean delete
    ) {}

    private record SubtitleStyleChange(
            String color,
            Integer fontSize,
            String position,
            Double outlineWidth
    ) {}

    private record TitleStyleChange(
            Integer fontSize,
            String color,
            String outlineColor,
            Double outlineWidth,
            Double outlineOpacity,
            Integer positionY,
            String backgroundColor,
            Double backgroundOpacity
    ) {}

    /**
     * 모든 편집 버전을 최신순으로 조회한다.
     */
    public List<VideoEditVersion> getHistory(
            String projectId
    ) {

        requireProject(projectId);

        return List.copyOf(
                versionRepository
                        .findAllByProjectIdOrderByVersionNumberDesc(
                                projectId
                        )
        );
    }

    /**
     * 직전 편집 버전으로 복원한다.
     */
    public synchronized VideoEditVersion undo(
            String projectId
    ) {

        List<VideoEditVersion> history =
                getHistory(projectId);

        if (history.size() < 2) {

            throw new IllegalStateException(
                    "되돌릴 이전 편집 버전이 없습니다."
            );
        }

        return restoreVersion(
                projectId,
                history.get(1).getVersionNumber()
        );
    }

    /**
     * 지정한 버전을 재렌더링 없이 복원한다.
     */
    public synchronized VideoEditVersion restoreVersion(
            String projectId,
            int versionNumber
    ) {

        requireProject(projectId);

        VideoEditVersion latest =
                getLatestVersion(projectId);

        VideoEditVersion target =
                versionRepository
                        .findByProjectIdAndVersionNumber(
                                projectId,
                                versionNumber
                        )
                        .orElseThrow(() ->
                                new IllegalArgumentException(
                                        "복원할 버전을 찾을 수 없습니다: "
                                                + versionNumber
                                )
                        );

        if (latest.getVersionNumber()
                == target.getVersionNumber()) {

            throw new IllegalArgumentException(
                    "이미 현재 버전입니다."
            );
        }

        Path restoredFile =
                Path.of(target.getOutputPath())
                        .toAbsolutePath()
                        .normalize();

        if (!Files.isRegularFile(restoredFile)) {

            throw new IllegalStateException(
                    "복원할 영상 파일이 없습니다: "
                            + restoredFile
            );
        }

        if (StringUtils.hasText(target.getSubtitlePath())
                && !Files.isRegularFile(
                Path.of(target.getSubtitlePath())
        )) {

            throw new IllegalStateException(
                    "복원할 자막 파일이 없습니다: "
                            + target.getSubtitlePath()
            );
        }

        VideoEditVersion saved =
                transactionTemplate.execute(
                        status -> versionRepository.saveAndFlush(
                                new VideoEditVersion(
                                        projectId,
                                        latest.getVersionNumber() + 1,
                                        restoredFile.toString(),
                                        target.getStartMillis(),
                                        target.getEndMillis(),
                                        target.getTitle(),
                                        target.getSubtitlePath(),
                                        target.getTitleFont(),
                                        target.getSubtitleFont(),
                                        target.getTitleStyle()
                                )
                        )
                );

        if (saved == null) {

            throw new IllegalStateException(
                    "버전 복원 저장에 실패했습니다."
            );
        }

        log.info(
                "영상 버전 복원 완료. projectId={}, fromVersion={}, restoredVersion={}, newVersion={}",
                projectId,
                latest.getVersionNumber(),
                versionNumber,
                saved.getVersionNumber()
        );

        return saved;
    }

    public VideoEditVersion getLatestVersion(
            String projectId
    ) {

        requireProject(projectId);

        return versionRepository
                .findFirstByProjectIdOrderByVersionNumberDesc(
                        projectId
                )
                .orElseThrow(() ->
                        new IllegalStateException(
                                "편집 버전이 없습니다. projectId="
                                        + projectId
                        )
                );
    }

    private VideoEditProject requireProject(
            String projectId
    ) {

        if (!StringUtils.hasText(projectId)) {

            throw new IllegalArgumentException(
                    "projectId가 없습니다."
            );
        }

        return projectRepository
                .findById(projectId)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "편집 프로젝트를 찾을 수 없습니다. projectId="
                                        + projectId
                        )
                );
    }

    private VideoEditVersion renderNextVersion(
            String projectId,
            Long requestedStartMillis,
            Long requestedEndMillis,
            String requestedTitle
    ) {

        return renderNextVersion(
                projectId,
                requestedStartMillis,
                requestedEndMillis,
                requestedTitle,
                null,
                null,
                null,
                null,
                null
        );
    }

    private VideoEditVersion renderNextVersion(
            String projectId,
            Long requestedStartMillis,
            Long requestedEndMillis,
            String requestedTitle,
            SubtitleStyleChange styleChange,
            SubtitleTextChange textChange,
            Long timingOffsetMillis,
            SelectiveSubtitleChange selectiveChange
    ) {

        return renderNextVersion(
                projectId,
                requestedStartMillis,
                requestedEndMillis,
                requestedTitle,
                styleChange,
                textChange,
                timingOffsetMillis,
                selectiveChange,
                null
        );
    }

    private VideoEditVersion renderNextVersion(
            String projectId,
            Long requestedStartMillis,
            Long requestedEndMillis,
            String requestedTitle,
            SubtitleStyleChange styleChange,
            SubtitleTextChange textChange,
            Long timingOffsetMillis,
            SelectiveSubtitleChange selectiveChange,
            FontChange fontChange
    ) {

        return renderNextVersion(
                projectId,
                requestedStartMillis,
                requestedEndMillis,
                requestedTitle,
                styleChange,
                textChange,
                timingOffsetMillis,
                selectiveChange,
                fontChange,
                null
        );
    }

    private synchronized VideoEditVersion renderNextVersion(
            String projectId,
            Long requestedStartMillis,
            Long requestedEndMillis,
            String requestedTitle,
            SubtitleStyleChange styleChange,
            SubtitleTextChange textChange,
            Long timingOffsetMillis,
            SelectiveSubtitleChange selectiveChange,
            FontChange fontChange,
            TitleStyleChange titleStyleChange
    ) {

        VideoEditProject project =
                requireProject(projectId);

        VideoEditVersion previous =
                getLatestVersion(projectId);

        final VideoTitleStyle selectedTitleStyle =
                resolveTitleStyle(
                        previous,
                        titleStyleChange
                );

        final String savedTitleStyle =
                writeTitleStyle(selectedTitleStyle);

        ChatFile source =
                chatFileRepository
                        .findById(project.getSourceFileId())
                        .orElseThrow(() ->
                                new IllegalStateException(
                                        "원본 영상 정보를 찾을 수 없습니다."
                                )
                        );

        long startMillis =
                requestedStartMillis != null
                        ? requestedStartMillis
                        : previous.getStartMillis();

        long endMillis =
                requestedEndMillis != null
                        ? requestedEndMillis
                        : previous.getEndMillis();

        String title =
                requestedTitle != null
                        ? requestedTitle
                        : previous.getTitle();

        String requestedTitleFont =
                fontChange == null
                        ? null
                        : fontChange.titleFont();

        String requestedSubtitleFont =
                fontChange == null
                        ? null
                        : fontChange.subtitleFont();

        VideoFont selectedTitleFont =
                resolveEditFont(
                        requestedTitleFont,
                        previous.getTitleFont(),
                        true
                );

        VideoFont selectedSubtitleFont =
                resolveEditFont(
                        requestedSubtitleFont,
                        previous.getSubtitleFont(),
                        false
                );

        log.info(
                "쇼츠 편집 폰트 설정 완료. projectId={}, titleFont={}, subtitleFont={}",
                projectId,
                selectedTitleFont == null
                        ? SYSTEM_DEFAULT_FONT
                        : selectedTitleFont.fullName(),
                selectedSubtitleFont == null
                        ? SYSTEM_DEFAULT_FONT
                        : selectedSubtitleFont.fullName()
        );

        if (startMillis < 0
                || endMillis <= startMillis) {

            throw new IllegalArgumentException(
                    "편집 시간 구간이 올바르지 않습니다."
            );
        }

        if (!StringUtils.hasText(source.getStoredPath())) {

            throw new IllegalStateException(
                    "원본 영상 경로가 없습니다."
            );
        }

        Path sourcePath =
                Path.of(source.getStoredPath())
                        .toAbsolutePath()
                        .normalize();

        if (!Files.isRegularFile(sourcePath)) {

            throw new IllegalStateException(
                    "원본 영상 파일이 존재하지 않습니다: "
                            + sourcePath
            );
        }

        Path subtitlePath = null;
        Path outputPath = null;
        Path archivedSubtitle = null;

        boolean generatedSubtitle = false;
        boolean regeneratedSubtitle = false;
        Path previousSubtitlePath = null;

        try {

            boolean sameSegment =
                    startMillis == previous.getStartMillis()
                            && endMillis == previous.getEndMillis();

            boolean withinPrevious =
                    startMillis >= previous.getStartMillis()
                            && endMillis <= previous.getEndMillis();

            if (StringUtils.hasText(
                    previous.getSubtitlePath()
            )) {

                Path existingSubtitle =
                        Path.of(previous.getSubtitlePath())
                                .toAbsolutePath()
                                .normalize();

                if (Files.isRegularFile(existingSubtitle)) {

                    previousSubtitlePath = existingSubtitle;

                    if (sameSegment) {

                        subtitlePath = existingSubtitle;

                        log.info(
                                "기존 ASS 자막 재사용. projectId={}, subtitlePath={}",
                                projectId,
                                subtitlePath
                        );

                    } else if (withinPrevious) {

                        try {

                            subtitlePath =
                                    assTrimService.trim(
                                            existingSubtitle,
                                            previous.getStartMillis(),
                                            startMillis,
                                            endMillis
                                    );

                            generatedSubtitle = true;

                            log.info(
                                    "ASS 자막 구간 조정 완료. projectId={}, startMillis={}, endMillis={}, subtitlePath={}",
                                    projectId,
                                    startMillis,
                                    endMillis,
                                    subtitlePath
                            );

                        } catch (
                                IllegalArgumentException
                                | IllegalStateException exception
                        ) {

                            log.warn(
                                    "ASS 구간 조정 실패, Whisper 재생성으로 전환. projectId={}, reason={}",
                                    projectId,
                                    exception.getMessage()
                            );
                        }
                    }
                }
            }

            // 폰트 변경만 요청한 경우 기존 ASS가 필요하다.
            // 이전 자막을 임의로 재생성하지 않는다.
            if (fontChange != null && subtitlePath == null) {

                if (StringUtils.hasText(requestedSubtitleFont)
                        || StringUtils.hasText(
                        previous.getSubtitlePath()
                )) {

                    throw new IllegalStateException(
                            "폰트 변경에 필요한 기존 ASS 자막 파일이 없습니다."
                    );
                }
            }

            // 기존 편집 작업의 ASS 재사용 로직 유지
            if (subtitlePath == null && fontChange == null) {

                for (VideoEditVersion candidate :
                        versionRepository
                                .findAllByProjectIdOrderByVersionNumberDesc(
                                        projectId
                                )) {

                    if (candidate.getStartMillis() != startMillis
                            || candidate.getEndMillis() != endMillis
                            || !StringUtils.hasText(
                            candidate.getSubtitlePath()
                    )) {

                        continue;
                    }

                    Path candidatePath =
                            Path.of(candidate.getSubtitlePath())
                                    .toAbsolutePath()
                                    .normalize();

                    if (Files.isRegularFile(candidatePath)) {

                        subtitlePath = candidatePath;

                        regeneratedSubtitle = true;

                        log.info(
                                "동일 구간 이전 버전 ASS 재사용. projectId={}, sourceVersion={}, subtitlePath={}",
                                projectId,
                                candidate.getVersionNumber(),
                                subtitlePath
                        );

                        break;
                    }
                }
            }

            if (subtitlePath == null && fontChange == null) {

                log.info(
                        "재사용 가능한 ASS 없음, Whisper 자막 생성. projectId={}, startMillis={}, endMillis={}",
                        projectId,
                        startMillis,
                        endMillis
                );

                subtitlePath =
                        subtitleGenerator.generate(
                                project.getSourceFileId(),
                                sourcePath,
                                startMillis,
                                endMillis
                        );

                generatedSubtitle = true;
                regeneratedSubtitle = true;
            }

            // 다른 구간의 ASS를 재사용하거나 재생성해도 현재 버전의 스타일을 유지한다.
            if (regeneratedSubtitle
                    && subtitlePath != null
                    && previousSubtitlePath != null
                    && !subtitlePath.equals(previousSubtitlePath)) {

                Path inherited = assStyleService.inheritVersionStyle(
                        subtitlePath,
                        previousSubtitlePath
                );

                if (!inherited.equals(subtitlePath)) {

                    if (generatedSubtitle) {
                        subtitleGenerator.cleanup(subtitlePath);
                    }

                    subtitlePath = inherited;
                    generatedSubtitle = true;
                }
            }

            // 자막 폰트 변경 또는 ASS 재생성 시 폰트 적용
            boolean applySubtitleFont =
                    StringUtils.hasText(requestedSubtitleFont)
                            || (regeneratedSubtitle
                            && selectedSubtitleFont != null);

            if (applySubtitleFont) {

                if (subtitlePath == null
                        || !Files.isRegularFile(subtitlePath)) {

                    throw new IllegalStateException(
                            "폰트를 변경할 ASS 자막 파일이 없습니다."
                    );
                }

                String subtitleFontName =
                        selectedSubtitleFont == null
                                ? SYSTEM_SUBTITLE_FONT
                                : selectedSubtitleFont.fullName();

                Path modified =
                        assStyleService.applyFont(
                                subtitlePath,
                                subtitleFontName,
                                true
                        );

                if (generatedSubtitle
                        && !modified.equals(subtitlePath)) {

                    subtitleGenerator.cleanup(subtitlePath);
                }

                subtitlePath = modified;
                generatedSubtitle = true;

                log.info(
                        "쇼츠 편집 자막 폰트 적용 완료. projectId={}, font={}",
                        projectId,
                        subtitleFontName
                );
            }

            if (styleChange != null) {

                if (subtitlePath == null
                        || !Files.isRegularFile(subtitlePath)) {

                    throw new IllegalStateException(
                            "스타일을 변경할 ASS 자막 파일이 없습니다."
                    );
                }

                Path styled =
                        assStyleService.apply(
                                subtitlePath,
                                styleChange.color(),
                                styleChange.fontSize(),
                                styleChange.position(),
                                styleChange.outlineWidth()
                        );

                if (generatedSubtitle) {
                    subtitleGenerator.cleanup(subtitlePath);
                }

                subtitlePath = styled;
                generatedSubtitle = true;
            }

            if (textChange != null) {

                if (subtitlePath == null
                        || !Files.isRegularFile(subtitlePath)) {

                    throw new IllegalStateException(
                            "내용을 수정할 ASS 자막 파일이 없습니다."
                    );
                }

                Path modified =
                        textChange.delete()
                                ? assTextService.delete(
                                subtitlePath,
                                textChange.target()
                        )
                                : assTextService.replace(
                                subtitlePath,
                                textChange.target(),
                                textChange.replacement()
                        );

                if (generatedSubtitle) {
                    subtitleGenerator.cleanup(subtitlePath);
                }

                subtitlePath = modified;
                generatedSubtitle = true;
            }

            if (timingOffsetMillis != null) {

                Path shifted =
                        assTimingService.shift(
                                subtitlePath,
                                timingOffsetMillis,
                                endMillis - startMillis
                        );

                if (generatedSubtitle) {
                    subtitleGenerator.cleanup(subtitlePath);
                }

                subtitlePath = shifted;
                generatedSubtitle = true;
            }

            if (selectiveChange != null) {

                Path modified =
                        assSelectiveEditService.edit(
                                subtitlePath,
                                selectiveChange.index(),
                                selectiveChange.atMillis(),
                                selectiveChange.offsetMillis(),
                                selectiveChange.color(),
                                selectiveChange.fontSize(),
                                endMillis - startMillis
                        );

                if (generatedSubtitle) {
                    subtitleGenerator.cleanup(subtitlePath);
                }

                subtitlePath = modified;
                generatedSubtitle = true;
            }

            VideoHighlightSegment segment =
                    new VideoHighlightSegment(
                            startMillis,
                            endMillis,
                            "사용자 영상 편집",
                            title
                    );

            outputPath =
                    clipGenerator.generate(
                            sourcePath,
                            segment,
                            subtitlePath,
                            source.getOriginalName(),
                            title,
                            null,
                            selectedTitleFont == null
                                    ? null
                                    : selectedTitleFont.id(),
                            selectedSubtitleFont,
                            selectedTitleStyle
                    );

            archivedSubtitle =
                    archiveSubtitle(
                            subtitlePath,
                            outputPath
                    );

            final String savedSubtitlePath =
                    archivedSubtitle == null
                            ? null
                            : archivedSubtitle.toString();

            final String savedTitleFont =
                    selectedTitleFont == null
                            ? null
                            : selectedTitleFont.postScriptName();

            final String savedSubtitleFont =
                    selectedSubtitleFont == null
                            ? null
                            : selectedSubtitleFont.postScriptName();

            final Path generatedPath = outputPath;

            VideoEditVersion saved =
                    transactionTemplate.execute(
                            status ->
                                    versionRepository.saveAndFlush(
                                            new VideoEditVersion(
                                                    projectId,
                                                    previous.getVersionNumber() + 1,
                                                    generatedPath
                                                            .toAbsolutePath()
                                                            .normalize()
                                                            .toString(),
                                                    startMillis,
                                                    endMillis,
                                                    title,
                                                    savedSubtitlePath,
                                                    savedTitleFont,
                                                    savedSubtitleFont,
                                                    savedTitleStyle
                                            )
                                    )
                    );

            if (saved == null) {

                throw new IllegalStateException(
                        "편집 버전 저장에 실패했습니다."
                );
            }

            log.info(
                    "영상 편집 버전 생성 완료. "
                            + "projectId={}, version={}, titleFont={}, "
                            + "subtitleFont={}, titleStyle={}, outputPath={}",
                    projectId,
                    saved.getVersionNumber(),
                    savedTitleFont,
                    savedSubtitleFont,
                    savedTitleStyle,
                    generatedPath
            );

            return saved;

        } catch (RuntimeException exception) {

            deleteIfExists(archivedSubtitle);
            deleteIfExists(outputPath);

            throw exception;

        } finally {

            if (generatedSubtitle) {
                subtitleGenerator.cleanup(subtitlePath);
            }
        }
    }

    /**
     * 편집 시 사용할 폰트를 결정한다.
     *
     * null: 기존 버전 폰트 유지
     * DEFAULT: 설정 화면 기본 폰트
     * SYSTEM_DEFAULT: 시스템 기본 폰트
     * 기타: 사용자 지정 폰트
     */
    private VideoFont resolveEditFont(
            String requestedFont,
            String previousFont,
            boolean title
    ) {

        if (!StringUtils.hasText(requestedFont)) {

            if (!StringUtils.hasText(previousFont)) {
                return null;
            }

            VideoFont font =
                    videoFontService.requireFont(
                            previousFont.trim()
                    );

            log.info(
                    "기존 편집 버전 폰트 유지. type={}, font={}",
                    title ? "TITLE" : "SUBTITLE",
                    font.fullName()
            );

            return font;
        }

        String fontName = requestedFont.trim();

        if (SYSTEM_DEFAULT_FONT.equalsIgnoreCase(fontName)) {

            log.info(
                    "시스템 기본 폰트 적용. type={}",
                    title ? "TITLE" : "SUBTITLE"
            );

            return null;
        }

        if (DEFAULT_FONT.equalsIgnoreCase(fontName)) {

            String configuredFont =
                    title
                            ? videoSettingsService.getTitleFont()
                            : videoSettingsService.getSubtitleFont();

            if (!StringUtils.hasText(configuredFont)) {
                return null;
            }

            VideoFont font =
                    videoFontService.requireFont(
                            configuredFont.trim()
                    );

            log.info(
                    "설정 기본 폰트 적용. type={}, font={}",
                    title ? "TITLE" : "SUBTITLE",
                    font.fullName()
            );

            return font;
        }

        VideoFont font =
                videoFontService.requireFont(fontName);

        log.info(
                "사용자 지정 편집 폰트 적용. type={}, font={}",
                title ? "TITLE" : "SUBTITLE",
                font.fullName()
        );

        return font;
    }

    /**
     * 기존 버전에 저장된 제목 스타일을 조회한다.
     */
    private VideoTitleStyle readTitleStyle(String titleStyleJson) {

        if (!StringUtils.hasText(titleStyleJson)) {
            return VideoTitleStyle.defaults();
        }

        try {

            VideoTitleStyle style = objectMapper.readValue(
                    titleStyleJson,
                    VideoTitleStyle.class
            );

            if (style == null) {
                throw new IllegalStateException(
                        "저장된 제목 스타일이 비어 있습니다."
                );
            }

            return style;

        } catch (Exception exception) {

            throw new IllegalStateException(
                    "저장된 제목 스타일 조회 실패",
                    exception
            );
        }
    }

    /**
     * 제목 스타일을 JSON으로 변환한다.
     */
    private String writeTitleStyle(VideoTitleStyle titleStyle) {

        try {

            return objectMapper.writeValueAsString(titleStyle);

        } catch (Exception exception) {

            throw new IllegalStateException(
                    "제목 스타일 JSON 변환 실패",
                    exception
            );
        }
    }

    /**
     * 기존 스타일과 사용자 변경 요청을 병합한다.
     */
    private VideoTitleStyle resolveTitleStyle(
            VideoEditVersion previous,
            TitleStyleChange change
    ) {

        VideoTitleStyle previousStyle =
                readTitleStyle(previous.getTitleStyle());

        if (change == null) {

            log.info(
                    "기존 편집 버전 제목 스타일 유지. version={}, style={}",
                    previous.getVersionNumber(),
                    previousStyle
            );

            return previousStyle;
        }

        VideoTitleStyle changedStyle = previousStyle.merge(
                change.fontSize(),
                change.color(),
                change.outlineColor(),
                change.outlineWidth(),
                change.outlineOpacity(),
                change.positionY(),
                change.backgroundColor(),
                change.backgroundOpacity()
        );

        log.info(
                "쇼츠 제목 스타일 변경 완료. previous={}, changed={}",
                previousStyle,
                changedStyle
        );

        return changedStyle;
    }

    private Path archiveSubtitle(
            Path subtitlePath,
            Path outputPath
    ) {

        if (subtitlePath == null
                || !Files.isRegularFile(subtitlePath)) {

            return null;
        }

        String outputName =
                outputPath.getFileName().toString();

        int dot = outputName.lastIndexOf('.');

        String baseName =
                dot > 0
                        ? outputName.substring(0, dot)
                        : outputName;

        Path archived =
                outputPath
                        .resolveSibling(baseName + ".ass")
                        .toAbsolutePath()
                        .normalize();

        try {

            Files.copy(subtitlePath, archived);

            return archived;

        } catch (IOException exception) {

            throw new IllegalStateException(
                    "편집 ASS 자막 보존에 실패했습니다: "
                            + archived,
                    exception
            );
        }
    }

    private void deleteIfExists(Path path) {

        if (path == null) {
            return;
        }

        try {

            Files.deleteIfExists(path);

        } catch (IOException exception) {

            log.warn(
                    "편집 실패 후 파일 삭제 실패. path={}",
                    path,
                    exception
            );
        }
    }
}
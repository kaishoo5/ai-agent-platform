package com.agent.aiagent.domain.video.service;

import com.agent.aiagent.domain.file.entity.ChatFile;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.video.entity.VideoEditProject;
import com.agent.aiagent.domain.video.entity.VideoEditVersion;
import com.agent.aiagent.domain.video.model.VideoHighlightSegment;
import com.agent.aiagent.domain.video.repository.VideoEditProjectRepository;
import com.agent.aiagent.domain.video.repository.VideoEditVersionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@Slf4j
@Service
@RequiredArgsConstructor
public class VideoEditService {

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

    /** 기존 영상의 제목만 변경한다. 원본 구간은 그대로 유지한다. */
    public VideoEditVersion changeTitle(String projectId, String title) {
        if (!StringUtils.hasText(title)) {
            throw new IllegalArgumentException("변경할 제목이 없습니다.");
        }
        return renderNextVersion(projectId, null, null, title);
    }

    /** 원본 영상 기준 절대 시간(ms)으로 구간을 변경한다. */
    public VideoEditVersion trim(String projectId, long startMillis, long endMillis) {
        return renderNextVersion(projectId, startMillis, endMillis, null);
    }

    /** 현재 편집본의 앞/뒤를 각각 지정한 시간(ms)만큼 자른다. */
    public VideoEditVersion trimEdges(String projectId, long trimStartMillis, long trimEndMillis) {
        if (trimStartMillis < 0 || trimEndMillis < 0 || (trimStartMillis == 0 && trimEndMillis == 0)) {
            throw new IllegalArgumentException("앞/뒤 자르기 시간은 0 이상이며, 하나 이상은 양수여야 합니다.");
        }
        VideoEditVersion latest = getLatestVersion(projectId);
        return trim(projectId, latest.getStartMillis() + trimStartMillis,
                latest.getEndMillis() - trimEndMillis);
    }

    /** 기존 ASS 스타일만 수정한 뒤 새 영상 버전을 생성한다. */
    public VideoEditVersion changeSubtitleStyle(String projectId, String color,
                                                Integer fontSize, String position,
                                                Double outlineWidth) {
        return renderNextVersion(projectId, null, null, null,
                new SubtitleStyleChange(color, fontSize, position, outlineWidth), null, null, null);
    }

    /** 기존 ASS의 자막 문구를 교체하고 새 버전을 렌더링한다. */
    public VideoEditVersion replaceSubtitleText(String projectId, String oldText, String newText) {
        return renderNextVersion(projectId, null, null, null, null,
                new SubtitleTextChange(oldText, newText, false), null, null);
    }

    /** 정확히 일치하는 자막 대사 한 줄을 제거하고 새 버전을 렌더링한다. */
    public VideoEditVersion deleteSubtitleLine(String projectId, String targetText) {
        return renderNextVersion(projectId, null, null, null, null,
                new SubtitleTextChange(targetText, null, true), null, null);
    }

    /** 양수는 자막 지연, 음수는 자막 앞당김. 영상 길이는 유지한다. */
    public VideoEditVersion shiftSubtitleTiming(String projectId, long offsetMillis) {
        if (offsetMillis == 0) {
            throw new IllegalArgumentException("자막 이동 시간이 0입니다.");
        }
        return renderNextVersion(projectId, null, null, null, null, null, offsetMillis, null);
    }

    public VideoEditVersion editSelectedSubtitle(String projectId, Integer index, Long atMillis,
                                                 Long offsetMillis, String color, Integer fontSize) {
        return renderNextVersion(projectId, null, null, null, null, null, null,
                new SelectiveSubtitleChange(index, atMillis, offsetMillis, color, fontSize));
    }

    private record SelectiveSubtitleChange(Integer index, Long atMillis, Long offsetMillis,
                                           String color, Integer fontSize) {}

    private record SubtitleTextChange(String target, String replacement, boolean delete) {}

    private record SubtitleStyleChange(String color, Integer fontSize,
                                       String position, Double outlineWidth) {}

    /** 모든 버전을 최신순으로 조회한다. */
    public java.util.List<VideoEditVersion> getHistory(String projectId) {
        requireProject(projectId);
        return java.util.List.copyOf(versionRepository.findAllByProjectIdOrderByVersionNumberDesc(projectId));
    }

    /** 직전 버전의 결과물을 새 버전으로 기록한다. 이전 버전은 삭제하지 않는다. */
    public synchronized VideoEditVersion undo(String projectId) {
        java.util.List<VideoEditVersion> history = getHistory(projectId);
        if (history.size() < 2) {
            throw new IllegalStateException("되돌릴 이전 편집 버전이 없습니다.");
        }
        return restoreVersion(projectId, history.get(1).getVersionNumber());
    }

    /** 지정 버전의 영상/자막/구간/제목을 새 버전으로 복원한다. 재렌더링하지 않는다. */
    public synchronized VideoEditVersion restoreVersion(String projectId, int versionNumber) {
        requireProject(projectId);
        VideoEditVersion latest = getLatestVersion(projectId);
        VideoEditVersion target = versionRepository.findByProjectIdAndVersionNumber(projectId, versionNumber)
                .orElseThrow(() -> new IllegalArgumentException("복원할 버전을 찾을 수 없습니다: " + versionNumber));
        if (latest.getVersionNumber() == target.getVersionNumber()) {
            throw new IllegalArgumentException("이미 현재 버전입니다.");
        }
        Path restoredFile = Path.of(target.getOutputPath()).toAbsolutePath().normalize();
        if (!Files.isRegularFile(restoredFile)) {
            throw new IllegalStateException("복원할 영상 파일이 없습니다: " + restoredFile);
        }
        if (StringUtils.hasText(target.getSubtitlePath())
                && !Files.isRegularFile(Path.of(target.getSubtitlePath()))) {
            throw new IllegalStateException("복원할 자막 파일이 없습니다: " + target.getSubtitlePath());
        }
        VideoEditVersion saved = transactionTemplate.execute(status -> versionRepository.saveAndFlush(
                new VideoEditVersion(projectId, latest.getVersionNumber() + 1,
                        restoredFile.toString(), target.getStartMillis(), target.getEndMillis(),
                        target.getTitle(), target.getSubtitlePath())));
        if (saved == null) {
            throw new IllegalStateException("버전 복원 저장에 실패했습니다.");
        }
        log.info("영상 버전 복원 완료. projectId={}, fromVersion={}, restoredVersion={}, newVersion={}",
                projectId, latest.getVersionNumber(), versionNumber, saved.getVersionNumber());
        return saved;
    }

    public VideoEditVersion getLatestVersion(String projectId) {
        requireProject(projectId);
        return versionRepository.findFirstByProjectIdOrderByVersionNumberDesc(projectId)
                .orElseThrow(() -> new IllegalStateException("편집 버전이 없습니다. projectId=" + projectId));
    }

    private VideoEditProject requireProject(String projectId) {
        if (!StringUtils.hasText(projectId)) {
            throw new IllegalArgumentException("projectId가 없습니다.");
        }
        return projectRepository.findById(projectId)
                .orElseThrow(() -> new IllegalArgumentException("편집 프로젝트를 찾을 수 없습니다. projectId=" + projectId));
    }

    private synchronized VideoEditVersion renderNextVersion(
            String projectId, Long requestedStartMillis, Long requestedEndMillis, String requestedTitle) {
        return renderNextVersion(projectId, requestedStartMillis, requestedEndMillis,
                requestedTitle, null, null, null, null);
    }

    private synchronized VideoEditVersion renderNextVersion(
            String projectId, Long requestedStartMillis, Long requestedEndMillis,
            String requestedTitle, SubtitleStyleChange styleChange, SubtitleTextChange textChange, Long timingOffsetMillis,
            SelectiveSubtitleChange selectiveChange) {
        VideoEditProject project = requireProject(projectId);
        VideoEditVersion previous = getLatestVersion(projectId);
        ChatFile source = chatFileRepository.findById(project.getSourceFileId())
                .orElseThrow(() -> new IllegalStateException("원본 영상 정보를 찾을 수 없습니다."));

        long startMillis = requestedStartMillis != null ? requestedStartMillis : previous.getStartMillis();
        long endMillis = requestedEndMillis != null ? requestedEndMillis : previous.getEndMillis();
        String title = requestedTitle != null ? requestedTitle : previous.getTitle();

        if (startMillis < 0 || endMillis <= startMillis) {
            throw new IllegalArgumentException("편집 시간 구간이 올바르지 않습니다.");
        }
        if (!StringUtils.hasText(source.getStoredPath())) {
            throw new IllegalStateException("원본 영상 경로가 없습니다.");
        }
        Path sourcePath = Path.of(source.getStoredPath()).toAbsolutePath().normalize();
        if (!Files.isRegularFile(sourcePath)) {
            throw new IllegalStateException("원본 영상 파일이 존재하지 않습니다: " + sourcePath);
        }

        Path subtitlePath = null;
        Path outputPath = null;
        Path archivedSubtitle = null;
        boolean generatedSubtitle = false;
        try {
            boolean sameSegment = startMillis == previous.getStartMillis()
                    && endMillis == previous.getEndMillis();
            boolean withinPrevious = startMillis >= previous.getStartMillis()
                    && endMillis <= previous.getEndMillis();
            if (StringUtils.hasText(previous.getSubtitlePath())) {
                Path existingSubtitle = Path.of(previous.getSubtitlePath()).toAbsolutePath().normalize();
                if (Files.isRegularFile(existingSubtitle)) {
                    if (sameSegment) {
                        subtitlePath = existingSubtitle;
                        log.info("기존 ASS 자막 재사용. projectId={}, subtitlePath={}", projectId, subtitlePath);
                    } else if (withinPrevious) {
                        try {
                            subtitlePath = assTrimService.trim(
                                    existingSubtitle,
                                    previous.getStartMillis(),
                                    startMillis,
                                    endMillis);
                            generatedSubtitle = true;
                            log.info("ASS 자막 구간 조정 완료. projectId={}, startMillis={}, endMillis={}, subtitlePath={}",
                                    projectId, startMillis, endMillis, subtitlePath);
                        } catch (IllegalArgumentException | IllegalStateException exception) {
                            log.warn("ASS 구간 조정 실패, Whisper 재생성으로 전환. projectId={}, reason={}",
                                    projectId, exception.getMessage());
                        }
                    }
                }
            }
            // 복원된 이전 버전에 ASS 경로가 없더라도, 동일 구간의 다른 버전에서 재사용한다.
            // 구간이 다른 ASS를 그대로 사용하면 자막 싱크가 틀어질 수 있으므로 정확히 일치할 때만 허용한다.
            if (subtitlePath == null) {
                for (VideoEditVersion candidate : versionRepository.findAllByProjectIdOrderByVersionNumberDesc(projectId)) {
                    if (candidate.getStartMillis() != startMillis || candidate.getEndMillis() != endMillis
                            || !StringUtils.hasText(candidate.getSubtitlePath())) {
                        continue;
                    }
                    Path candidatePath = Path.of(candidate.getSubtitlePath()).toAbsolutePath().normalize();
                    if (Files.isRegularFile(candidatePath)) {
                        subtitlePath = candidatePath;
                        log.info("동일 구간 이전 버전 ASS 재사용. projectId={}, sourceVersion={}, subtitlePath={}",
                                projectId, candidate.getVersionNumber(), subtitlePath);
                        break;
                    }
                }
            }
            if (subtitlePath == null) {
                log.info("재사용 가능한 ASS 없음, Whisper 자막 생성. projectId={}, startMillis={}, endMillis={}",
                        projectId, startMillis, endMillis);
                subtitlePath = subtitleGenerator.generate(project.getSourceFileId(), sourcePath, startMillis, endMillis);
                generatedSubtitle = true;
            }
            if (styleChange != null) {
                if (subtitlePath == null || !Files.isRegularFile(subtitlePath)) {
                    throw new IllegalStateException("스타일을 변경할 ASS 자막 파일이 없습니다.");
                }
                Path styled = assStyleService.apply(subtitlePath, styleChange.color(),
                        styleChange.fontSize(), styleChange.position(), styleChange.outlineWidth());
                if (generatedSubtitle) {
                    subtitleGenerator.cleanup(subtitlePath);
                }
                subtitlePath = styled;
                generatedSubtitle = true;
            }
            if (textChange != null) {
                if (subtitlePath == null || !Files.isRegularFile(subtitlePath)) {
                    throw new IllegalStateException("내용을 수정할 ASS 자막 파일이 없습니다.");
                }
                Path modified = textChange.delete()
                        ? assTextService.delete(subtitlePath, textChange.target())
                        : assTextService.replace(subtitlePath, textChange.target(), textChange.replacement());
                if (generatedSubtitle) {
                    subtitleGenerator.cleanup(subtitlePath);
                }
                subtitlePath = modified;
                generatedSubtitle = true;
            }
            if (timingOffsetMillis != null) {
                Path shifted = assTimingService.shift(subtitlePath, timingOffsetMillis, endMillis - startMillis);
                if (generatedSubtitle) {
                    subtitleGenerator.cleanup(subtitlePath);
                }
                subtitlePath = shifted;
                generatedSubtitle = true;
            }
            if (selectiveChange != null) {
                Path modified = assSelectiveEditService.edit(subtitlePath, selectiveChange.index(),
                        selectiveChange.atMillis(), selectiveChange.offsetMillis(),
                        selectiveChange.color(), selectiveChange.fontSize(), endMillis - startMillis);
                if (generatedSubtitle) subtitleGenerator.cleanup(subtitlePath);
                subtitlePath = modified;
                generatedSubtitle = true;
            }
            VideoHighlightSegment segment = new VideoHighlightSegment(
                    startMillis, endMillis, "사용자 영상 편집", title);
            outputPath = clipGenerator.generate(sourcePath, segment, subtitlePath,
                    source.getOriginalName(), title);
            archivedSubtitle = archiveSubtitle(subtitlePath, outputPath);
            final String savedSubtitlePath = archivedSubtitle == null ? null : archivedSubtitle.toString();
            final Path generatedPath = outputPath;
            VideoEditVersion saved = transactionTemplate.execute(status ->
                    versionRepository.saveAndFlush(new VideoEditVersion(
                            projectId,
                            previous.getVersionNumber() + 1,
                            generatedPath.toAbsolutePath().normalize().toString(),
                            startMillis, endMillis, title, savedSubtitlePath)));
            if (saved == null) {
                throw new IllegalStateException("편집 버전 저장에 실패했습니다.");
            }
            log.info("영상 편집 버전 생성 완료. projectId={}, version={}, outputPath={}",
                    projectId, saved.getVersionNumber(), generatedPath);
            return saved;
        } catch (RuntimeException exception) {
            // DB 저장 실패 시 새로 생성한 파일만 정리한다. 이전 버전은 보존한다.
            if (archivedSubtitle != null) {
                try {
                    Files.deleteIfExists(archivedSubtitle);
                } catch (IOException cleanupException) {
                    log.warn("편집 실패 후 ASS 삭제 실패. path={}", archivedSubtitle, cleanupException);
                }
            }
            if (outputPath != null) {
                try {
                    Files.deleteIfExists(outputPath);
                } catch (IOException cleanupException) {
                    log.warn("편집 실패 후 생성 파일 삭제 실패. outputPath={}", outputPath, cleanupException);
                }
            }
            throw exception;
        } finally {
            if (generatedSubtitle) {
                subtitleGenerator.cleanup(subtitlePath);
            }
        }
    }
    private Path archiveSubtitle(Path subtitlePath, Path outputPath) {
        if (subtitlePath == null || !Files.isRegularFile(subtitlePath)) {
            return null;
        }
        String outputName = outputPath.getFileName().toString();
        int dot = outputName.lastIndexOf('.');
        String baseName = dot > 0 ? outputName.substring(0, dot) : outputName;
        Path archived = outputPath.resolveSibling(baseName + ".ass").toAbsolutePath().normalize();
        try {
            Files.copy(subtitlePath, archived);
            return archived;
        } catch (IOException exception) {
            throw new IllegalStateException("편집 ASS 자막 보존에 실패했습니다: " + archived, exception);
        }
    }

}

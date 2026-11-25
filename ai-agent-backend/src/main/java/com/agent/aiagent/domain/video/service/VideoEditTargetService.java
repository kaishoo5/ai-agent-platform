package com.agent.aiagent.domain.video.service;

import com.agent.aiagent.domain.video.entity.VideoEditProject;
import com.agent.aiagent.domain.video.entity.VideoEditVersion;
import com.agent.aiagent.domain.video.repository.VideoEditProjectRepository;
import com.agent.aiagent.domain.video.repository.VideoEditVersionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class VideoEditTargetService {

    private final VideoEditProjectRepository projectRepository;
    private final VideoEditVersionRepository versionRepository;

    /** 같은 채팅방에서 생성된 쇼츠를 생성 순서(오래된 순)로 조회한다. */
    @Transactional(readOnly = true)
    public List<VideoEditTarget> listTargets(String roomId) {
        if (!StringUtils.hasText(roomId)) {
            throw new IllegalArgumentException("roomId가 필요합니다.");
        }

        List<VideoEditProject> projects = projectRepository.findAllByRoomIdOrderByCreatedAtAsc(roomId);
        List<VideoEditTarget> targets = new ArrayList<>(projects.size());

        for (VideoEditProject project : projects) {
            VideoEditVersion latest = versionRepository
                    .findFirstByProjectIdOrderByVersionNumberDesc(project.getId())
                    .orElse(null);
            if (latest == null) {
                continue;
            }

            targets.add(new VideoEditTarget(
                    targets.size() + 1,
                    project.getId(),
                    project.getSourceFileId(),
                    latest.getVersionNumber(),
                    latest.getTitle(),
                    latest.getStartMillis(),
                    latest.getEndMillis(),
                    Path.of(latest.getOutputPath()).getFileName().toString(),
                    project.getCreatedAt()
            ));
        }
        return List.copyOf(targets);
    }

    /** index는 채팅방에서 생성된 순서이며 1부터 시작한다. */
    @Transactional(readOnly = true)
    public VideoEditTarget getByIndex(String roomId, int index) {
        List<VideoEditTarget> targets = listTargets(roomId);
        if (index < 1 || index > targets.size()) {
            throw new IllegalArgumentException(
                    "해당 순서의 쇼츠가 없습니다. index=" + index + ", total=" + targets.size());
        }
        return targets.get(index - 1);
    }

    @Transactional(readOnly = true)
    public VideoEditTarget getLatest(String roomId) {
        List<VideoEditTarget> targets = listTargets(roomId);
        if (targets.isEmpty()) {
            throw new IllegalArgumentException("이 채팅방에서 생성한 쇼츠가 없습니다.");
        }
        return targets.get(targets.size() - 1);
    }

    /** 다른 채팅방의 프로젝트 ID를 잘못 참조하지 않도록 확인한다. */
    @Transactional(readOnly = true)
    public VideoEditTarget getByProjectId(String roomId, String projectId) {
        if (!StringUtils.hasText(roomId) || !StringUtils.hasText(projectId)) {
            throw new IllegalArgumentException("roomId와 projectId가 필요합니다.");
        }
        projectRepository.findByIdAndRoomId(projectId, roomId)
                .orElseThrow(() -> new IllegalArgumentException("현재 채팅방에 속한 편집 프로젝트가 아닙니다."));
        return listTargets(roomId).stream()
                .filter(target -> target.projectId().equals(projectId))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("해당 프로젝트의 편집 버전이 없습니다."));
    }

    public record VideoEditTarget(
            int index,
            String projectId,
            String sourceFileId,
            int versionNumber,
            String title,
            long startMillis,
            long endMillis,
            String outputFileName,
            LocalDateTime createdAt
    ) {
    }
}

package com.agent.aiagent.domain.video.repository;

import com.agent.aiagent.domain.video.entity.VideoEditVersion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface VideoEditVersionRepository extends JpaRepository<VideoEditVersion, String> {

    List<VideoEditVersion> findAllByProjectIdOrderByVersionNumberDesc(String projectId);

    Optional<VideoEditVersion> findFirstByProjectIdOrderByVersionNumberDesc(String projectId);

    Optional<VideoEditVersion> findByProjectIdAndVersionNumber(String projectId, int versionNumber);
}

package com.agent.aiagent.domain.video.repository;

import com.agent.aiagent.domain.video.entity.VideoEditProject;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface VideoEditProjectRepository extends JpaRepository<VideoEditProject, String> {

    List<VideoEditProject> findAllByRoomIdOrderByCreatedAtAsc(String roomId);

    Optional<VideoEditProject> findByIdAndRoomId(String id, String roomId);
}

package com.agent.aiagent.domain.memory.repository;

import com.agent.aiagent.domain.memory.entity.ProjectMemory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.*;

public interface ProjectMemoryRepository extends JpaRepository<ProjectMemory, String> {
    List<ProjectMemory> findAllByProjectIdOrderByPinnedDescUpdatedAtDesc(String projectId);
    Optional<ProjectMemory> findByIdAndProjectId(String id, String projectId);
    List<ProjectMemory> findAllByProjectIdAndIdIn(String projectId, List<String> ids);
    Optional<ProjectMemory> findByProjectIdAndContentHash(String projectId, String contentHash);
    Optional<ProjectMemory> findByProjectIdAndTopicHash(String projectId, String topicHash);
    long countByProjectId(String projectId);

    @Modifying
    @Query("delete from ProjectMemory m where m.projectId = :id")
    int deleteProjectMemories(@Param("id") String id);
}

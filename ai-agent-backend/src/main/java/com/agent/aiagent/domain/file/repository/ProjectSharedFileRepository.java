package com.agent.aiagent.domain.file.repository;

import com.agent.aiagent.domain.file.entity.ProjectSharedFile;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ProjectSharedFileRepository extends JpaRepository<ProjectSharedFile, String> {
    List<ProjectSharedFile> findAllByProjectIdOrderByCreatedAtDesc(String projectId);
    long countByProjectId(String projectId);
    boolean existsByProjectIdAndContentHash(String projectId, String hash);
    Optional<ProjectSharedFile> findByIdAndProjectId(String id, String projectId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from ProjectSharedFile f where f.id = :id and f.projectId = :projectId")
    Optional<ProjectSharedFile> lock(@Param("projectId") String projectId, @Param("id") String id);

    @Modifying
    @Query("update ProjectSharedFile f set f.status = :failed, f.errorMessage = :error where f.status = :running")
    int recoverInterrupted(@Param("running") ProjectSharedFile.Status running,
                           @Param("failed") ProjectSharedFile.Status failed, @Param("error") String error);
}

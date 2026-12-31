package com.agent.aiagent.domain.chat.repository;

import com.agent.aiagent.domain.chat.entity.ChatProject;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ChatProjectRepository extends JpaRepository<ChatProject, String> {
    @org.springframework.data.jpa.repository.Modifying
    @Query("update ChatProject p set p.defaultPersonaId = null where p.defaultPersonaId = :id")
    int clearDefaultPersona(@Param("id") String id);

    long countByDefaultPersonaId(String id);

    @Query("select p.defaultPersonaId, count(p) from ChatProject p where p.defaultPersonaId is not null group by p.defaultPersonaId")
    java.util.List<Object[]> countDefaultPersonaLinks();

    @Query("select count(f) from ProjectSharedFile f where f.projectId = :id")
    long countSharedFiles(@Param("id") String id);

    @Query("select f.projectId, count(f) from ProjectSharedFile f group by f.projectId")
    java.util.List<Object[]> sharedFileCounts();

    @Query("select count(m) from ProjectMemory m where m.projectId = :id")
    long countMemories(@Param("id") String id);

    @Query("select m.projectId, count(m) from ProjectMemory m group by m.projectId")
    java.util.List<Object[]> memoryCounts();

    boolean existsByNameKey(String nameKey);
    boolean existsByNameKeyAndIdNot(String nameKey, String id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from ChatProject p where p.id = :id")
    Optional<ChatProject> lock(@Param("id") String id);
}

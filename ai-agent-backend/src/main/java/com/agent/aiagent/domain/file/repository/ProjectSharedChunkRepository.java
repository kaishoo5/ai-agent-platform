package com.agent.aiagent.domain.file.repository;

import com.agent.aiagent.domain.file.entity.ProjectSharedChunk;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.List;

public interface ProjectSharedChunkRepository extends JpaRepository<ProjectSharedChunk, String> {
    @Query("""
            select c from ProjectSharedChunk c join c.file f
            where f.projectId = :projectId and c.fileId in :ids and f.analyzedAt is not null
            and f.chunkCount > 0 and f.status in (com.agent.aiagent.domain.file.entity.ProjectSharedFile.Status.COMPLETED,
                                                com.agent.aiagent.domain.file.entity.ProjectSharedFile.Status.FAILED)
            order by c.fileId, c.chunkIndex
            """)
    List<ProjectSharedChunk> searchCandidates(@Param("projectId") String projectId, @Param("ids") List<String> ids);

    @Modifying
    @Query("delete from ProjectSharedChunk c where c.fileId = :fileId")
    void deleteForFile(@Param("fileId") String fileId);

    interface Preview {
        String getId();
        java.time.LocalDateTime getCreatedAt();
        int getChunkIndex();
        String getContent();
        Long getStartMillis();
        Long getEndMillis();
    }

    @Query("""
            select c.id as id, c.createdAt as createdAt, c.chunkIndex as chunkIndex, c.content as content,
                   c.startMillis as startMillis, c.endMillis as endMillis
            from ProjectSharedChunk c where c.fileId = :fileId and c.chunkIndex = :index
            """)
    Optional<Preview> preview(@Param("fileId") String fileId, @Param("index") int index);
}

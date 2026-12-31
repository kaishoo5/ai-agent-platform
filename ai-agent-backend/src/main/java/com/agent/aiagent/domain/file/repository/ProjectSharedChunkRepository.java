package com.agent.aiagent.domain.file.repository;

import com.agent.aiagent.domain.file.entity.ProjectSharedChunk;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ProjectSharedChunkRepository extends JpaRepository<ProjectSharedChunk, String> {
    @Modifying
    @Query("delete from ProjectSharedChunk c where c.fileId = :fileId")
    void deleteForFile(@Param("fileId") String fileId);

    interface Preview {
        int getChunkIndex();
        String getContent();
        Long getStartMillis();
        Long getEndMillis();
    }

    @Query("""
            select c.chunkIndex as chunkIndex, c.content as content,
                   c.startMillis as startMillis, c.endMillis as endMillis
            from ProjectSharedChunk c where c.fileId = :fileId and c.chunkIndex = :index
            """)
    Optional<Preview> preview(@Param("fileId") String fileId, @Param("index") int index);
}

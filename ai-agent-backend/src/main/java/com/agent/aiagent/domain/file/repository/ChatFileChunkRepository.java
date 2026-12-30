package com.agent.aiagent.domain.file.repository;

import com.agent.aiagent.domain.file.entity.ChatFileChunk;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.time.LocalDateTime;

public interface ChatFileChunkRepository
        extends JpaRepository<ChatFileChunk, String> {

    List<ChatFileChunk> findAllByRoomIdAndFileIdInOrderByFileIdAscChunkIndexAsc(
            String roomId,
            List<String> fileIds
    );

    @Query("""
            select c from ChatFileChunk c
            where c.roomId = :roomId
              and c.fileId in :fileIds
              and c.startMillis is not null
              and c.endMillis is not null
              and c.startMillis < :endMillis
              and c.endMillis > :startMillis
            order by c.startMillis asc, c.chunkIndex asc
            """)
    List<ChatFileChunk> findVideoChunksInTimeRange(
            @Param("roomId") String roomId,
            @Param("fileIds") List<String> fileIds,
            @Param("startMillis") long startMillis,
            @Param("endMillis") long endMillis
    );

    void deleteAllByFileId(
            String fileId
    );

    List<ChatFileChunk> findAllByFileId(String fileId);

    interface SourcePreviewChunk {
        String getId();
        int getChunkIndex();
        String getContent();
        Long getStartMillis();
        Long getEndMillis();
        LocalDateTime getCreatedAt();
    }

    @Query("""
            select c.id as id, c.chunkIndex as chunkIndex, c.content as content,
                   c.startMillis as startMillis, c.endMillis as endMillis, c.createdAt as createdAt
            from ChatFileChunk c
            where c.roomId = :roomId and c.fileId = :fileId and c.chunkIndex = :chunkIndex
            order by c.id
            """)
    List<SourcePreviewChunk> findSourcePreview(
            @Param("roomId") String roomId,
            @Param("fileId") String fileId,
            @Param("chunkIndex") int chunkIndex,
            Pageable pageable
    );

    @Query("""
            select max(c.chunkIndex) from ChatFileChunk c
            where c.roomId = :roomId and c.fileId = :fileId and c.chunkIndex < :chunkIndex
              and c.createdAt <= :referencedAt
            """)
    Integer findPreviousSourceIndex(
            @Param("roomId") String roomId,
            @Param("fileId") String fileId,
            @Param("chunkIndex") int chunkIndex,
            @Param("referencedAt") LocalDateTime referencedAt
    );

    @Query("""
            select min(c.chunkIndex) from ChatFileChunk c
            where c.roomId = :roomId and c.fileId = :fileId and c.chunkIndex > :chunkIndex
              and c.createdAt <= :referencedAt
            """)
    Integer findNextSourceIndex(
            @Param("roomId") String roomId,
            @Param("fileId") String fileId,
            @Param("chunkIndex") int chunkIndex,
            @Param("referencedAt") LocalDateTime referencedAt
    );
}
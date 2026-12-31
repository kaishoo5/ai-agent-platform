package com.agent.aiagent.domain.chat.repository;

import com.agent.aiagent.domain.chat.entity.ChatRoom;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;
import jakarta.persistence.LockModeType;
import org.springframework.data.repository.query.Param;

public interface ChatRoomRepository extends JpaRepository<ChatRoom, String> {

    List<ChatRoom> findAllByOrderByUpdatedAtDesc();

    long countByPersonaId(String personaId);

    @Query("select r.personaId, count(r) from ChatRoom r where r.personaId is not null group by r.personaId")
    List<Object[]> countPersonaLinks();

    @Query("select r.id from ChatRoom r where r.personaId = :id")
    List<String> findRoomIdsByPersonaId(@Param("id") String id);

    @Modifying
    @Query("update ChatRoom r set r.personaId = null where r.personaId = :id")
    int clearPersona(@Param("id") String id);


    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from ChatRoom r where r.id = :id")
    Optional<ChatRoom> findForTitleUpdate(@Param("id") String id);

    @Transactional
    @Modifying
    @Query("update ChatRoom r set r.titleState = 'RUNNING' where r.id = :id and r.titleState = 'ELIGIBLE'")
    int claimAutoTitle(@Param("id") String id);

    @Transactional
    @Modifying
    @Query("update ChatRoom r set r.title = :title, r.titleState = 'CLOSED' where r.id = :id and r.titleState = 'RUNNING'")
    int finishAutoTitle(@Param("id") String id, @Param("title") String title);
}
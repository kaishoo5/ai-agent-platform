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

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "project")
    List<ChatRoom> findAllByOrderByUpdatedAtDesc();

    @Query(value = "select ID from chat_project where ID = :id for update", nativeQuery = true)
    Optional<String> lockProjectId(@Param("id") String id);

    @Query("select r.projectId, count(r), max(r.updatedAt) from ChatRoom r where r.projectId is not null group by r.projectId")
    List<Object[]> projectActivity();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from ChatRoom r where r.projectId = :id")
    List<ChatRoom> lockProjectRooms(@Param("id") String id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update ChatRoom r set r.projectId = null, r.projectRagConsentId = null, r.projectRagConsentDenied = null, r.projectMembershipRevision = coalesce(r.projectMembershipRevision, 0) + 1, r.summary = null, r.summaryUpdatedAt = null where r.projectId = :id")
    int clearProject(@Param("id") String id);

    @Modifying
    @Query("update ChatRoom r set r.projectId = :project, r.projectRagConsentId = null, r.projectRagConsentDenied = null, r.projectMembershipRevision = coalesce(r.projectMembershipRevision, 0) + 1, r.summary = null, r.summaryUpdatedAt = null where r.id = :room")
    int moveProject(@Param("room") String room, @Param("project") String project);

    long countByPersonaId(String personaId);

    @Query("select r.personaId, count(r) from ChatRoom r where r.personaId is not null group by r.personaId")
    List<Object[]> countPersonaLinks();

    @Query("select r.id from ChatRoom r where r.personaId = :id")
    List<String> findRoomIdsByPersonaId(@Param("id") String id);

    @Modifying
    @Query("update ChatRoom r set r.personaId = null, r.personaMode = :mode where r.personaId = :id")
    int clearPersona(@Param("id") String id, @Param("mode") ChatRoom.PersonaMode mode);

    @Query("select r.id from ChatRoom r left join r.project p where r.personaMode = :mode and (p.defaultPersonaId = :id or (:isGlobal = true and p.defaultPersonaId is null))")
    List<String> findInheritedPersonaRooms(@Param("id") String id, @Param("mode") ChatRoom.PersonaMode mode,
                                            @Param("isGlobal") boolean isGlobal);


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
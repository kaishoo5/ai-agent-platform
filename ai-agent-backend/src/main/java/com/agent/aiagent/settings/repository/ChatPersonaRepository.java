package com.agent.aiagent.settings.repository;

import com.agent.aiagent.settings.entity.ChatPersona;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ChatPersonaRepository extends JpaRepository<ChatPersona, String> {

    List<ChatPersona> findAllByOrderByUpdatedAtDescIdAsc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from ChatPersona p where p.id = :id")
    Optional<ChatPersona> lock(@Param("id") String id);
}

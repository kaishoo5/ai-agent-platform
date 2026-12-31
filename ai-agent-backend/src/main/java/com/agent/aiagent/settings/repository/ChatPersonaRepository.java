package com.agent.aiagent.settings.repository;

import com.agent.aiagent.settings.entity.ChatPersona;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ChatPersonaRepository extends JpaRepository<ChatPersona, String> {

    List<ChatPersona> findAllByOrderByUpdatedAtDescIdAsc();
}

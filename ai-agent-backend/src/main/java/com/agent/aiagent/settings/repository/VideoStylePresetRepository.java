package com.agent.aiagent.settings.repository;

import com.agent.aiagent.settings.entity.VideoStylePreset;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface VideoStylePresetRepository
        extends JpaRepository<VideoStylePreset, String> {

    List<VideoStylePreset> findAllByOrderByUpdatedAtDescIdAsc();

    Optional<VideoStylePreset> findByNameKey(String nameKey);
}

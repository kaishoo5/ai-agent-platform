package com.agent.aiagent.settings.repository;

import com.agent.aiagent.settings.entity.VideoStylePreset;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface VideoStylePresetRepository
        extends JpaRepository<VideoStylePreset, String> {

    List<VideoStylePreset> findAllByOrderByUpdatedAtDescIdAsc();

    @Query("select p.name from VideoStylePreset p order by p.updatedAt desc, p.id asc")
    List<String> findAllNames();

    Optional<VideoStylePreset> findByNameKey(String nameKey);
}

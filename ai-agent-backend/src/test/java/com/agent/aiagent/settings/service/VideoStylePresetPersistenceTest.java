package com.agent.aiagent.settings.service;

import com.agent.aiagent.settings.dto.VideoSettingsUpdateRequest;
import com.agent.aiagent.settings.dto.VideoStylePresetCreateRequest;
import com.agent.aiagent.settings.dto.VideoStylePresetNameRequest;
import com.agent.aiagent.settings.dto.VideoStylePresetResponse;
import com.agent.aiagent.settings.entity.AppSetting;
import com.agent.aiagent.settings.entity.VideoStylePreset;
import com.agent.aiagent.settings.repository.AppSettingRepository;
import com.agent.aiagent.settings.repository.VideoStylePresetRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Transactional
class VideoStylePresetPersistenceTest {

    @Autowired
    private VideoStylePresetService service;

    @Autowired
    private VideoStylePresetRepository repository;

    @Autowired
    private AppSettingRepository appSettingRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void 저장한_프리셋을_DB에서_다시_조회하고_기본설정은_변경하지_않는다() {

        Map<String, String> defaults = snapshotSettings();
        String name = "Test " + UUID.randomUUID();

        VideoStylePresetResponse created = service.create(new VideoStylePresetCreateRequest(
                name,
                "UninstalledTitle",
                "",
                new VideoSettingsUpdateRequest.TitleStyleRequest(
                        68, "#FFFFFF", "#000000", 4.0, 0.86, 80, "#000000", 0.0
                ),
                new VideoSettingsUpdateRequest.SubtitleStyleRequest(
                        94, "#FFFFFF", "#101010", 2.5, 0.396, 1480, "#000000", 0.0
                )
        ));

        entityManager.flush();
        entityManager.clear();

        assertThat(service.list())
                .anySatisfy(preset -> {
                    assertThat(preset.id()).isEqualTo(created.id());
                    assertThat(preset.name()).isEqualTo(created.name());
                    assertThat(preset.titleFont()).isEqualTo(created.titleFont());
                    assertThat(preset.titleStyle()).isEqualTo(created.titleStyle());
                    assertThat(preset.subtitleStyle()).isEqualTo(created.subtitleStyle());
                });

        service.rename(created.id(), new VideoStylePresetNameRequest(name + " changed"));
        entityManager.flush();
        entityManager.clear();

        assertThat(repository.findById(created.id())).get()
                .extracting(VideoStylePreset::getName)
                .isEqualTo(name + " changed");

        service.delete(created.id());
        entityManager.flush();
        entityManager.clear();

        assertThat(repository.findById(created.id())).isEmpty();
        assertThat(snapshotSettings()).isEqualTo(defaults);
    }

    @Test
    void 데이터베이스_고유_제약조건으로_동일한_이름_키를_차단한다() {

        String key = UUID.randomUUID().toString();

        repository.saveAndFlush(new VideoStylePreset(
                "Name", key, "", "", "{}", "{}"
        ));

        assertThatThrownBy(() -> repository.saveAndFlush(new VideoStylePreset(
                "NAME", key, "", "", "{}", "{}"
        ))).isInstanceOf(DataIntegrityViolationException.class);
    }

    private Map<String, String> snapshotSettings() {

        return appSettingRepository.findAll().stream()
                .collect(Collectors.toMap(AppSetting::getKey, AppSetting::getValue));
    }
}

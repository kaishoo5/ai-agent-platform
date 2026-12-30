package com.agent.aiagent.settings.service;

import com.agent.aiagent.domain.video.model.VideoSubtitleStyle;
import com.agent.aiagent.domain.video.model.VideoTitleStyle;
import com.agent.aiagent.settings.dto.VideoSettingsUpdateRequest;
import com.agent.aiagent.settings.dto.VideoStylePresetCreateRequest;
import com.agent.aiagent.settings.dto.VideoStylePresetNameRequest;
import com.agent.aiagent.settings.dto.VideoStylePresetResponse;
import com.agent.aiagent.settings.entity.VideoStylePreset;
import com.agent.aiagent.settings.repository.VideoStylePresetRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class VideoStylePresetServiceTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();
    private final VideoStylePresetRepository repository = mock(VideoStylePresetRepository.class);
    private final Map<String, VideoStylePreset> presets = new LinkedHashMap<>();

    private VideoStylePresetService service;

    @BeforeEach
    void setUp() {

        when(repository.findById(anyString()))
                .thenAnswer(invocation -> Optional.ofNullable(
                        presets.get(invocation.getArgument(0))
                ));

        when(repository.findByNameKey(anyString()))
                .thenAnswer(invocation -> presets.values().stream()
                        .filter(preset -> preset.getNameKey().equals(invocation.getArgument(0)))
                        .findFirst());

        when(repository.findAllByOrderByUpdatedAtDescIdAsc())
                .thenAnswer(invocation -> List.copyOf(presets.values()));

        when(repository.saveAndFlush(any(VideoStylePreset.class)))
                .thenAnswer(invocation -> {
                    VideoStylePreset preset = invocation.getArgument(0);
                    presets.put(preset.getId(), preset);
                    return preset;
                });

        doAnswer(invocation -> {
            VideoStylePreset preset = invocation.getArgument(0);
            presets.remove(preset.getId());
            return null;
        }).when(repository).delete(any(VideoStylePreset.class));

        service = new VideoStylePresetService(repository, objectMapper);
    }

    @Test
    void 이름_정확_조회는_동일한_공백과_대소문자_정규화를_사용한다() {

        VideoStylePresetResponse created = service.create(createRequest("Daily News"));

        assertThat(service.requireByName("  DAILY NEWS  ")).isEqualTo(created);
        assertThat(service.requireByName("\u00a0Daily News\uFEFF")).isEqualTo(created);

        assertThatThrownBy(() -> service.requireByName("Daily"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Daily News");

        assertThatThrownBy(() -> service.requireByName("Unknown"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("사용할 수 있는 프리셋")
                .hasMessageContaining("Daily News");
    }

    @Test
    void ID_조회는_이름_변경과_무관하고_삭제된_ID는_실패한다() {

        VideoStylePresetResponse created = service.create(createRequest("Original"));
        assertThat(service.requireById(created.id())).isEqualTo(created);

        VideoStylePresetResponse renamed = service.rename(
                created.id(), new VideoStylePresetNameRequest("Renamed")
        );
        assertThat(service.requireById(created.id())).isEqualTo(renamed);

        service.delete(created.id());
        assertThatThrownBy(() -> service.requireById(created.id()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("다시 선택");

        assertThatThrownBy(() -> service.requireById("Renamed"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("다시 선택");
        assertThatThrownBy(() -> service.requireById(" "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 저장된_프리셋이_없으면_실제_빈_목록을_안내한다() {

        assertThatThrownBy(() -> service.requireByName("Unknown"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("저장된 영상 스타일 프리셋이 없습니다.");

        assertThat(service.list()).isEmpty();
        verify(repository, never()).saveAndFlush(any(VideoStylePreset.class));
    }

    @Test
    void 프리셋_생성_조회_덮어쓰기_이름_변경_삭제() {

        VideoStylePresetResponse created = service.create(createRequest("  Daily  "));
        assertThat(created.name()).isEqualTo("Daily");
        assertThat(UUID.fromString(created.id()).toString()).isEqualTo(created.id());
        assertThat(created.titleFont()).isEqualTo("MissingTitle");
        assertThat(created.subtitleFont()).isEmpty();
        assertThat(created.titleStyle()).isEqualTo(VideoTitleStyle.defaults());
        assertThat(created.subtitleStyle()).isEqualTo(VideoSubtitleStyle.defaults());
        assertThat(created.createdAt()).isNotNull();
        assertThat(service.list()).containsExactly(created);

        VideoStylePresetResponse overwritten = service.overwrite(
                created.id(),
                new VideoSettingsUpdateRequest(
                        "",
                        "MissingSubtitle",
                        new VideoSettingsUpdateRequest.TitleStyleRequest(
                                90, "#123456", "#ffffff", 2.0, 0.7, 400, "#abcdef", 0.5
                        ),
                        new VideoSettingsUpdateRequest.SubtitleStyleRequest(
                                100, "#abcdef", "#101010", 4.0, 0.4, 1200, "#000000", 0.25
                        )
                )
        );

        assertThat(overwritten.id()).isEqualTo(created.id());
        assertThat(overwritten.name()).isEqualTo(created.name());
        assertThat(overwritten.createdAt()).isEqualTo(created.createdAt());
        assertThat(overwritten.titleFont()).isEmpty();
        assertThat(overwritten.subtitleFont()).isEqualTo("MissingSubtitle");
        assertThat(overwritten.titleStyle().positionY()).isEqualTo(400);
        assertThat(overwritten.subtitleStyle().color()).isEqualTo("#ABCDEF");

        VideoStylePresetResponse renamed = service.rename(
                created.id(),
                new VideoStylePresetNameRequest("  Evening  ")
        );

        assertThat(renamed.name()).isEqualTo("Evening");
        assertThat(renamed.titleStyle()).isEqualTo(overwritten.titleStyle());
        assertThat(renamed.subtitleStyle()).isEqualTo(overwritten.subtitleStyle());
        assertThat(renamed.createdAt()).isEqualTo(created.createdAt());

        service.delete(created.id());

        assertThat(service.list()).isEmpty();
    }

    @Test
    void 대소문자와_공백이_다른_중복_이름은_거부한다() {

        VideoStylePresetResponse first = service.create(createRequest("첫 Daily"));

        assertThatThrownBy(() -> service.create(createRequest("  첫 daily  ")))
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT)
                );

        VideoStylePresetResponse second = service.create(createRequest("Second"));

        assertThatThrownBy(() -> service.rename(
                second.id(),
                new VideoStylePresetNameRequest("첫 DAILY")
        )).isInstanceOfSatisfying(
                ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT)
        );

        assertThat(service.rename(first.id(), new VideoStylePresetNameRequest("첫 DAILY")).name())
                .isEqualTo("첫 DAILY");
    }

    @Test
    void 데이터베이스_중복키_충돌도_409로_변환한다() {

        when(repository.saveAndFlush(any(VideoStylePreset.class)))
                .thenThrow(new DataIntegrityViolationException(
                        "duplicate",
                        new SQLException("duplicate entry", "23000", 1062)
                ));

        assertThatThrownBy(() -> service.create(createRequest("Race")))
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT)
                );
    }

    @Test
    void 이름과_스타일이_유효하지_않으면_저장하지_않는다() {

        for (String name : List.of("", "   ", "\u00a0\u3000", "X".repeat(101))) {

            assertBadRequest(() -> service.create(createRequest(name)));
        }

        assertBadRequest(() -> service.create(new VideoStylePresetCreateRequest(
                "Missing style", "", "", null, subtitleStyle()
        )));

        assertBadRequest(() -> service.create(new VideoStylePresetCreateRequest(
                "Invalid title", "", "",
                new VideoSettingsUpdateRequest.TitleStyleRequest(
                        100, "#FFFFFF", "#000000", 4.0, 0.86, 80, "#000000", 0.0
                ),
                subtitleStyle()
        )));

        assertBadRequest(() -> service.create(new VideoStylePresetCreateRequest(
                "Invalid subtitle", "", "", titleStyle(),
                new VideoSettingsUpdateRequest.SubtitleStyleRequest(
                        94.5, "#FFFFFF", "#101010", 2.5, 0.396, 1480, "#000000", 0.0
                )
        )));

        assertBadRequest(() -> service.create(new VideoStylePresetCreateRequest(
                "Missing font field", null, "", titleStyle(), subtitleStyle()
        )));

        verify(repository, never()).saveAndFlush(any(VideoStylePreset.class));
    }

    @Test
    void 존재하지_않는_프리셋_변경과_삭제는_404() {

        String missing = UUID.randomUUID().toString();

        for (Runnable operation : List.<Runnable>of(
                () -> service.overwrite(missing, new VideoSettingsUpdateRequest(
                        "", "", titleStyle(), subtitleStyle()
                )),
                () -> service.rename(missing, new VideoStylePresetNameRequest("New")),
                () -> service.delete(missing)
        )) {

            assertThatThrownBy(operation::run)
                    .isInstanceOfSatisfying(
                            ResponseStatusException.class,
                            error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND)
                    );
        }
    }

    private void assertBadRequest(Runnable operation) {

        assertThatThrownBy(operation::run)
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST)
                );
    }

    private VideoStylePresetCreateRequest createRequest(String name) {

        return new VideoStylePresetCreateRequest(
                name,
                "MissingTitle",
                "",
                titleStyle(),
                subtitleStyle()
        );
    }

    private VideoSettingsUpdateRequest.TitleStyleRequest titleStyle() {

        return new VideoSettingsUpdateRequest.TitleStyleRequest(
                68, "#FFFFFF", "#000000", 4.0, 0.86, 80, "#000000", 0.0
        );
    }

    private VideoSettingsUpdateRequest.SubtitleStyleRequest subtitleStyle() {

        return new VideoSettingsUpdateRequest.SubtitleStyleRequest(
                94, "#FFFFFF", "#101010", 2.5, 0.396, 1480, "#000000", 0.0
        );
    }
}

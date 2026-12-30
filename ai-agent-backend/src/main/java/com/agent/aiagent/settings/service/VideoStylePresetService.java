package com.agent.aiagent.settings.service;

import com.agent.aiagent.domain.video.model.VideoSubtitleStyle;
import com.agent.aiagent.domain.video.model.VideoTitleStyle;
import com.agent.aiagent.settings.dto.VideoSettingsUpdateRequest;
import com.agent.aiagent.settings.dto.VideoStylePresetCreateRequest;
import com.agent.aiagent.settings.dto.VideoStylePresetNameRequest;
import com.agent.aiagent.settings.dto.VideoStylePresetResponse;
import com.agent.aiagent.settings.entity.VideoStylePreset;
import com.agent.aiagent.settings.repository.VideoStylePresetRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class VideoStylePresetService {

    private final VideoStylePresetRepository repository;
    private final ObjectMapper objectMapper;

    public List<VideoStylePresetResponse> list() {

        return repository.findAllByOrderByUpdatedAtDescIdAsc()
                .stream()
                .map(this::toResponse)
                .toList();
    }

    public List<String> listNames() {
        return repository.findAllNames();
    }

    public VideoStylePresetResponse requireByName(String name) {

        String normalized = normalizeName(name);

        if (!normalized.isEmpty() && normalized.length() <= 100) {
            var match = repository.findByNameKey(nameKey(normalized));

            if (match.isPresent()) {
                return toResponse(match.get());
            }
        }

        List<String> availableNames = repository.findAllByOrderByUpdatedAtDescIdAsc()
                .stream()
                .map(VideoStylePreset::getName)
                .toList();

        String message = availableNames.isEmpty()
                ? "저장된 영상 스타일 프리셋이 없습니다."
                : "사용할 수 있는 프리셋: " + availableNames.stream()
                        .map(objectMapper::writeValueAsString)
                        .collect(Collectors.joining(", "));

        throw new IllegalArgumentException(
                "요청한 영상 스타일 프리셋을 찾을 수 없습니다. " + message
        );
    }

    public VideoStylePresetResponse requireById(String id) {

        if (id != null && !id.isBlank()) {
            var match = repository.findById(id);

            if (match.isPresent()) {
                return toResponse(match.get());
            }
        }

        throw new IllegalArgumentException(
                "선택한 영상 스타일 프리셋을 찾을 수 없습니다. 프리셋 목록에서 다시 선택해 주세요."
        );
    }

    @Transactional
    public VideoStylePresetResponse create(VideoStylePresetCreateRequest request) {

        if (request == null) {
            throw badRequest("프리셋 설정이 필요합니다.");
        }

        String name = validateName(request.name());
        String key = nameKey(name);

        PresetStyles styles = validateStyles(
                request.titleFont(),
                request.subtitleFont(),
                request.titleStyle(),
                request.subtitleStyle()
        );

        requireUniqueName(key, null);

        VideoStylePreset preset = new VideoStylePreset(
                name,
                key,
                styles.titleFont(),
                styles.subtitleFont(),
                objectMapper.writeValueAsString(styles.titleStyle()),
                objectMapper.writeValueAsString(styles.subtitleStyle())
        );

        return toResponse(save(preset));
    }

    @Transactional
    public VideoStylePresetResponse overwrite(
            String id,
            VideoSettingsUpdateRequest request
    ) {

        VideoStylePreset preset = find(id);

        if (request == null) {
            throw badRequest("프리셋 설정이 필요합니다.");
        }

        PresetStyles styles = validateStyles(
                request.titleFont(),
                request.subtitleFont(),
                request.titleStyle(),
                request.subtitleStyle()
        );

        preset.overwrite(
                styles.titleFont(),
                styles.subtitleFont(),
                objectMapper.writeValueAsString(styles.titleStyle()),
                objectMapper.writeValueAsString(styles.subtitleStyle())
        );

        return toResponse(save(preset));
    }

    @Transactional
    public VideoStylePresetResponse rename(
            String id,
            VideoStylePresetNameRequest request
    ) {

        VideoStylePreset preset = find(id);

        if (request == null) {
            throw badRequest("프리셋 이름을 입력해야 합니다.");
        }

        String name = validateName(request.name());
        String key = nameKey(name);

        requireUniqueName(key, id);

        preset.rename(name, key);

        return toResponse(save(preset));
    }

    @Transactional
    public void delete(String id) {

        repository.delete(find(id));
    }

    private VideoStylePreset find(String id) {

        if (id == null || id.isBlank()) {
            throw notFound();
        }

        return repository.findById(id)
                .orElseThrow(this::notFound);
    }

    private void requireUniqueName(String key, String id) {

        repository.findByNameKey(key)
                .filter(preset -> !preset.getId().equals(id))
                .ifPresent(preset -> {
                    throw duplicate();
                });
    }

    private VideoStylePreset save(VideoStylePreset preset) {

        try {

            // Flush inside the transaction so a racing unique-key violation
            // is reported as a conflict rather than failing after the response.
            return repository.saveAndFlush(preset);

        } catch (DataIntegrityViolationException exception) {

            Throwable cause = exception;

            while (cause != null) {
                if (cause instanceof SQLException sqlException
                        && sqlException.getErrorCode() == 1062) {
                    throw duplicate();
                }

                cause = cause.getCause();
            }

            throw exception;
        }
    }

    private String validateName(String value) {

        String name = normalizeName(value);

        if (name.isEmpty()) {
            throw badRequest("프리셋 이름을 입력해야 합니다.");
        }

        if (name.length() > 100) {
            throw badRequest("프리셋 이름은 100자 이하여야 합니다.");
        }

        return name;
    }

    private String normalizeName(String value) {

        return value == null
                ? ""
                : value.replaceAll("(?U)^[\\s\\uFEFF]+|[\\s\\uFEFF]+$", "");
    }

    private String nameKey(String name) {

        return name.toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT);
    }

    private PresetStyles validateStyles(
            String titleFont,
            String subtitleFont,
            VideoSettingsUpdateRequest.TitleStyleRequest titleStyle,
            VideoSettingsUpdateRequest.SubtitleStyleRequest subtitleStyle
    ) {

        if (titleStyle == null || subtitleStyle == null) {
            throw badRequest("제목과 자막 스타일을 모두 입력해야 합니다.");
        }

        try {

            return new PresetStyles(
                    validateFont(titleFont),
                    validateFont(subtitleFont),
                    titleStyle.toVideoTitleStyle(),
                    subtitleStyle.toVideoSubtitleStyle()
            );

        } catch (IllegalArgumentException exception) {

            throw badRequest(exception.getMessage());
        }
    }

    private String validateFont(String value) {

        // Presets retain font names even if the corresponding file is unavailable.
        // The existing default settings endpoint still validates font availability.
        if (value == null || value.strip().length() > 500) {
            throw badRequest("프리셋 폰트 이름은 500자 이하여야 합니다.");
        }

        return value.strip();
    }

    private VideoStylePresetResponse toResponse(VideoStylePreset preset) {

        return new VideoStylePresetResponse(
                preset.getId(),
                preset.getName(),
                preset.getTitleFont(),
                preset.getSubtitleFont(),
                objectMapper.readValue(
                        preset.getTitleStyleJson(),
                        VideoTitleStyle.class
                ),
                objectMapper.readValue(
                        preset.getSubtitleStyleJson(),
                        VideoSubtitleStyle.class
                ),
                preset.getCreatedAt(),
                preset.getUpdatedAt()
        );
    }

    private ResponseStatusException badRequest(String message) {

        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private ResponseStatusException duplicate() {

        return new ResponseStatusException(
                HttpStatus.CONFLICT,
                "동일한 이름의 프리셋이 이미 존재합니다."
        );
    }

    private ResponseStatusException notFound() {

        return new ResponseStatusException(
                HttpStatus.NOT_FOUND,
                "프리셋을 찾을 수 없습니다."
        );
    }

    private record PresetStyles(
            String titleFont,
            String subtitleFont,
            VideoTitleStyle titleStyle,
            VideoSubtitleStyle subtitleStyle
    ) {
    }
}

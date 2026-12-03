package com.agent.aiagent.domain.video.service;

import com.agent.aiagent.domain.video.model.VideoFont;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.awt.Font;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class VideoFontService {

    private final FontProvider fontProvider;

    public List<VideoFont> listFonts() {

        Map<String, VideoFont> fonts =
                new LinkedHashMap<>();

        for (Path path : fontProvider.listFontFiles()) {

            readFont(path).ifPresent(font -> {

                String key = font.postScriptName()
                        .toLowerCase(Locale.ROOT);

                fonts.putIfAbsent(key, font);
            });
        }

        List<VideoFont> result = fonts.values()
                .stream()
                .sorted(
                        Comparator.comparing(
                                VideoFont::family,
                                String.CASE_INSENSITIVE_ORDER
                        ).thenComparing(
                                VideoFont::fullName,
                                String.CASE_INSENSITIVE_ORDER
                        )
                )
                .toList();

        log.info(
                "영상 폰트 목록 조회 완료. fontCount={}",
                result.size()
        );

        return result;
    }

    public Optional<VideoFont> findFont(String name) {

        if (name == null || name.isBlank()) {
            return Optional.empty();
        }

        String keyword = normalize(name);

        List<VideoFont> fonts = listFonts();

        Optional<VideoFont> exactMatch = fonts.stream()
                .filter(font ->
                        normalize(font.id()).equals(keyword)
                                || normalize(font.fullName()).equals(keyword)
                                || normalize(font.postScriptName()).equals(keyword)
                                || normalize(font.fileName()).equals(keyword)
                )
                .findFirst();

        if (exactMatch.isPresent()) {
            return exactMatch;
        }

        List<VideoFont> familyMatches = fonts.stream()
                .filter(font ->
                        normalize(font.family()).equals(keyword)
                )
                .toList();

        if (familyMatches.size() == 1) {
            return Optional.of(familyMatches.getFirst());
        }

        if (familyMatches.size() > 1) {

            return familyMatches.stream()
                    .filter(font ->
                            normalize(font.fullName())
                                    .endsWith("regular")
                                    || normalize(font.fullName())
                                    .equals(keyword)
                    )
                    .findFirst();
        }

        return Optional.empty();
    }

    public VideoFont requireFont(String name) {

        return findFont(name)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "사용할 폰트를 찾을 수 없습니다: " + name
                        )
                );
    }

    private Optional<VideoFont> readFont(Path path) {

        try {

            Font font = Font.createFont(
                    Font.TRUETYPE_FONT,
                    path.toFile()
            );

            String family = font.getFamily(Locale.KOREAN);

            String fullName = font.getFontName(Locale.KOREAN);

            String postScriptName = font.getPSName();

            String id = UUID.nameUUIDFromBytes(
                    postScriptName.getBytes(
                            StandardCharsets.UTF_8
                    )
            ).toString();

            return Optional.of(
                    new VideoFont(
                            id,
                            family,
                            fullName,
                            postScriptName,
                            path.getFileName().toString(),
                            path
                    )
            );

        } catch (Exception exception) {

            log.warn(
                    "폰트 정보 추출 실패. path={}, message={}",
                    path,
                    exception.getMessage()
            );

            return Optional.empty();
        }
    }

    private String normalize(String value) {

        if (value == null) {
            return "";
        }

        return value
                .toLowerCase(Locale.ROOT)
                .replaceAll("[\\s_\\-]", "")
                .trim();
    }
}
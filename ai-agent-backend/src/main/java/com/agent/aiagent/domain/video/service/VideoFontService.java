package com.agent.aiagent.domain.video.service;

import com.agent.aiagent.domain.video.model.VideoFont;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.awt.Font;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class VideoFontService {

    private static final List<String> ALIAS_PREFIXES = List.of(
            "나눔손글씨",
            "배달의민족"
    );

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

    public Optional<Path> findPreviewFontFile(String fontId) {

        if (fontId == null) {
            return Optional.empty();
        }

        try {

            if (!UUID.fromString(fontId).toString().equals(fontId)) {
                return Optional.empty();
            }

        } catch (IllegalArgumentException exception) {

            return Optional.empty();
        }

        try {

            return listFonts().stream()
                    .filter(font -> font.id().equals(fontId))
                    .findFirst()
                    .flatMap(font -> fontProvider.resolvePreviewFile(font.path()));

        } catch (IllegalStateException | UncheckedIOException | SecurityException exception) {

            log.warn("미리보기 폰트 파일을 조회하지 못했습니다.");
            return Optional.empty();
        }
    }

    public Optional<VideoFont> findFont(String name) {

        if (name == null || name.isBlank()) {
            return Optional.empty();
        }

        String keyword = normalize(name);

        if (keyword.isBlank()) {
            return Optional.empty();
        }

        List<VideoFont> fonts = listFonts();

        // 1. Font ID 정확히 일치
        List<VideoFont> idMatches = findExactMatches(
                fonts,
                keyword,
                VideoFont::id
        );

        if (!idMatches.isEmpty()) {
            return resolveMatches(name, idMatches, "ID");
        }

        // 2. Full Name 정확히 일치
        List<VideoFont> fullNameMatches = findExactMatches(
                fonts,
                keyword,
                VideoFont::fullName
        );

        if (!fullNameMatches.isEmpty()) {
            return resolveMatches(
                    name,
                    fullNameMatches,
                    "FULL_NAME"
            );
        }

        // 3. PostScript Name 정확히 일치
        List<VideoFont> postScriptMatches = findExactMatches(
                fonts,
                keyword,
                VideoFont::postScriptName
        );

        if (!postScriptMatches.isEmpty()) {
            return resolveMatches(
                    name,
                    postScriptMatches,
                    "POST_SCRIPT_NAME"
            );
        }

        // 4. 파일명 정확히 일치
        List<VideoFont> fileNameMatches = findExactMatches(
                fonts,
                keyword,
                VideoFont::fileName
        );

        if (!fileNameMatches.isEmpty()) {
            return resolveMatches(
                    name,
                    fileNameMatches,
                    "FILE_NAME"
            );
        }

        // 5. 확장자를 제외한 파일명 일치
        List<VideoFont> fileBaseNameMatches = fonts.stream()
                .filter(font ->
                        normalize(
                                removeExtension(font.fileName())
                        ).equals(keyword)
                )
                .toList();

        if (!fileBaseNameMatches.isEmpty()) {
            return resolveMatches(
                    name,
                    fileBaseNameMatches,
                    "FILE_BASE_NAME"
            );
        }

        // 6. Family 정확히 일치
        List<VideoFont> familyMatches = findExactMatches(
                fonts,
                keyword,
                VideoFont::family
        );

        if (!familyMatches.isEmpty()) {

            if (familyMatches.size() == 1) {
                return resolveMatches(
                        name,
                        familyMatches,
                        "FAMILY"
                );
            }

            List<VideoFont> regularMatches = familyMatches.stream()
                    .filter(font ->
                            normalize(font.fullName())
                                    .endsWith("regular")
                                    || normalize(font.fullName())
                                    .equals(keyword)
                    )
                    .toList();

            if (!regularMatches.isEmpty()) {
                return resolveMatches(
                        name,
                        regularMatches,
                        "FAMILY_REGULAR"
                );
            }

            return resolveMatches(
                    name,
                    familyMatches,
                    "FAMILY"
            );
        }

        // 7. 별칭 정확히 일치
        List<VideoFont> aliasMatches = fonts.stream()
                .filter(font ->
                        createAliases(font).contains(keyword)
                )
                .toList();

        if (!aliasMatches.isEmpty()) {
            return resolveMatches(
                    name,
                    aliasMatches,
                    "ALIAS"
            );
        }

        // 너무 짧은 검색어는 부분 일치 검색에서 제외
        if (keyword.length() < 2) {
            return Optional.empty();
        }

        // 8. 부분 일치 검색
        List<VideoFont> partialMatches = fonts.stream()
                .filter(font ->
                        matchesPartial(font, keyword)
                )
                .toList();

        if (!partialMatches.isEmpty()) {
            return resolveMatches(
                    name,
                    partialMatches,
                    "PARTIAL"
            );
        }

        log.warn(
                "영상 폰트 검색 실패. requestedFont={}",
                name
        );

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

    private List<VideoFont> findExactMatches(
            List<VideoFont> fonts,
            String keyword,
            Function<VideoFont, String> extractor
    ) {

        return fonts.stream()
                .filter(font ->
                        normalize(extractor.apply(font))
                                .equals(keyword)
                )
                .toList();
    }

    private Optional<VideoFont> resolveMatches(
            String requestedName,
            List<VideoFont> matches,
            String matchType
    ) {

        if (matches.isEmpty()) {
            return Optional.empty();
        }

        if (matches.size() == 1) {

            VideoFont font = matches.getFirst();

            log.info(
                    "영상 폰트 검색 완료. requestedFont={}, matchedFont={}, matchType={}, postScriptName={}",
                    requestedName,
                    font.fullName(),
                    matchType,
                    font.postScriptName()
            );

            return Optional.of(font);
        }

        String candidates = matches.stream()
                .limit(10)
                .map(font ->
                        font.fullName()
                                + " ("
                                + font.postScriptName()
                                + ")"
                )
                .collect(Collectors.joining(", "));

        if (matches.size() > 10) {
            candidates += " 외 "
                    + (matches.size() - 10)
                    + "개";
        }

        log.warn(
                "영상 폰트 검색 결과 중복. requestedFont={}, matchType={}, candidateCount={}, candidates={}",
                requestedName,
                matchType,
                matches.size(),
                candidates
        );

        throw new IllegalArgumentException(
                "요청한 폰트와 일치하는 폰트가 여러 개입니다: "
                        + requestedName
                        + ". 정확한 폰트 이름 또는 PostScript Name을 지정해 주세요. 후보: "
                        + candidates
        );
    }

    private Set<String> createAliases(VideoFont font) {

        Set<String> aliases = new LinkedHashSet<>();

        addAliases(aliases, font.family());
        addAliases(aliases, font.fullName());
        addAliases(
                aliases,
                removeExtension(font.fileName())
        );

        return aliases;
    }

    private void addAliases(
            Set<String> aliases,
            String value
    ) {

        String normalized = normalize(value);

        if (normalized.isBlank()) {
            return;
        }

        // 전체 폰트 이름의 '체' 접미어 변형 지원
        aliases.add(normalized);

        if (normalized.endsWith("체")) {

            if (normalized.length() > 1) {
                aliases.add(
                        normalized.substring(
                                0,
                                normalized.length() - 1
                        )
                );
            }

        } else {
            aliases.add(normalized + "체");
        }

        // 공통 접두어를 제거한 별칭 생성
        for (String prefix : ALIAS_PREFIXES) {

            String normalizedPrefix = normalize(prefix);

            if (!normalized.startsWith(normalizedPrefix)) {
                continue;
            }

            String alias = normalized.substring(
                    normalizedPrefix.length()
            );

            if (alias.isBlank()) {
                continue;
            }

            aliases.add(alias);

            if (alias.endsWith("체")) {

                if (alias.length() > 1) {
                    aliases.add(
                            alias.substring(
                                    0,
                                    alias.length() - 1
                            )
                    );
                }

            } else {
                aliases.add(alias + "체");
            }
        }
    }

    private boolean matchesPartial(
            VideoFont font,
            String keyword
    ) {

        if (normalize(font.family()).contains(keyword)) {
            return true;
        }

        if (normalize(font.fullName()).contains(keyword)) {
            return true;
        }

        if (normalize(font.postScriptName()).contains(keyword)) {
            return true;
        }

        if (normalize(
                removeExtension(font.fileName())
        ).contains(keyword)) {
            return true;
        }

        return createAliases(font).stream()
                .anyMatch(alias ->
                        alias.contains(keyword)
                );
    }

    private String removeExtension(String fileName) {

        if (fileName == null || fileName.isBlank()) {
            return "";
        }

        return fileName.replaceFirst(
                "(?i)\\.(ttf|otf)$",
                ""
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

    public List<VideoFont> searchFonts(String keyword) {

        List<VideoFont> fonts = listFonts();

        if (keyword == null || keyword.isBlank()) {
            return fonts;
        }

        String normalizedKeyword = normalize(keyword);

        if (normalizedKeyword.isBlank()) {
            return fonts;
        }

        List<VideoFont> result = fonts.stream()
                .filter(font ->
                        normalize(font.id())
                                .equals(normalizedKeyword)

                                || normalize(font.fileName())
                                .equals(normalizedKeyword)

                                || matchesPartial(
                                font,
                                normalizedKeyword
                        )
                )
                .toList();

        log.info(
                "영상 폰트 목록 검색 완료. keyword={}, totalCount={}, matchedCount={}",
                keyword,
                fonts.size(),
                result.size()
        );

        return result;
    }
}
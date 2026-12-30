package com.agent.aiagent.domain.video.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Slf4j
@Component
public class LocalFontProvider implements FontProvider {

    private final Path fontDirectory;

    public LocalFontProvider(
            @Value("${app.video.font.directory}") String fontDirectory
    ) {
        this.fontDirectory = Path.of(fontDirectory)
                .toAbsolutePath()
                .normalize();
    }

    @Override
    public List<Path> listFontFiles() {

        if (!Files.isDirectory(fontDirectory)) {
            log.warn(
                    "폰트 디렉터리가 존재하지 않습니다. directory={}",
                    fontDirectory
            );

            return List.of();
        }

        try (var paths = Files.walk(fontDirectory)) {

            return paths
                    .filter(Files::isRegularFile)
                    .filter(this::isSupportedFont)
                    .sorted()
                    .toList();

        } catch (IOException exception) {

            throw new IllegalStateException(
                    "폰트 파일 목록 조회 실패",
                    exception
            );
        }
    }

    @Override
    public Optional<Path> resolvePreviewFile(Path path) {

        if (path == null) {
            return Optional.empty();
        }

        try {

            Path candidate = path.toAbsolutePath().normalize();

            if (!candidate.startsWith(fontDirectory)
                    || candidate.equals(fontDirectory)
                    || !isSupportedFont(candidate)) {
                return Optional.empty();
            }

            Path current = fontDirectory;

            for (Path part : fontDirectory.relativize(candidate)) {
                current = current.resolve(part);

                if (Files.isSymbolicLink(current)) {
                    return Optional.empty();
                }
            }

            Path realRoot = fontDirectory.toRealPath();
            Path realCandidate = candidate.toRealPath();

            if (!realCandidate.startsWith(realRoot)
                    || !isSupportedFont(realCandidate)
                    || !Files.isRegularFile(realCandidate, LinkOption.NOFOLLOW_LINKS)
                    || !Files.isReadable(realCandidate)) {
                return Optional.empty();
            }

            return Optional.of(realCandidate);

        } catch (IOException | SecurityException exception) {

            return Optional.empty();
        }
    }

    private boolean isSupportedFont(Path path) {

        String fileName = path.getFileName()
                .toString()
                .toLowerCase(Locale.ROOT);

        return fileName.endsWith(".ttf")
                || fileName.endsWith(".otf");
    }
}
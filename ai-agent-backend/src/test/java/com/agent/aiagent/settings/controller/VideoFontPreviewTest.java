package com.agent.aiagent.settings.controller;

import com.agent.aiagent.domain.video.model.VideoFont;
import com.agent.aiagent.domain.video.service.LocalFontProvider;
import com.agent.aiagent.domain.video.service.VideoFontService;
import com.agent.aiagent.settings.service.RuntimeSettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

class VideoFontPreviewTest {

    private static final String FONT_ID = "5a7e34d6-278e-38ac-a0de-68a872c65e64";
    private static final byte[] FONT_BYTES = {1, 2, 3, 4};

    @TempDir
    Path tempDirectory;

    private Path fontDirectory;
    private VideoFontService fontService;
    private RuntimeSettingsController controller;

    @BeforeEach
    void setUp() throws IOException {

        fontDirectory = Files.createDirectory(tempDirectory.resolve("fonts"));
        fontService = spy(new VideoFontService(
                new LocalFontProvider(fontDirectory.toString())
        ));
        controller = new RuntimeSettingsController(
                mock(RuntimeSettingsService.class),
                fontService
        );
    }

    @Test
    void 카탈로그_ID로_TTF와_OTF_파일을_스트리밍한다() throws IOException {

        for (String extension : List.of("ttf", "OTF")) {

            Path path = Files.write(
                    fontDirectory.resolve("preview." + extension),
                    FONT_BYTES
            );
            listFont(path);

            ResponseEntity<Resource> response = controller.getVideoFontFile(FONT_ID);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(response.getHeaders().getContentType())
                    .isEqualTo(MediaType.parseMediaType(
                            extension.equals("ttf") ? "font/ttf" : "font/otf"
                    ));
            assertThat(response.getHeaders().getCacheControl())
                    .contains("private", "max-age=3600");
            assertThat(response.getHeaders().getFirst("X-Content-Type-Options"))
                    .isEqualTo("nosniff");

            try (var stream = response.getBody().getInputStream()) {

                assertThat(stream.readAllBytes()).isEqualTo(FONT_BYTES);
            }
        }
    }

    @Test
    void 등록되지_않은_ID나_파일명과_경로로는_조회하지_못한다() throws IOException {

        Path path = Files.write(fontDirectory.resolve("preview.ttf"), FONT_BYTES);
        listFont(path);

        for (String unknown : List.of(
                UUID.randomUUID().toString(),
                FONT_ID.toUpperCase(java.util.Locale.ROOT),
                "Preview Family",
                "preview.ttf",
                "../preview.ttf",
                path.toString()
        )) {

            assertThat(controller.getVideoFontFile(unknown).getStatusCode())
                    .isEqualTo(HttpStatus.NOT_FOUND);
        }
    }

    @Test
    void 누락된_파일이나_허용하지_않는_확장자_및_디렉터리는_조회하지_못한다()
            throws IOException {

        Path outside = Files.write(tempDirectory.resolve("outside.ttf"), FONT_BYTES);
        Path unsupported = Files.write(fontDirectory.resolve("preview.txt"), FONT_BYTES);
        Path directory = Files.createDirectory(fontDirectory.resolve("directory.ttf"));
        Path missing = fontDirectory.resolve("missing.ttf");

        for (Path path : List.of(outside, unsupported, directory, missing)) {

            listFont(path);
            assertThat(controller.getVideoFontFile(FONT_ID).getStatusCode())
                    .isEqualTo(HttpStatus.NOT_FOUND);
        }
    }

    @Test
    void 읽기_권한이_없는_폰트_파일은_조회하지_못한다() throws IOException {

        Path path = Files.write(fontDirectory.resolve("unreadable.ttf"), FONT_BYTES);

        assumeTrue(Files.getFileStore(path)
                        .supportsFileAttributeView("posix"),
                "POSIX 권한 테스트 환경이 필요합니다.");

        var permissions = Files.getPosixFilePermissions(path);

        try {

            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("---------"));
            assumeTrue(!Files.isReadable(path), "읽기 제한을 적용할 수 있는 환경이 필요합니다.");

            listFont(path);
            assertThat(controller.getVideoFontFile(FONT_ID).getStatusCode())
                    .isEqualTo(HttpStatus.NOT_FOUND);

        } finally {

            Files.setPosixFilePermissions(path, permissions);
        }
    }

    @Test
    void 심볼릭링크를_통한_외부_파일이나_내부_디렉터리는_조회하지_못한다()
            throws IOException {

        Path outside = Files.write(tempDirectory.resolve("outside.ttf"), FONT_BYTES);
        Path nested = Files.createDirectory(fontDirectory.resolve("nested"));
        Files.write(nested.resolve("preview.ttf"), FONT_BYTES);

        Path link = fontDirectory.resolve("linked.ttf");
        Path linkedDirectory = fontDirectory.resolve("linked-directory");

        try {

            Files.createSymbolicLink(link, outside);
            Files.createSymbolicLink(linkedDirectory, nested);

        } catch (IOException | UnsupportedOperationException | SecurityException exception) {

            assumeTrue(false, "심볼릭 링크를 지원하는 테스트 환경이 필요합니다.");
        }

        for (Path path : List.of(link, linkedDirectory.resolve("preview.ttf"))) {

            listFont(path);
            assertThat(controller.getVideoFontFile(FONT_ID).getStatusCode())
                    .isEqualTo(HttpStatus.NOT_FOUND);
        }
    }

    private void listFont(Path path) {

        // 폰트 메타데이터 파싱과 무관하게, 카탈로그 조회 및 실제 로컬 파일 검증을 테스트한다.
        VideoFont font = new VideoFont(
                FONT_ID,
                "Preview Family",
                "Preview Full Name",
                "PreviewPS",
                path.getFileName().toString(),
                path
        );

        doReturn(List.of(font)).when(fontService).listFonts();
    }
}

package com.agent.aiagent.domain.video.service;

import com.agent.aiagent.domain.video.model.VideoFont;
import com.agent.aiagent.domain.video.model.VideoTitleStyle;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Locale;

@Slf4j
@Component
@RequiredArgsConstructor
public class VideoShortsTitleRenderer {

    private static final int WIDTH = 1080;
    private static final int HEIGHT = 240;
    private static final int MIN_FONT_SIZE = 44;
    private static final int HORIZONTAL_PADDING = 60;

    private static final String CUSTOM_FONT_FAMILY =
            "VideoTitleCustomFont";

    private static final String DEFAULT_FONT_FAMILY =
            "\"Malgun Gothic\", \"Segoe UI Emoji\", \"Noto Color Emoji\", sans-serif";

    private final VideoFontService videoFontService;

    public Path render(String title, Path outputDirectory) {

        return render(
                title,
                outputDirectory,
                null,
                VideoTitleStyle.defaults()
        );
    }

    public Path render(
            String title,
            Path outputDirectory,
            String fontName
    ) {

        return render(
                title,
                outputDirectory,
                fontName,
                VideoTitleStyle.defaults()
        );
    }

    public Path render(
            String title,
            Path outputDirectory,
            String fontName,
            VideoTitleStyle titleStyle
    ) {

        if (title == null || title.isBlank()) {
            return null;
        }

        VideoTitleStyle resolvedStyle =
                titleStyle == null
                        ? VideoTitleStyle.defaults()
                        : titleStyle;

        VideoFont selectedFont = resolveFont(fontName);

        String html = buildHtml(
                title,
                selectedFont,
                resolvedStyle
        );

        try {
            Files.createDirectories(outputDirectory);
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "쇼츠 제목 출력 폴더 생성 실패",
                    exception
            );
        }

        Path outputPath;

        try {
            outputPath = Files.createTempFile(
                    outputDirectory,
                    "shorts_title_",
                    ".png"
            );
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "쇼츠 제목 PNG 경로 생성 실패",
                    exception
            );
        }

        log.info(
                "쇼츠 제목 스타일 적용. fontSize={}, color={}, "
                        + "outlineColor={}, outlineWidth={}, "
                        + "outlineOpacity={}, backgroundColor={}, "
                        + "backgroundOpacity={}, positionY={}",
                resolvedStyle.fontSize(),
                resolvedStyle.color(),
                resolvedStyle.outlineColor(),
                resolvedStyle.outlineWidth(),
                resolvedStyle.outlineOpacity(),
                resolvedStyle.backgroundColor(),
                resolvedStyle.backgroundOpacity(),
                resolvedStyle.positionY()
        );

        // Playwright 객체는 스레드 안전하지 않으므로
        // 각 호출에서 독립적으로 사용한다.
        try (Playwright playwright = Playwright.create()) {

            Browser browser = playwright.chromium().launch(
                    new BrowserType.LaunchOptions()
                            .setHeadless(true)
            );

            try {

                Page page = browser.newPage(
                        new Browser.NewPageOptions()
                                .setViewportSize(WIDTH, HEIGHT)
                                .setDeviceScaleFactor(1)
                );

                try {

                    page.setContent(html);

                    if (selectedFont != null) {
                        loadCustomFont(
                                page,
                                resolvedStyle.fontSize()
                        );
                    }

                    int actualFontSize = fitTitle(page);

                    log.info(
                            "쇼츠 제목 글자 크기 보정 완료. "
                                    + "requestedFontSize={}, actualFontSize={}",
                            resolvedStyle.fontSize(),
                            actualFontSize
                    );

                    page.screenshot(
                            new Page.ScreenshotOptions()
                                    .setPath(outputPath)
                                    .setOmitBackground(true)
                    );

                } finally {
                    page.close();
                }

            } finally {
                browser.close();
            }

        } catch (RuntimeException exception) {

            try {
                Files.deleteIfExists(outputPath);
            } catch (IOException cleanupException) {

                log.warn(
                        "실패한 제목 PNG 삭제 실패: {}",
                        outputPath,
                        cleanupException
                );
            }

            throw new IllegalStateException(
                    "쇼츠 제목 PNG 생성 실패",
                    exception
            );
        }

        log.info(
                "쇼츠 제목 PNG 생성 완료. "
                        + "title={}, font={}, outputPath={}",
                title,
                selectedFont == null
                        ? "DEFAULT"
                        : selectedFont.fullName(),
                outputPath
        );

        return outputPath;
    }

    private int fitTitle(Page page) {

        Object result = page.evaluate("""
                async (minFontSize) => {

                    await document.fonts.ready;

                    const title =
                        document.querySelector('.title');

                    const words =
                        title.textContent.trim().split(/\\s+/);

                    const computedStyle =
                        getComputedStyle(title);

                    const family =
                        computedStyle.fontFamily;

                    const weight =
                        computedStyle.fontWeight;

                    const outlineWidth =
                        parseFloat(
                            computedStyle.webkitTextStrokeWidth
                        ) || 0;

                    const lineHeightRatio = 1.18;

                    const maxWidth =
                        title.clientWidth - outlineWidth;

                    const maxHeight =
                        title.parentElement.clientHeight
                        - outlineWidth;

                    const canvas =
                        document.createElement('canvas');

                    const context =
                        canvas.getContext('2d');

                    function layout(size) {

                        context.font =
                            `${weight} ${size}px ${family}`;

                        const measure = value =>
                            context.measureText(value).width;

                        const fullText = words.join(' ');

                        const fullWidth = measure(fullText);

                        if (words.length < 2) {

                            return {
                                lines: [fullText],
                                width: fullWidth
                            };
                        }

                        let best = null;

                        for (
                            let index = 1;
                            index < words.length;
                            index++
                        ) {

                            const first =
                                words.slice(0, index).join(' ');

                            const second =
                                words.slice(index).join(' ');

                            const width = Math.max(
                                measure(first),
                                measure(second)
                            );

                            if (!best || width < best.width) {

                                best = {
                                    lines: [first, second],
                                    width
                                };
                            }
                        }

                        return best;
                    }

                    function exceedsBounds(selected, size) {

                        const height =
                            selected.lines.length
                            * size
                            * lineHeightRatio;

                        return selected.width > maxWidth
                            || height > maxHeight;
                    }

                    let fontSize =
                        parseInt(computedStyle.fontSize, 10);

                    let selected = layout(fontSize);

                    while (
                        exceedsBounds(selected, fontSize)
                        && fontSize > minFontSize
                    ) {

                        fontSize = Math.max(
                            minFontSize,
                            fontSize - 2
                        );

                        selected = layout(fontSize);
                    }

                    title.style.fontSize =
                        fontSize + 'px';

                    title.replaceChildren();

                    for (const line of selected.lines) {

                        const span =
                            document.createElement('span');

                        span.className = 'title-line';
                        span.textContent = line;

                        title.appendChild(span);
                    }

                    return fontSize;
                }
                """, MIN_FONT_SIZE);

        if (result instanceof Number number) {
            return number.intValue();
        }

        throw new IllegalStateException(
                "쇼츠 제목 글자 크기 보정 결과 확인 실패"
        );
    }

    private VideoFont resolveFont(String fontName) {

        if (fontName == null || fontName.isBlank()) {
            return null;
        }

        VideoFont font =
                videoFontService.requireFont(fontName);

        log.info(
                "쇼츠 제목 폰트 선택 완료. "
                        + "requestedFont={}, fullName={}, fileName={}",
                fontName,
                font.fullName(),
                font.fileName()
        );

        return font;
    }

    private void loadCustomFont(
            Page page,
            int fontSize
    ) {

        page.evaluate("""
                async (fontSize) => {

                    const fonts = await document.fonts.load(
                        `400 ${fontSize}px "VideoTitleCustomFont"`
                    );

                    if (
                        fonts.length === 0
                        || fonts.some(font => font.status !== 'loaded')
                    ) {
                        throw new Error(
                            '사용자 지정 제목 폰트 로딩 실패'
                        );
                    }

                    await document.fonts.ready;
                }
                """, fontSize);
    }

    private String buildFontFaceCss(VideoFont font) {

        if (font == null) {
            return "";
        }

        try {

            byte[] fontBytes =
                    Files.readAllBytes(font.path());

            String encodedFont =
                    Base64.getEncoder()
                            .encodeToString(fontBytes);

            String fileName =
                    font.fileName()
                            .toLowerCase(Locale.ROOT);

            boolean openType =
                    fileName.endsWith(".otf");

            String mimeType =
                    openType ? "font/otf" : "font/ttf";

            String format =
                    openType ? "opentype" : "truetype";

            return """
                    @font-face {
                        font-family: "%s";
                        src: url("data:%s;base64,%s") format("%s");
                        font-weight: 400;
                        font-style: normal;
                        font-display: block;
                    }
                    """.formatted(
                    CUSTOM_FONT_FAMILY,
                    mimeType,
                    encodedFont,
                    format
            );

        } catch (IOException exception) {

            throw new IllegalStateException(
                    "제목 폰트 파일 로딩 실패: "
                            + font.fileName(),
                    exception
            );
        }
    }

    private String buildHtml(
            String title,
            VideoFont selectedFont,
            VideoTitleStyle titleStyle
    ) {

        String safeTitle = escapeHtml(title);

        String fontFaceCss =
                buildFontFaceCss(selectedFont);

        String fontFamily =
                selectedFont == null
                        ? DEFAULT_FONT_FAMILY
                        : "\"" + CUSTOM_FONT_FAMILY + "\", "
                        + DEFAULT_FONT_FAMILY;

        int fontWeight =
                selectedFont == null ? 700 : 400;

        String outlineColor = toRgba(
                titleStyle.outlineColor(),
                titleStyle.outlineOpacity()
        );

        String backgroundColor = toRgba(
                titleStyle.backgroundColor(),
                titleStyle.backgroundOpacity()
        );

        return """
                <!doctype html>
                <html lang="ko">
                <head>
                    <meta charset="UTF-8">
                    <style>

                        %s

                        * {
                            box-sizing: border-box;
                        }

                        html, body {
                            width: %dpx;
                            height: %dpx;
                            margin: 0;
                            padding: 0;
                            background: transparent;
                        }

                        .title-container {
                            width: 100%%;
                            height: 100%%;
                            display: flex;
                            justify-content: center;
                            align-items: center;
                            padding: 0 %dpx;
                            background: %s;
                        }

                        .title {
                            width: 100%%;
                            text-align: center;
                            font-family: %s;
                            font-size: %dpx;
                            font-weight: %d;
                            line-height: 1.18;
                            color: %s;
                            -webkit-text-stroke: %spx %s;
                            paint-order: stroke fill;
                        }

                        .title-line {
                            display: block;
                            white-space: nowrap;
                        }

                    </style>
                </head>
                <body>
                    <div class="title-container">
                        <div class="title">%s</div>
                    </div>
                </body>
                </html>
                """.formatted(
                fontFaceCss,
                WIDTH,
                HEIGHT,
                HORIZONTAL_PADDING,
                backgroundColor,
                fontFamily,
                titleStyle.fontSize(),
                fontWeight,
                titleStyle.color(),
                Double.toString(titleStyle.outlineWidth()),
                outlineColor,
                safeTitle
        );
    }

    private String toRgba(
            String hexColor,
            double opacity
    ) {

        int red = Integer.parseInt(
                hexColor.substring(1, 3),
                16
        );

        int green = Integer.parseInt(
                hexColor.substring(3, 5),
                16
        );

        int blue = Integer.parseInt(
                hexColor.substring(5, 7),
                16
        );

        return String.format(
                Locale.ROOT,
                "rgba(%d, %d, %d, %.4f)",
                red,
                green,
                blue,
                opacity
        );
    }

    private String escapeHtml(String value) {

        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
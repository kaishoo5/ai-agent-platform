import {useEffect, useMemo, useRef, useState} from "react";
import type {KeyboardEvent, PointerEvent} from "react";

import {getVideoFontFile} from "../../api/settingsApi";
import type {
    VideoFont,
    VideoSubtitleStyle,
    VideoTitleStyle,
} from "../../types/settings";
import "../../styles/videoPreview.css";

interface VideoStylePreviewProps {
    titleStyle: VideoTitleStyle;
    subtitleStyle: VideoSubtitleStyle;
    titleFont: VideoFont | null;
    subtitleFont: VideoFont | null;
    titleFontName: string;
    subtitleFontName: string;
    hasInvalidFields: boolean;
    disabled: boolean;
    onPositionChange: (target: PreviewTarget, positionY: number) => void;
}

interface PreviewFontResult {
    id: string;
    family: string | null;
}

type PreviewTarget = "title" | "subtitle";

interface PositionDrag {
    target: PreviewTarget;
    pointerId: number;
    grabOffset: number;
    lastPositionY: number;
}

const STAGE_WIDTH = 1080;
const STAGE_HEIGHT = 1920;
const MAX_POSITION_Y: Record<PreviewTarget, number> = {
    title: 1680,
    subtitle: STAGE_HEIGHT,
};
const TARGET_LABEL: Record<PreviewTarget, string> = {
    title: "제목",
    subtitle: "자막",
};
const TITLE_HEIGHT = 240;
const TITLE_PADDING = 60;
const TITLE_LINE_HEIGHT = 1.18;
const MIN_TITLE_FONT_SIZE = 44;
const DEFAULT_FONT_FAMILY =
    '"Malgun Gothic", "Segoe UI Emoji", "Noto Color Emoji", sans-serif';

const fontCache = new Map<string, Promise<string>>();
let nextFontFamily = 0;

function loadPreviewFont(id: string): Promise<string> {
    const cached = fontCache.get(id);

    if (cached) {
        return cached;
    }

    const family = `VideoPreviewFont${nextFontFamily++}`;
    const loading = getVideoFontFile(id).then(async (data) => {
        const font = new FontFace(
            family,
            data,
            {weight: "400", style: "normal"},
        );
        await font.load();
        document.fonts.add(font);
        return family;
    }).catch((error) => {
        // A failed request may be retried when the user selects the font again.
        fontCache.delete(id);
        throw error;
    });

    fontCache.set(id, loading);
    return loading;
}

function usePreviewFont(
    font: VideoFont | null,
    fontName: string,
) {
    const id = font?.id;
    const [result, setResult] =
        useState<PreviewFontResult | null>(null);

    useEffect(() => {
        if (!id) {
            return;
        }

        let active = true;

        loadPreviewFont(id)
            .then((family) => {
                if (active) {
                    setResult({id, family});
                }
            })
            .catch(() => {
                if (active) {
                    setResult({id, family: null});
                }
            });

        return () => {
            active = false;
        };
    }, [id]);

    const family =
        fontName && id && result?.id === id
            ? result.family
            : null;

    return {
        family: family
            ? `"${family}", ${DEFAULT_FONT_FAMILY}`
            : DEFAULT_FONT_FAMILY,
        weight: family ? 400 : 700,
        status: !fontName
            ? "시스템 기본 폰트"
            : !id
                ? "폰트 정보 없음 · 기본 폰트로 표시"
                : result?.id !== id
                    ? "폰트 로딩 중 · 기본 폰트로 표시"
                    : family
                        ? `${font?.fullName || fontName} 로드 완료`
                        : "폰트 로드 실패 · 기본 폰트로 표시",
    };
}

// A container query unit is one percent of the displayed 1080-wide stage.
function stageUnits(value: number): string {
    return `${value * 100 / STAGE_WIDTH}cqw`;
}

function clampPositionY(target: PreviewTarget, value: number): number {
    return Math.min(MAX_POSITION_Y[target], Math.max(0, Math.round(value)));
}

function pointerStageY(clientY: number, stage: HTMLDivElement): number | null {
    const bounds = stage.getBoundingClientRect();

    return bounds.height > 0
        ? (clientY - bounds.top) * STAGE_HEIGHT / bounds.height
        : null;
}

function rgba(hex: string, opacity: number): string {
    const red = Number.parseInt(hex.slice(1, 3), 16);
    const green = Number.parseInt(hex.slice(3, 5), 16);
    const blue = Number.parseInt(hex.slice(5, 7), 16);

    return `rgba(${red}, ${green}, ${blue}, ${opacity})`;
}

function fitTitle(
    text: string,
    requestedSize: number,
    outlineWidth: number,
    family: string,
    weight: number,
) {
    const words = text.trim().split(/\s+/).filter(Boolean);

    if (!words.length) {
        return {lines: [], fontSize: requestedSize};
    }

    const context = document.createElement("canvas").getContext("2d");

    if (!context) {
        return {lines: [words.join(" ")], fontSize: requestedSize};
    }

    const maxWidth = STAGE_WIDTH - TITLE_PADDING * 2 - outlineWidth;
    const maxHeight = TITLE_HEIGHT - outlineWidth;

    function layout(size: number) {
        // Chromium's title renderer balances all possible two-line word splits.
        context!.font = `${weight} ${size}px ${family}`;

        const measure = (value: string) =>
            context!.measureText(value).width;

        if (words.length === 1) {
            return {lines: words, width: measure(words[0])};
        }

        let best = {
            lines: [words.join(" ")],
            width: Number.POSITIVE_INFINITY,
        };

        for (let index = 1; index < words.length; index++) {
            const first = words.slice(0, index).join(" ");
            const second = words.slice(index).join(" ");
            const width = Math.max(measure(first), measure(second));

            if (width < best.width) {
                best = {lines: [first, second], width};
            }
        }

        return best;
    }

    let fontSize = requestedSize;
    let selected = layout(fontSize);

    while (
        fontSize > MIN_TITLE_FONT_SIZE
        && (
            selected.width > maxWidth
            || selected.lines.length * fontSize * TITLE_LINE_HEIGHT > maxHeight
        )
    ) {
        fontSize = Math.max(MIN_TITLE_FONT_SIZE, fontSize - 2);
        selected = layout(fontSize);
    }

    return {lines: selected.lines, fontSize};
}

function firstSubtitleCaption(text: string) {
    const words = text.trim().split(/\s+/).filter(Boolean);
    const caption: string[] = [];
    let length = 0;

    // The ASS generator creates successive captions of at most 18 characters,
    // except when an individual word already exceeds that limit.
    for (const word of words) {
        if (caption.length && length + word.length + 1 > 18) {
            break;
        }

        caption.push(word);
        length += word.length + (caption.length > 1 ? 1 : 0);
    }

    const clean = caption.join(" ")
        .replaceAll("{", "(")
        .replaceAll("}", ")")
        .replaceAll("\\", "");
    const cleanWords = clean.trim().split(/\s+/).filter(Boolean);
    const lines: string[][] = [];
    let lineLength = 0;
    let split = false;

    for (const word of cleanWords) {
        if (!lines.length) {
            lines.push([]);
        }

        if (
            !split
            && lines[0].length
            && lineLength + word.length + 1 > 9
        ) {
            lines.push([]);
            split = true;
        }

        const line = lines[lines.length - 1];
        line.push(word);
        lineLength += word.length + (line.length > 1 ? 1 : 0);
    }

    return {lines, truncated: caption.length < words.length};
}

function VideoStylePreview({
    titleStyle,
    subtitleStyle,
    titleFont,
    subtitleFont,
    titleFontName,
    subtitleFontName,
    hasInvalidFields,
    disabled,
    onPositionChange,
}: VideoStylePreviewProps) {
    const [titleText, setTitleText] =
        useState("술에 취해 기습 고백하는 강혜라 ✨");
    const [subtitleText, setSubtitleText] =
        useState("사실 나 너한테 할 말이 있어");

    const titleHandleRef = useRef<HTMLButtonElement>(null);
    const subtitleHandleRef = useRef<HTMLButtonElement>(null);
    const dragRef = useRef<PositionDrag | null>(null);
    const [selectedTarget, setSelectedTarget] =
        useState<PreviewTarget | null>(null);
    const [draggingTarget, setDraggingTarget] =
        useState<PreviewTarget | null>(null);

    const titlePreviewFont = usePreviewFont(titleFont, titleFontName);
    const subtitlePreviewFont = usePreviewFont(subtitleFont, subtitleFontName);

    const fittedTitle = useMemo(() =>
        fitTitle(
            titleText,
            titleStyle.fontSize,
            titleStyle.outlineWidth,
            titlePreviewFont.family,
            titlePreviewFont.weight,
        ), [
            titleText,
            titleStyle.fontSize,
            titleStyle.outlineWidth,
            titlePreviewFont.family,
            titlePreviewFont.weight,
        ],
    );

    const caption = useMemo(() =>
        firstSubtitleCaption(subtitleText),
        [subtitleText],
    );

    const getPositionY = (target: PreviewTarget) =>
        target === "title" ? titleStyle.positionY : subtitleStyle.positionY;

    const handlePointerDown = (event: PointerEvent<HTMLDivElement>) => {
        const target = event.target instanceof Element
            ? event.target.closest<HTMLElement>("[data-preview-target]")?.dataset.previewTarget
            : undefined;
        if (
            disabled
            || event.button !== 0
            || !event.isPrimary
            || dragRef.current
            || (target !== "title" && target !== "subtitle")
        ) {
            return;
        }

        const pointerY = pointerStageY(event.clientY, event.currentTarget);

        if (pointerY === null) {
            return;
        }

        // Preserve where the pointer grabbed the element relative to its anchor.
        // A title is anchored at its top and a subtitle at its bottom.
        const positionY = getPositionY(target);
        event.preventDefault();
        event.currentTarget.setPointerCapture(event.pointerId);
        dragRef.current = {
            target,
            pointerId: event.pointerId,
            grabOffset: pointerY - positionY,
            lastPositionY: positionY,
        };
        setSelectedTarget(target);
        setDraggingTarget(target);
        const handle = target === "title" ? titleHandleRef : subtitleHandleRef;
        handle.current?.focus({preventScroll: true});
    };

    const handlePointerMove = (event: PointerEvent<HTMLDivElement>) => {
        const drag = dragRef.current;

        if (
            disabled
            || !drag
            || event.pointerId !== drag.pointerId
        ) {
            return;
        }

        // Read the current bounds instead of caching the displayed scale.
        const pointerY = pointerStageY(event.clientY, event.currentTarget);

        if (pointerY === null) {
            return;
        }

        const positionY = clampPositionY(drag.target, pointerY - drag.grabOffset);

        if (positionY !== drag.lastPositionY) {
            drag.lastPositionY = positionY;
            onPositionChange(drag.target, positionY);
        }
    };

    const handlePointerEnd = (event: PointerEvent<HTMLDivElement>) => {
        if (dragRef.current?.pointerId !== event.pointerId) {
            return;
        }

        dragRef.current = null;
        setDraggingTarget(null);

        if (event.currentTarget.hasPointerCapture(event.pointerId)) {
            event.currentTarget.releasePointerCapture(event.pointerId);
        }
    };

    const handleKeyDown = (
        event: KeyboardEvent<HTMLButtonElement>,
        target: PreviewTarget,
    ) => {
        if (
            disabled
            || dragRef.current
            || (event.key !== "ArrowUp" && event.key !== "ArrowDown")
        ) {
            return;
        }

        event.preventDefault();
        const step = event.shiftKey ? 10 : 1;
        const delta = event.key === "ArrowUp" ? -step : step;
        const current = getPositionY(target);
        const next = clampPositionY(target, current + delta);

        if (next !== current) {
            onPositionChange(target, next);
        }
    };

    const targetClassName = (target: PreviewTarget) =>
        `video-style-preview-position-target${selectedTarget === target ? " is-selected" : ""}${draggingTarget === target ? " is-dragging" : ""}`;

    return (
        <section className="video-style-preview" aria-label="쇼츠 스타일 미리보기">
            <div className="video-style-preview-heading">
                <h3>Style Preview</h3>
                <p>1080 × 1920 · 9:16</p>
            </div>

            <div
                className={`video-style-preview-stage${disabled ? " is-disabled" : ""}${draggingTarget ? " is-dragging" : ""}`}
                onPointerDown={handlePointerDown}
                onPointerMove={handlePointerMove}
                onPointerUp={handlePointerEnd}
                onPointerCancel={handlePointerEnd}
                onLostPointerCapture={handlePointerEnd}
            >
                {caption.lines.length > 0 && (
                    <div
                        className={`video-style-preview-subtitle ${targetClassName("subtitle")}`}
                        aria-hidden="true"
                        data-preview-target="subtitle"
                        style={{
                            top: stageUnits(subtitleStyle.positionY),
                            fontFamily: subtitlePreviewFont.family,
                            fontSize: stageUnits(subtitleStyle.fontSize),
                            fontWeight: subtitlePreviewFont.weight,
                            color: subtitleStyle.color,
                            WebkitTextStrokeWidth: stageUnits(subtitleStyle.outlineWidth * 2),
                            WebkitTextStrokeColor: rgba(
                                subtitleStyle.outlineColor,
                                subtitleStyle.outlineOpacity,
                            ),
                            backgroundColor: rgba(
                                subtitleStyle.backgroundColor,
                                subtitleStyle.backgroundOpacity,
                            ),
                            padding: subtitleStyle.backgroundOpacity > 0
                                ? stageUnits(4)
                                : 0,
                        }}
                    >
                        {caption.lines.map((line, lineIndex) => (
                            <div className="video-style-preview-subtitle-line" key={lineIndex}>
                                {line.map((word, wordIndex) => (
                                    <span
                                        key={wordIndex}
                                        style={{
                                            color: subtitleStyle.color.toUpperCase() === "#FFFFFF"
                                                && lineIndex === caption.lines.length - 1
                                                && wordIndex === line.length - 1
                                                && word.length >= 2
                                                ? "#FFD800"
                                                : undefined,
                                        }}
                                    >
                                        {wordIndex > 0 ? " " : ""}{word}
                                    </span>
                                ))}
                            </div>
                        ))}
                    </div>
                )}

                {fittedTitle.lines.length > 0 && (
                    <div
                        className={`video-style-preview-title-strip ${targetClassName("title")}`}
                        aria-hidden="true"
                        data-preview-target="title"
                        style={{
                            top: stageUnits(titleStyle.positionY),
                            height: stageUnits(TITLE_HEIGHT),
                            paddingInline: stageUnits(TITLE_PADDING),
                            backgroundColor: rgba(
                                titleStyle.backgroundColor,
                                titleStyle.backgroundOpacity,
                            ),
                        }}
                    >
                        <div
                            className="video-style-preview-title"
                            style={{
                                fontFamily: titlePreviewFont.family,
                                fontWeight: titlePreviewFont.weight,
                                fontSize: stageUnits(fittedTitle.fontSize),
                                lineHeight: TITLE_LINE_HEIGHT,
                                color: titleStyle.color,
                                WebkitTextStrokeWidth: stageUnits(titleStyle.outlineWidth),
                                WebkitTextStrokeColor: rgba(
                                    titleStyle.outlineColor,
                                    titleStyle.outlineOpacity,
                                ),
                            }}
                        >
                            {fittedTitle.lines.map((line, index) => (
                                <span key={index}>{line}</span>
                            ))}
                        </div>
                    </div>
                )}

                {(["title", "subtitle"] as const).map((target) => (
                    <button
                        key={target}
                        ref={target === "title" ? titleHandleRef : subtitleHandleRef}
                        type="button"
                        className={`video-style-preview-position-handle is-${target}`}
                        style={{top: `clamp(12px, ${stageUnits(getPositionY(target))}, calc(100% - 12px))`}}
                        data-preview-target={target}
                        aria-label={`${TARGET_LABEL[target]} Y 위치: ${getPositionY(target)}px`}
                        aria-pressed={selectedTarget === target}
                        disabled={disabled}
                        onFocus={() => setSelectedTarget(target)}
                        onClick={() => setSelectedTarget(target)}
                        onKeyDown={(event) => handleKeyDown(event, target)}
                    >
                        {target === "title" ? "T" : "S"}
                    </button>
                ))}
            </div>

            <p className="video-style-preview-position-info">
                {selectedTarget
                    ? `${TARGET_LABEL[selectedTarget]} Y: ${getPositionY(selectedTarget)}px`
                    : "제목 또는 자막을 드래그하여 위치 조절"}
            </p>

            <p className="video-style-preview-note">
                선택 후 ↑/↓ 1px · Shift + ↑/↓ 10px 이동
            </p>

            {hasInvalidFields && (
                <p className="video-style-preview-warning" role="status">
                    유효하지 않은 입력값은 미리보기에 적용되지 않습니다.
                </p>
            )}

            <label className="video-style-preview-field">
                <span>제목 예시</span>
                <input
                    type="text"
                    value={titleText}
                    onChange={(event) => setTitleText(event.target.value)}
                />
            </label>

            <p className="video-style-preview-font-status">
                제목 폰트: {titlePreviewFont.status}
            </p>

            <label className="video-style-preview-field">
                <span>자막 예시</span>
                <input
                    type="text"
                    value={subtitleText}
                    onChange={(event) => setSubtitleText(event.target.value)}
                />
            </label>

            <p className="video-style-preview-font-status">
                자막 폰트: {subtitlePreviewFont.status}
            </p>

            {caption.truncated && (
                <p className="video-style-preview-font-status">
                    긴 자막은 분할된 첫 화면을 미리 보여줍니다.
                </p>
            )}

            <p className="video-style-preview-note">
                예시 문구는 저장되지 않습니다. 자막은 브라우저로 구현한
                근사 미리보기이며 실제 FFmpeg 렌더링과 다를 수 있습니다.
            </p>
        </section>
    );
}

export default VideoStylePreview;

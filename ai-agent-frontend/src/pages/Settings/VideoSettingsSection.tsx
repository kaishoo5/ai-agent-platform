import {useEffect, useMemo, useState} from "react";

import {
    getVideoFonts,
    updateVideoSettings,
} from "../../api/settingsApi";

import type {
    RuntimeSettings,
    VideoFont,
    VideoTitleStyle,
} from "../../types/settings";

interface VideoSettingsSectionProps {
    settings: RuntimeSettings;
    disabled: boolean;
    onSaved: (response: RuntimeSettings) => void;
}

type TitleStyleDraft = Record<keyof VideoTitleStyle, string>;

type TitleStyleField = {
    key: keyof VideoTitleStyle;
    label: string;
} & (
    {type: "color"}
    | {
        type: "number";
        min: number;
        max: number;
        integer?: boolean;
    }
);

const TITLE_STYLE_FIELDS: TitleStyleField[] = [
    {key: "fontSize", label: "글자 크기 (px)", type: "number", min: 44, max: 96, integer: true},
    {key: "color", label: "글자 색상", type: "color"},
    {key: "outlineColor", label: "테두리 색상", type: "color"},
    {key: "outlineWidth", label: "테두리 두께 (px)", type: "number", min: 0, max: 12},
    {key: "outlineOpacity", label: "테두리 불투명도", type: "number", min: 0, max: 1},
    {key: "positionY", label: "세로 위치 (px)", type: "number", min: 0, max: 1680, integer: true},
    {key: "backgroundColor", label: "배경 색상", type: "color"},
    {key: "backgroundOpacity", label: "배경 불투명도", type: "number", min: 0, max: 1},
];

function toTitleStyleDraft(
    style: VideoTitleStyle,
): TitleStyleDraft {
    return {
        fontSize: String(style.fontSize),
        color: style.color,
        outlineColor: style.outlineColor,
        outlineWidth: String(style.outlineWidth),
        outlineOpacity: String(style.outlineOpacity),
        positionY: String(style.positionY),
        backgroundColor: style.backgroundColor,
        backgroundOpacity: String(style.backgroundOpacity),
    };
}

function isValidTitleStyleField(
    field: TitleStyleField,
    value: string,
): boolean {
    if (field.type === "color") {
        return /^#[0-9a-fA-F]{6}$/.test(value);
    }

    const number = Number(value);

    return value.trim() !== ""
        && Number.isFinite(number)
        && number >= field.min
        && number <= field.max
        && (!field.integer || Number.isInteger(number));
}

function parseTitleStyle(
    draft: TitleStyleDraft,
): VideoTitleStyle | null {
    if (!TITLE_STYLE_FIELDS.every((field) =>
        isValidTitleStyleField(field, draft[field.key]),
    )) {
        return null;
    }

    return {
        fontSize: Number(draft.fontSize),
        color: draft.color.toUpperCase(),
        outlineColor: draft.outlineColor.toUpperCase(),
        outlineWidth: Number(draft.outlineWidth),
        outlineOpacity: Number(draft.outlineOpacity),
        positionY: Number(draft.positionY),
        backgroundColor: draft.backgroundColor.toUpperCase(),
        backgroundOpacity: Number(draft.backgroundOpacity),
    };
}

function equalTitleStyles(
    left: VideoTitleStyle,
    right: VideoTitleStyle,
): boolean {
    return TITLE_STYLE_FIELDS.every(({key}) =>
        left[key] === right[key],
    );
}

function VideoSettingsSection({
    settings,
    disabled,
    onSaved,
}: VideoSettingsSectionProps) {

    const [fonts, setFonts] =
        useState<VideoFont[]>([]);

    const [titleFont, setTitleFont] =
        useState(settings.titleFont ?? "");

    const [subtitleFont, setSubtitleFont] =
        useState(settings.subtitleFont ?? "");

    const [titleStyleDraft, setTitleStyleDraft] =
        useState(() => toTitleStyleDraft(settings.titleStyle));

    const [previousTitleStyle, setPreviousTitleStyle] =
        useState(settings.titleStyle);

    const [keyword, setKeyword] =
        useState("");

    const [isLoading, setIsLoading] =
        useState(true);

    const [isSaving, setIsSaving] =
        useState(false);

    const [isLoadFailed, setIsLoadFailed] =
        useState(false);

    const [errorMessage, setErrorMessage] =
        useState<string | null>(null);

    const [savedMessage, setSavedMessage] =
        useState<string | null>(null);

    const [previousFonts, setPreviousFonts] =
        useState({
            titleFont: settings.titleFont,
            subtitleFont: settings.subtitleFont,
        });

    if (
        previousFonts.titleFont !== settings.titleFont
        || previousFonts.subtitleFont !== settings.subtitleFont
    ) {
        setPreviousFonts({
            titleFont: settings.titleFont,
            subtitleFont: settings.subtitleFont,
        });
        setTitleFont(settings.titleFont ?? "");
        setSubtitleFont(settings.subtitleFont ?? "");
    }

    if (!equalTitleStyles(previousTitleStyle, settings.titleStyle)) {
        setPreviousTitleStyle(settings.titleStyle);
        setTitleStyleDraft(toTitleStyleDraft(settings.titleStyle));
    }

    useEffect(() => {
        let isMounted = true;

        getVideoFonts()
            .then((response) => {
                if (!isMounted) {
                    return;
                }

                setFonts(response);
                setIsLoadFailed(false);
            })
            .catch((error) => {
                if (!isMounted) {
                    return;
                }

                console.error(
                    "영상 폰트 목록 조회 중 오류가 발생했습니다.",
                    error,
                );

                setIsLoadFailed(true);
                setErrorMessage(
                    "영상 폰트 목록을 불러오지 못했습니다.",
                );
            })
            .finally(() => {
                if (isMounted) {
                    setIsLoading(false);
                }
            });

        return () => {
            isMounted = false;
        };
    }, []);

    const filteredFonts = useMemo(() => {
        const normalized =
            keyword.trim().toLowerCase();

        if (!normalized) {
            return fonts;
        }

        return fonts.filter((font) =>
            [
                font.family,
                font.fullName,
                font.postScriptName,
                font.fileName,
            ].some((value) =>
                (value ?? "")
                    .toLowerCase()
                    .includes(normalized),
            ),
        );
    }, [fonts, keyword]);

    const titleStyle =
        parseTitleStyle(titleStyleDraft);

    const hasChanges =
        titleFont !== (settings.titleFont ?? "")
        || subtitleFont !== (settings.subtitleFont ?? "")
        || titleStyle === null
        || !equalTitleStyles(titleStyle, settings.titleStyle);

    const isDisabled =
        disabled
        || isLoading
        || isSaving
        || isLoadFailed;

    const handleSave = async (): Promise<void> => {
        if (!hasChanges || isDisabled || titleStyle === null) {
            return;
        }

        setIsSaving(true);
        setErrorMessage(null);
        setSavedMessage(null);

        try {
            const response =
                await updateVideoSettings({
                    titleFont,
                    subtitleFont,
                    titleStyle,
                });

            setTitleFont(response.titleFont ?? "");
            setSubtitleFont(response.subtitleFont ?? "");
            setTitleStyleDraft(toTitleStyleDraft(response.titleStyle));

            onSaved(response);

            setSavedMessage(
                "영상 기본 설정을 저장했습니다.",
            );
        } catch (error) {
            console.error(
                "영상 기본 설정 저장 중 오류가 발생했습니다.",
                error,
            );

            setErrorMessage(
                "영상 기본 설정을 저장하지 못했습니다.",
            );
        } finally {
            setIsSaving(false);
        }
    };

    const renderFontOptions = (
        selectedFont: string,
    ) => {
        const options = filteredFonts.filter(
            (font) => Boolean(font.postScriptName),
        );

        const selected = fonts.find(
            (font) =>
                font.postScriptName === selectedFont,
        );

        const hasSelectedOption = options.some(
            (font) =>
                font.postScriptName === selectedFont,
        );

        return (
            <>
                <option value="">
                    시스템 기본 폰트
                </option>

                {selectedFont && !hasSelectedOption && (
                    <option value={selectedFont}>
                        {selected
                            ? selected.fullName
                            : `${selectedFont} (목록에 없음)`}
                    </option>
                )}

                {options.map((font) => (
                    <option
                        key={font.id}
                        value={font.postScriptName}
                    >
                        {font.fullName || font.family}
                    </option>
                ))}
            </>
        );
    };

    return (
        <section className="settings-section">
            <div className="settings-section-heading">
                <div>
                    <h3>
                        Video Configuration
                    </h3>

                    <p>
                        영상 생성 시 기본으로 사용할
                        제목 및 자막 폰트와 제목 스타일을 설정합니다.
                    </p>
                </div>

                <button
                    type="button"
                    className="settings-save-button"
                    disabled={
                        !hasChanges || isDisabled || titleStyle === null
                    }
                    onClick={() => {
                        void handleSave();
                    }}
                >
                    {isSaving
                        ? "저장 중..."
                        : "변경사항 저장"}
                </button>
            </div>

            <div className="settings-video-toolbar">
                <input
                    type="search"
                    placeholder="폰트 이름 검색..."
                    aria-label="영상 폰트 검색"
                    value={keyword}
                    disabled={isDisabled}
                    onChange={(event) => {
                        setKeyword(event.target.value);
                    }}
                />

                <span>
                    {isLoading
                        ? "폰트 조회 중..."
                        : `${filteredFonts.length} / ${fonts.length}개 폰트`}
                </span>
            </div>

            <div className="settings-model-form">
                <label className="settings-model-field">
                    <span>
                        Title font
                    </span>

                    <select
                        value={titleFont}
                        disabled={isDisabled}
                        onChange={(event) => {
                            setTitleFont(
                                event.target.value,
                            );

                            setSavedMessage(null);
                            setErrorMessage(null);
                        }}
                    >
                        {renderFontOptions(titleFont)}
                    </select>
                </label>

                <label className="settings-model-field">
                    <span>
                        Subtitle font
                    </span>

                    <select
                        value={subtitleFont}
                        disabled={isDisabled}
                        onChange={(event) => {
                            setSubtitleFont(
                                event.target.value,
                            );

                            setSavedMessage(null);
                            setErrorMessage(null);
                        }}
                    >
                        {renderFontOptions(subtitleFont)}
                    </select>
                </label>
            </div>

            <div className="settings-video-footer">
                <span>
                    별도로 폰트를 지정하지 않은 영상 생성 요청에
                    사용할 기본 설정입니다.
                </span>

                <button
                    type="button"
                    className="settings-save-button"
                    disabled={
                        isDisabled
                        || (!titleFont && !subtitleFont)
                    }
                    onClick={() => {
                        setTitleFont("");
                        setSubtitleFont("");
                        setSavedMessage(null);
                        setErrorMessage(null);
                    }}
                >
                    폰트 기본값 복원
                </button>
            </div>

            <div className="settings-video-title-style">
                <div className="settings-section-heading">
                    <div>
                        <h3>Title Style</h3>

                        <p>영상 제목에 사용할 기본 스타일입니다.</p>
                    </div>

                    <button
                        type="button"
                        className="settings-save-button"
                        disabled={
                            isDisabled
                            || (titleStyle !== null
                                && equalTitleStyles(
                                    titleStyle,
                                    settings.defaultTitleStyle,
                                ))
                        }
                        onClick={() => {
                            setTitleStyleDraft(
                                toTitleStyleDraft(settings.defaultTitleStyle),
                            );
                            setSavedMessage(null);
                            setErrorMessage(null);
                        }}
                    >
                        제목 스타일 기본값 복원
                    </button>
                </div>

                <div className="settings-model-form">
                    {TITLE_STYLE_FIELDS.map((field) => (
                        <label
                            className="settings-model-field"
                            key={field.key}
                        >
                            <span>{field.label}</span>

                            <input
                                type={field.type}
                                min={field.type === "number" ? field.min : undefined}
                                max={field.type === "number" ? field.max : undefined}
                                step={field.type === "number"
                                    ? (field.integer ? 1 : "any")
                                    : undefined}
                                value={titleStyleDraft[field.key]}
                                disabled={isDisabled}
                                aria-invalid={
                                    !isValidTitleStyleField(
                                        field,
                                        titleStyleDraft[field.key],
                                    )
                                }
                                onChange={(event) => {
                                    const value = field.type === "color"
                                        ? event.target.value.toUpperCase()
                                        : event.target.value;

                                    setTitleStyleDraft((previous) => ({
                                        ...previous,
                                        [field.key]: value,
                                    }));
                                    setSavedMessage(null);
                                    setErrorMessage(null);
                                }}
                            />
                        </label>
                    ))}
                </div>

                {titleStyle === null && (
                    <div className="settings-save-message error" role="alert">
                        제목 스타일의 입력 범위를 확인해 주세요.
                        글자 크기 44~96px, 테두리 두께 0~12px,
                        불투명도 0~1, 세로 위치 0~1680px입니다.
                    </div>
                )}
            </div>

            {savedMessage && (
                <div className="settings-save-message success">
                    {savedMessage}
                </div>
            )}

            {errorMessage && (
                <div className="settings-save-message error">
                    {errorMessage}
                </div>
            )}
        </section>
    );
}

export default VideoSettingsSection;
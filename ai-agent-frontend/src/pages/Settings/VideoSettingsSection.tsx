import {useEffect, useMemo, useState} from "react";

import {
    getVideoFonts,
    updateVideoSettings,
} from "../../api/settingsApi";

import type {
    RuntimeSettings,
    VideoFont,
} from "../../types/settings";

interface VideoSettingsSectionProps {
    settings: RuntimeSettings;
    disabled: boolean;
    onSaved: (response: RuntimeSettings) => void;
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

    const hasChanges =
        titleFont !== (settings.titleFont ?? "")
        || subtitleFont !== (settings.subtitleFont ?? "");

    const isDisabled =
        disabled
        || isLoading
        || isSaving
        || isLoadFailed;

    const handleSave = async (): Promise<void> => {
        if (!hasChanges || isDisabled) {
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
                });

            setTitleFont(response.titleFont ?? "");
            setSubtitleFont(response.subtitleFont ?? "");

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
                        제목 및 자막 폰트를 설정합니다.
                    </p>
                </div>

                <button
                    type="button"
                    className="settings-save-button"
                    disabled={
                        !hasChanges || isDisabled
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
                    기본값 복원
                </button>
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
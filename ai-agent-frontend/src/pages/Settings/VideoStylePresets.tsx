import {useEffect, useRef, useState} from "react";
import {isAxiosError} from "axios";

import {
    createVideoStylePreset,
    deleteVideoStylePreset,
    getVideoStylePresets,
    overwriteVideoStylePreset,
    renameVideoStylePreset,
} from "../../api/settingsApi";

import type {
    VideoFont,
    VideoStylePreset,
    VideoStylePresetValues,
} from "../../types/settings";

import "../../styles/videoPresets.css";

interface VideoStylePresetsProps {
    currentValues: VideoStylePresetValues | null;
    hasChanges: boolean;
    disabled: boolean;
    fonts: VideoFont[];
    fontsReady: boolean;
    onLoad: (preset: VideoStylePresetValues) => void;
}

type PresetOperation = "reload" | "create" | "overwrite" | "rename" | "delete";

function validateName(
    name: string,
    presets: VideoStylePreset[],
    exceptId?: string,
): string | null {
    const trimmed = name.trim();

    if (!trimmed) {
        return "프리셋 이름을 입력해 주세요.";
    }

    if (trimmed.length > 100) {
        return "프리셋 이름은 100자 이하여야 합니다.";
    }

    if (presets.some((preset) =>
        preset.id !== exceptId
        && preset.name.trim().toLowerCase() === trimmed.toLowerCase(),
    )) {
        return "이미 같은 이름의 프리셋이 있습니다.";
    }

    return null;
}

function describeError(
    error: unknown,
    fallback: string,
): string {
    if (isAxiosError(error)) {
        switch (error.response?.status) {
            case 409:
                return "이미 같은 이름의 프리셋이 있습니다.";
            case 400:
                return "프리셋 이름과 스타일 입력값을 확인해 주세요.";
            case 404:
                return "프리셋을 찾을 수 없습니다. 목록을 새로고침해 주세요.";
        }
    }

    return fallback;
}

function VideoStylePresets({
    currentValues,
    hasChanges,
    disabled,
    fonts,
    fontsReady,
    onLoad,
}: VideoStylePresetsProps) {
    const [presets, setPresets] =
        useState<VideoStylePreset[]>([]);
    const [listState, setListState] =
        useState<"loading" | "ready" | "error">("loading");
    const [selectedId, setSelectedId] = useState("");
    const [createName, setCreateName] = useState("");
    const [renameName, setRenameName] = useState("");
    const [operation, setOperation] =
        useState<PresetOperation | null>(null);
    const [errorMessage, setErrorMessage] =
        useState<string | null>(null);
    const [successMessage, setSuccessMessage] =
        useState<string | null>(null);

    const requestInFlight = useRef(false);
    const initialRequest = useRef<Promise<VideoStylePreset[]> | null>(null);

    useEffect(() => {
        let active = true;

        // Share the initial request across React Strict Mode effect replays.
        initialRequest.current ??= getVideoStylePresets();

        initialRequest.current.then((response) => {
            if (active) {
                setPresets(response);
                setListState("ready");
            }
        }).catch(() => {
            if (active) {
                setListState("error");
                setErrorMessage("프리셋 목록을 불러오지 못했습니다.");
            }
        });

        return () => {
            active = false;
        };
    }, []);

    const selected =
        presets.find((preset) => preset.id === selectedId) ?? null;

    const createNameError =
        validateName(createName, presets);

    const renameNameError =
        validateName(renameName, presets, selectedId);

    const busy = operation !== null || listState === "loading";
    const actionsDisabled = disabled || busy || listState !== "ready";

    const selectedMissingFonts =
        fontsReady && selected
            ? [...new Set([selected.titleFont, selected.subtitleFont])]
                .filter((name) => name && !fonts.some(
                    (font) => font.postScriptName === name,
                ))
            : [];

    function clearMessages() {
        setErrorMessage(null);
        setSuccessMessage(null);
    }

    function selectPreset(preset: VideoStylePreset | null) {
        setSelectedId(preset?.id ?? "");
        setRenameName(preset?.name ?? "");
    }

    async function runOperation(
        pending: PresetOperation,
        action: () => Promise<void>,
        fallback: string,
    ) {
        if (requestInFlight.current || disabled || busy) {
            return;
        }

        requestInFlight.current = true;
        setOperation(pending);
        clearMessages();

        try {
            await action();
        } catch (error) {
            setErrorMessage(describeError(error, fallback));
        } finally {
            requestInFlight.current = false;
            setOperation(null);
        }
    }

    async function reload() {
        await runOperation("reload", async () => {
            setListState("loading");

            try {
                const response = await getVideoStylePresets();
                setPresets(response);
                selectPreset(
                    response.find((preset) => preset.id === selectedId) ?? null,
                );
                setListState("ready");
            } catch (error) {
                setListState("error");
                throw error;
            }
        }, "프리셋 목록을 불러오지 못했습니다.");
    }

    async function create() {
        if (actionsDisabled || !currentValues || createNameError) {
            return;
        }

        await runOperation("create", async () => {
            const created = await createVideoStylePreset({
                name: createName.trim(),
                ...currentValues,
            });

            setPresets((previous) => [...previous, created]);
            selectPreset(created);
            setCreateName("");
            setSuccessMessage("현재 편집값으로 프리셋을 저장했습니다.");
        }, "프리셋을 저장하지 못했습니다.");
    }

    function load() {
        if (actionsDisabled || !selected || requestInFlight.current) {
            return;
        }

        if (
            hasChanges
            && !window.confirm("저장하지 않은 편집값이 있습니다. 선택한 프리셋으로 바꾸시겠습니까?")
        ) {
            return;
        }

        clearMessages();
        onLoad({
            titleFont: selected.titleFont,
            subtitleFont: selected.subtitleFont,
            titleStyle: selected.titleStyle,
            subtitleStyle: selected.subtitleStyle,
        });
        setSuccessMessage("프리셋을 불러왔습니다. 기본 설정은 변경사항 저장 버튼을 눌러야 저장됩니다.");
    }

    async function overwrite() {
        if (
            actionsDisabled
            || !selected
            || !currentValues
            || requestInFlight.current
            || !window.confirm(`"${selected.name}" 프리셋을 현재 편집값으로 덮어쓰시겠습니까?`)
        ) {
            return;
        }

        await runOperation("overwrite", async () => {
            const updated = await overwriteVideoStylePreset(selected.id, currentValues);
            setPresets((previous) => previous.map((preset) =>
                preset.id === updated.id ? updated : preset,
            ));
            selectPreset(updated);
            setSuccessMessage("프리셋을 현재 편집값으로 덮어썼습니다.");
        }, "프리셋을 덮어쓰지 못했습니다.");
    }

    async function rename() {
        if (
            actionsDisabled
            || !selected
            || renameNameError
            || renameName.trim() === selected.name
        ) {
            return;
        }

        await runOperation("rename", async () => {
            const updated = await renameVideoStylePreset(
                selected.id,
                renameName.trim(),
            );
            setPresets((previous) => previous.map((preset) =>
                preset.id === updated.id ? updated : preset,
            ));
            selectPreset(updated);
            setSuccessMessage("프리셋 이름을 변경했습니다.");
        }, "프리셋 이름을 변경하지 못했습니다.");
    }

    async function remove() {
        if (
            actionsDisabled
            || !selected
            || requestInFlight.current
            || !window.confirm(`"${selected.name}" 프리셋을 삭제하시겠습니까?`)
        ) {
            return;
        }

        await runOperation("delete", async () => {
            await deleteVideoStylePreset(selected.id);
            setPresets((previous) => previous.filter((preset) =>
                preset.id !== selected.id,
            ));
            selectPreset(null);
            setSuccessMessage("프리셋을 삭제했습니다.");
        }, "프리셋을 삭제하지 못했습니다.");
    }

    return (
        <section className="video-style-presets" aria-label="영상 스타일 프리셋">
            <div className="video-style-presets-heading">
                <div>
                    <h3>Style Presets</h3>
                    <p>현재 편집 중인 제목·자막 스타일과 폰트를 프리셋으로 관리합니다.</p>
                </div>

                <button
                    type="button"
                    className="settings-save-button"
                    disabled={disabled || busy}
                    onClick={() => void reload()}
                >
                    {listState === "error" ? "다시 시도" : "목록 새로고침"}
                </button>
            </div>

            {listState === "loading" && (
                <p role="status" className="video-style-presets-note">
                    프리셋 목록을 불러오는 중입니다.
                </p>
            )}

            {listState === "ready" && (
                <>
                    {!presets.length && (
                        <p className="video-style-presets-note">
                            저장된 프리셋이 없습니다.
                        </p>
                    )}

                    <div className="video-style-presets-row">
                        <label>
                            <span>프리셋 이름</span>
                            <input
                                type="text"
                                value={createName}
                                placeholder="새 프리셋 이름"
                                aria-invalid={Boolean(createName && createNameError)}
                                disabled={actionsDisabled}
                                onChange={(event) => {
                                    setCreateName(event.target.value);
                                    clearMessages();
                                }}
                            />
                        </label>

                        <button
                            type="button"
                            className="settings-save-button"
                            disabled={actionsDisabled || !currentValues || Boolean(createNameError)}
                            onClick={() => void create()}
                        >
                            새 프리셋 저장
                        </button>
                    </div>

                    {createName && createNameError && (
                        <p className="video-style-presets-validation" role="alert">
                            {createNameError}
                        </p>
                    )}

                    <div className="video-style-presets-row">
                        <label>
                            <span>저장된 프리셋</span>
                            <select
                                value={selectedId}
                                disabled={actionsDisabled || !presets.length}
                                onChange={(event) => {
                                    selectPreset(presets.find(
                                        (preset) => preset.id === event.target.value,
                                    ) ?? null);
                                    clearMessages();
                                }}
                            >
                                <option value="">프리셋 선택</option>

                                {presets.map((preset) => (
                                    <option key={preset.id} value={preset.id}>
                                        {preset.name}
                                    </option>
                                ))}
                            </select>
                        </label>

                        <div className="video-style-presets-actions">
                            <button
                                type="button"
                                className="settings-save-button"
                                disabled={actionsDisabled || !selected}
                                onClick={load}
                            >
                                불러오기
                            </button>

                            <button
                                type="button"
                                className="settings-save-button"
                                disabled={actionsDisabled || !selected || !currentValues}
                                onClick={() => void overwrite()}
                            >
                                덮어쓰기
                            </button>

                            <button
                                type="button"
                                className="settings-save-button video-style-presets-delete"
                                disabled={actionsDisabled || !selected}
                                onClick={() => void remove()}
                            >
                                삭제
                            </button>
                        </div>
                    </div>

                    {selectedMissingFonts.length > 0 && (
                        <p className="video-style-presets-warning" role="status">
                            설치되지 않은 폰트: {selectedMissingFonts.join(", ")}.
                            프리셋의 원래 폰트 값은 유지되며 미리보기에는 기본 폰트가 표시됩니다.
                        </p>
                    )}

                    {selected && (
                        <div className="video-style-presets-row">
                            <label>
                                <span>프리셋 이름 변경</span>
                                <input
                                    type="text"
                                    value={renameName}
                                    aria-invalid={Boolean(renameNameError)}
                                    disabled={actionsDisabled}
                                    onChange={(event) => {
                                        setRenameName(event.target.value);
                                        clearMessages();
                                    }}
                                />
                            </label>

                            <button
                                type="button"
                                className="settings-save-button"
                                disabled={
                                    actionsDisabled
                                    || Boolean(renameNameError)
                                    || renameName.trim() === selected.name
                                }
                                onClick={() => void rename()}
                            >
                                이름 변경
                            </button>
                        </div>
                    )}

                    {selected && renameNameError && (
                        <p className="video-style-presets-validation" role="alert">
                            {renameNameError}
                        </p>
                    )}

                    {!currentValues && (
                        <p className="video-style-presets-validation">
                            입력값이 유효해야 프리셋을 저장하거나 덮어쓸 수 있습니다.
                        </p>
                    )}
                </>
            )}

            {operation && operation !== "reload" && (
                <p role="status" className="video-style-presets-note">
                    프리셋 변경사항을 처리하고 있습니다.
                </p>
            )}

            {successMessage && (
                <p role="status" className="settings-save-message success">
                    {successMessage}
                </p>
            )}

            {errorMessage && (
                <p role="alert" className="settings-save-message error">
                    {errorMessage}
                </p>
            )}

            <p className="video-style-presets-note">
                프리셋을 불러와도 기본 설정은 자동 저장되지 않습니다.
            </p>
        </section>
    );
}

export default VideoStylePresets;

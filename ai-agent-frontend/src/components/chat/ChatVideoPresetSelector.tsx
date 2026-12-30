import {useEffect, useRef, useState} from "react";
import type {Dispatch, SetStateAction} from "react";

import {getVideoStylePresets} from "../../api/settingsApi";
import type {VideoStylePreset} from "../../types/settings";

interface ChatVideoPresetSelectorProps {
    selectedId: string | null;
    onSelectionChange: Dispatch<SetStateAction<string | null>>;
    disabled: boolean;
}

function ChatVideoPresetSelector({
    selectedId,
    onSelectionChange,
    disabled,
}: ChatVideoPresetSelectorProps) {
    const [presets, setPresets] =
        useState<VideoStylePreset[]>([]);

    const [lastSelectedPreset, setLastSelectedPreset] =
        useState<Pick<VideoStylePreset, "id" | "name"> | null>(null);

    const [isLoading, setIsLoading] =
        useState(true);

    const [errorMessage, setErrorMessage] =
        useState<string | null>(null);

    const initialRequest =
        useRef<Promise<VideoStylePreset[]> | null>(null);

    const refreshInFlight =
        useRef(false);

    useEffect(() => {
        let active = true;

        // Strict Mode에서도 최초 목록 요청을 중복 실행하지 않는다.
        initialRequest.current ??= getVideoStylePresets();

        initialRequest.current
            .then((response) => {
                if (active) {
                    setPresets(response);
                }
            })
            .catch(() => {
                if (active) {
                    setErrorMessage("영상 스타일 프리셋 목록을 불러오지 못했습니다.");
                }
            })
            .finally(() => {
                if (active) {
                    setIsLoading(false);
                }
            });

        return () => {
            active = false;
        };
    }, []);

    const refresh = async (): Promise<void> => {
        if (disabled || isLoading || refreshInFlight.current) {
            return;
        }

        refreshInFlight.current = true;
        setIsLoading(true);
        setErrorMessage(null);

        try {
            const response = await getVideoStylePresets();

            // 선택된 ID가 삭제되더라도 사용자 확인 없이 기본 설정으로
            // 대체하지 않는다. 명시적으로 다른 프리셋을 선택하거나 해제한다.
            const currentPreset = response.find((preset) => preset.id === selectedId);

            if (currentPreset) {
                setLastSelectedPreset(currentPreset);
            }

            setPresets(response);
        } catch {
            // 조회 오류로 선택값이나 기존 목록을 지우지 않는다.
            setErrorMessage("영상 스타일 프리셋 목록을 불러오지 못했습니다.");
        } finally {
            refreshInFlight.current = false;
            setIsLoading(false);
        }
    };

    const selectedUnavailable =
        selectedId !== null && !presets.some((preset) => preset.id === selectedId);

    const unavailableName =
        lastSelectedPreset?.id === selectedId
            ? lastSelectedPreset.name
            : "선택한 프리셋";

    return (
        <div className="composer-video-preset" role="group" aria-label="영상 스타일 프리셋 선택">
            <label className="composer-video-preset-field">
                <span>영상 스타일 프리셋</span>

                <select
                    value={selectedId ?? ""}
                    disabled={disabled || isLoading || presets.length === 0}
                    onChange={(event) => {
                        const id = event.target.value || null;
                        setLastSelectedPreset(presets.find((preset) => preset.id === id) ?? null);
                        onSelectionChange(id);
                    }}
                >
                    <option value="">선택 안 함 (기본 설정)</option>

                    {selectedUnavailable && (
                        <option value={selectedId ?? ""} disabled>
                            {unavailableName} (사용할 수 없음)
                        </option>
                    )}

                    {presets.map((preset) => (
                        <option key={preset.id} value={preset.id}>
                            {preset.name}
                        </option>
                    ))}
                </select>
            </label>

            <button
                type="button"
                className="composer-video-preset-button"
                disabled={disabled || !selectedId}
                onClick={() => {
                    setLastSelectedPreset(null);
                    onSelectionChange(null);
                }}
            >
                선택 해제
            </button>

            <button
                type="button"
                className="composer-video-preset-button"
                disabled={disabled || isLoading}
                onClick={() => void refresh()}
            >
                {isLoading ? "불러오는 중..." : "목록 새로고침"}
            </button>

            {selectedUnavailable && (
                <span className="composer-video-preset-status error" role="status">
                    선택한 프리셋이 목록에 없습니다. 기본 설정으로 자동 변경되지 않습니다.
                    선택을 해제하거나 다른 프리셋을 선택해 주세요.
                </span>
            )}

            {errorMessage && (
                <span className="composer-video-preset-status error" role="status">
                    {errorMessage} 목록을 새로고침해 주세요.
                </span>
            )}

            {!isLoading && !errorMessage && presets.length === 0 && (
                <span className="composer-video-preset-status" role="status">
                    저장된 프리셋이 없습니다. Settings에서 추가할 수 있습니다.
                </span>
            )}
        </div>
    );
}

export default ChatVideoPresetSelector;

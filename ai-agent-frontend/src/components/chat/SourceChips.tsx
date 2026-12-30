import {useState} from "react";
import type {ChatSource} from "../../types/chat";
import SourcePreviewDialog from "./SourcePreviewDialog";
import {formatSourceTime} from "./sourcePreviewUtils";

interface SourceChipsProps {
    sources: ChatSource[];
    roomId: string;
    messageId: string;
    sourcesPersisted: boolean;
}

function getSourceLocation(source: ChatSource): string {
    if (source.startMillis != null && source.endMillis != null) {
        return `${formatSourceTime(source.startMillis)}–${formatSourceTime(source.endMillis)}`;
    }
    return `Chunk ${source.chunkIndex}`;
}

function isFileSource(source: ChatSource): boolean {
    return typeof source.fileId === "string" && source.fileId.length > 0
        && Number.isInteger(source.chunkIndex) && source.chunkIndex >= 0;
}

function sourceKey(source: ChatSource): string {
    return JSON.stringify([source.fileId, source.chunkIndex, source.chunkId, source.startMillis, source.endMillis]);
}

export default function SourceChips({sources, roomId, messageId, sourcesPersisted}: SourceChipsProps) {
    const [selected, setSelected] = useState<{index: number; key: string} | null>(null);

    if (sources.length === 0) {
        return null;
    }

    const currentSource = selected ? sources[selected.index] : undefined;
    const showPreview = selected && sourcesPersisted && currentSource && sourceKey(currentSource) === selected.key;

    return (
        <div className="source-chips">
            <div className="source-chips-header">
                Sources · {sources.length}
            </div>

            <div className="source-chips-list">
                {sources.map((source, index) => {
                    const label = `${source.fileName} · ${getSourceLocation(source)}`;
                    const children = <>
                        <span className="source-chip-type">
                            {source.extension?.toUpperCase() || "FILE"}
                        </span>
                        <span className="source-chip-name">{source.fileName}</span>
                        <span className="source-chip-location">{getSourceLocation(source)}</span>
                    </>;

                    // Web/URL-only references remain display-only as before.
                    if (!isFileSource(source)) {
                        return <div key={`${index}-${source.fileId}`} className="source-chip" title={label}>{children}</div>;
                    }

                    return (
                        <button
                            key={`${sourceKey(source)}-${index}`}
                            type="button"
                            className="source-chip source-chip-button"
                            disabled={!sourcesPersisted}
                            title={sourcesPersisted ? label : "답변 저장 후 원문을 확인할 수 있습니다."}
                            aria-label={`출처 미리보기: ${label}`}
                            onClick={() => setSelected({index, key: sourceKey(source)})}
                        >
                            {children}
                        </button>
                    );
                })}
            </div>

            {!sourcesPersisted && sources.some(isFileSource) && (
                <p className="source-preview-pending">답변 저장 후 원문을 확인할 수 있습니다.</p>
            )}

            {showPreview && (
                <SourcePreviewDialog
                    key={`${roomId}-${messageId}-${selected.index}-${selected.key}`}
                    roomId={roomId}
                    messageId={messageId}
                    sourceIndex={selected.index}
                    source={currentSource}
                    onClose={() => setSelected(null)}
                />
            )}
        </div>
    );
}

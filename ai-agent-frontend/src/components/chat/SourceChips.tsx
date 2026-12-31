import {useState} from "react";
import type {ChatSource} from "../../types/chat";
import ProjectMemoryReferences from "./ProjectMemoryReferences";
import SourcePreviewDialog from "./SourcePreviewDialog";
import WebSourceCards from "./WebSourceCards";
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
    return JSON.stringify([source.sourceScope ?? "ROOM", source.projectId, source.fileId, source.chunkIndex, source.chunkId, source.startMillis, source.endMillis]);
}

export default function SourceChips({sources, roomId, messageId, sourcesPersisted}: SourceChipsProps) {
    const [selected, setSelected] = useState<{index: number; key: string} | null>(null);

    if (sources.length === 0) {
        return null;
    }

    // Keep original array indices for the document/vision preview API, even with mixed sources.
    const fileSources = sources.map((source, index) => ({source, index}))
         .filter(({source}) => source && source.url == null && source.sourceScope !== "PROJECT_MEMORY" && source.sourceScope !== "PROJECT_MEMORY_INPUT");
    const memoryCount = sources.filter(source => source?.sourceScope === "PROJECT_MEMORY").length;
    const currentSource = selected ? sources[selected.index] : undefined;
    const showPreview = selected && sourcesPersisted && currentSource && sourceKey(currentSource) === selected.key;

    return (
        <>
            {fileSources.length > 0 && <div className="source-chips">
                <div className="source-chips-header">
                    Sources · {fileSources.length}
                </div>

                <div className="source-chips-list">
                    {fileSources.map(({source, index}) => {
                        const label = `${source.sourceScope === "PROJECT" ? "프로젝트 파일 · " : ""}${source.fileName} · ${getSourceLocation(source)}`;
                        const children = <>
                            <span className="source-chip-type">
                                {source.sourceScope === "PROJECT" ? "📁 프로젝트" : source.extension?.toUpperCase() || "FILE"}
                            </span>
                            <span className="source-chip-name">{source.fileName}</span>
                            <span className="source-chip-location">{getSourceLocation(source)}</span>
                        </>;

                        // Preserve display-only legacy entries without a file reference.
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

                {!sourcesPersisted && fileSources.some(({source}) => isFileSource(source)) && (
                    <p className="source-preview-pending">답변 저장 후 원문을 확인할 수 있습니다.</p>
                )}

            </div>}
            {memoryCount > 0 && <ProjectMemoryReferences key={roomId + ":" + messageId} roomId={roomId}
                messageId={messageId} count={memoryCount} persisted={sourcesPersisted}/>}
            <WebSourceCards key={`${roomId}-${messageId}`} sources={sources} />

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
        </>
    );
}

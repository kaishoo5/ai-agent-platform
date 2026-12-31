import {useEffect, useRef, useState} from "react";
import axios from "axios";
import {createPortal} from "react-dom";
import {
    analyzeProjectFile, deleteProjectFile, getProjectChunk, listProjectFiles,
    projectFileUrl, uploadProjectFile, type ProjectChunkPreview,
    type ProjectFileList, type ProjectFileStatus, type ProjectSharedFile,
} from "../../api/projectSharedFileApi";
import type {ChatProject} from "../../types/chatProject";
import {useChatStore} from "../../store/chatStore";
import "../../styles/chatProject.css";

const labels: Record<ProjectFileStatus, string> = {
    UPLOADED: "분석 대기", ANALYZING: "분석 중", COMPLETED: "분석 완료",
    FAILED: "분석 실패", PREVIEW_ONLY: "미리보기 전용", DELETE_PENDING: "삭제 재시도 필요",
};
const images = ["png", "jpg", "jpeg", "gif", "webp"];
const allowed = ".txt,.md,.java,.js,.ts,.tsx,.json,.sql,.xml,.yaml,.yml,.properties,.pdf,.docx,.xlsx,.zip,.png,.jpg,.jpeg,.gif,.webp,.mp4,.mkv";
const formatSize = (bytes: number) => bytes >= 1024 ** 3 ? `${(bytes / 1024 ** 3).toFixed(2)} GB`
    : bytes >= 1024 ** 2 ? `${(bytes / 1024 ** 2).toFixed(1)} MB` : bytes >= 1024 ? `${(bytes / 1024).toFixed(1)} KB` : `${bytes} B`;
const fileType = (extension: string) => images.includes(extension) ? "이미지"
    : ["mp4", "mkv"].includes(extension) ? "영상" : extension === "zip" ? "ZIP" : "문서·코드";
const icon = (extension: string) => ({이미지: "🖼️", 영상: "🎞️", ZIP: "🗜️", "문서·코드": "📄"}[fileType(extension)]);
const message = (failure: unknown) => {
    const body = axios.isAxiosError(failure) ? failure.response?.data : null;
    return typeof body?.message === "string" ? body.message : "요청을 처리하지 못했습니다.";
};

function FilePreview({projectId, file}: {projectId: string; file: ProjectSharedFile}) {
    const [index, setIndex] = useState(0);
    const [chunk, setChunk] = useState<ProjectChunkPreview | null>(null);
    const [error, setError] = useState("");
    useEffect(() => {
        if (!file.chunkCount) return;
        const controller = new AbortController();
        getProjectChunk(projectId, file.id, index, controller.signal).then(value => {
            if (!controller.signal.aborted) {setChunk(value);setError("");}
        }).catch(() => {if (!controller.signal.aborted) setError("원문을 불러오지 못했습니다.");});
        return () => controller.abort();
    }, [projectId, file.id, file.chunkCount, file.analyzedAt, index]);
    const media = projectFileUrl(projectId, file.id, true);
    return <section className="shared-file-preview" aria-label="파일 미리보기">
        <strong title={file.originalName}>{file.originalName}</strong>
        <small>{formatSize(file.size)} · {file.extension.toUpperCase()} · {labels[file.status]}</small>
        {file.analyzedAt && <small>마지막 성공: {new Date(file.analyzedAt).toLocaleString()}</small>}
        {file.mediaPreview && file.status !== "DELETE_PENDING" && (images.includes(file.extension)
            ? <img src={media} alt={file.originalName}/>
            : <video src={media} controls preload="metadata"/>)}
        {file.chunkCount > 0 && file.status !== "DELETE_PENDING" && <>
            <div className="shared-file-actions">
                <button type="button" disabled={index === 0} onClick={() => setIndex(i => i - 1)}>이전</button>
                <span>Chunk {index + 1}/{file.chunkCount}</span>
                <button type="button" disabled={index >= file.chunkCount - 1} onClick={() => setIndex(i => i + 1)}>다음</button>
            </div>
            {error ? <p role="alert">{error}</p> : chunk?.chunkIndex === index ? <>
                {chunk.startMillis !== null && <small>{(chunk.startMillis / 1000).toFixed(1)}초 ~ {((chunk.endMillis ?? chunk.startMillis) / 1000).toFixed(1)}초</small>}
                <pre>{chunk.content}</pre>
            </> : <p role="status">원문 확인 중...</p>}
        </>}
        {!file.chunkCount && !file.mediaPreview && <p>분석 완료 후 원문을 확인할 수 있습니다. 원본은 다운로드할 수 있습니다.</p>}
    </section>;
}

export default function ProjectSharedFilesDialog({project, onClose}: {project: ChatProject; onClose: () => void}) {
    const dialog = useRef<HTMLDialogElement>(null);
    const input = useRef<HTMLInputElement>(null);
    const pending = useRef(false);
    const [data, setData] = useState<ProjectFileList | null>(null);
    const [revision, setRevision] = useState(0);
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState("");
    const [notice, setNotice] = useState("");
    const [query, setQuery] = useState("");
    const [type, setType] = useState("");
    const [status, setStatus] = useState("");
    const [sort, setSort] = useState("latest");
    const [autoAnalyze, setAutoAnalyze] = useState(false);
    const [menu, setMenu] = useState<string | null>(null);
    const [previewId, setPreviewId] = useState<string | null>(null);

    useEffect(() => {
        const element = dialog.current;
        const previous = document.activeElement;
        element?.showModal();
        return () => {
            element?.close();
            if (previous instanceof HTMLElement && previous.isConnected) previous.focus();
        };
    }, []);
    useEffect(() => {
        const controller = new AbortController();
        let timer: ReturnType<typeof setTimeout>;
        const refresh = async () => {
            try {
                const value = await listProjectFiles(project.id, controller.signal);
                if (controller.signal.aborted) return;
                if (!pending.current) {
                    setData(value);
                    useChatStore.getState().setProjectFileCount(project.id, value.files.length);
                }
                if (pending.current || value.files.some(f => f.status === "ANALYZING")) timer = setTimeout(refresh, 2000);
            } catch {
                if (!controller.signal.aborted) setError("파일 목록을 불러오지 못했습니다. 새로고침해 주세요.");
            }
        };
        void refresh();
        return () => {controller.abort();clearTimeout(timer);};
    }, [project.id, revision]);

    async function perform(action: () => Promise<void>) {
        if (pending.current) return;
        pending.current = true;
        setBusy(true);
        setError("");
        setNotice("");
        setMenu(null);
        try {await action();}
        catch (failure) {setError(message(failure));}
        finally {
            pending.current = false;
            setBusy(false);
            setRevision(r => r + 1);
        }
    }
    function upload(selected: FileList | File[]) {
        const selectedFiles = Array.from(selected);
        if (!selectedFiles.length || pending.current) return;
        void perform(async () => {
            const failures: string[] = [];
            let count = 0;
            for (const selectedFile of selectedFiles) {
                try {
                    const file = await uploadProjectFile(project.id, selectedFile);
                    count++;
                    if (autoAnalyze && file.status === "UPLOADED") await analyzeProjectFile(project.id, file.id);
                } catch (failure) {failures.push(`${selectedFile.name}: ${message(failure)}`);}
            }
            setNotice(`${count}개 파일 업로드 완료`);
            if (failures.length) setError(failures.join("\n"));
        });
    }
    function analyze(file: ProjectSharedFile) {
        if (!window.confirm(`${file.originalName} 분석을 시작하시겠습니까? 설정된 AI 모델에 따라 외부 API 호출 및 비용이 발생할 수 있습니다. 기존 분석 결과는 성공 시에만 교체됩니다.`)) return;
        void perform(async () => {await analyzeProjectFile(project.id, file.id);setNotice("분석을 요청했습니다.");});
    }
    function remove(file: ProjectSharedFile) {
        if (!window.confirm(`${file.originalName} 공용 파일과 해당 분석 결과를 삭제하시겠습니까? 채팅방 전용 파일은 삭제되지 않습니다.`)) return;
        void perform(async () => {
            await deleteProjectFile(project.id, file.id);
            if (previewId === file.id) setPreviewId(null);
            setNotice("공용 파일을 삭제했습니다.");
        });
    }

    const displayed = (data?.files ?? []).filter(f => f.originalName.toLocaleLowerCase().includes(query.trim().toLocaleLowerCase())
        && (!type || fileType(f.extension) === type) && (!status || f.status === status))
        .sort((a, b) => sort === "name" ? a.originalName.localeCompare(b.originalName) : sort === "size" ? b.size - a.size
            : b.createdAt.localeCompare(a.createdAt));
    const preview = data?.files.find(f => f.id === previewId);

    return createPortal(<dialog ref={dialog} className="chat-project-dialog shared-files-dialog" aria-label="프로젝트 파일 관리"
        onCancel={event => {event.preventDefault();if (!busy) onClose();}}>
        <header><h2>프로젝트 파일 관리</h2><button type="button" aria-label="닫기" disabled={busy} onClick={onClose}>×</button></header>
        <p className="shared-files-summary"><strong>{project.icon} {project.name}</strong>
            <span>{data ? `${data.files.length}개 · ${formatSize(data.totalSize)}` : "조회 중"}</span></p>
        <p>공용 파일은 채팅방 첨부파일과 별개이며 이번 버전에서는 AI 대화 및 검색에 자동 포함되지 않습니다.</p>
        <div className="shared-files-drop" onDragOver={event => event.preventDefault()} onDrop={event => {event.preventDefault();upload(event.dataTransfer.files);}}>
            <input type="file" multiple accept={allowed} ref={input} hidden onChange={event => {
                if (event.target.files) upload(event.target.files);
                event.target.value = "";
            }}/>
            <button type="button" className="project-primary" disabled={busy} onClick={() => input.current?.click()}>파일 업로드</button>
            <span>또는 여기에 파일을 끌어 놓으세요.</span>
            <small>문서·코드·ZIP·이미지 500MB / MP4·MKV 4GB 이하</small>
            <label className="project-checkbox"><input type="checkbox" checked={autoAnalyze} disabled={busy}
                onChange={event => setAutoAnalyze(event.target.checked)}/> 업로드 후 분석 실행 (외부 AI 비용 발생 가능성에 동의)</label>
            <small>기본값은 업로드만 수행합니다. 이미지는 원본 및 미리보기 전용입니다.</small>
        </div>
        <div className="shared-file-filters">
            <input type="search" placeholder="파일명 검색" aria-label="파일명 검색" value={query} onChange={e => setQuery(e.target.value)}/>
            <select aria-label="파일 유형" value={type} onChange={e => setType(e.target.value)}>
                <option value="">모든 유형</option>{["문서·코드", "ZIP", "이미지", "영상"].map(t => <option key={t}>{t}</option>)}
            </select>
            <select aria-label="분석 상태" value={status} onChange={e => setStatus(e.target.value)}>
                <option value="">모든 상태</option>{Object.entries(labels).map(([key, label]) => <option key={key} value={key}>{label}</option>)}
            </select>
            <select aria-label="정렬" value={sort} onChange={e => setSort(e.target.value)}>
                <option value="latest">최신순</option><option value="name">이름순</option><option value="size">용량순</option>
            </select>
            <button type="button" disabled={busy} onClick={() => {setError("");setRevision(r => r + 1);}}>새로고침</button>
        </div>
        {busy && <p role="status">파일 요청 처리 중...</p>}
        {notice && <p role="status">{notice}</p>}
        {error && <p role="alert" className="project-error shared-file-error">{error}</p>}
        {!data && !error && <p role="status">파일 목록 확인 중...</p>}
        {data && !displayed.length && <p>표시할 공용 파일이 없습니다.</p>}
        <div className="shared-file-list">{displayed.map(file => <article key={file.id} className="shared-file-row">
            <div className="shared-file-title">
                <span aria-hidden="true">{icon(file.extension)}</span>
                <button type="button" title={file.originalName} className="shared-file-name" disabled={file.status === "DELETE_PENDING"}
                    onClick={() => setPreviewId(file.id)}>{file.originalName}</button>
                <button type="button" aria-label={file.originalName + " 메뉴"} aria-expanded={menu === file.id}
                    disabled={busy} onClick={() => setMenu(menu === file.id ? null : file.id)}>⋯</button>
            </div>
            <small>{file.extension.toUpperCase()} · {formatSize(file.size)} · {new Date(file.createdAt).toLocaleString()}</small>
            <small>{labels[file.status]} · Chunk {file.chunkCount}개 · Embedding {file.embeddingStatus === "COMPLETED" ? "완료" :
                file.embeddingStatus === "PROCESSING" ? "처리 중" : "미처리"}</small>
            {file.errorMessage && <small className="project-error">{file.errorMessage}{file.chunkCount > 0 && " (기존 분석 결과 유지)"}</small>}
            {menu === file.id && <div className="shared-file-actions">
                {file.status !== "DELETE_PENDING" && <>
                    <button type="button" onClick={() => {setPreviewId(file.id);setMenu(null);}}>상세·미리보기</button>
                    <a href={projectFileUrl(project.id, file.id)} download={file.originalName}>원본 다운로드</a>
                    {file.status !== "PREVIEW_ONLY" && file.status !== "ANALYZING" && <button type="button" onClick={() => analyze(file)}>
                        {file.status === "FAILED" ? "재시도" : file.status === "COMPLETED" ? "재분석" : "분석"}</button>}
                </>}
                <button type="button" className="project-danger" disabled={file.status === "ANALYZING"} onClick={() => remove(file)}>삭제</button>
            </div>}
        </article>)}</div>
        {preview && <><button type="button" onClick={() => setPreviewId(null)}>미리보기 닫기</button>
            <FilePreview key={preview.id + (preview.analyzedAt ?? "")} projectId={project.id} file={preview}/></>}
    </dialog>, document.body);
}

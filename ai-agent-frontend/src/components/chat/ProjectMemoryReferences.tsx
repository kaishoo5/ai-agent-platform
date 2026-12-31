import {useEffect, useState} from "react";
import {getProjectMemoryReferences, type ProjectMemoryReference} from "../../api/projectMemoryApi";
import {useChatStore} from "../../store/chatStore";
import ProjectMemoryDialog from "./ProjectMemoryDialog";

export default function ProjectMemoryReferences({roomId, messageId, count, persisted}: {
    roomId: string; messageId: string; count: number; persisted: boolean;
}) {
    const [expanded, setExpanded] = useState(false);
    const [references, setReferences] = useState<ProjectMemoryReference[]>([]);
    const [loading, setLoading] = useState(false);
    const [error, setError] = useState(false);
    const [manage, setManage] = useState(false);
    const projectId = useChatStore(state => state.rooms.find(room => room.id === roomId)?.projectId);
    const project = useChatStore(state => state.projects.find(p => p.id === projectId));

    useEffect(() => {
        if (!expanded || !persisted) return;
        const controller = new AbortController();
        getProjectMemoryReferences(roomId, messageId, controller.signal).then(value => {
            if (!controller.signal.aborted) {setReferences(value);setLoading(false);setError(false);}
        }).catch(() => {
            if (!controller.signal.aborted) {setLoading(false);setError(true);}
        });
        return () => controller.abort();
    }, [expanded, persisted, roomId, messageId, projectId, project?.memoryCount]);

    function toggle() {
        if (!expanded) {setReferences([]);setLoading(true);setError(false);}
        setExpanded(e => !e);
    }

    return <section className="project-memory-references">
        <button type="button" disabled={!persisted} aria-expanded={expanded} onClick={toggle}>참고한 프로젝트 기억 {count}개 {expanded ? "▴" : "▾"}</button>
        {expanded && <>
            {loading && <small role="status">기억 확인 중...</small>}
            {error && <small role="alert">기억을 확인할 수 없습니다.</small>}
            {references.map(ref => <div key={ref.id}>
                {ref.available && ref.projectId === projectId ? <><strong>{ref.topic}</strong><p>{ref.content}</p></>
                    : <small>삭제되었거나 현재 채팅방에서 접근할 수 없는 기억입니다.</small>}
            </div>)}
            {references.some(ref => ref.available && ref.projectId === projectId) && project && <>
                <small>현재 저장된 기억이며 답변 이후 수정되었을 수 있습니다.</small>
                <button type="button" onClick={() => setManage(true)}>프로젝트 기억 관리</button>
            </>}
        </>}
        {manage && project && <ProjectMemoryDialog key={project.id} project={project} onClose={() => setManage(false)}/>}
    </section>;
}

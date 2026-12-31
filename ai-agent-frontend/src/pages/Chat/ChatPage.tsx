import {useEffect, useState} from "react";

import ProjectRagControl from "../../components/chat/ProjectRagControl";
import ProjectSharedFilesDialog from "../../components/chat/ProjectSharedFilesDialog";
import ChatBudgetBanner from "../../components/chat/ChatBudgetBanner";
import ChatRoomModelSelector from "../../components/chat/ChatRoomModelSelector";
import ChatPersonaSelector from "../../components/chat/ChatPersonaSelector";
import ChatInput from "../../components/chat/ChatInput";
import ChatMessageList from "../../components/chat/ChatMessageList";
import {useChatStore} from "../../store/chatStore";

function ChatPage() {
    const [ragRefresh, setRagRefresh] = useState(0);
    const [filesProjectId, setFilesProjectId] = useState<string | null>(null);
    const loadRooms = useChatStore(
        (state) => state.loadRooms,
    );

    const rooms = useChatStore(
        (state) => state.rooms,
    );

    const activeRoomId = useChatStore(
        (state) => state.activeRoomId,
    );

    const isGenerating = useChatStore(
        (state) => state.isGenerating,
    );

    const generatingRoomId = useChatStore(state => state.generatingRoomId);
    const projects = useChatStore(state => state.projects);
    const activeRoom = rooms.find(
        (room) => room.id === activeRoomId,
    );

    const project = projects.find(p => p.id === activeRoom?.projectId);

    useEffect(() => {
        void loadRooms();
    }, [
        loadRooms,
    ]);

    return (
        <div className="chat-page">
            <header className={project ? "chat-header project-chat-header" : "chat-header"}>
                <div className="chat-header-title">
                    <strong>
                        {activeRoom?.title || "New conversation"}
                    </strong>

                    <span title={project?.name}>
                        {project ? `${project.icon} ${project.name}` : "AI Agent Workspace"}
                    </span>
                    {project && <button type="button" className="project-files-header-button"
                        onClick={() => setFilesProjectId(project.id)}>프로젝트 파일 {project.sharedFileCount ?? 0}개</button>}
                </div>

                {activeRoom && <div className="chat-header-model-controls">
                    <ChatPersonaSelector key={`persona-${activeRoom.id}`} roomId={activeRoom.id} personaId={activeRoom.personaId} personaMode={activeRoom.personaMode}
                        projectId={activeRoom.projectId} projectPersonaId={project?.defaultPersonaId}/>
                    <ChatRoomModelSelector key={`model-${activeRoom.id}`} roomId={activeRoom.id} selection={activeRoom.modelSelection} projectModels={project?.modelSelection}/>
                </div>}

                <div className="chat-header-status">
                    <span
                        className={
                            isGenerating
                                ? "chat-header-status-dot generating"
                                : "chat-header-status-dot"
                        }
                    />

                    <span>
                        {isGenerating
                            ? "Generating"
                            : "Ready"}
                    </span>
                </div>
            </header>

            {project && activeRoom && <ProjectRagControl key={activeRoom.id + ":" + project.id + ":" + ragRefresh}
                roomId={activeRoom.id} projectId={project.id} fileCount={project.sharedFileCount ?? 0}
                projectConsent={project.ragExternalConsent ?? false}
                blocked={generatingRoomId === activeRoom.id}/>}
            <ChatBudgetBanner generating={isGenerating}/>
            <ChatMessageList />

            <ChatInput />
            {project && filesProjectId === project.id && <ProjectSharedFilesDialog key={project.id} project={project}
                onClose={() => {setFilesProjectId(null);setRagRefresh(r => r + 1);}}/>}
        </div>
    );
}

export default ChatPage;
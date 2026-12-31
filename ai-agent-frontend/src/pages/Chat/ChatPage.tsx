import {useEffect} from "react";

import ChatBudgetBanner from "../../components/chat/ChatBudgetBanner";
import ChatRoomModelSelector from "../../components/chat/ChatRoomModelSelector";
import ChatPersonaSelector from "../../components/chat/ChatPersonaSelector";
import ChatInput from "../../components/chat/ChatInput";
import ChatMessageList from "../../components/chat/ChatMessageList";
import {useChatStore} from "../../store/chatStore";

function ChatPage() {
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
            <header className="chat-header">
                <div className="chat-header-title">
                    <strong>
                        {activeRoom?.title || "New conversation"}
                    </strong>

                    <span title={project?.name}>
                        {project ? `${project.icon} ${project.name}` : "AI Agent Workspace"}
                    </span>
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

            <ChatBudgetBanner generating={isGenerating}/>
            <ChatMessageList />

            <ChatInput />
        </div>
    );
}

export default ChatPage;
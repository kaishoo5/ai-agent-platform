import {useEffect, useState} from "react";
import {useNavigate} from "react-router-dom";
import {useChatStore} from "../../store/chatStore";
import ProjectMemoryDialog from "./ProjectMemoryDialog";
import ProjectSharedFilesDialog from "./ProjectSharedFilesDialog";
import ChatProjectAiDialog from "./ChatProjectAiDialog";
import type {ChatProject} from "../../types/chatProject";
import ChatProjectDialog, {type ProjectDialogMode} from "./ChatProjectDialog";
import type {ChatRoom} from "../../types/chat";

interface ChatRoomListProps {
    onRoomSelected?: () => void;
    onOpenSearch: () => void;
}

function ChatRoomList({
                          onRoomSelected,
                          onOpenSearch,
                      }: ChatRoomListProps) {
    const navigate = useNavigate();
    const [memoryProject, setMemoryProject] = useState<ChatProject | null>(null);
    const [filesProject, setFilesProject] = useState<ChatProject | null>(null);
    const [aiProject, setAiProject] = useState<ChatProject | null>(null);
    const [projectDialog, setProjectDialog] = useState<ProjectDialogMode | null>(null);
    const [projectMenu, setProjectMenu] = useState<string | null>(null);
    const [projectError, setProjectError] = useState("");
    const projects = useChatStore(state => state.projects);
    const projectsLoaded = useChatStore(state => state.projectsLoaded);
    const listError = useChatStore(state => state.projectError);
    const projectBusy = useChatStore(state => state.projectBusy);
    const expanded = useChatStore(state => state.expandedProjects);
    const setExpanded = useChatStore(state => state.setProjectExpanded);
    const generatingRoomId = useChatStore(state => state.generatingRoomId);
    const initialized = useChatStore(state => state.isInitialized);

    const [
        deleteConfirmRoomId,
        setDeleteConfirmRoomId,
    ] = useState<string | null>(null);

    const [
        menuRoomId,
        setMenuRoomId,
    ] = useState<string | null>(null);

    const [
        editingRoomId,
        setEditingRoomId,
    ] = useState<string | null>(null);

    const [
        editingTitle,
        setEditingTitle,
    ] = useState("");

    const rooms = useChatStore(
        (state) => state.rooms,
    );

    const activeRoomId = useChatStore(
        (state) => state.activeRoomId,
    );

    const createRoom = useChatStore(
        (state) => state.createRoom,
    );

    const setActiveRoom = useChatStore(
        (state) => state.setActiveRoom,
    );

    const deleteRoom = useChatStore(
        (state) => state.deleteRoom,
    );

    const updateRoomTitle = useChatStore(
        (state) => state.updateRoomTitle,
    );

    const updateRoomPinned = useChatStore(
        (state) => state.updateRoomPinned,
    );

    useEffect(() => {
        if (!menuRoomId) {
            return;
        }

        const handleDocumentPointerDown = (
            event: MouseEvent,
        ): void => {
            const target = event.target;

            if (!(target instanceof Element)) {
                return;
            }

            if (
                target.closest(
                    `[data-room-menu="${menuRoomId}"]`,
                )
            ) {
                return;
            }

            setMenuRoomId(null);
        };

        document.addEventListener(
            "mousedown",
            handleDocumentPointerDown,
        );

        return () => {
            document.removeEventListener(
                "mousedown",
                handleDocumentPointerDown,
            );
        };
    }, [menuRoomId]);

    const handleCreateRoom = async (projectId: string | null = null): Promise<void> => {
        try {
            await createRoom(projectId);

            window.dispatchEvent(
                new Event("chat:new-room"),
            );

            navigate("/");
            onRoomSelected?.();
        } catch (error) {
            setProjectError("채팅방을 생성하지 못했습니다. 프로젝트 상태를 확인해 주세요.");
            console.error("채팅방 생성 중 오류가 발생했습니다.", error);
        }
    };

    const handleSelectRoom = async (
        roomId: string,
    ): Promise<void> => {
        await setActiveRoom(roomId);
        navigate("/");
        onRoomSelected?.();
    };

    const handleEditStart = (
        roomId: string,
        title: string,
    ): void => {
        setMenuRoomId(null);
        setDeleteConfirmRoomId(null);
        setEditingRoomId(roomId);
        setEditingTitle(title);
    };

    const handleEditCancel = (): void => {
        setEditingRoomId(null);
        setEditingTitle("");
    };

    const handleEditSave = async (
        roomId: string,
    ): Promise<void> => {
        const title = editingTitle.trim();

        if (!title) {
            handleEditCancel();
            return;
        }

        try {
            await updateRoomTitle(
                roomId,
                title,
            );
            handleEditCancel();
        } catch (error) {
            console.error(
                "채팅방 제목 변경 중 오류가 발생했습니다.",
                error,
            );
        }
    };

    const handlePinnedToggle = async (
        room: ChatRoom,
    ): Promise<void> => {
        setMenuRoomId(null);

        try {
            await updateRoomPinned(
                room.id,
                !room.pinned,
            );
        } catch (error) {
            console.error(
                "채팅방 고정 상태 변경 중 오류가 발생했습니다.",
                error,
            );
        }
    };

    const handleDeleteRequest = (
        roomId: string,
    ): void => {
        setMenuRoomId(null);
        setDeleteConfirmRoomId(roomId);
    };

    const handleDeleteCancel = (
        event: React.MouseEvent<HTMLButtonElement>,
    ): void => {
        event.stopPropagation();
        setDeleteConfirmRoomId(null);
    };

    const handleDeleteConfirm = async (
        event: React.MouseEvent<HTMLButtonElement>,
        roomId: string,
    ): Promise<void> => {
        event.stopPropagation();

        try {
            await deleteRoom(roomId);
            setDeleteConfirmRoomId(null);
        } catch (error) {
            console.error(
                "채팅방 삭제 중 오류가 발생했습니다.",
                error,
            );
        }
    };

    const sortedRooms = (items: ChatRoom[]) => [...items].sort((a, b) =>
        Number(b.pinned) - Number(a.pinned) || b.updatedAt.localeCompare(a.updatedAt) || a.id.localeCompare(b.id));
    const general = sortedRooms(rooms.filter(room => !room.projectId));
    const pinnedRooms = general.filter(room => room.pinned);
    const recentRooms = general.filter(room => !room.pinned);
    const grouped = new Map<string, ChatRoom[]>();
    for (const room of rooms) {
        if (!room.projectId) continue;
        const group = grouped.get(room.projectId) ?? [];
        group.push(room);
        grouped.set(room.projectId, group);
    }
    const activity = (id: string, updatedAt: string) =>
        (grouped.get(id) ?? []).reduce((last, room) => room.updatedAt > last ? room.updatedAt : last, updatedAt);
    const ordered = [...projects].sort((a, b) => Number(b.favorite) - Number(a.favorite)
        || activity(b.id, b.updatedAt).localeCompare(activity(a.id, a.updatedAt)) || a.id.localeCompare(b.id));
    const orphaned = rooms.filter(r => r.projectId && !projects.some(p => p.id === r.projectId));

    const renderRoom = (
        room: ChatRoom,
    ) => {
        const isActive =
            room.id === activeRoomId;

        const isMenuOpen =
            menuRoomId === room.id;

        return (
            <div
                key={room.id}
                className={
                    isActive
                        ? "chat-room-item active"
                        : "chat-room-item"
                }
                role="button"
                tabIndex={0}
                aria-current={
                    isActive
                        ? "page"
                        : undefined
                }
                title={room.title}
                onClick={() => {
                    if (
                        editingRoomId === room.id
                        || deleteConfirmRoomId === room.id
                    ) {
                        return;
                    }

                    void handleSelectRoom(room.id);
                }}
                onKeyDown={(event) => {
                    if (
                        editingRoomId === room.id
                        || deleteConfirmRoomId === room.id
                    ) {
                        return;
                    }

                    if (
                        event.key === "Enter"
                        || event.key === " "
                    ) {
                        event.preventDefault();
                        void handleSelectRoom(room.id);
                    }
                }}
            >
                <span
                    className={
                        room.pinned
                            ? "chat-room-icon pinned"
                            : "chat-room-icon"
                    }
                    aria-hidden="true"
                >
                    {room.pinned ? "◆" : "◇"}
                </span>

                {editingRoomId === room.id ? (
                    <input
                        className="chat-room-title-input"
                        value={editingTitle}
                        maxLength={200}
                        autoFocus
                        aria-label="채팅방 제목"
                        onClick={(event) => {
                            event.stopPropagation();
                        }}
                        onChange={(event) => {
                            setEditingTitle(
                                event.target.value,
                            );
                        }}
                        onKeyDown={(event) => {
                            event.stopPropagation();

                            if (event.key === "Enter") {
                                event.preventDefault();
                                void handleEditSave(room.id);
                                return;
                            }

                            if (event.key === "Escape") {
                                event.preventDefault();
                                handleEditCancel();
                            }
                        }}
                        onBlur={() => {
                            void handleEditSave(room.id);
                        }}
                    />
                ) : (
                    <span
                        className="chat-room-title"
                        onDoubleClick={(event) => {
                            event.stopPropagation();
                            handleEditStart(
                                room.id,
                                room.title,
                            );
                        }}
                    >
                        {room.title}
                    </span>
                )}

                {editingRoomId !== room.id && (
                    <div
                        className="chat-room-menu-wrap"
                        data-room-menu={room.id}
                    >
                        <button
                            type="button"
                            className="chat-room-menu-button"
                            aria-label="채팅방 메뉴"
                            aria-expanded={isMenuOpen}
                            title="채팅방 메뉴"
                            onClick={(event) => {
                                event.stopPropagation();
                                setDeleteConfirmRoomId(null);
                                setMenuRoomId(
                                    isMenuOpen
                                        ? null
                                        : room.id,
                                );
                            }}
                        >
                            ⋯
                        </button>

                        {isMenuOpen && (
                            <div
                                className="chat-room-menu"
                                role="menu"
                                onClick={(event) => {
                                    event.stopPropagation();
                                }}
                            >
                                <button
                                    type="button"
                                    role="menuitem"
                                    onClick={() => {
                                        void handlePinnedToggle(room);
                                    }}
                                >
                                    <span aria-hidden="true">
                                        {room.pinned ? "◇" : "◆"}
                                    </span>
                                    <span>
                                        {room.pinned
                                            ? "고정 해제"
                                            : "고정"}
                                    </span>
                                </button>

                                <button
                                    type="button"
                                    role="menuitem"
                                    onClick={() => {
                                        handleEditStart(
                                            room.id,
                                            room.title,
                                        );
                                    }}
                                >
                                    <span aria-hidden="true">✎</span>
                                    <span>이름 변경</span>
                                </button>
                                <button type="button" role="menuitem" disabled={projectBusy || generatingRoomId === room.id}
                                    onClick={() => {setMenuRoomId(null);setProjectDialog({kind: "move", room});}}>
                                    <span aria-hidden="true">↪</span><span>프로젝트로 이동</span>
                                </button>

                                <div className="chat-room-menu-divider" />

                                <button
                                    type="button"
                                    role="menuitem"
                                    className="danger"
                                    onClick={() => {
                                        handleDeleteRequest(room.id);
                                    }}
                                >
                                    <span aria-hidden="true">×</span>
                                    <span>삭제</span>
                                </button>
                            </div>
                        )}
                    </div>
                )}

                {deleteConfirmRoomId === room.id && (
                    <div
                        className="chat-room-delete-confirm"
                        role="dialog"
                        aria-label="채팅방 삭제 확인"
                        onClick={(event) => {
                            event.stopPropagation();
                        }}
                        onKeyDown={(event) => {
                            event.stopPropagation();
                        }}
                    >
                        <div className="chat-room-delete-confirm-title">
                            이 채팅을 삭제할까요?
                        </div>

                        <div className="chat-room-delete-confirm-description">
                            삭제한 대화는 복구할 수 없습니다.
                        </div>

                        <div className="chat-room-delete-confirm-actions">
                            <button
                                type="button"
                                className="chat-room-delete-cancel-button"
                                onClick={handleDeleteCancel}
                            >
                                취소
                            </button>

                            <button
                                type="button"
                                className="chat-room-delete-confirm-button"
                                onClick={(event) => {
                                    void handleDeleteConfirm(
                                        event,
                                        room.id,
                                    );
                                }}
                            >
                                삭제
                            </button>
                        </div>
                    </div>
                )}
            </div>
        );
    };

    return (
        <section className="chat-room-section">
            <button
                type="button"
                className="new-chat-button"
                onClick={() => {
                    void handleCreateRoom();
                }}
            >
                <span className="new-chat-button-icon">+</span>
                <span>New chat</span>
            </button>

            <button
                type="button"
                className="chat-search-open-button"
                onClick={onOpenSearch}
                aria-label="채팅 검색"
                title="채팅 검색 (Ctrl+K)"
            >
                <span aria-hidden="true">⌕</span>
                <span>채팅 검색</span>
                <kbd>Ctrl K</kbd>
            </button>

            <div className="chat-room-list">
                <div className="chat-project-list">
                    <button type="button" disabled={projectBusy || !projectsLoaded} onClick={() => setProjectDialog({kind: "create"})}>＋ 프로젝트 생성</button>
                    {listError && <div className="chat-project-empty" role="alert">{listError}
                        <button type="button" onClick={() => void useChatStore.getState().loadProjects()}>새로고침</button></div>}
                    {projectError && <div role="alert" className="project-error">{projectError}</div>}
                    {projectsLoaded && !ordered.length && <div className="chat-project-empty">프로젝트가 없습니다.</div>}
                    {ordered.map(project => {
                        const children = sortedRooms(grouped.get(project.id) ?? []);
                        const count = initialized ? children.length : project.roomCount;
                        const open = expanded[project.id] ?? false;
                        return <div key={project.id} className="chat-project-group">
                            <div className="chat-project-row">
                                <button type="button" className="chat-project-toggle" title={project.name}
                                    aria-expanded={open} onClick={() => setExpanded(project.id, !open)}>
                                    <span aria-hidden="true">{open ? "▾" : "▸"}</span>
                                    <span style={{color: project.color}}>{project.icon}</span>
                                    <span className="chat-project-name">{project.favorite ? "★ " : ""}{project.name}</span>
                                    <small className="chat-project-count">{count}</small>
                                </button>
                                <button type="button" title="프로젝트 새 채팅" aria-label={project.name + " 새 채팅"}
                                    disabled={projectBusy} onClick={() => void handleCreateRoom(project.id)}>＋</button>
                                <button type="button" title="프로젝트 메뉴" aria-label={project.name + " 메뉴"}
                                    aria-expanded={projectMenu === project.id} onClick={() => setProjectMenu(projectMenu === project.id ? null : project.id)}>⋯</button>
                            </div>
                            {projectMenu === project.id && <div className="chat-project-actions">
                                <button type="button" disabled={projectBusy} onClick={() => {
                                    setProjectMenu(null);
                                    void useChatStore.getState().favoriteProject(project.id, !project.favorite)
                                        .catch(() => setProjectError("즐겨찾기를 변경하지 못했습니다."));
                                }}>{project.favorite ? "즐겨찾기 해제" : "즐겨찾기"}</button>
                                <button type="button" disabled={projectBusy} onClick={() => {setProjectMenu(null);setProjectDialog({kind: "edit", project});}}>수정</button>
                                <button type="button" disabled={projectBusy} onClick={() => {setProjectMenu(null);setAiProject(project);}}>AI 설정</button>
                                <button type="button" disabled={projectBusy} onClick={() => {setProjectMenu(null);setFilesProject(project);}}>파일 관리</button>
                                <button type="button" disabled={projectBusy} onClick={() => {setProjectMenu(null);setMemoryProject(project);}}>프로젝트 기억 관리 ({project.memoryCount ?? 0})</button>
                                <button type="button" disabled={projectBusy} onClick={() => {setProjectMenu(null);setProjectDialog({kind: "delete", project});}}>삭제</button>
                            </div>}
                            {open && <div className="chat-project-rooms">
                                {children.length ? children.map(renderRoom) : <div className="chat-project-empty">채팅방 없음</div>}
                            </div>}
                        </div>;
                    })}
                </div>
                {orphaned.length > 0 && <><div className="chat-room-header">프로젝트 조회 필요</div>{sortedRooms(orphaned).map(renderRoom)}</>}
                <div className="chat-room-header">일반 채팅</div>
                {pinnedRooms.length > 0 && (
                    <>
                        <div className="chat-room-header">
                            Pinned
                        </div>
                        {pinnedRooms.map(renderRoom)}
                    </>
                )}

                {recentRooms.length > 0 && (
                    <>
                        <div className="chat-room-header">
                            Recent
                        </div>
                        {recentRooms.map(renderRoom)}
                    </>
                )}
            </div>
            {memoryProject && <ProjectMemoryDialog key={memoryProject.id} project={memoryProject} onClose={() => setMemoryProject(null)}/>}
            {filesProject && <ProjectSharedFilesDialog key={filesProject.id} project={filesProject} onClose={() => setFilesProject(null)}/>}
            {aiProject && <ChatProjectAiDialog project={aiProject} onClose={() => setAiProject(null)}/>}
            {projectDialog && <ChatProjectDialog mode={projectDialog} onClose={() => setProjectDialog(null)}/>}
        </section>
    );
}

export default ChatRoomList;

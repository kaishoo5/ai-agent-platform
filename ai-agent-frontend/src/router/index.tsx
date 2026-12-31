import { createBrowserRouter } from "react-router-dom";

import MainLayout from "../layouts/MainLayout";
import ChatPage from "../pages/Chat/ChatPage";
import LoginPage from "../pages/Login/LoginPage";
import SettingsPage from "../pages/Settings/SettingsPage";
import AiUsagePage from "../pages/Settings/AiUsagePage";
import ChatPersonasPage from "../pages/Settings/ChatPersonasPage";
import PromptTemplatesPage from "../pages/Settings/PromptTemplatesPage";
import RagSearchInspectorPage from "../pages/Settings/RagSearchInspectorPage";
import NotFoundPage from "../pages/NotFound/NotFoundPage";

const router = createBrowserRouter([
    {
        path: "/",
        element: <MainLayout />,
        children: [
            {
                index: true,
                element: <ChatPage />,
            },
            {
                path: "settings",
                element: <SettingsPage />,
            },
            {
                path: "settings/ai-usage",
                element: <AiUsagePage />,
            },
            {
                path: "settings/chat-personas",
                element: <ChatPersonasPage />,
            },
            {
                path: "settings/prompt-templates",
                element: <PromptTemplatesPage />,
            },
            {
                path: "settings/rag-search",
                element: <RagSearchInspectorPage />,
            },
        ],
    },
    {
        path: "/login",
        element: <LoginPage />,
    },
    {
        path: "*",
        element: <NotFoundPage />,
    },
]);

export default router;
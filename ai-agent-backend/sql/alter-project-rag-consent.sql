-- Apply after alter-chat-room-project-rag.sql (PR #29).
-- NULL project consent is OFF; NULL room denial and no matching legacy consent ID inherit.
-- Existing explicitly allowed rooms keep their ORIGINAL project-bound consent IDs.
ALTER TABLE chat_project
    ADD COLUMN RAG_EXTERNAL_CONSENT BOOLEAN NULL;

ALTER TABLE chat_room
    ADD COLUMN PROJECT_RAG_CONSENT_DENIED BOOLEAN NULL;

-- Run after PR #28 project_shared_file/project_shared_chunk creation.
-- NULL enabled inherits ON; NULL consent means no external-model consent.
ALTER TABLE chat_room
    ADD COLUMN PROJECT_RAG_ENABLED BOOLEAN NULL,
    ADD COLUMN PROJECT_RAG_CONSENT_ID VARCHAR(36) NULL;

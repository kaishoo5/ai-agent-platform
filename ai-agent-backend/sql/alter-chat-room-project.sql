-- Run after create-chat-project.sql, before backend start.
-- Existing chat rooms remain general (NULL). No cascading deletion.
ALTER TABLE chat_room
    ADD COLUMN IF NOT EXISTS PROJECT_ID VARCHAR(36) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL,
    ADD INDEX IF NOT EXISTS idx_chat_room_project (PROJECT_ID);
-- Explicit matching collation for the foreign key.
ALTER TABLE chat_room
    ADD CONSTRAINT fk_chat_room_project FOREIGN KEY (PROJECT_ID)
        REFERENCES chat_project(ID) ON DELETE RESTRICT ON UPDATE RESTRICT;

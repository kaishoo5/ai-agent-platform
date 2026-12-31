-- Run after create-chat-persona.sql. Existing rooms remain unassigned.
ALTER TABLE chat_room
    ADD COLUMN IF NOT EXISTS PERSONA_ID VARCHAR(36) NULL,
    ADD INDEX IF NOT EXISTS idx_chat_room_persona (PERSONA_ID);
-- The application clears room links on role deletion in one transaction.

-- NULL legacy mode retains existing semantics: PERSONA_ID non-null = direct,
-- PERSONA_ID null = no role. New project rooms are explicitly INHERIT.
ALTER TABLE chat_room
    ADD COLUMN IF NOT EXISTS PERSONA_MODE VARCHAR(16) NULL;

-- Apply once before deploying (Hibernate ddl-auto=validate).
-- Existing rooms stay LEGACY and are never eligible for automatic AI titles.
ALTER TABLE chat_room
    ADD COLUMN TITLE_STATE VARCHAR(16) NOT NULL DEFAULT 'LEGACY';

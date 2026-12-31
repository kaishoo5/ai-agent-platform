-- Run after the project-management migrations. All existing settings are preserved.
ALTER TABLE chat_project
    ADD COLUMN IF NOT EXISTS INSTRUCTIONS TEXT NULL,
    ADD COLUMN IF NOT EXISTS DEFAULT_PERSONA_ID VARCHAR(36) NULL,
    ADD COLUMN IF NOT EXISTS TEXT_PROVIDER VARCHAR(16) NULL,
    ADD COLUMN IF NOT EXISTS TEXT_MODEL VARCHAR(500) NULL,
    ADD COLUMN IF NOT EXISTS VISION_PROVIDER VARCHAR(16) NULL,
    ADD COLUMN IF NOT EXISTS VISION_MODEL VARCHAR(500) NULL,
    ADD INDEX IF NOT EXISTS idx_chat_project_persona (DEFAULT_PERSONA_ID);
-- Match the existing chat_persona.ID character set/collation (may differ from
-- chat_project). Run the FK addition once. No existing column or data is altered.
SELECT CHARACTER_SET_NAME, COLLATION_NAME INTO @persona_charset, @persona_collation
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'chat_persona' AND COLUMN_NAME = 'ID';
SET @project_persona_fk = CONCAT(
    'ALTER TABLE chat_project MODIFY DEFAULT_PERSONA_ID VARCHAR(36) CHARACTER SET ',
    @persona_charset, ' COLLATE ', @persona_collation,
    ' NULL, ADD CONSTRAINT fk_chat_project_default_persona FOREIGN KEY (DEFAULT_PERSONA_ID) ',
    'REFERENCES chat_persona(ID) ON DELETE RESTRICT ON UPDATE RESTRICT'
);
PREPARE project_persona_stmt FROM @project_persona_fk;
EXECUTE project_persona_stmt;
DEALLOCATE PREPARE project_persona_stmt;
-- Application clears references in the same transaction as role deletion.

-- Execute before alter-chat-room-persona.sql and before deployment (ddl-auto=validate).
-- No example roles or existing room defaults are inserted.
CREATE TABLE IF NOT EXISTS chat_persona (
    id VARCHAR(36) NOT NULL,
    name VARCHAR(100) NOT NULL,
    description VARCHAR(500) NOT NULL,
    icon VARCHAR(32) NOT NULL,
    instructions TEXT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

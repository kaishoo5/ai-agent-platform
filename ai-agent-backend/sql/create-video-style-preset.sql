-- Run against the application's configured MariaDB database before deploying
-- the backend with this entity (Hibernate ddl-auto=validate).
-- This creates a new table only; existing defaults and edited videos are untouched.
CREATE TABLE IF NOT EXISTS video_style_preset (
    id VARCHAR(36) NOT NULL,
    name VARCHAR(100) NOT NULL,
    name_key VARCHAR(300) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    title_font VARCHAR(500) NOT NULL,
    subtitle_font VARCHAR(500) NOT NULL,
    title_style_json TEXT NOT NULL,
    subtitle_style_json TEXT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_video_style_preset_name UNIQUE (name_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

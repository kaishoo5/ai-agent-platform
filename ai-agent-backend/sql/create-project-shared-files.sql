-- New tables only. Run after create-chat-project.sql and PR #27 migrations.
CREATE TABLE IF NOT EXISTS project_shared_file (
    id VARCHAR(36) NOT NULL,
    project_id VARCHAR(36) NOT NULL,
    original_name VARCHAR(255) NOT NULL,
    stored_path VARCHAR(1000) NOT NULL,
    extension VARCHAR(20) NOT NULL,
    content_hash VARCHAR(64) NOT NULL,
    size BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL,
    chunk_count INT NOT NULL,
    error_message VARCHAR(500) NULL,
    created_at DATETIME(6) NOT NULL,
    analyzed_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_project_file_hash (project_id, content_hash),
    KEY idx_project_file_status (project_id, status),
    CONSTRAINT fk_shared_file_project FOREIGN KEY (project_id) REFERENCES chat_project (ID) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS project_shared_chunk (
    id VARCHAR(36) NOT NULL,
    file_id VARCHAR(36) NOT NULL,
    chunk_index INT NOT NULL,
    content LONGTEXT NOT NULL,
    embedding LONGTEXT NOT NULL,
    start_millis BIGINT NULL,
    end_millis BIGINT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_shared_chunk_index (file_id, chunk_index),
    CONSTRAINT fk_shared_chunk_file FOREIGN KEY (file_id) REFERENCES project_shared_file (id) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

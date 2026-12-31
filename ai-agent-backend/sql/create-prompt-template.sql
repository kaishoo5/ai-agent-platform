-- Run before deploying with Hibernate ddl-auto=validate.
-- Creates only the new table; example prompts are not inserted.
CREATE TABLE IF NOT EXISTS prompt_template (
    id VARCHAR(36) NOT NULL,
    name VARCHAR(100) NOT NULL,
    description VARCHAR(500) NOT NULL,
    category VARCHAR(20) NOT NULL,
    content TEXT NOT NULL,
    favorite BIT(1) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

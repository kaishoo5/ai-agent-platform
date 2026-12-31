-- Run before deploying with Hibernate ddl-auto=validate. No existing data is changed.
CREATE TABLE IF NOT EXISTS ai_usage_log (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    request_id VARCHAR(36) NOT NULL,
    room_id VARCHAR(36) NULL,
    provider VARCHAR(16) NOT NULL,
    model VARCHAR(500) NOT NULL,
    usage_type VARCHAR(30) NOT NULL,
    input_tokens BIGINT NULL,
    output_tokens BIGINT NULL,
    total_tokens BIGINT NULL,
    thought_tokens BIGINT NULL,
    cached_tokens BIGINT NULL,
    tool_tokens BIGINT NULL,
    duration_ms BIGINT NOT NULL,
    provider_duration_ns BIGINT NULL,
    load_duration_ns BIGINT NULL,
    prompt_duration_ns BIGINT NULL,
    eval_duration_ns BIGINT NULL,
    tokens_per_second DECIMAL(24,4) NULL,
    estimated_cost_usd DECIMAL(24,12) NULL,
    cost_note VARCHAR(40) NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    INDEX idx_usage_created (created_at),
    INDEX idx_usage_model (provider, model, created_at),
    INDEX idx_usage_room (room_id, created_at),
    INDEX idx_usage_type (usage_type, created_at),
    INDEX idx_usage_request (request_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS ai_usage_price (
    model VARCHAR(191) NOT NULL PRIMARY KEY,
    input_rate DECIMAL(18,8) NOT NULL,
    output_rate DECIMAL(18,8) NOT NULL,
    cache_rate DECIMAL(18,8) NULL,
    long_threshold BIGINT NULL,
    long_input_rate DECIMAL(18,8) NULL,
    long_output_rate DECIMAL(18,8) NULL,
    long_cache_rate DECIMAL(18,8) NULL,
    multimodal_same_rate BIT(1) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Apply before deploying (Hibernate ddl-auto=validate).
-- Existing usage and settings data are not modified.
-- Reservation ID equals ai_usage_log.id; no FK, so unresolved costs survive restarts.
CREATE TABLE IF NOT EXISTS ai_usage_budget_reservation (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    created_at DATETIME(6) NOT NULL,
    reserved_cost_usd DECIMAL(24,12) NULL,
    final_cost_usd DECIMAL(24,12) NULL,
    state VARCHAR(16) NOT NULL,
    INDEX idx_budget_reservation_created (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Member 1: Persistent security & business audit logs (V15 in coordinated M1+M2+M3 sequence).
-- Preserves V1-V14 and V18-V21 untouched.

CREATE TABLE audit_logs (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    event_id CHAR(36) NOT NULL UNIQUE,
    occurred_at DATETIME(6) NOT NULL,
    actor_subject VARCHAR(160) COLLATE utf8mb4_0900_as_cs NOT NULL,
    category VARCHAR(64) NOT NULL,
    action VARCHAR(80) NOT NULL,
    entity_type VARCHAR(80) NOT NULL,
    entity_id VARCHAR(120) NOT NULL,
    warehouse_id BIGINT NULL,
    project_id BIGINT NULL,
    outcome VARCHAR(32) NOT NULL,
    detail VARCHAR(500) NOT NULL,
    metadata JSON NULL,
    INDEX idx_audit_occurred (occurred_at DESC, id DESC),
    INDEX idx_audit_cat_action (category, action, occurred_at),
    INDEX idx_audit_actor (actor_subject, occurred_at),
    INDEX idx_audit_entity (entity_type, entity_id),
    INDEX idx_audit_warehouse (warehouse_id, occurred_at),
    INDEX idx_audit_project (project_id, occurred_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

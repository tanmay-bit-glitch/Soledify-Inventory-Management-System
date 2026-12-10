-- V17: Authoritative inventory ledger context (source/reason/before-after physical) and durable operation idempotency (M1 Guide §2.4, §9).
ALTER TABLE warehouse_stock_movements
    ADD COLUMN source_type VARCHAR(40) NULL AFTER movement_type,
    ADD COLUMN source_id VARCHAR(64) NULL AFTER source_type,
    ADD COLUMN reason_code VARCHAR(64) NULL AFTER reference,
    ADD COLUMN before_physical DECIMAL(16,3) NULL AFTER quantity_delta,
    ADD COLUMN after_physical DECIMAL(16,3) NULL AFTER before_physical,
    ADD COLUMN request_key VARCHAR(128) NULL AFTER actor,
    ADD INDEX ix_stock_movements_source (source_type, source_id),
    ADD INDEX ix_stock_movements_request_key (request_key);

CREATE TABLE stock_operation_requests (
    operation_scope VARCHAR(64) NOT NULL,
    request_key VARCHAR(128) NOT NULL,
    payload_sha256 CHAR(64) NOT NULL,
    actor VARCHAR(160) NOT NULL,
    response_position_id BIGINT NULL,
    response_payload LONGTEXT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    completed_at TIMESTAMP(6) NULL,
    PRIMARY KEY (operation_scope, request_key),
    INDEX ix_stock_op_req_created (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

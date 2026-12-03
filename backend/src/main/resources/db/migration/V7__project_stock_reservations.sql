CREATE TABLE stock_reservations (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    project_id BIGINT NOT NULL,
    bom_id BIGINT NOT NULL,
    position_id BIGINT NOT NULL,
    warehouse_id BIGINT NOT NULL,
    quantity DECIMAL(16,3) NOT NULL CHECK (quantity > 0),
    status VARCHAR(12) NOT NULL CHECK (status IN ('ACTIVE','RELEASED','EXPIRED','CANCELLED')),
    owner VARCHAR(160) COLLATE utf8mb4_0900_as_cs NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    active_position_id BIGINT GENERATED ALWAYS AS (CASE WHEN status='ACTIVE' THEN position_id END) STORED,
    FOREIGN KEY (project_id) REFERENCES projects (id),
    FOREIGN KEY (position_id) REFERENCES warehouse_inventory_positions (id),
    FOREIGN KEY (warehouse_id) REFERENCES warehouses (id),
    UNIQUE (bom_id, active_position_id),
    INDEX idx_reservation_project (project_id, id),
    INDEX idx_reservation_expiry (status, expires_at, id),
    INDEX idx_reservation_site (warehouse_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE project_reservation_events (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    reservation_id BIGINT NOT NULL,
    action VARCHAR(12) NOT NULL,
    actor VARCHAR(160) NOT NULL,
    previous_quantity DECIMAL(16,3) NOT NULL,
    active_quantity DECIMAL(16,3) NOT NULL,
    previous_expiry DATETIME(6),
    expires_at DATETIME(6) NOT NULL,
    occurred_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    FOREIGN KEY (reservation_id) REFERENCES stock_reservations (id),
    INDEX idx_reservation_events (reservation_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE project_reservation_requests (
    project_id BIGINT NOT NULL,
    request_key CHAR(36) NOT NULL,
    actor VARCHAR(160) COLLATE utf8mb4_0900_as_cs NOT NULL,
    signature VARCHAR(200) NOT NULL,
    reservation_id BIGINT NOT NULL,
    PRIMARY KEY (project_id, request_key),
    FOREIGN KEY (project_id) REFERENCES projects (id),
    FOREIGN KEY (reservation_id) REFERENCES stock_reservations (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

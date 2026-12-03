ALTER TABLE stock_reservations
    DROP CHECK stock_reservations_chk_2,
    ADD CONSTRAINT chk_reservation_status CHECK (status IN ('ACTIVE','RELEASED','EXPIRED','CANCELLED','CONSUMED'));

CREATE TABLE material_allocations (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    project_id BIGINT NOT NULL,
    reservation_id BIGINT NOT NULL,
    quantity DECIMAL(16,3) NOT NULL CHECK (quantity > 0),
    dispatched_quantity DECIMAL(16,3) NOT NULL DEFAULT 0 CHECK (dispatched_quantity >= 0),
    status VARCHAR(12) NOT NULL CHECK (status IN ('ALLOCATED','DISPATCHED','CANCELLED')),
    owner VARCHAR(160) NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    cancelled_by VARCHAR(160),
    cancelled_at DATETIME(6),
    cancellation_reason VARCHAR(120),
    active_reservation_id BIGINT GENERATED ALWAYS AS (CASE WHEN status='ALLOCATED' THEN reservation_id END) STORED,
    CHECK (dispatched_quantity <= quantity),
    UNIQUE (active_reservation_id),
    FOREIGN KEY (project_id) REFERENCES projects (id),
    FOREIGN KEY (reservation_id) REFERENCES stock_reservations (id),
    INDEX idx_allocation_project (project_id, status, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE material_dispatches (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    project_id BIGINT NOT NULL,
    warehouse_id BIGINT NOT NULL,
    destination VARCHAR(240) NOT NULL,
    reference VARCHAR(120) NOT NULL,
    remarks VARCHAR(500),
    actor VARCHAR(160) NOT NULL,
    dispatched_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    FOREIGN KEY (project_id) REFERENCES projects (id),
    FOREIGN KEY (warehouse_id) REFERENCES warehouses (id),
    INDEX idx_project_dispatch (project_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE material_dispatch_items (
    dispatch_id BIGINT NOT NULL,
    allocation_id BIGINT NOT NULL,
    sku VARCHAR(64) NOT NULL,
    material VARCHAR(160) NOT NULL,
    bin VARCHAR(24) NOT NULL,
    unit VARCHAR(20) NOT NULL,
    quantity DECIMAL(16,3) NOT NULL CHECK (quantity > 0),
    PRIMARY KEY (dispatch_id, allocation_id),
    FOREIGN KEY (dispatch_id) REFERENCES material_dispatches (id),
    FOREIGN KEY (allocation_id) REFERENCES material_allocations (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE project_material_requests (
    project_id BIGINT NOT NULL,
    request_key CHAR(36) NOT NULL,
    actor VARCHAR(160) COLLATE utf8mb4_0900_as_cs NOT NULL,
    operation VARCHAR(16) NOT NULL,
    fingerprint CHAR(64) NOT NULL,
    result_id BIGINT NOT NULL,
    PRIMARY KEY (project_id, request_key),
    FOREIGN KEY (project_id) REFERENCES projects (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

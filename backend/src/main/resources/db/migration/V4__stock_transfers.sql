CREATE TABLE stock_transfers (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    source_id BIGINT NOT NULL,
    destination_id BIGINT NOT NULL,
    destination_bin_id BIGINT NOT NULL,
    reason VARCHAR(500) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'DRAFT',
    dispatch_reference VARCHAR(120),
    created_by VARCHAR(160) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    FOREIGN KEY (source_id) REFERENCES warehouses (id),
    FOREIGN KEY (destination_id, destination_bin_id) REFERENCES warehouse_locations (warehouse_id, id),
    CHECK (source_id <> destination_id),
    INDEX idx_transfer_source (source_id, status, id),
    INDEX idx_transfer_destination (destination_id, status, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE stock_transfer_items (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    transfer_id BIGINT NOT NULL,
    source_position_id BIGINT NOT NULL,
    quantity DECIMAL(16,3) NOT NULL,
    received DECIMAL(16,3) NOT NULL DEFAULT 0,
    damaged DECIMAL(16,3) NOT NULL DEFAULT 0,
    missing DECIMAL(16,3) NOT NULL DEFAULT 0,
    FOREIGN KEY (transfer_id) REFERENCES stock_transfers (id),
    FOREIGN KEY (source_position_id) REFERENCES warehouse_inventory_positions (id),
    UNIQUE (transfer_id, source_position_id),
    CHECK (quantity > 0 AND received >= 0 AND damaged >= 0 AND missing >= 0
           AND received + damaged + missing <= quantity)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE stock_transfer_events (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    transfer_id BIGINT NOT NULL,
    action VARCHAR(24) NOT NULL,
    actor VARCHAR(160) NOT NULL,
    detail VARCHAR(500),
    occurred_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    FOREIGN KEY (transfer_id) REFERENCES stock_transfers (id),
    INDEX idx_transfer_event (transfer_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE stock_transfer_receipts (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    transfer_id BIGINT NOT NULL,
    request_key CHAR(36) NOT NULL,
    fingerprint CHAR(64) NOT NULL,
    actor VARCHAR(160) NOT NULL,
    occurred_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    FOREIGN KEY (transfer_id) REFERENCES stock_transfers (id),
    UNIQUE (transfer_id, request_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE stock_transfer_receipt_items (
    receipt_id BIGINT NOT NULL,
    item_id BIGINT NOT NULL,
    received DECIMAL(16,3) NOT NULL,
    damaged DECIMAL(16,3) NOT NULL,
    missing DECIMAL(16,3) NOT NULL,
    PRIMARY KEY (receipt_id, item_id),
    FOREIGN KEY (receipt_id) REFERENCES stock_transfer_receipts (id),
    FOREIGN KEY (item_id) REFERENCES stock_transfer_items (id),
    CHECK (received >= 0 AND damaged >= 0 AND missing >= 0 AND received + damaged + missing > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

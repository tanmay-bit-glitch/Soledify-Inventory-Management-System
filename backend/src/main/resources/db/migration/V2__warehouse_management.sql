CREATE TABLE warehouses (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    code VARCHAR(24) NOT NULL UNIQUE,
    name VARCHAR(120) NOT NULL,
    address VARCHAR(240) NOT NULL,
    city VARCHAR(80) NOT NULL,
    region VARCHAR(80) NOT NULL,
    postal_code VARCHAR(20) NOT NULL,
    country VARCHAR(80) NOT NULL,
    contact_name VARCHAR(120),
    contact_email VARCHAR(160),
    contact_phone VARCHAR(32),
    manager_subject VARCHAR(160),
    manager_name VARCHAR(120),
    capacity_unit VARCHAR(24),
    capacity DECIMAL(14,3),
    used_capacity DECIMAL(14,3),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT chk_warehouse_capacity CHECK (
        (capacity_unit IS NULL AND capacity IS NULL AND used_capacity IS NULL) OR
        (capacity_unit IS NOT NULL AND capacity IS NOT NULL AND used_capacity IS NOT NULL
         AND capacity > 0 AND used_capacity >= 0 AND used_capacity <= capacity)
    ),
    INDEX idx_warehouse_active_name (active, name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE warehouse_locations (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    warehouse_id BIGINT NOT NULL,
    parent_id BIGINT,
    code VARCHAR(24) NOT NULL,
    name VARCHAR(120) NOT NULL,
    kind VARCHAR(12) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_location_warehouse FOREIGN KEY (warehouse_id) REFERENCES warehouses (id),
    CONSTRAINT uq_location_identity UNIQUE (warehouse_id, id),
    CONSTRAINT uq_location_code UNIQUE (warehouse_id, code),
    CONSTRAINT fk_location_parent FOREIGN KEY (warehouse_id, parent_id) REFERENCES warehouse_locations (warehouse_id, id),
    CONSTRAINT chk_location_kind CHECK ((kind = 'ZONE' AND parent_id IS NULL) OR (kind IN ('RACK', 'BIN') AND parent_id IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE warehouse_activity (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    warehouse_id BIGINT NOT NULL,
    action VARCHAR(30) NOT NULL,
    actor VARCHAR(160) NOT NULL,
    detail VARCHAR(240) NOT NULL,
    occurred_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_activity_warehouse FOREIGN KEY (warehouse_id) REFERENCES warehouses (id),
    INDEX idx_activity_warehouse_date (warehouse_id, occurred_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- The established starter catalogue can represent a material without footwear attributes.
ALTER TABLE product_variants
    MODIFY size_system VARCHAR(12) NULL,
    MODIFY shoe_size VARCHAR(16) NULL,
    MODIFY colour VARCHAR(64) NULL,
    ADD COLUMN inventory_unit VARCHAR(20) NOT NULL DEFAULT 'each';

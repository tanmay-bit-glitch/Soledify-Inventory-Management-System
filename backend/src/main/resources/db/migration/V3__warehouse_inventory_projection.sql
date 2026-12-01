-- Local read projection until the shared inventory service is available.
CREATE TABLE warehouse_inventory_positions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    warehouse_id BIGINT NOT NULL,
    location_id BIGINT NOT NULL,
    variant_id BIGINT NOT NULL,
    physical DECIMAL(16,3) NOT NULL DEFAULT 0,
    unavailable DECIMAL(16,3) NOT NULL DEFAULT 0,
    reserved DECIMAL(16,3) NOT NULL DEFAULT 0,
    incoming DECIMAL(16,3) NOT NULL DEFAULT 0,
    outgoing DECIMAL(16,3) NOT NULL DEFAULT 0,
    reorder_level DECIMAL(16,3) NOT NULL DEFAULT 0,
    unit_cost DECIMAL(16,2) NOT NULL DEFAULT 0,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_position UNIQUE (warehouse_id, location_id, variant_id),
    CONSTRAINT fk_position_location FOREIGN KEY (warehouse_id, location_id) REFERENCES warehouse_locations (warehouse_id, id),
    CONSTRAINT fk_position_variant FOREIGN KEY (variant_id) REFERENCES product_variants (id),
    CONSTRAINT chk_position_stock CHECK (physical >= 0 AND unavailable >= 0 AND reserved >= 0 AND physical >= unavailable + reserved),
    CONSTRAINT chk_position_quantities CHECK (incoming >= 0 AND outgoing >= 0 AND reorder_level >= 0 AND unit_cost >= 0),
    INDEX idx_position_warehouse_variant (warehouse_id, variant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE warehouse_stock_movements (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    position_id BIGINT NOT NULL,
    movement_type VARCHAR(20) NOT NULL,
    quantity_delta DECIMAL(16,3) NOT NULL,
    reference VARCHAR(120) NOT NULL,
    actor VARCHAR(160) NOT NULL,
    occurred_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_movement_position FOREIGN KEY (position_id) REFERENCES warehouse_inventory_positions (id),
    CONSTRAINT chk_movement_quantity CHECK (quantity_delta <> 0),
    INDEX idx_movement_position_date (position_id, occurred_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE purchase_orders
    ADD COLUMN warehouse_id BIGINT NULL AFTER supplier_id,
    ADD COLUMN expected_delivery_date DATE NULL AFTER total_amount,
    ADD COLUMN notes VARCHAR(500) NULL AFTER expected_delivery_date,
    ADD COLUMN supplier_acknowledged_at TIMESTAMP(6) NULL AFTER approved_by,
    ADD COLUMN supplier_promised_date DATE NULL AFTER supplier_acknowledged_at,
    ADD COLUMN supplier_notes VARCHAR(500) NULL AFTER supplier_promised_date,
    ADD CONSTRAINT fk_purchase_order_warehouse FOREIGN KEY (warehouse_id) REFERENCES warehouses(id);

ALTER TABLE purchase_order_items
    ADD COLUMN received_quantity DECIMAL(16,3) NOT NULL DEFAULT 0.000 AFTER quantity,
    ADD CONSTRAINT chk_po_item_received CHECK (received_quantity >= 0 AND received_quantity <= quantity);

CREATE TABLE goods_receipt_notes (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    grn_number VARCHAR(32) NOT NULL UNIQUE,
    purchase_order_id BIGINT NOT NULL,
    warehouse_id BIGINT NOT NULL,
    location_id BIGINT NOT NULL,
    supplier_id BIGINT NOT NULL,
    supplier_invoice_no VARCHAR(80),
    received_date DATE NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'POSTED',
    notes VARCHAR(500),
    received_by VARCHAR(160) NOT NULL,
    posted_by VARCHAR(160),
    posted_at TIMESTAMP(6) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_grn_po FOREIGN KEY (purchase_order_id) REFERENCES purchase_orders(id),
    CONSTRAINT fk_grn_location FOREIGN KEY (warehouse_id, location_id) REFERENCES warehouse_locations(warehouse_id, id),
    CONSTRAINT fk_grn_supplier FOREIGN KEY (supplier_id) REFERENCES suppliers(id),
    CONSTRAINT chk_grn_status CHECK (status IN ('DRAFT', 'POSTED', 'CANCELLED')),
    INDEX idx_grn_po (purchase_order_id),
    INDEX idx_grn_warehouse (warehouse_id, received_date),
    INDEX idx_grn_supplier (supplier_id, received_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE goods_receipt_note_items (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    grn_id BIGINT NOT NULL,
    po_item_id BIGINT NOT NULL,
    variant_id BIGINT NOT NULL,
    ordered_quantity DECIMAL(16,3) NOT NULL,
    received_quantity DECIMAL(16,3) NOT NULL DEFAULT 0.000,
    damaged_quantity DECIMAL(16,3) NOT NULL DEFAULT 0.000,
    rejected_quantity DECIMAL(16,3) NOT NULL DEFAULT 0.000,
    unit_price DECIMAL(16,2) NOT NULL,
    remarks VARCHAR(240),
    CONSTRAINT fk_grn_item_grn FOREIGN KEY (grn_id) REFERENCES goods_receipt_notes(id) ON DELETE CASCADE,
    CONSTRAINT fk_grn_item_po_item FOREIGN KEY (po_item_id) REFERENCES purchase_order_items(id),
    CONSTRAINT fk_grn_item_variant FOREIGN KEY (variant_id) REFERENCES product_variants(id),
    CONSTRAINT chk_grn_item_qtys CHECK (
        ordered_quantity > 0 AND received_quantity >= 0 AND damaged_quantity >= 0 AND rejected_quantity >= 0
        AND (received_quantity + damaged_quantity + rejected_quantity) > 0
    ),
    UNIQUE (grn_id, po_item_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE purchase_orders (
    id BIGINT NOT NULL AUTO_INCREMENT,
    supplier_id BIGINT NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    total_amount DECIMAL(16,2) NOT NULL DEFAULT 0.00,

    created_by VARCHAR(160) NOT NULL,
    submitted_by VARCHAR(160),
    approved_by VARCHAR(160),
    cancelled_by VARCHAR(160),
    updated_by VARCHAR(160) NOT NULL,

    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),

    PRIMARY KEY (id),

    INDEX idx_purchase_order_supplier (supplier_id),
    INDEX idx_purchase_order_status (status),
    INDEX idx_purchase_order_created (created_at),

    CONSTRAINT fk_purchase_order_supplier
        FOREIGN KEY (supplier_id) REFERENCES suppliers(id),

    CONSTRAINT chk_purchase_order_status
        CHECK (status IN (
            'DRAFT',
            'SUBMITTED',
            'APPROVED',
            'PARTIALLY_RECEIVED',
            'RECEIVED',
            'CANCELLED'
        )),

    CONSTRAINT chk_purchase_order_total
        CHECK (total_amount >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE purchase_order_items (
    id BIGINT NOT NULL AUTO_INCREMENT,
    purchase_order_id BIGINT NOT NULL,
    variant_id BIGINT NOT NULL,
    quantity DECIMAL(16,3) NOT NULL,
    unit_price DECIMAL(16,2) NOT NULL,

    PRIMARY KEY (id),

    INDEX idx_po_items_order (purchase_order_id),
    INDEX idx_po_items_variant (variant_id),

    CONSTRAINT fk_po_items_order
        FOREIGN KEY (purchase_order_id)
        REFERENCES purchase_orders(id)
        ON DELETE CASCADE,

    CONSTRAINT fk_po_items_variant
        FOREIGN KEY (variant_id)
        REFERENCES product_variants(id),

    CONSTRAINT chk_po_item_quantity
        CHECK (quantity > 0),

    CONSTRAINT chk_po_item_price
        CHECK (unit_price >= 0.01)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

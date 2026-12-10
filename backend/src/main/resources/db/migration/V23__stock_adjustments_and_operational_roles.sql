CREATE TABLE stock_adjustment_requests (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    position_id BIGINT NOT NULL,
    quantity_delta DECIMAL(16,3) NOT NULL,
    unavailable_adjustment BOOLEAN NOT NULL,
    reason_code VARCHAR(40) NOT NULL,
    reference VARCHAR(120) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    request_key CHAR(36) NOT NULL,
    created_by VARCHAR(160) COLLATE utf8mb4_0900_as_cs NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    decided_by VARCHAR(160) COLLATE utf8mb4_0900_as_cs NULL,
    decided_at TIMESTAMP(6) NULL,
    CONSTRAINT fk_stock_adjustment_position FOREIGN KEY (position_id) REFERENCES warehouse_inventory_positions(id),
    CONSTRAINT uq_stock_adjustment_request UNIQUE (created_by, request_key),
    CONSTRAINT chk_stock_adjustment_quantity CHECK (quantity_delta <> 0),
    CONSTRAINT chk_stock_adjustment_decision CHECK (
        (status='PENDING' AND decided_by IS NULL AND decided_at IS NULL)
        OR (status IN ('APPROVED','REJECTED') AND decided_by IS NOT NULL AND decided_by <> created_by AND decided_at IS NOT NULL)
    ),
    INDEX ix_stock_adjustment_status (status, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO permissions (code, name, description, module)
VALUES
    ('inventory.adjust', 'Request stock adjustment', 'Submit a stock correction for a second operator to review', 'INVENTORY'),
    ('inventory.adjust.approve', 'Review stock adjustments', 'Approve or reject scoped corrections submitted by another operator', 'INVENTORY'),
    ('audit.read', 'Read audit log', 'View audit events according to warehouse and project access', 'AUDIT');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON
    (r.code='SUPER_ADMIN' AND p.code IN ('inventory.adjust','inventory.adjust.approve','audit.read'))
    OR (r.code='INVENTORY_MANAGER' AND p.code='inventory.adjust')
    OR (r.code='PROCUREMENT_MANAGER' AND p.code IN (
        'supplier.read','supplier.manage','purchase_order.read','purchase_order.manage','purchase_order.approve',
        'grn.read','grn.manage','analytics.read'))
    OR (r.code='SALES_EXECUTIVE' AND p.code IN (
        'customer.read','customer.manage','quotation.read','quotation.manage','sales_order.read','sales_order.manage',
        'analytics.read'));

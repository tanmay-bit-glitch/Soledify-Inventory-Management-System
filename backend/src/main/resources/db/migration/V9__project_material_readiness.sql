ALTER TABLE project_bom ADD COLUMN readiness_weight DECIMAL(8,3) NOT NULL DEFAULT 1.000
    CHECK (readiness_weight > 0);

CREATE INDEX idx_reservation_bom_coverage ON stock_reservations (bom_id, status, expires_at);

CREATE VIEW project_material_coverage AS
SELECT b.id, b.project_id, b.variant_id, b.preferred_warehouse_id, b.required_by, b.critical, b.readiness_weight,
    b.required_quantity, b.dispatched_quantity,
    b.required_quantity - b.dispatched_quantity AS outstanding,
    COALESCE(r.valid_reserved, 0) AS valid_reserved,
    GREATEST(0, b.required_quantity - b.dispatched_quantity - COALESCE(r.valid_reserved, 0)) AS shortage
FROM project_bom b
LEFT JOIN (
    SELECT bom_id, SUM(quantity) AS valid_reserved
    FROM stock_reservations WHERE status='ACTIVE' AND expires_at>UTC_TIMESTAMP(6)
    GROUP BY bom_id
) r ON r.bom_id=b.id;

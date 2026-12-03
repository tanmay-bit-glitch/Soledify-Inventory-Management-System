CREATE TABLE material_supplier_lead_times (
    warehouse_id BIGINT NOT NULL,
    variant_id BIGINT NOT NULL,
    lead_time_days SMALLINT NOT NULL CHECK (lead_time_days BETWEEN 1 AND 180),
    PRIMARY KEY (warehouse_id,variant_id),
    FOREIGN KEY (warehouse_id) REFERENCES warehouses (id),
    FOREIGN KEY (variant_id) REFERENCES product_variants (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE INDEX idx_movement_demand_history ON warehouse_stock_movements (occurred_at,movement_type,position_id);

CREATE VIEW demand_forecasts AS
SELECT weeks.warehouse_id,weeks.variant_id,SUM(weeks.quantity) AS observed_demand,COUNT(*) AS active_weeks,
    CASE WHEN COUNT(*)=8 THEN MIN(weeks.quantity) ELSE 0 END AS minimum_week,
    MAX(weeks.quantity) AS maximum_week
FROM (
    SELECT p.warehouse_id,p.variant_id,
        FLOOR((UNIX_TIMESTAMP(m.occurred_at) -
            TIMESTAMPDIFF(SECOND, '1970-01-01', UTC_DATE() - INTERVAL 56 DAY)) / 604800) AS history_week,
        SUM(-m.quantity_delta) AS quantity
    FROM warehouse_stock_movements m JOIN warehouse_inventory_positions p ON p.id=m.position_id
    WHERE m.movement_type IN ('DISPATCH','PROJECT_DISPATCH','SALE') AND m.quantity_delta<0
      AND m.occurred_at>=FROM_UNIXTIME(TIMESTAMPDIFF(SECOND,'1970-01-01',UTC_DATE() - INTERVAL 56 DAY))
      AND m.occurred_at<FROM_UNIXTIME(TIMESTAMPDIFF(SECOND,'1970-01-01',UTC_DATE()))
    GROUP BY p.warehouse_id,p.variant_id,history_week
) weeks GROUP BY weeks.warehouse_id,weeks.variant_id;

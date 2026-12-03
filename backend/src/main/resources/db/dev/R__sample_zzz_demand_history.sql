INSERT INTO material_supplier_lead_times(warehouse_id,variant_id,lead_time_days)
SELECT p.warehouse_id,p.variant_id,21
FROM warehouse_inventory_positions p JOIN warehouses w ON w.id=p.warehouse_id
JOIN product_variants v ON v.id=p.variant_id WHERE w.code='DEMO-NSK' AND v.sku='DEMO-PV550-ALT'
ON DUPLICATE KEY UPDATE lead_time_days=material_supplier_lead_times.lead_time_days;

INSERT INTO warehouse_stock_movements(position_id,movement_type,quantity_delta,reference,actor,occurred_at)
SELECT p.id,'RECEIPT',51,'DEMO-FORECAST-OPENING','dev-sample',CURRENT_DATE - INTERVAL 55 DAY
FROM warehouse_inventory_positions p JOIN warehouses w ON w.id=p.warehouse_id
JOIN product_variants v ON v.id=p.variant_id WHERE w.code='DEMO-NSK' AND v.sku='DEMO-PV550-ALT'
AND NOT EXISTS (SELECT 1 FROM warehouse_stock_movements m WHERE m.position_id=p.id AND m.reference='DEMO-FORECAST-OPENING');

INSERT INTO warehouse_stock_movements(position_id,movement_type,quantity_delta,reference,actor,occurred_at)
SELECT p.id,'DISPATCH',-sample.units,CONCAT('DEMO-FORECAST-',sample.days_ago),'dev-sample',
       CURRENT_DATE - INTERVAL sample.days_ago DAY + INTERVAL 12 HOUR
FROM warehouse_inventory_positions p JOIN warehouses w ON w.id=p.warehouse_id
JOIN product_variants v ON v.id=p.variant_id
CROSS JOIN (
    SELECT 5 AS days_ago,4 AS units UNION ALL SELECT 12,3 UNION ALL SELECT 19,5
    UNION ALL SELECT 26,2 UNION ALL SELECT 33,4 UNION ALL SELECT 47,3
) sample
WHERE w.code='DEMO-NSK' AND v.sku='DEMO-PV550-ALT'
AND NOT EXISTS (SELECT 1 FROM warehouse_stock_movements m WHERE m.position_id=p.id
    AND m.reference=CONCAT('DEMO-FORECAST-',sample.days_ago));

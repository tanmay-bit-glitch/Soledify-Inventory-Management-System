-- Fictional development records only.
INSERT INTO warehouses
    (code, name, address, city, region, postal_code, country, contact_name, manager_subject, manager_name,
     capacity_unit, capacity, used_capacity)
VALUES
    ('DEMO-PNQ', 'Pune Solar Depot', 'Example Logistics Park, Plot 12', 'Pune', 'Maharashtra', '411001', 'India',
     'Sample warehouse desk', 'dev-priya', 'Priya Shah (sample)', 'PALLET_POSITIONS', 160, 108),
    ('DEMO-NGP', 'Nagpur Field Supply', 'Sample Industrial Estate, Unit 5', 'Nagpur', 'Maharashtra', '440001', 'India',
     'Sample warehouse desk', 'dev-arjun', 'Arjun Rao (sample)', 'SQUARE_METRES', 300, 126),
    ('DEMO-NSK', 'Nashik Equipment Store', 'Example Service Centre, Unit 8', 'Nashik', 'Maharashtra', '422001', 'India',
     'Sample warehouse desk', 'dev-meera', 'Meera Patil (sample)', 'CUBIC_METRES', 240, 78)
ON DUPLICATE KEY UPDATE id = warehouses.id;

INSERT INTO warehouse_locations (warehouse_id, code, name, kind)
SELECT id, 'ZONE-A', 'Solar equipment', 'ZONE' FROM warehouses WHERE code IN ('DEMO-PNQ', 'DEMO-NGP', 'DEMO-NSK')
ON DUPLICATE KEY UPDATE id = warehouse_locations.id;

INSERT INTO warehouse_locations (warehouse_id, parent_id, code, name, kind)
SELECT parent.warehouse_id, parent.id, 'RACK-01', 'Main rack', 'RACK'
FROM warehouse_locations parent WHERE parent.code = 'ZONE-A'
    AND parent.warehouse_id IN (SELECT id FROM warehouses WHERE code IN ('DEMO-PNQ', 'DEMO-NGP', 'DEMO-NSK'))
ON DUPLICATE KEY UPDATE id = warehouse_locations.id;

INSERT INTO warehouse_locations (warehouse_id, parent_id, code, name, kind)
SELECT parent.warehouse_id, parent.id, 'BIN-01', 'Stock bin', 'BIN'
FROM warehouse_locations parent WHERE parent.code = 'RACK-01'
    AND parent.warehouse_id IN (SELECT id FROM warehouses WHERE code IN ('DEMO-PNQ', 'DEMO-NGP', 'DEMO-NSK'))
ON DUPLICATE KEY UPDATE id = warehouse_locations.id;

INSERT INTO warehouse_locations (warehouse_id, parent_id, code, name, kind)
SELECT parent.warehouse_id, parent.id, 'BIN-02', 'Cable bin', 'BIN'
FROM warehouse_locations parent WHERE parent.code = 'RACK-01'
    AND parent.warehouse_id IN (SELECT id FROM warehouses WHERE code = 'DEMO-PNQ')
ON DUPLICATE KEY UPDATE id = warehouse_locations.id;

INSERT INTO categories (name) VALUES ('Solar modules'), ('Inverters'), ('Cabling & connectors')
ON DUPLICATE KEY UPDATE id = categories.id;

INSERT INTO products (category_id, name, description)
SELECT c.id, item.name, item.description
FROM categories c
JOIN (
    SELECT 'Solar modules' AS category, '550 W monocrystalline PV module' AS name, 'Sample DEMO-PV550' AS description
    UNION ALL SELECT 'Inverters', '10 kW string inverter', 'Sample DEMO-INV10'
    UNION ALL SELECT 'Cabling & connectors', '6 mm² DC solar cable', 'Sample DEMO-CAB6'
    UNION ALL SELECT 'Cabling & connectors', 'MC4 connector pair', 'Sample DEMO-MC4'
) item ON item.category = c.name
WHERE NOT EXISTS (SELECT 1 FROM products p WHERE p.category_id = c.id AND p.description = item.description);

INSERT INTO product_variants (product_id, sku, inventory_unit)
SELECT id, SUBSTRING(description, 8), CASE WHEN description = 'Sample DEMO-CAB6' THEN 'm' ELSE 'each' END
FROM products WHERE description IN ('Sample DEMO-PV550', 'Sample DEMO-INV10', 'Sample DEMO-CAB6', 'Sample DEMO-MC4')
ON DUPLICATE KEY UPDATE id = product_variants.id;

INSERT INTO warehouse_inventory_positions
    (warehouse_id, location_id, variant_id, physical, unavailable, reserved, incoming, outgoing, reorder_level, unit_cost)
SELECT w.id, l.id, v.id, item.physical_qty, item.unavailable_qty, item.reserved_qty, item.incoming_qty,
    item.outgoing_qty, item.reorder_qty, item.cost
FROM (
    SELECT 'DEMO-PNQ' AS warehouse_code, 'BIN-01' AS bin_code, 'DEMO-PV550' AS sku, 180 AS physical_qty,
        5 AS unavailable_qty, 60 AS reserved_qty, 40 AS incoming_qty, 20 AS outgoing_qty, 25 AS reorder_qty, 8950 AS cost
    UNION ALL SELECT 'DEMO-PNQ', 'BIN-01', 'DEMO-INV10', 15, 0, 11, 6, 2, 5, 64500
    UNION ALL SELECT 'DEMO-PNQ', 'BIN-02', 'DEMO-CAB6', 940.5, 0, 225.5, 100, 30, 150, 39
    UNION ALL SELECT 'DEMO-PNQ', 'BIN-02', 'DEMO-MC4', 235, 0, 45, 0, 0, 60, 112
    UNION ALL SELECT 'DEMO-NGP', 'BIN-01', 'DEMO-PV550', 72, 0, 36, 0, 6, 15, 8950
    UNION ALL SELECT 'DEMO-NGP', 'BIN-01', 'DEMO-MC4', 12, 2, 2, 50, 0, 20, 112
    UNION ALL SELECT 'DEMO-NSK', 'BIN-01', 'DEMO-INV10', 12, 1, 3, 0, 1, 5, 64500
    UNION ALL SELECT 'DEMO-NSK', 'BIN-01', 'DEMO-CAB6', 68.5, 0, 55, 100, 8, 25, 39
) item
JOIN warehouses w ON w.code = item.warehouse_code
JOIN warehouse_locations l ON l.warehouse_id = w.id AND l.code = item.bin_code
JOIN product_variants v ON v.sku = item.sku
ON DUPLICATE KEY UPDATE id = warehouse_inventory_positions.id;

INSERT INTO warehouse_stock_movements (position_id, movement_type, quantity_delta, reference, actor, occurred_at)
SELECT s.id, 'RECEIPT', s.physical + 10, CONCAT('DEMO-GRN-', s.id), 'dev-sample', CURRENT_TIMESTAMP - INTERVAL 4 DAY
FROM warehouse_inventory_positions s JOIN product_variants v ON s.variant_id = v.id AND v.sku LIKE 'DEMO-%'
WHERE NOT EXISTS (SELECT 1 FROM warehouse_stock_movements m WHERE m.position_id = s.id AND m.reference = CONCAT('DEMO-GRN-', s.id));

INSERT INTO warehouse_stock_movements (position_id, movement_type, quantity_delta, reference, actor, occurred_at)
SELECT s.id, 'DISPATCH', -10, CONCAT('DEMO-DSP-', s.id), 'dev-sample', CURRENT_TIMESTAMP - INTERVAL 1 DAY
FROM warehouse_inventory_positions s JOIN product_variants v ON s.variant_id = v.id AND v.sku LIKE 'DEMO-%'
WHERE NOT EXISTS (SELECT 1 FROM warehouse_stock_movements m WHERE m.position_id = s.id AND m.reference = CONCAT('DEMO-DSP-', s.id));

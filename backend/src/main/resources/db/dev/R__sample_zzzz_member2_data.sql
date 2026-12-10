-- Idempotent fictional development seed data for Member 2 modules.

-- 1. Suppliers
INSERT INTO suppliers (company_name, contact_person, email, phone, address, status)
VALUES
    ('SunPeak Solar Supply Pvt Ltd', 'Rohan Kulkarni', 'orders@sunpeak-demo.example', '+91 20 5550 1101', 'Plot 44, Chakan Industrial Area, Pune 410501', 'ACTIVE'),
    ('VoltGrid Power Electronics', 'Ananya Deshmukh', 'sales@voltgrid-demo.example', '+91 22 5550 2202', 'Unit 18, MIDC Taloja, Navi Mumbai 410208', 'ACTIVE'),
    ('Legacy Harness Co (Archive)', 'Vikram Joshi', 'archive@legacyharness-demo.example', '+91 712 5550 3303', 'Old Industrial Estate, Nagpur 440016', 'INACTIVE')
ON DUPLICATE KEY UPDATE id = suppliers.id;

-- 2. Customers (includes DEMO-C01 and DEMO-C02 used by Projects)
INSERT INTO customers (code, company_name, contact_person, email, phone, address, city, region, postal_code, country, tax_id, credit_limit, status)
VALUES
    ('DEMO-C01', 'Example Solar Cooperative', 'Neha Gokhale', 'procurement@solarcoop-demo.example', '+91 20 5550 4101', '12 Cooperative Bhavan, Shivajinagar', 'Pune', 'Maharashtra', '411005', 'India', '27AABCE1234F1Z5', 2500000.00, 'ACTIVE'),
    ('DEMO-C02', 'Example Industrial Park', 'Siddharth Nair', 'projects@indpark-demo.example', '+91 20 5550 4102', 'Phase II Utility Block, Hinjewadi', 'Pune', 'Maharashtra', '411057', 'India', '27AABCI5678K1Z2', 5000000.00, 'ACTIVE'),
    ('DEMO-C03', 'GreenHorizon Energy Ltd', 'Kavita Sharma', 'supply@greenhorizon-demo.example', '+91 22 5550 4103', '704 Solar Tower, Andheri East', 'Mumbai', 'Maharashtra', '400069', 'India', '27AABCG9012M1Z8', 3500000.00, 'ACTIVE'),
    ('DEMO-C04', 'Sahyadri Agro Cold Storage', 'Prakash Patil', 'ops@sahyadriagro-demo.example', '+91 253 5550 4104', 'Survey 88, Ambad MIDC', 'Nashik', 'Maharashtra', '422010', 'India', '27AABCS3456P1Z1', 1200000.00, 'ACTIVE')
ON DUPLICATE KEY UPDATE id = customers.id;

-- 3. Employees
INSERT INTO employees (subject, full_name, email, department, role_title, sales_target, active)
VALUES
    ('dev-warehouse-manager', 'Aarav Mehta', 'aarav.mehta@soledify-demo.example', 'Operations', 'Procurement & Warehouse Manager', 1500000.00, TRUE),
    ('dev-arjun', 'Arjun Rao', 'arjun.rao@soledify-demo.example', 'Sales', 'Senior Solar Sales Engineer', 1200000.00, TRUE),
    ('dev-meera', 'Meera Patil', 'meera.patil@soledify-demo.example', 'Sales', 'Commercial Account Executive', 900000.00, TRUE),
    ('dev-priya', 'Priya Shah', 'priya.shah@soledify-demo.example', 'Warehouse', 'Inventory & Receiving Lead', 0.00, TRUE)
ON DUPLICATE KEY UPDATE id = employees.id;

-- 4. Additional SKUs & positions in DEMO-NSK for Slow/Dead Stock & Sales demo (leaves DEMO-PNQ & forecast SKUs untouched)
INSERT INTO products (category_id, name, description)
SELECT c.id, item.name, item.description
FROM categories c
JOIN (
    SELECT 'Inverters' AS category, '5 kW legacy string inverter' AS name, 'Sample DEMO-INV5-OLD' AS description
    UNION ALL SELECT 'Cabling & connectors', 'Anodized rooftop mounting rail 2.4m', 'Sample DEMO-MNT-RACK'
) item ON item.category = c.name
WHERE NOT EXISTS (SELECT 1 FROM products p WHERE p.category_id = c.id AND p.description = item.description);

INSERT INTO product_variants (product_id, sku, inventory_unit)
SELECT id, SUBSTRING(description, 8), 'each'
FROM products WHERE description IN ('Sample DEMO-INV5-OLD', 'Sample DEMO-MNT-RACK')
ON DUPLICATE KEY UPDATE id = product_variants.id;

INSERT INTO warehouse_inventory_positions
    (warehouse_id, location_id, variant_id, physical, unavailable, reserved, incoming, outgoing, reorder_level, unit_cost)
SELECT w.id, l.id, v.id, item.physical_qty, 0, item.reserved_qty, 0, item.outgoing_qty, 5, item.cost
FROM (
    SELECT 'DEMO-NSK' AS warehouse_code, 'BIN-01' AS bin_code, 'DEMO-INV5-OLD' AS sku, 18 AS physical_qty, 0 AS reserved_qty, 0 AS outgoing_qty, 38500.00 AS cost
    UNION ALL SELECT 'DEMO-NSK', 'BIN-01', 'DEMO-MNT-RACK', 140, 10, 10, 1450.00
) item
JOIN warehouses w ON w.code = item.warehouse_code
JOIN warehouse_locations l ON l.warehouse_id = w.id AND l.code = item.bin_code
JOIN product_variants v ON v.sku = item.sku
ON DUPLICATE KEY UPDATE id = warehouse_inventory_positions.id;

-- Dead stock: received 125 days ago, 0 outbound movements
INSERT INTO warehouse_stock_movements (position_id, movement_type, quantity_delta, reference, actor, occurred_at)
SELECT s.id, 'RECEIPT', 18, 'DEMO-OLD-GRN-1', 'dev-priya', CURRENT_TIMESTAMP - INTERVAL 125 DAY
FROM warehouse_inventory_positions s
JOIN warehouses w ON w.id = s.warehouse_id AND w.code = 'DEMO-NSK'
JOIN product_variants v ON v.id = s.variant_id AND v.sku = 'DEMO-INV5-OLD'
WHERE NOT EXISTS (SELECT 1 FROM warehouse_stock_movements m WHERE m.position_id = s.id AND m.reference = 'DEMO-OLD-GRN-1');

-- Slow stock: received 60 days ago, only 2 small outbound sales 42 and 12 days ago
INSERT INTO warehouse_stock_movements (position_id, movement_type, quantity_delta, reference, actor, occurred_at)
SELECT s.id, 'RECEIPT', 155, 'DEMO-MNT-GRN-1', 'dev-priya', CURRENT_TIMESTAMP - INTERVAL 60 DAY
FROM warehouse_inventory_positions s
JOIN warehouses w ON w.id = s.warehouse_id AND w.code = 'DEMO-NSK'
JOIN product_variants v ON v.id = s.variant_id AND v.sku = 'DEMO-MNT-RACK'
WHERE NOT EXISTS (SELECT 1 FROM warehouse_stock_movements m WHERE m.position_id = s.id AND m.reference = 'DEMO-MNT-GRN-1');

INSERT INTO warehouse_stock_movements (position_id, movement_type, quantity_delta, reference, actor, occurred_at)
SELECT s.id, 'SALE', -10, 'DEMO-SO-1001', 'dev-arjun', CURRENT_TIMESTAMP - INTERVAL 12 DAY
FROM warehouse_inventory_positions s
JOIN warehouses w ON w.id = s.warehouse_id AND w.code = 'DEMO-NSK'
JOIN product_variants v ON v.id = s.variant_id AND v.sku = 'DEMO-MNT-RACK'
WHERE NOT EXISTS (SELECT 1 FROM warehouse_stock_movements m WHERE m.position_id = s.id AND m.reference = 'DEMO-SO-1001');

INSERT INTO warehouse_stock_movements (position_id, movement_type, quantity_delta, reference, actor, occurred_at)
SELECT s.id, 'SALE', -5, 'DEMO-SO-1002', 'dev-meera', CURRENT_TIMESTAMP - INTERVAL 4 DAY
FROM warehouse_inventory_positions s
JOIN warehouses w ON w.id = s.warehouse_id AND w.code = 'DEMO-NSK'
JOIN product_variants v ON v.id = s.variant_id AND v.sku = 'DEMO-MNT-RACK'
WHERE NOT EXISTS (SELECT 1 FROM warehouse_stock_movements m WHERE m.position_id = s.id AND m.reference = 'DEMO-SO-1002');

-- 5. Sample Purchase Orders
INSERT INTO purchase_orders (supplier_id, warehouse_id, status, total_amount, expected_delivery_date, notes, created_by, submitted_by, approved_by, supplier_acknowledged_at, supplier_promised_date, supplier_notes, updated_by, created_at)
SELECT s.id, w.id, 'RECEIVED', 179000.00, CURRENT_DATE - INTERVAL 10 DAY, 'Initial Q4 solar module replenishment', 'dev-arjun', 'dev-arjun', 'dev-warehouse-manager', CURRENT_TIMESTAMP - INTERVAL 17 DAY, CURRENT_DATE - INTERVAL 11 DAY, 'Dispatched on time via BlueLine Logistics', 'dev-priya', CURRENT_TIMESTAMP - INTERVAL 18 DAY
FROM suppliers s, warehouses w
WHERE s.email = 'orders@sunpeak-demo.example' AND w.code = 'DEMO-PNQ'
AND NOT EXISTS (SELECT 1 FROM purchase_orders po WHERE po.notes = 'Initial Q4 solar module replenishment');

INSERT INTO purchase_order_items (purchase_order_id, variant_id, quantity, received_quantity, unit_price)
SELECT po.id, v.id, 20.000, 20.000, 8950.00
FROM purchase_orders po, product_variants v
WHERE po.notes = 'Initial Q4 solar module replenishment' AND v.sku = 'DEMO-PV550'
AND NOT EXISTS (SELECT 1 FROM purchase_order_items poi WHERE poi.purchase_order_id = po.id AND poi.variant_id = v.id);

INSERT INTO purchase_orders (supplier_id, warehouse_id, status, total_amount, expected_delivery_date, notes, created_by, submitted_by, approved_by, supplier_acknowledged_at, supplier_promised_date, updated_by, created_at)
SELECT s.id, w.id, 'APPROVED', 322500.00, CURRENT_DATE + INTERVAL 5 DAY, 'Inverter buffer restock for Pune depot', 'dev-arjun', 'dev-arjun', 'dev-warehouse-manager', CURRENT_TIMESTAMP - INTERVAL 2 DAY, CURRENT_DATE + INTERVAL 4 DAY, 'dev-warehouse-manager', CURRENT_TIMESTAMP - INTERVAL 4 DAY
FROM suppliers s, warehouses w
WHERE s.email = 'sales@voltgrid-demo.example' AND w.code = 'DEMO-PNQ'
AND NOT EXISTS (SELECT 1 FROM purchase_orders po WHERE po.notes = 'Inverter buffer restock for Pune depot');

INSERT INTO purchase_order_items (purchase_order_id, variant_id, quantity, received_quantity, unit_price)
SELECT po.id, v.id, 5.000, 0.000, 64500.00
FROM purchase_orders po, product_variants v
WHERE po.notes = 'Inverter buffer restock for Pune depot' AND v.sku = 'DEMO-INV10'
AND NOT EXISTS (SELECT 1 FROM purchase_order_items poi WHERE poi.purchase_order_id = po.id AND poi.variant_id = v.id);

INSERT INTO purchase_orders (supplier_id, warehouse_id, status, total_amount, expected_delivery_date, notes, created_by, submitted_by, updated_by, created_at)
SELECT s.id, w.id, 'SUBMITTED', 19500.00, CURRENT_DATE + INTERVAL 9 DAY, 'DC cable replenishment batch', 'dev-meera', 'dev-meera', 'dev-meera', CURRENT_TIMESTAMP - INTERVAL 1 DAY
FROM suppliers s, warehouses w
WHERE s.email = 'orders@sunpeak-demo.example' AND w.code = 'DEMO-NSK'
AND NOT EXISTS (SELECT 1 FROM purchase_orders po WHERE po.notes = 'DC cable replenishment batch');

INSERT INTO purchase_order_items (purchase_order_id, variant_id, quantity, received_quantity, unit_price)
SELECT po.id, v.id, 500.000, 0.000, 39.00
FROM purchase_orders po, product_variants v
WHERE po.notes = 'DC cable replenishment batch' AND v.sku = 'DEMO-CAB6'
AND NOT EXISTS (SELECT 1 FROM purchase_order_items poi WHERE poi.purchase_order_id = po.id AND poi.variant_id = v.id);

-- 6. Sample GRN for the RECEIVED PO
INSERT INTO goods_receipt_notes (grn_number, purchase_order_id, warehouse_id, location_id, supplier_id, supplier_invoice_no, received_date, status, notes, received_by, posted_by, posted_at)
SELECT 'GRN-DEMO-001', po.id, w.id, l.id, po.supplier_id, 'SP-INV-2026-884', CURRENT_DATE - INTERVAL 11 DAY, 'POSTED', 'All 20 PV modules inspected and accepted', 'dev-priya', 'dev-priya', CURRENT_TIMESTAMP - INTERVAL 11 DAY
FROM purchase_orders po
JOIN warehouses w ON w.id = po.warehouse_id
JOIN warehouse_locations l ON l.warehouse_id = w.id AND l.code = 'BIN-01'
WHERE po.notes = 'Initial Q4 solar module replenishment'
AND NOT EXISTS (SELECT 1 FROM goods_receipt_notes g WHERE g.grn_number = 'GRN-DEMO-001');

INSERT INTO goods_receipt_note_items (grn_id, po_item_id, variant_id, ordered_quantity, received_quantity, damaged_quantity, rejected_quantity, unit_price, remarks)
SELECT g.id, poi.id, poi.variant_id, poi.quantity, 20.000, 0.000, 0.000, poi.unit_price, 'Passed visual and flash test'
FROM goods_receipt_notes g
JOIN purchase_order_items poi ON poi.purchase_order_id = g.purchase_order_id
WHERE g.grn_number = 'GRN-DEMO-001'
AND NOT EXISTS (SELECT 1 FROM goods_receipt_note_items gi WHERE gi.grn_id = g.id AND gi.po_item_id = poi.id);

-- 7. Sample Quotations
INSERT INTO quotations (quote_number, customer_id, warehouse_id, status, valid_until, subtotal, discount_amount, tax_amount, total_amount, notes, created_by, updated_by)
SELECT 'QT-DEMO-001', c.id, w.id, 'CONVERTED', CURRENT_DATE + INTERVAL 20 DAY, 16000.00, 800.00, 2736.00, 17936.00, 'Mounting rail package for Phase 1', 'dev-arjun', 'dev-arjun'
FROM customers c, warehouses w
WHERE c.code = 'DEMO-C01' AND w.code = 'DEMO-NSK'
AND NOT EXISTS (SELECT 1 FROM quotations q WHERE q.quote_number = 'QT-DEMO-001');

INSERT INTO quotation_items (quotation_id, variant_id, quantity, unit_price, discount_percent, tax_percent, line_total)
SELECT q.id, v.id, 10.000, 1600.00, 5.00, 18.00, 17936.00
FROM quotations q, product_variants v
WHERE q.quote_number = 'QT-DEMO-001' AND v.sku = 'DEMO-MNT-RACK'
AND NOT EXISTS (SELECT 1 FROM quotation_items qi WHERE qi.quotation_id = q.id AND qi.variant_id = v.id);

INSERT INTO quotations (quote_number, customer_id, warehouse_id, status, valid_until, subtotal, discount_amount, tax_amount, total_amount, notes, created_by, updated_by)
SELECT 'QT-DEMO-002', c.id, w.id, 'SENT', CURRENT_DATE + INTERVAL 15 DAY, 196000.00, 9800.00, 33516.00, 219716.00, 'Commercial rooftop kit proposal', 'dev-meera', 'dev-meera'
FROM customers c, warehouses w
WHERE c.code = 'DEMO-C03' AND w.code = 'DEMO-PNQ'
AND NOT EXISTS (SELECT 1 FROM quotations q WHERE q.quote_number = 'QT-DEMO-002');

INSERT INTO quotation_items (quotation_id, variant_id, quantity, unit_price, discount_percent, tax_percent, line_total)
SELECT q.id, v.id, 20.000, 9800.00, 5.00, 18.00, 219716.00
FROM quotations q, product_variants v
WHERE q.quote_number = 'QT-DEMO-002' AND v.sku = 'DEMO-PV550'
AND NOT EXISTS (SELECT 1 FROM quotation_items qi WHERE qi.quotation_id = q.id AND qi.variant_id = v.id);

-- 8. Sample Sales Orders
INSERT INTO sales_orders (order_number, customer_id, quotation_id, warehouse_id, status, order_date, expected_delivery_date, subtotal, discount_amount, tax_amount, total_amount, shipping_address, notes, salesperson_subject, salesperson_name, confirmed_by, created_by, updated_by)
SELECT 'SO-DEMO-001', c.id, q.id, w.id, 'DELIVERED', CURRENT_DATE - INTERVAL 14 DAY, CURRENT_DATE - INTERVAL 10 DAY, 16000.00, 800.00, 2736.00, 17936.00, '12 Cooperative Bhavan, Shivajinagar, Pune', 'Delivered with mounting hardware', 'dev-arjun', 'Arjun Rao', 'dev-warehouse-manager', 'dev-arjun', 'dev-priya'
FROM customers c
JOIN quotations q ON q.quote_number = 'QT-DEMO-001'
JOIN warehouses w ON w.code = 'DEMO-NSK'
WHERE c.code = 'DEMO-C01'
AND NOT EXISTS (SELECT 1 FROM sales_orders so WHERE so.order_number = 'SO-DEMO-001');

INSERT INTO sales_order_items (sales_order_id, variant_id, quantity, fulfilled_quantity, unit_price, discount_percent, tax_percent, line_total)
SELECT so.id, v.id, 10.000, 10.000, 1600.00, 5.00, 18.00, 17936.00
FROM sales_orders so, product_variants v
WHERE so.order_number = 'SO-DEMO-001' AND v.sku = 'DEMO-MNT-RACK'
AND NOT EXISTS (SELECT 1 FROM sales_order_items soi WHERE soi.sales_order_id = so.id AND soi.variant_id = v.id);

INSERT INTO sales_orders (order_number, customer_id, warehouse_id, status, order_date, expected_delivery_date, subtotal, discount_amount, tax_amount, total_amount, shipping_address, notes, salesperson_subject, salesperson_name, confirmed_by, created_by, updated_by)
SELECT 'SO-DEMO-002', c.id, w.id, 'SHIPPED', CURRENT_DATE - INTERVAL 5 DAY, CURRENT_DATE - INTERVAL 2 DAY, 8000.00, 0.00, 1440.00, 9440.00, '704 Solar Tower, Andheri East, Mumbai', 'Express carrier dispatch', 'dev-meera', 'Meera Patil', 'dev-warehouse-manager', 'dev-meera', 'dev-priya'
FROM customers c, warehouses w
WHERE c.code = 'DEMO-C03' AND w.code = 'DEMO-NSK'
AND NOT EXISTS (SELECT 1 FROM sales_orders so WHERE so.order_number = 'SO-DEMO-002');

INSERT INTO sales_order_items (sales_order_id, variant_id, quantity, fulfilled_quantity, unit_price, discount_percent, tax_percent, line_total)
SELECT so.id, v.id, 5.000, 5.000, 1600.00, 0.00, 18.00, 9440.00
FROM sales_orders so, product_variants v
WHERE so.order_number = 'SO-DEMO-002' AND v.sku = 'DEMO-MNT-RACK'
AND NOT EXISTS (SELECT 1 FROM sales_order_items soi WHERE soi.sales_order_id = so.id AND soi.variant_id = v.id);

INSERT INTO sales_orders (order_number, customer_id, warehouse_id, status, order_date, expected_delivery_date, subtotal, discount_amount, tax_amount, total_amount, shipping_address, notes, salesperson_subject, salesperson_name, confirmed_by, created_by, updated_by)
SELECT 'SO-DEMO-003', c.id, w.id, 'CONFIRMED', CURRENT_DATE - INTERVAL 1 DAY, CURRENT_DATE + INTERVAL 4 DAY, 16000.00, 0.00, 2880.00, 18880.00, 'Phase II Utility Block, Hinjewadi, Pune', 'Awaiting dispatch slot', 'dev-arjun', 'Arjun Rao', 'dev-warehouse-manager', 'dev-arjun', 'dev-arjun'
FROM customers c, warehouses w
WHERE c.code = 'DEMO-C02' AND w.code = 'DEMO-NSK'
AND NOT EXISTS (SELECT 1 FROM sales_orders so WHERE so.order_number = 'SO-DEMO-003');

INSERT INTO sales_order_items (sales_order_id, variant_id, quantity, fulfilled_quantity, unit_price, discount_percent, tax_percent, line_total)
SELECT so.id, v.id, 10.000, 0.000, 1600.00, 0.00, 18.00, 18880.00
FROM sales_orders so, product_variants v
WHERE so.order_number = 'SO-DEMO-003' AND v.sku = 'DEMO-MNT-RACK'
AND NOT EXISTS (SELECT 1 FROM sales_order_items soi WHERE soi.sales_order_id = so.id AND soi.variant_id = v.id);

INSERT INTO sales_order_allocations (sales_order_item_id, position_id, quantity, shipped_quantity)
SELECT soi.id, pos.id, 10.000, 0.000
FROM sales_order_items soi
JOIN sales_orders so ON so.id = soi.sales_order_id AND so.order_number = 'SO-DEMO-003'
JOIN warehouse_inventory_positions pos ON pos.warehouse_id = so.warehouse_id AND pos.variant_id = soi.variant_id
WHERE NOT EXISTS (SELECT 1 FROM sales_order_allocations a WHERE a.sales_order_item_id = soi.id);

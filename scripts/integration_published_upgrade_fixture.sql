INSERT INTO suppliers (id, company_name, contact_person, email, phone, address)
VALUES (1, 'Upgrade supplier', 'Test contact', 'upgrade-supplier@example.org', '5550100', 'Example Road');
INSERT INTO purchase_orders (id, supplier_id, warehouse_id, status, total_amount, expected_delivery_date, created_by, updated_by)
VALUES (1, 1, 1, 'PARTIALLY_RECEIVED', 600, CURRENT_DATE + INTERVAL 5 DAY, 'upgrade-test', 'upgrade-test');
INSERT INTO purchase_order_items (purchase_order_id, variant_id, quantity, received_quantity, unit_price)
VALUES (1, 1, 6, 2, 100);
INSERT INTO customers (id, code, company_name, contact_person, email, phone, address, city, region, postal_code, country)
VALUES (1, 'UPGRADE-C', 'Upgrade customer', 'Test contact', 'upgrade-customer@example.org', '5550100',
        'Example Road', 'Pune', 'Maharashtra', '411010', 'India');
INSERT INTO sales_orders (id, order_number, customer_id, warehouse_id, status, order_date, total_amount,
    salesperson_subject, salesperson_name, created_by, updated_by)
VALUES (1, 'UPGRADE-SO', 1, 1, 'CONFIRMED', CURRENT_DATE, 250, 'upgrade-test', 'Test salesperson', 'upgrade-test', 'upgrade-test');
INSERT INTO sales_order_items (sales_order_id, variant_id, quantity, unit_price, line_total)
VALUES (1, 1, 2, 125, 250);
INSERT INTO employees (id, subject, full_name, email, department, role_title)
VALUES (1, 'upgrade-employee', 'Upgrade employee', 'upgrade-employee@example.org', 'Sales', 'Salesperson');

INSERT INTO sales_order_allocations (sales_order_item_id, position_id, quantity, shipped_quantity)
VALUES (1, 1, 2, 0);
INSERT INTO warehouses (id, code, name, address, city, region, postal_code, country)
VALUES (2, 'UPGRADE-D', 'Upgrade destination', 'Example Road', 'Nagpur', 'Maharashtra', '440010', 'India');
INSERT INTO warehouse_locations (id, warehouse_id, parent_id, code, name, kind)
VALUES (4, 2, NULL, 'UP-Z', 'Upgrade zone', 'ZONE'), (5, 2, 4, 'UP-R', 'Upgrade rack', 'RACK'),
       (6, 2, 5, 'UP-B', 'Upgrade bin', 'BIN');
INSERT INTO stock_transfers (source_id, destination_id, destination_bin_id, reason, status, created_by)
VALUES (1, 2, 6, 'Preserve approved transfer', 'APPROVED', 'upgrade-test');
INSERT INTO stock_transfer_items (transfer_id, source_position_id, quantity)
VALUES (1, 1, 2);
UPDATE warehouse_inventory_positions SET reserved = reserved + 4, outgoing = outgoing + 4 WHERE id = 1;

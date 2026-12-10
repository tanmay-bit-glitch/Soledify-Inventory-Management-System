-- Coordinated M1 + M2 + M3 RBAC permission definitions and approved baseline role grants.
-- Preserves V1-V11, M2 V12__supplier_management.sql, and M1 V13__core_identity_rbac.sql untouched.
--
-- Deferred permissions intentionally NOT seeded here:
--   inventory.adjust  (DEC-01: adjustment threshold & approval workflow open)
--   inventory.receive (DEC-03: direct M2 GRN stock service cutover pending Batch 2)
--   inventory.issue   (DEC-03: direct M2 sales dispatch stock service cutover pending Batch 2)
--   audit.read        (DEC-12 / GATE-03: centralized audit_logs & scoping rules open)

INSERT INTO permissions (code, name, description, module)
VALUES
    -- Missing M1 + Batch 4D permissions (9)
    ('users.read', 'Read Users & Scopes', 'View user accounts, profiles, roles, and assigned scopes', 'AUTH_RBAC'),
    ('users.manage', 'Manage Users & Scopes', 'Create, update, enable/disable users, reset passwords, and assign roles or scopes', 'AUTH_RBAC'),
    ('roles.manage', 'Manage Roles & Permissions', 'View, create, and update configurable RBAC roles and permission mappings', 'AUTH_RBAC'),
    ('catalog.read', 'Read Product Catalogue', 'View product categories, products, variants, UoMs, and non-cost technical profiles', 'CATALOG'),
    ('catalog.manage', 'Manage Product Catalogue', 'Create, edit, and delete unreferenced categories, products, variants, and profiles', 'CATALOG'),
    ('inventory.read', 'Read Core Inventory', 'View scoped warehouse stock balances, low-stock alerts, and movement ledger', 'INVENTORY'),
    ('inventory.cost.read', 'Read Inventory Costs', 'View unit costs and monetary inventory valuation fields (DEC-10 / DEC-02)', 'INVENTORY'),
    ('warehouse.create', 'Create Warehouses', 'Create new warehouses without granting global warehouse access (DEC-06)', 'WAREHOUSE'),
    ('project.create', 'Create Projects', 'Create new solar projects without granting global project access (DEC-06)', 'PROJECT'),

    -- Member 2 procurement, commercial, analytics & portal permissions (17)
    ('supplier.read', 'Read Suppliers', 'View supplier directory and contact profiles', 'PROCUREMENT'),
    ('supplier.manage', 'Manage Suppliers', 'Create, update, deactivate, and reactivate supplier records', 'PROCUREMENT'),
    ('purchase_order.read', 'Read Purchase Orders', 'View purchase orders, line items, and procurement exports', 'PROCUREMENT'),
    ('purchase_order.manage', 'Manage Purchase Orders', 'Create, edit, submit, and cancel draft purchase orders', 'PROCUREMENT'),
    ('purchase_order.approve', 'Approve Purchase Orders', 'Approve submitted purchase orders under maker-checker rules', 'PROCUREMENT'),
    ('grn.read', 'Read Goods Receipts', 'View goods receipt notes (GRN) and inspection exports', 'PROCUREMENT'),
    ('grn.manage', 'Manage Goods Receipts', 'Create, post, and cancel goods receipt notes', 'PROCUREMENT'),
    ('customer.read', 'Read Customers', 'View customer directory and commercial account details', 'SALES'),
    ('customer.manage', 'Manage Customers', 'Create, update, deactivate, and reactivate customer records', 'SALES'),
    ('quotation.read', 'Read Quotations', 'View commercial quotations and PDF/Excel quotation exports', 'SALES'),
    ('quotation.manage', 'Manage Quotations', 'Create, edit, send, accept/reject, and convert quotations to sales orders', 'SALES'),
    ('sales_order.read', 'Read Sales Orders', 'View sales orders, fulfillment status, and commercial exports', 'SALES'),
    ('sales_order.manage', 'Manage Sales Orders', 'Create, edit, confirm, ship, deliver, and cancel sales orders', 'SALES'),
    ('analytics.read', 'Read Sales & Inventory Analytics', 'View sales/inventory analytics, stock aging, and performance scorecards', 'ANALYTICS'),
    ('analytics.manage', 'Manage Performance Targets', 'Create and update employee commercial roles and sales targets', 'ANALYTICS'),
    ('portal.supplier', 'Supplier Portal Access', 'Access scoped supplier portal for PO acknowledgment and messaging', 'PORTAL'),
    ('portal.customer', 'Customer Portal Access', 'Access scoped customer portal for quotation responses and order inquiries', 'PORTAL')
ON DUPLICATE KEY UPDATE
    name = VALUES(name),
    description = VALUES(description),
    module = VALUES(module);

-- 1. SUPER_ADMIN receives all active system permissions defined across V13 + V14.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p
WHERE r.code = 'SUPER_ADMIN'
ON DUPLICATE KEY UPDATE assigned_at = role_permissions.assigned_at;

-- 2. INVENTORY_MANAGER: explicit warehouse-scoped read access only.
--    catalog.manage, inventory.cost.read, and warehouse.all stay SUPER_ADMIN-only initially;
--    inventory.adjust remains deferred pending DEC-01.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON p.code IN ('catalog.read', 'inventory.read', 'warehouse.read')
WHERE r.code = 'INVENTORY_MANAGER'
ON DUPLICATE KEY UPDATE assigned_at = role_permissions.assigned_at;

-- 3. WAREHOUSE_MANAGER: explicit warehouse-scoped operations, DEC-06 warehouse.create,
--    DEC-07 transfer.create / transfer.approve (post-Batch 4D maker-checker) / dispatch.manage.
--    warehouse.all and inventory.cost.read remain excluded.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON p.code IN (
    'catalog.read', 'inventory.read',
    'warehouse.read', 'warehouse.manage', 'warehouse.create',
    'transfer.create', 'transfer.approve', 'transfer.dispatch', 'transfer.receive',
    'dispatch.manage'
)
WHERE r.code = 'WAREHOUSE_MANAGER'
ON DUPLICATE KEY UPDATE assigned_at = role_permissions.assigned_at;

-- 4. PROJECT_MANAGER: explicit project/warehouse-scoped workflows, DEC-06 project.create,
--    DEC-07 recommendations.approve.
--    project.all, warehouse.all, transfer.*, dispatch.manage, and inventory.cost.read remain excluded.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON p.code IN (
    'catalog.read', 'inventory.read', 'warehouse.read',
    'project.read', 'project.manage', 'project.create',
    'bom.manage', 'reservation.create', 'reservation.release',
    'recommendations.read', 'recommendations.approve'
)
WHERE r.code = 'PROJECT_MANAGER'
ON DUPLICATE KEY UPDATE assigned_at = role_permissions.assigned_at;

-- 5. PROCUREMENT_MANAGER & 6. SALES_EXECUTIVE: safe M1 catalogue/inventory read baseline.
--    M2 role grants (supplier.*, purchase_order.*, grn.*, customer.*, quotation.*, sales_order.*)
--    and DEC-05 warehouse.read remain intentionally unassigned pending explicit M2 role-grant approval.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON p.code IN ('catalog.read', 'inventory.read')
WHERE r.code IN ('PROCUREMENT_MANAGER', 'SALES_EXECUTIVE')
ON DUPLICATE KEY UPDATE assigned_at = role_permissions.assigned_at;

-- 7. MANAGEMENT_VIEWER: strictly read-only and explicitly scoped (zero *.all, zero inventory.cost.read).
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON p.code IN (
    'catalog.read', 'inventory.read', 'warehouse.read', 'project.read', 'recommendations.read'
)
WHERE r.code = 'MANAGEMENT_VIEWER'
ON DUPLICATE KEY UPDATE assigned_at = role_permissions.assigned_at;

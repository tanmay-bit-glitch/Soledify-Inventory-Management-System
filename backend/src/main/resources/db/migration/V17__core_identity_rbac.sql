-- Member 1 Phase 1: Core identity, configurable RBAC, warehouse/project scopes, and refresh-token persistence.
-- Preserves V1-V11 untouched. Seeds only the 7 documented functional roles and 16 existing M3 permissions.
-- Deliberately omits unconfirmed M1 permission names, role_permissions grants, and default user/admin accounts.

CREATE TABLE users (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    subject VARCHAR(160) COLLATE utf8mb4_0900_as_cs NOT NULL UNIQUE,
    username VARCHAR(80) NOT NULL UNIQUE,
    email VARCHAR(160) NOT NULL UNIQUE,
    display_name VARCHAR(120) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    token_version BIGINT NOT NULL DEFAULT 1,
    must_change_password BOOLEAN NOT NULL DEFAULT FALSE,
    version BIGINT NOT NULL DEFAULT 0,
    last_login_at DATETIME(6) NULL,
    disabled_at DATETIME(6) NULL,
    disabled_by VARCHAR(160) COLLATE utf8mb4_0900_as_cs NULL,
    created_by VARCHAR(160) COLLATE utf8mb4_0900_as_cs NULL,
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    CONSTRAINT chk_users_token_version CHECK (token_version >= 1),
    CONSTRAINT chk_users_version CHECK (version >= 0),
    CONSTRAINT chk_users_subject_nonblank CHECK (CHAR_LENGTH(TRIM(subject)) > 0),
    INDEX idx_users_active_name (active, display_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE roles (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    code VARCHAR(64) NOT NULL UNIQUE,
    name VARCHAR(120) NOT NULL,
    description VARCHAR(500) NULL,
    system_role BOOLEAN NOT NULL DEFAULT FALSE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    CONSTRAINT chk_roles_version CHECK (version >= 0),
    INDEX idx_roles_active_name (active, name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE permissions (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    code VARCHAR(80) COLLATE utf8mb4_0900_as_cs NOT NULL UNIQUE,
    name VARCHAR(120) NOT NULL,
    description VARCHAR(240) NOT NULL,
    module VARCHAR(40) NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    INDEX idx_permissions_module (module, code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE user_roles (
    user_id BIGINT NOT NULL,
    role_id BIGINT NOT NULL,
    assigned_by VARCHAR(160) COLLATE utf8mb4_0900_as_cs NOT NULL,
    assigned_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (user_id, role_id),
    CONSTRAINT fk_user_roles_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_user_roles_role FOREIGN KEY (role_id) REFERENCES roles (id),
    INDEX idx_user_roles_role (role_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE role_permissions (
    role_id BIGINT NOT NULL,
    permission_id BIGINT NOT NULL,
    assigned_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (role_id, permission_id),
    CONSTRAINT fk_role_permissions_role FOREIGN KEY (role_id) REFERENCES roles (id),
    CONSTRAINT fk_role_permissions_permission FOREIGN KEY (permission_id) REFERENCES permissions (id),
    INDEX idx_role_permissions_permission (permission_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE user_warehouse_scopes (
    user_id BIGINT NOT NULL,
    warehouse_id BIGINT NOT NULL,
    assigned_by VARCHAR(160) COLLATE utf8mb4_0900_as_cs NOT NULL,
    assigned_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (user_id, warehouse_id),
    CONSTRAINT fk_user_warehouse_scopes_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_user_warehouse_scopes_warehouse FOREIGN KEY (warehouse_id) REFERENCES warehouses (id),
    INDEX idx_user_warehouse_scopes_warehouse (warehouse_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE user_project_scopes (
    user_id BIGINT NOT NULL,
    project_id BIGINT NOT NULL,
    assigned_by VARCHAR(160) COLLATE utf8mb4_0900_as_cs NOT NULL,
    assigned_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (user_id, project_id),
    CONSTRAINT fk_user_project_scopes_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_user_project_scopes_project FOREIGN KEY (project_id) REFERENCES projects (id),
    INDEX idx_user_project_scopes_project (project_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE refresh_tokens (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    family_id CHAR(36) NOT NULL,
    token_hash CHAR(64) NOT NULL UNIQUE,
    issued_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    expires_at DATETIME(6) NOT NULL,
    revoked_at DATETIME(6) NULL,
    revoked_reason VARCHAR(40) NULL,
    replaced_by_id BIGINT NULL,
    created_ip VARCHAR(64) NULL,
    user_agent VARCHAR(240) NULL,
    CONSTRAINT fk_refresh_tokens_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_refresh_tokens_replaced_by FOREIGN KEY (replaced_by_id) REFERENCES refresh_tokens (id),
    CONSTRAINT chk_refresh_tokens_expiry CHECK (expires_at > issued_at),
    CONSTRAINT chk_refresh_tokens_revoked CHECK ((revoked_at IS NULL AND revoked_reason IS NULL) OR (revoked_at IS NOT NULL)),
    INDEX idx_refresh_tokens_user_active (user_id, revoked_at, expires_at),
    INDEX idx_refresh_tokens_family (family_id),
    INDEX idx_refresh_tokens_expires (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Seed the seven documented functional roles from Member 1 Guide Section 2.2.
INSERT INTO roles (code, name, description, system_role) VALUES
    ('SUPER_ADMIN', 'Super Admin', 'User and role administration and all system permissions.', TRUE),
    ('INVENTORY_MANAGER', 'Inventory Manager', 'Read catalogue and stock; manage stock adjustments subject to approval policy; view inventory reports.', TRUE),
    ('WAREHOUSE_MANAGER', 'Warehouse Manager', 'Read warehouse stock and execute permitted warehouse operations; transfer workflow owned by Member 3.', TRUE),
    ('PROJECT_MANAGER', 'Project Manager', 'Read product availability and project material status; project workflow owned by Member 3.', TRUE),
    ('PROCUREMENT_MANAGER', 'Procurement Manager', 'Read product master and availability; procurement actions owned by Member 2.', TRUE),
    ('SALES_EXECUTIVE', 'Sales Executive', 'Read product catalogue and permitted availability; sales actions owned by Member 2.', TRUE),
    ('MANAGEMENT_VIEWER', 'Management / Viewer', 'Read-only dashboard and reports allowed by policy.', TRUE);

-- Seed the 16 existing case-sensitive Member 3 permissions verbatim.
INSERT INTO permissions (code, name, description, module) VALUES
    ('warehouse.read', 'Read warehouses', 'View warehouse directory, locations, inventory positions, movements, and forecasts.', 'WAREHOUSE'),
    ('warehouse.manage', 'Manage warehouses', 'Create/update/deactivate warehouses and manage storage locations.', 'WAREHOUSE'),
    ('warehouse.all', 'All warehouses scope', 'Access across all warehouses and permission to create new warehouses.', 'WAREHOUSE'),
    ('transfer.create', 'Create transfers', 'Create, submit, and cancel draft/pending/approved stock transfers.', 'TRANSFER'),
    ('transfer.approve', 'Approve transfers', 'Approve or reject submitted cross-warehouse stock transfers.', 'TRANSFER'),
    ('transfer.dispatch', 'Dispatch transfers', 'Dispatch approved transfers and mark transfers in transit.', 'TRANSFER'),
    ('transfer.receive', 'Receive transfers', 'Record transfer receipts and complete received transfers.', 'TRANSFER'),
    ('project.read', 'Read projects', 'View solar projects, BOMs, readiness, shortages, and project risk insights.', 'PROJECT'),
    ('project.manage', 'Manage projects', 'Create and edit projects and request recommendation reviews.', 'PROJECT'),
    ('project.all', 'All projects scope', 'Access across all projects and permission to create new projects.', 'PROJECT'),
    ('bom.manage', 'Manage project BOM', 'Add, edit, remove, and import project bills of materials.', 'PROJECT'),
    ('reservation.create', 'Create reservations', 'Create and update project stock reservations.', 'PROJECT'),
    ('reservation.release', 'Release reservations', 'Release active project stock reservations.', 'PROJECT'),
    ('dispatch.manage', 'Manage project dispatch', 'Allocate reserved materials, cancel allocations, and record project dispatches.', 'PROJECT'),
    ('recommendations.read', 'Read recommendations', 'View specification-based product recommendations and review history.', 'PROJECT'),
    ('recommendations.approve', 'Approve recommendations', 'Approve or reject engineering substitution reviews.', 'PROJECT');

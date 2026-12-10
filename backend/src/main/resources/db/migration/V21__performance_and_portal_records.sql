CREATE TABLE employees (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NULL,
    subject VARCHAR(160) NOT NULL UNIQUE,
    full_name VARCHAR(120) NOT NULL,
    email VARCHAR(160) NOT NULL,
    department VARCHAR(80) NOT NULL,
    role_title VARCHAR(80) NOT NULL,
    sales_target DECIMAL(16,2) NOT NULL DEFAULT 0.00,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_employee_user FOREIGN KEY (user_id) REFERENCES users(id),
    CONSTRAINT chk_employee_target CHECK (sales_target >= 0),
    INDEX idx_employee_user (user_id),
    INDEX idx_employee_department (department, active)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE portal_interactions (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    portal_type VARCHAR(16) NOT NULL,
    partner_id BIGINT NOT NULL,
    entity_type VARCHAR(24) NOT NULL,
    entity_id BIGINT NOT NULL,
    action VARCHAR(40) NOT NULL,
    message VARCHAR(500) NOT NULL,
    actor VARCHAR(160) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT chk_portal_type CHECK (portal_type IN ('SUPPLIER', 'CUSTOMER')),
    CONSTRAINT chk_portal_entity CHECK (entity_type IN ('PURCHASE_ORDER', 'QUOTATION', 'SALES_ORDER')),
    INDEX idx_portal_partner (portal_type, partner_id, created_at),
    INDEX idx_portal_entity (entity_type, entity_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

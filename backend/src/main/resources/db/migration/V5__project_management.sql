CREATE TABLE projects (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    code VARCHAR(24) NOT NULL UNIQUE,
    name VARCHAR(160) NOT NULL,
    site VARCHAR(240) NOT NULL,
    manager_subject VARCHAR(160) COLLATE utf8mb4_0900_as_cs NOT NULL,
    manager_name VARCHAR(120) NOT NULL,
    customer_ref VARCHAR(120),
    customer_name VARCHAR(160),
    capacity DECIMAL(14,3) NOT NULL CHECK (capacity > 0),
    capacity_unit VARCHAR(2) NOT NULL CHECK (capacity_unit IN ('KW','MW')),
    start_date DATE NOT NULL,
    deadline DATE NOT NULL,
    status VARCHAR(24) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    CHECK (deadline >= start_date),
    CHECK (status IN ('PLANNING','MATERIAL_PROCUREMENT','MATERIAL_READY','IN_PROGRESS','ON_HOLD','COMPLETED','CANCELLED')),
    INDEX idx_project_manager (manager_subject, id),
    INDEX idx_project_status_deadline (status, deadline)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE project_activity (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    project_id BIGINT NOT NULL,
    actor VARCHAR(160) NOT NULL,
    detail VARCHAR(500) NOT NULL,
    occurred_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    FOREIGN KEY (project_id) REFERENCES projects(id),
    INDEX idx_project_activity (project_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

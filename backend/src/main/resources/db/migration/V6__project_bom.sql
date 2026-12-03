CREATE TABLE bom_material_profiles (
    variant_id BIGINT PRIMARY KEY,
    specifications VARCHAR(1000) NOT NULL,
    compatibility_group VARCHAR(120),
    FOREIGN KEY (variant_id) REFERENCES product_variants (id),
    INDEX idx_bom_compatibility (compatibility_group)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE project_bom (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    project_id BIGINT NOT NULL,
    variant_id BIGINT NOT NULL,
    required_quantity DECIMAL(16,3) NOT NULL CHECK (required_quantity > 0),
    reserved_quantity DECIMAL(16,3) NOT NULL DEFAULT 0 CHECK (reserved_quantity >= 0),
    dispatched_quantity DECIMAL(16,3) NOT NULL DEFAULT 0 CHECK (dispatched_quantity >= 0),
    preferred_warehouse_id BIGINT,
    required_by DATE NOT NULL,
    critical BOOLEAN NOT NULL DEFAULT FALSE,
    remarks VARCHAR(500),
    version BIGINT NOT NULL DEFAULT 0,
    CHECK (reserved_quantity + dispatched_quantity <= required_quantity),
    FOREIGN KEY (project_id) REFERENCES projects (id),
    FOREIGN KEY (variant_id) REFERENCES product_variants (id),
    FOREIGN KEY (preferred_warehouse_id) REFERENCES warehouses (id),
    UNIQUE (project_id, variant_id),
    INDEX idx_bom_required (project_id, required_by, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE project_bom_revisions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    project_id BIGINT NOT NULL,
    sku VARCHAR(64) NOT NULL,
    action VARCHAR(10) NOT NULL,
    actor VARCHAR(160) NOT NULL,
    before_state JSON,
    after_state JSON,
    occurred_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    FOREIGN KEY (project_id) REFERENCES projects (id),
    INDEX idx_bom_revision (project_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

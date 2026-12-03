CREATE TABLE product_technical_profiles (
    variant_id BIGINT PRIMARY KEY,
    family VARCHAR(20) NOT NULL CHECK (family IN ('PV_MODULE','INVERTER','DC_CABLE')),
    manufacturer VARCHAR(120) NOT NULL,
    specifications JSON NOT NULL CHECK (JSON_TYPE(specifications)='OBJECT'),
    unit_price DECIMAL(16,2) CHECK (unit_price >= 0),
    currency CHAR(3),
    CHECK ((unit_price IS NULL AND currency IS NULL) OR (unit_price IS NOT NULL AND currency IS NOT NULL)),
    FOREIGN KEY (variant_id) REFERENCES product_variants (id),
    INDEX idx_technical_family (family,variant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE product_recommendation_reviews (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    project_id BIGINT NOT NULL,
    bom_item_id BIGINT NOT NULL,
    source_variant_id BIGINT NOT NULL,
    candidate_variant_id BIGINT NOT NULL,
    state VARCHAR(12) NOT NULL CHECK (state IN ('PENDING','APPROVED','REJECTED')),
    evidence JSON NOT NULL,
    profile_fingerprint CHAR(64) NOT NULL,
    requested_by VARCHAR(160) NOT NULL,
    requested_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    reviewed_by VARCHAR(160),
    reviewed_at DATETIME(6),
    review_note VARCHAR(500),
    pending_candidate_id BIGINT GENERATED ALWAYS AS (CASE WHEN state='PENDING' THEN candidate_variant_id END) STORED,
    UNIQUE (bom_item_id,pending_candidate_id),
    INDEX idx_recommendation_review (project_id,bom_item_id,id),
    FOREIGN KEY (project_id) REFERENCES projects (id),
    FOREIGN KEY (source_variant_id) REFERENCES product_variants (id),
    FOREIGN KEY (candidate_variant_id) REFERENCES product_variants (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

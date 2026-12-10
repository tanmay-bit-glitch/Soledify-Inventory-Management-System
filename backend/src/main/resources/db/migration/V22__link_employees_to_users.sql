ALTER TABLE employees
    ADD COLUMN user_id BIGINT NULL AFTER id,
    ADD CONSTRAINT fk_employee_user FOREIGN KEY (user_id) REFERENCES users(id),
    ADD INDEX idx_employee_user (user_id);

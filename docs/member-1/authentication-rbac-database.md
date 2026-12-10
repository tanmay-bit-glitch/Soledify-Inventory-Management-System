# Member 1 — Authentication & RBAC Database Foundation

**Migration Version:** `V13` ([V13__core_identity_rbac.sql](../../backend/src/main/resources/db/migration/V13__core_identity_rbac.sql)) *(renamed byte-for-byte from prior pre-integration filename `V12__core_identity_rbac.sql`, SHA-256 `7D297B8A90A5EEB558186DC9B75456F48291C2BCA6899961A9A9D7BC2AA46D97`, to coordinate with Member 2's `V12__supplier_management.sql`)*  
**Branch:** `feature/core-inventory` (based on `72af625`)  
**Database Engine:** MySQL 8.4 (`InnoDB`, `utf8mb4`)  
**Design Authority:** [authentication-rbac-design.md](authentication-rbac-design.md)  

---

## 1. Overview & Compatibility Guarantees

- Introduces the relational foundation for Member 1 Authentication, configurable Role-Based Access Control (RBAC), user warehouse/project scopes, and persisted refresh tokens in `V13__core_identity_rbac.sql`.
- **Preserves `V1`–`V11` and `db/dev/R__sample_*` completely untouched** (zero altered migration files or checksums) and respects Member 2's agreed `V12` baseline (`V12__supplier_management.sql`, Flyway checksum `-742688077`, SHA-256 `6EFDFB2D43003156FD56F4E309D8914C1A375588E3A88EFF7E1987EBB0BC4B09`).
- **Avoids duplicating M3 or core tables:** Foreign keys in `user_warehouse_scopes` and `user_project_scopes` reference existing `warehouses(id)` (`V2`) and `projects(id)` (`V5`), and `users.subject` matches `projects.manager_subject` (`VARCHAR(160) COLLATE utf8mb4_0900_as_cs`). Must be verified against the combined `V1`–`V11` -> M2 `V12` -> M1 `V13` migration order after branch integration.
- **Accountability & non-cascading deletion:** None of the foreign keys use `ON DELETE CASCADE`. User accounts are soft-disabled (`active = FALSE`) rather than hard-deleted so security history, `refresh_tokens`, and M3 audit/activity references are never orphaned or destroyed.

---

## 2. Schema Summary (`V13__core_identity_rbac.sql`)

| Table | Purpose | Primary Key | Foreign Keys | Unique Constraints / Indexes |
| --- | --- | --- | --- | --- |
| `users` | Core user accounts, BCrypt hashes, active state, `token_version` | `id` | — | `UNIQUE (subject)`, `UNIQUE (username)`, `UNIQUE (email)`, `idx_users_active_name (active, display_name)` |
| `roles` | Configurable functional roles | `id` | — | `UNIQUE (code)`, `idx_roles_active_name (active, name)` |
| `permissions` | Case-sensitive fine-grained permissions catalog | `id` | — | `UNIQUE (code)` (`utf8mb4_0900_as_cs`), `idx_permissions_module (module, code)` |
| `user_roles` | Many-to-many user-to-role assignments | `(user_id, role_id)` | `user_id -> users(id)`, `role_id -> roles(id)` | `idx_user_roles_role (role_id)` |
| `role_permissions` | Many-to-many role-to-permission mappings | `(role_id, permission_id)` | `role_id -> roles(id)`, `permission_id -> permissions(id)` | `idx_role_permissions_permission (permission_id)` |
| `user_warehouse_scopes` | Explicit warehouse ID assignments for `warehouse_ids` JWT claim | `(user_id, warehouse_id)` | `user_id -> users(id)`, `warehouse_id -> warehouses(id)` | `idx_user_warehouse_scopes_warehouse (warehouse_id)` |
| `user_project_scopes` | Explicit project ID assignments for `project_ids` JWT claim | `(user_id, project_id)` | `user_id -> users(id)`, `project_id -> projects(id)` | `idx_user_project_scopes_project (project_id)` |
| `refresh_tokens` | Hashed refresh tokens with rotation & reuse-detection family tracking | `id` | `user_id -> users(id)`, `replaced_by_id -> refresh_tokens(id)` | `UNIQUE (token_hash)`, `idx_refresh_tokens_user_active (user_id, revoked_at, expires_at)`, `idx_refresh_tokens_family (family_id)`, `idx_refresh_tokens_expires (expires_at)` |

---

## 3. Detailed Table Definitions

### 3.1 `users`
- `id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY`
- `subject VARCHAR(160) COLLATE utf8mb4_0900_as_cs NOT NULL UNIQUE` — immutable JWT `sub` identifier compatible with `projects.manager_subject` (`V5`) and `stock_reservations.owner` (`V7`).
- `username VARCHAR(80) NOT NULL UNIQUE`
- `email VARCHAR(160) NOT NULL UNIQUE`
- `display_name VARCHAR(120) NOT NULL`
- `password_hash VARCHAR(255) NOT NULL` — stores adaptive BCrypt password hashes only.
- `active BOOLEAN NOT NULL DEFAULT TRUE`
- `token_version BIGINT NOT NULL DEFAULT 1` — incremented on disable, forced sign-out, or password change/reset to invalidate active locally-issued access JWTs immediately (`tv` claim).
- `must_change_password BOOLEAN NOT NULL DEFAULT FALSE`
- `version BIGINT NOT NULL DEFAULT 0` — optimistic lock for concurrent profile updates.
- `last_login_at DATETIME(6) NULL`
- `disabled_at DATETIME(6) NULL`, `disabled_by VARCHAR(160) COLLATE utf8mb4_0900_as_cs NULL`
- `created_by VARCHAR(160) COLLATE utf8mb4_0900_as_cs NULL`
- `created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6))`
- `updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6))`
- Check constraints: `chk_users_token_version (token_version >= 1)`, `chk_users_version (version >= 0)`, `chk_users_subject_nonblank (CHAR_LENGTH(TRIM(subject)) > 0)`.

### 3.2 `roles`
- `id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY`
- `code VARCHAR(64) NOT NULL UNIQUE`
- `name VARCHAR(120) NOT NULL`
- `description VARCHAR(500) NULL`
- `system_role BOOLEAN NOT NULL DEFAULT FALSE`
- `active BOOLEAN NOT NULL DEFAULT TRUE`
- `version BIGINT NOT NULL DEFAULT 0`
- `created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6))`
- `updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6))`
- Check constraint: `chk_roles_version (version >= 0)`.

### 3.3 `permissions`
- `id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY`
- `code VARCHAR(80) COLLATE utf8mb4_0900_as_cs NOT NULL UNIQUE` — case-sensitive collation matches Spring Security `SimpleGrantedAuthority` checks.
- `name VARCHAR(120) NOT NULL`
- `description VARCHAR(240) NOT NULL`
- `module VARCHAR(40) NOT NULL`
- `created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6))`
- `updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6))`

### 3.4 `user_roles`, `role_permissions`, `user_warehouse_scopes`, `user_project_scopes`
- `user_roles (user_id, role_id, assigned_by, assigned_at)` — composite PK prevents duplicate role assignments per user.
- `role_permissions (role_id, permission_id, assigned_at)` — composite PK prevents duplicate permission grants per role.
- `user_warehouse_scopes (user_id, warehouse_id, assigned_by, assigned_at)` — maps directly to `warehouses(id)` (`BIGINT`) for JWT `warehouse_ids`.
- `user_project_scopes (user_id, project_id, assigned_by, assigned_at)` — maps directly to `projects(id)` (`BIGINT`) for JWT `project_ids`.

### 3.5 `refresh_tokens`
- `id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY`
- `user_id BIGINT NOT NULL` (`FK -> users(id)`)
- `family_id CHAR(36) NOT NULL` — groups rotated tokens in one login session for replay/reuse revocation.
- `token_hash CHAR(64) NOT NULL UNIQUE` — SHA-256 hex digest of the opaque refresh token (plaintext tokens are never persisted).
- `issued_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6))`
- `expires_at DATETIME(6) NOT NULL`
- `revoked_at DATETIME(6) NULL`
- `revoked_reason VARCHAR(40) NULL`
- `replaced_by_id BIGINT NULL` (`FK -> refresh_tokens(id)`)
- `created_ip VARCHAR(64) NULL`, `user_agent VARCHAR(240) NULL`
- Check constraints: `chk_refresh_tokens_expiry (expires_at > issued_at)`, `chk_refresh_tokens_revoked ((revoked_at IS NULL AND revoked_reason IS NULL) OR (revoked_at IS NOT NULL))`.

---

## 4. Seeded Data & Deliberate Omissions in `V13` (`V13__core_identity_rbac.sql`)

### 4.1 Seeded Roles (7 Documented Functional Roles)
Seeded with `system_role = TRUE`:
1. `SUPER_ADMIN` (`Super Admin`)
2. `INVENTORY_MANAGER` (`Inventory Manager`)
3. `WAREHOUSE_MANAGER` (`Warehouse Manager`)
4. `PROJECT_MANAGER` (`Project Manager`)
5. `PROCUREMENT_MANAGER` (`Procurement Manager`)
6. `SALES_EXECUTIVE` (`Sales Executive`)
7. `MANAGEMENT_VIEWER` (`Management / Viewer`)

### 4.2 Seeded Permissions (16 Preserved Member 3 Permissions)
Seeded verbatim with case-sensitive codes:
- `WAREHOUSE`: `warehouse.read`, `warehouse.manage`, `warehouse.all`
- `TRANSFER`: `transfer.create`, `transfer.approve`, `transfer.dispatch`, `transfer.receive`
- `PROJECT`: `project.read`, `project.manage`, `project.all`, `bom.manage`, `reservation.create`, `reservation.release`, `dispatch.manage`, `recommendations.read`, `recommendations.approve`

### 4.3 Deliberately Not Seeded in `V13`
1. **Member 1 permission codes** (`users.*`, `roles.manage`, `catalog.*`, `inventory.*`, `audit.read`, plus coordinated `warehouse.create` / `project.create`) are **not** seeded in `V13` — planned for `V14` alongside Member 2's exact supplier permission definitions/descriptions.
2. **`role_permissions` grants** remain **empty (`0` rows)** in `V13`; role grants are kept separate from permission definitions until finalized after team coordination.
3. **Member 2 permissions** were **not** invented or seeded in `V13`.
4. **Default user or `SUPER_ADMIN` accounts** were **not** seeded (no hardcoded passwords).

---

## 5. Verification History & Migration Renumbering Constraint

> **Migration Sequence Note:** Section 5.1–5.3 below record historical pre-coordination verification executed when this identical SQL (`SHA-256: 7D297B8A90A5EEB558186DC9B75456F48291C2BCA6899961A9A9D7BC2AA46D97`) occupied temporary slot `V12`. Existing isolated databases (`soledify_auth_test`, `soledify_auth_upgrade_test`) that still record the old M1 `V12` history **must not** be treated as proof of the new `V12 (M2) -> V13 (M1)` sequence, and existing Flyway `flyway_schema_history` rows must **never** be rewritten to accommodate renumbering. Combined fresh-install and upgrade tests against `V1`–`V11` -> M2 `V12__supplier_management.sql` (`checksum: -742688077`) -> M1 `V13__core_identity_rbac.sql` will run after migration integration.

### 5.1 Historical Pre-Rename Backend Compilation & Unit Tests (Executed under prior `V12` filename)
- **Command:** `mvn test` in `backend/`
- **Result:** **PASSED** — `Tests run: 14, Failures: 0, Errors: 0, Skipped: 0` (`BomCsvTest`: 2, `CompatibilityRulesTest`: 2, `ForecastRulesTest`: 2, `ReadinessMathTest`: 3, `WarehouseRulesTest`: 5; `17` resources copied to `target/classes`).

### 5.2 Active Development Database Preservation Check (Executed)
- **Command:** Read-only `SELECT COUNT(*) AS applied_migrations, MAX(installed_rank) AS max_rank FROM flyway_schema_history WHERE success=1;` against `127.0.0.1:3307/soledify`.
- **Result:** `applied_migrations = 16`, `max_rank = 16` — confirms existing `soledify` dev history remained untouched.

### 5.3 Historical Isolated Fresh & Upgrade Flyway Tests (Under Prior Pre-Coordination `V12` Slot)
- **Test A — Fresh `V1`–`V12` (legacy pre-M2 M1-as-V12 run on `soledify_auth_test`):** `ok_migrations = 12`, `failed_migrations = 0`.
- **Test B — Upgrade `V1`–`V11` -> legacy M1 `V12` (`soledify_auth_upgrade_test`):** `ok_migrations = 12`, `failed_migrations = 0`.
- **Test C — Constraint & Seed Behavior (`20/20` Passed):** Identical DDL (`SHA-256: 7D297B8A90A5EEB558186DC9B75456F48291C2BCA6899961A9A9D7BC2AA46D97`) verified for FKs (`warehouses(id)`, `projects(id)`), CHECKs, unique collations, and self-FK refresh rotation.

---

## 6. Coordinated Migration Sequence & Batch 1 Verification (`V12`–`V21`)

| Version | Migration | Owner | Status |
| :---: | :--- | :---: | :--- |
| `V12` | `V12__supplier_management.sql` (`checksum: -742688077`, `SHA-256: 6EFDFB2D43003156FD56F4E309D8914C1A375588E3A88EFF7E1987EBB0BC4B09`) | M2 | **Integrated & Verified** (exact baseline preserved) |
| `V13` | `V13__core_identity_rbac.sql` (`checksum: -1290946277`, `SHA-256: 7D297B8A90A5EEB558186DC9B75456F48291C2BCA6899961A9A9D7BC2AA46D97`) | M1 | **Integrated & Verified** (contents unchanged) |
| `V14` | [V14__rbac_permissions_seed.sql](../../backend/src/main/resources/db/migration/V14__rbac_permissions_seed.sql) (`checksum: 916237036`) | Shared/M1 | **Created & Verified** (`42` total permissions across `V13+V14`; approved `SUPER_ADMIN` & M1/M3 baseline grants seeded; M2 operational grants & deferred `DEC-01`/`DEC-03`/`DEC-12` left unassigned) |
| `V15` | `V15__persistent_audit_logs.sql` (`checksum: -464963168`) | M1 | **Created & Verified** (`audit_logs` table + indexes; sanitized persistence behind `AuditEventPublisher` and scoped `GET /api/audit-events`) |
| `V16` | Catalogue lifecycle extensions | M1 | Planned (`GATE-07`, optional); slot reserved (not created) |
| `V17` | Inventory service ledger & idempotency | M1 | Planned (`GATE-08`, optional); slot reserved (not created) |
| `V18` | `V18__purchase_orders.sql` *(formerly M2 `V13`)* | M2 | **Integrated & Verified** (`checksum: 1908632940`) |
| `V19` | `V19__purchase_order_enhancements_and_grn.sql` *(formerly M2 `V14`)* | M2 | **Integrated & Verified** (`checksum: 1053357247`) |
| `V20` | `V20__customers_quotations_sales_orders.sql` *(formerly M2 `V15`)* | M2 | **Integrated & Verified** (`checksum: 1958808940`) |
| `V21` | `V21__performance_and_portal_records.sql` *(formerly M2 `V16`)* | M2 | **Integrated & Verified** (`checksum: 612232256`; associates `employees.user_id` -> `users(id)`) |

- Verified fresh install (`soledify_auth_test:3307`, `25` Flyway entries `V1`–`V15`, `V18`–`V21` + `6` repeatable seeds) and `V1`–`V11` -> `V12`–`V15`, `V18`–`V21` upgrade (`soledify_auth_upgrade_test:3307`, `25` entries) on isolated MySQL 8.4 schemas without touching main `3307/soledify`.

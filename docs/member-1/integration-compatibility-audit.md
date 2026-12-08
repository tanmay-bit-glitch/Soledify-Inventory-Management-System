# Member 1 — M1–M2–M3 Integration Compatibility Audit

**Date:** 2026-12-07  
**Branch Inspected:** `feature/core-inventory` (HEAD `72af625edc55c7afee3aec40f9c74601129f715c`, matching `origin/feature/warehouse-projects-ai`)  
**Type:** Strictly Read-Only Architecture, Migration, Security & Workflow Compatibility Audit  
**Scope Authority:** Checked-out repository code, Flyway migrations `V1`–`V12` & `R__sample_*`, local MySQL `127.0.0.1:3307` `soledify.flyway_schema_history`, `Soledify_Member_1_Primary_Development_Guide.docx`, `EDI-DOCS.docx`, and [role-permission-matrix-proposal.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/role-permission-matrix-proposal.md).

---

## Classification Legend

Every technical statement in this audit is classified as:
- **[Verified fact]** — Directly observed in repository files, Git references, or read-only `127.0.0.1:3307` database metadata during this session.
- **[Proposal]** — Recommended M1–M2–M3 integration architecture or reconciliation path grounded in verified facts.
- **[Unresolved / Assumption]** — Missing artifact (notably Member 2 code/branch), unclosed policy decision, or explicit cross-member coordination requirement. Never guessed as fact.

---

## 1. Executive Summary

- **[Verified fact — Historical Baseline Snapshot (2026-12-07) & Coordinated Sequence Update]:** Member 3's platform (`V1`–`V11`, `R__sample_*`) is at commit `72af625`. M2's branch (`V12__supplier_management.sql`, Flyway checksum `-742688077`, SHA-256 `6EFDFB2D43003156FD56F4E309D8914C1A375588E3A88EFF7E1987EBB0BC4B09`) is not present in this local branch, and under the agreed Flyway coordination M1 renamed its core identity migration byte-for-byte from pre-coordination `V12__core_identity_rbac.sql` to `V13__core_identity_rbac.sql` (`SHA-256: 7D297B8A90A5EEB558186DC9B75456F48291C2BCA6899961A9A9D7BC2AA46D97`) without modifying its SQL (`warehouses(id)` & `projects(id)` FKs preserved).
- **[Coordinated Sequence (V14–V17 Planned Only — Not Created)]:**
  1. `V12` (M2, existing baseline): `V12__supplier_management.sql` (`checksum: -742688077`, `SHA-256: 6EFDFB2D43003156FD56F4E309D8914C1A375588E3A88EFF7E1987EBB0BC4B09`).
  2. `V13` (M1, existing SQL renamed): `V13__core_identity_rbac.sql` (`SHA-256: 7D297B8A90A5EEB558186DC9B75456F48291C2BCA6899961A9A9D7BC2AA46D97`).
  3. `V14` (Coordinated, planned/not created): Track A RBAC permission seeds (including M2's exact supplier permission definitions & descriptions; role grants kept separate).
  4. `V15` (M1, planned/not created): Audit logs (`audit_logs`).
  5. `V16` (M1, planned/not created): Catalogue lifecycle extensions.
  6. `V17` (M1, planned/not created): Inventory service ledger.
  7. Extending `WarehouseSecurity.jwtDecoder` to validate local `soledify-auth` tokens (with Option A `tv` + `active` DB checks) alongside existing `soledify-development` / OIDC tokens, and backing stock mutations with `InventoryStockService` (`V3`).

---

## 2. Verified M1 Responsibilities

Per `Soledify_Member_1_Primary_Development_Guide.docx` (§1, §2, §3, §4, §6, §8, §9) **[Verified fact]**:
1. **Identity, Auth & DB-Backed RBAC:** Login/logout, user lifecycle (soft deactivation `active = FALSE`, no hard deletes), BCrypt password hashing, JWT issuance/validation, refresh-token persistence/rotation (`V12`), current-user endpoint, configurable DB roles/permissions, and `warehouse_ids` / `project_ids` scope assignments.
2. **Product & Material Master:** Authoritative catalog CRUD/search/pagination (`categories`, `products`, `product_variants`, `inventory_unit`, SKU uniqueness, technical profiles integration, soft deactivation).
3. **Inventory Core & Stock Service:** Single source of truth for warehouse/bin balances, availability math (`physical - unavailable - reserved`), immutable stock movement ledger, concurrency control, idempotency, and shared service methods for M2 receipts/issues and M3 transfers/reservations/dispatches.
4. **Shared Dashboard & Audit Foundation:** Common UI shell, KPI summaries (cost gated by policy), centralized append-only `audit_logs` service/API for all modules.

---

## 3. Verified M2 Responsibilities

- **Documented Scope (`Soledify_Member_1_Primary_Development_Guide.docx` §1, §6, §8, §9; `docs/member-3-handoff.md:62`):** **[Verified fact]** Member 2 owns **Suppliers, Procurement / Purchase Orders / Goods Receipt Notes (GRN), Customers, Sales Orders / Sales Dispatch, and Business Analytics / Scheduled Reports**. M2 calls M1 for product lookup, identity/RBAC, audit events, and GRN stock-in / sales stock-out mutations.
- **Repository Audit Finding (M2 Branch & Supplier Code Unavailable):** **[Verified fact]**
  - Local `git show-ref` lists only `refs/heads/feature/core-inventory` (`72af625`), `refs/heads/feature/warehouse-projects-ai` (`72af625`), and `refs/remotes/origin/feature/warehouse-projects-ai` (`72af625`).
  - Remote `git ls-remote origin` (`https://github.com/tanmay-bit-glitch/Soledify-Inventory-Management-System.git`) lists only `HEAD` and `refs/heads/feature/warehouse-projects-ai` (`72af625`).
  - Searching `backend/src`, `frontend/src`, and `docs` for `supplier` finds **zero M2 files**, **zero M2 migrations**, and **zero `supplier.read` / `supplier.manage` permission strings**. Only M3's `V11` `material_supplier_lead_times` table (`InsightsService.java`, `Insights.tsx`) and M3 handoff notes (`docs/integration-phase-10.md:35`, `docs/member-3-handoff.md:62`) exist.
- **[Unresolved / Assumption]:** Because no M2 branch is available locally or remotely, M2's actual supplier schema, entity/DAO/service/controller classes, frontend views, `supplier.read` / `supplier.manage` checks, and any supplier workspace-access flag **cannot be verified** and are **not guessed** in this audit.

---

## 4. Verified M3 Responsibilities

Directly verified in `backend/src/main/java/com/soledify/{warehouse,project}`, `frontend/src/{warehouse,transfers,projects}`, and `V1`–`V11` **[Verified fact]**:
1. **Warehouses & Locations (`V2`):** Warehouse CRUD (`POST/PUT /api/warehouses`, deactivate), hierarchical `ZONE -> RACK -> BIN` locations (`warehouse_locations`), `warehouse_activity`, and local stock/movement queries (`LocalWarehouseInventory`).
2. **Inter-Warehouse Stock Transfers (`V4`):** Full state machine (`DRAFT -> PENDING_APPROVAL -> APPROVED -> DISPATCHED -> IN_TRANSIT -> RECEIVED -> COMPLETED`, plus `REJECTED`/`CANCELLED`), `TransferInventory` (`LocalTransferInventory`), partial/damaged/missing receipt tracking with idempotency (`stock_transfer_receipts`).
3. **Solar Projects & BOM (`V5`, `V6`):** Project lifecycle (`PLANNING`..`COMPLETED`/`CANCELLED`), `manager_subject` scoping, customer placeholder (`DevelopmentProjectCustomers`), BOM management + CSV import (`project_bom`, `project_bom_revisions`), and `bom_material_profiles`.
4. **Reservations, Allocations & Project Dispatches (`V7`, `V8`):** Expiring stock reservations (`stock_reservations` + `ReservationExpiry` 5s sweep), material allocations (`material_allocations`), partial batch dispatches (`material_dispatches`, `material_dispatch_items`), and idempotency tables (`project_reservation_requests`, `project_material_requests`).
5. **Readiness, Technical Recommendations & Demand Forecasting (`V9`, `V10`, `V11`):** `project_material_coverage` view, `product_technical_profiles`, engineering substitution reviews (`product_recommendation_reviews`), `material_supplier_lead_times`, and 8-week `demand_forecasts` view.

---

## 5. Shared Database Ownership Matrix

| Tables / Views | Origin | Current Writer(s) | Target Authoritative Owner **[Proposal]** | Integration Notes |
| :--- | :---: | :--- | :--- | :--- |
| `users`, `roles`, `permissions`, `user_roles`, `role_permissions`, `user_warehouse_scopes`, `user_project_scopes`, `refresh_tokens` | `V13` *(renamed from pre-coordination `V12`)* | M1 | **Member 1** | FKs reference `warehouses(id)` (`V2`) and `projects(id)` (`V5`). Check combined `V1`–`V11` -> M2 `V12` -> M1 `V13` order after integration. |
| `categories`, `products`, `product_variants` | `V1`, `V2` | Unseeded by API (`R__*` seeds) | **Member 1** | `product_variants.id` is the universal SKU FK across M1/M2/M3. |
| `inventory` | `V1` | **Unused** | **Deprecated / Retained for `V1` compatibility** **[Proposal]** | Legacy single-quantity `INT` table without warehouse/bin grain; superseded by `warehouse_inventory_positions`. |
| `bom_material_profiles`, `product_technical_profiles` | `V6`, `V10` | Unseeded by API (`R__*` seeds) | **Shared M1/M3** (M1 master attributes; M3 compatibility/profiles) | Keyed by `product_variants(id)` (`V1`). |
| `warehouses`, `warehouse_locations`, `warehouse_activity` | `V2` | M3 (`WarehouseService`) | **Member 3** | M1/M2 read `warehouses(id)` and `BIN` `warehouse_locations(warehouse_id, id)`. Do not create a competing warehouse table. |
| `warehouse_inventory_positions`, `warehouse_stock_movements` | `V3` | M3 (`LocalTransferInventory`, `ProjectReservationInventory`) | **Member 1 (Shared Stock Service)** | M3 wrote `LocalWarehouseInventory` comment: *"Replace this read projection with Member 1's shared inventory service."* |
| `stock_transfers`, `stock_transfer_items`, `stock_transfer_events`, `stock_transfer_receipts`, `stock_transfer_receipt_items` | `V4` | M3 (`TransferService`) | **Member 3** | Calls M1 stock service for reserve/release/dispatch/receive once integrated. |
| `projects`, `project_activity`, `project_bom`, `project_bom_revisions`, `stock_reservations`, `project_reservation_events`, `project_reservation_requests`, `material_allocations`, `material_dispatches`, `material_dispatch_items`, `project_material_requests`, `project_material_coverage`, `product_recommendation_reviews` | `V5`–`V10` | M3 (`Project`, `Bom`, `Reservation`, `Dispatch`, `Readiness`, `Recommendation`) | **Member 3** | References `product_variants(id)`, `warehouses(id)`, `warehouse_inventory_positions(id)`, and M1 `users.subject`. |
| `material_supplier_lead_times`, `demand_forecasts` | `V11` | `R__sample_*` / M3 `InsightsService` | **Shared M3/M2** | `demand_forecasts` reads `warehouse_stock_movements` for `DISPATCH`, `PROJECT_DISPATCH`, `SALE`. |
| Future `audit_logs` (`audit_events`) | `V13+` | — | **Member 1** | Append-only centralized audit table. |
| Future M2 tables (`suppliers`, `purchase_orders`, `grns`, `customers`, `sales_orders`, etc.) | **TBD** | — | **Member 2** | Must FK to `product_variants(id)` and `warehouses(id)` and call M1 stock service. |

---

## 6. Migration Conflict Analysis & Reconciliation Proposal

### 6.1 Exact Observed Flyway State (`127.0.0.1:3307`, `soledify`) **[Verified fact]**
Querying `soledify.flyway_schema_history` on port `3307` (with `soledify_auth_test` and `soledify_auth_upgrade_test` also present on `3307`):

| `installed_rank` | `version` | `script` | `checksum` | `success` | Repo Presence (`feature/core-inventory`) |
| :---: | :---: | :--- | :---: | :---: | :--- |
| 1 | `1` | `V1__create_inventory_schema.sql` | `1518912749` | `1` | Tracked (`72af625`) |
| 2 | `2` | `V2__warehouse_management.sql` | `1105968963` | `1` | Tracked (`72af625`) |
| 3 | `3` | `V3__warehouse_inventory_projection.sql` | `1043693251` | `1` | Tracked (`72af625`) |
| 4 | `4` | `V4__stock_transfers.sql` | `-606316858` | `1` | Tracked (`72af625`) |
| 5 | `5` | `V5__project_management.sql` | `-141974728` | `1` | Tracked (`72af625`) |
| 6 | `6` | `V6__project_bom.sql` | `1648689376` | `1` | Tracked (`72af625`) |
| 7 | `7` | `V7__project_stock_reservations.sql` | `-2128422141` | `1` | Tracked (`72af625`) |
| 8 | `8` | `V8__project_allocation_and_dispatch.sql` | `390362372` | `1` | Tracked (`72af625`) |
| 9 | `9` | `V9__project_material_readiness.sql` | `803434575` | `1` | Tracked (`72af625`) |
| 10 | `10` | `V10__product_recommendations.sql` | `679220247` | `1` | Tracked (`72af625`) |
| 11 | `11` | `V11__demand_forecasts.sql` | `-964107769` | `1` | Tracked (`72af625`) |
| 12–16 | `NULL` | 5 × `db/dev/R__sample_*.sql` | *(5 repeatable hashes)* | `1` | Tracked (`72af625`), active under `dev` profile |
| *Coordinated M1 rename (not applied to `soledify`)* | `13` | `V13__core_identity_rbac.sql` *(was `V12__core_identity_rbac.sql`)* | *(SHA-256 `7D297B8A...46D97`)* | — | M1 migration moved to `V13` so M2 keeps `V12__supplier_management.sql` (`checksum: -742688077`); historical isolated `soledify_auth_test` runs used old `V12` slot |

### 6.2 Conflict Risks Identified
1. **Resolving the `V12` Version Collision Risk (**Coordinated Solution**):** Because M3 ends at `V11`, M2's supplier baseline claimed `V12__supplier_management.sql` (`checksum: -742688077`, `SHA-256: 6EFDFB2D43003156FD56F4E309D8914C1A375588E3A88EFF7E1987EBB0BC4B09`). M1 moved its core identity migration to `V13__core_identity_rbac.sql` (byte-for-byte identical SQL).
2. **History Immutability Rule:** Existing `flyway_schema_history` rows must **never** be rewritten or repaired (`flyway repair`) to accommodate renumbering, and historical isolated DBs carrying the old M1 `V12` entry must **not** be treated as proof of the new `V12 (M2) -> V13 (M1)` sequence.
3. **`dev` Repeatable Migrations Side-Effect:** `application-dev.properties` loads `classpath:db/dev`, causing all 5 `R__sample_*` scripts to run *after* all versioned migrations. Combined fresh-install and upgrade tests across M2 `V12` -> M1 `V13` -> planned `V14+` will run after migration integration.

### 6.3 Coordinated Migration Sequence (Reconciled Registry)
1. **Lock `V1`–`V11`, M2 `V12`, and M1 `V13` as immutable.**
2. **Agreed Sequence (`V14`–`V17` Planned Entries Only — Not Created Yet):**
   - `V12` (M2): `V12__supplier_management.sql` (`checksum: -742688077`, `SHA-256: 6EFDFB2D43003156FD56F4E309D8914C1A375588E3A88EFF7E1987EBB0BC4B09`, existing baseline preserved on M2 branch).
   - `V13` (M1): `V13__core_identity_rbac.sql` (existing SQL renamed from `V12__core_identity_rbac.sql`, contents unchanged; FKs depend on `V2.warehouses` and `V5.projects`).
   - `V14` (Coordinated, planned/not created): Track A RBAC permission seeds (including M2's exact supplier permission definitions & descriptions; role grants kept separate).
   - `V15` (M1, planned/not created): Audit logs (`audit_logs`).
   - `V16` (M1, planned/not created): Catalogue lifecycle extensions (`active`, `brand`).
   - `V17` (M1, planned/not created): Inventory service ledger (`stock_operation_requests`, movement columns).
3. **Verify Against Combined Fresh & Upgraded Schemas After Integration:** Combined fresh-install and upgrade verification across `V1`–`V11` -> M2 `V12` -> M1 `V13` will run on clean/upgraded MySQL 8.4 once M2's `V12` migration is merged alongside `V13`.

---

## 7. Security Compatibility Matrix

Inspected verbatim: `WarehouseSecurity.java:1-133`, `WorkspaceAccess.java:1-28`, `WarehouseScope.java:1-53`, `ProjectController.java:60-78`, `scripts/warehouse_token.py:1-70`, `V13__core_identity_rbac.sql` *(originally authored as `V12`)*, `authentication-rbac-design.md`, and `role-permission-matrix-proposal.md`.

### 7.1 JWT Claims Consumed by Existing Authorization Layer **[Verified fact]**
| Claim | Type / Validation (`WarehouseSecurity`, `WarehouseScope`, `ProjectController`) | Producer Today (`warehouse_token.py`) | M1 Compatibility (`authentication-rbac-design.md`) |
| :--- | :--- | :--- | :--- |
| `iss` | Validated by `JwtValidators.createDefaultWithIssuer(issuer)` (`"soledify-development"` in dev; `JWT_ISSUER` OIDC if set) | `"soledify-development"` | Must accept `AUTH_JWT_ISSUER=soledify-auth` alongside `"soledify-development"` / OIDC |
| `aud` | Must contain `"soledify-warehouse"` (`soledify.security.audience`) | `["soledify-warehouse"]` | M1 local tokens MUST include `"soledify-warehouse"` in `aud` |
| `sub` | Required non-blank, length `<= 160`; matched against `projects.manager_subject` (`utf8mb4_0900_as_cs`) | `"dev-warehouse-manager"` / `--subject` | Maps to immutable `users.subject` (`VARCHAR(160) COLLATE utf8mb4_0900_as_cs`) |
| `exp` | Required non-null (`JwtValidators` checks expiry) | `now + 3600` | M1 issues 15-minute access JWTs |
| `permissions` | Collection of Strings -> `SimpleGrantedAuthority` verbatim (`JwtAuthenticationConverter`) | Array of permission strings | Populated from `user_roles -> role_permissions -> permissions.code` |
| `warehouse_ids` | Collection of Integer/Long `> 0` -> `WarehouseScope.ids` | `--warehouse-id` list | Populated from `user_warehouse_scopes.warehouse_id` |
| `project_ids` | List of Integer/Long -> `ProjectController.Access.ids` | `--project-id` list | Populated from `user_project_scopes.project_id` |
| `tv` *(New M1)* | Not checked by M3 yet | Absent on dev tokens | Checked ONLY on `soledify-auth` tokens against `users.token_version` & `users.active` |

### 7.2 Permission & Authorization Compatibility Matrix

| Module | Permission / Control | Status Today **[Verified fact]** | Compatibility / Gap Analysis |
| :--- | :--- | :--- | :--- |
| **M3** | 16 M3 permissions (`warehouse.read/manage/all`, `transfer.create/approve/dispatch/receive`, `project.read/manage/all`, `bom.manage`, `reservation.create/release`, `dispatch.manage`, `recommendations.read/approve`) | Seeded verbatim in `V13` (`V13__core_identity_rbac.sql`); enforced in `WarehouseSecurity`, `WarehouseScope`, M3 controllers/services | Compatible with M1 RBAC; Batch 4C (`DEC-10`) & Batch 4D (`DEC-09`, `DEC-06`, `DEC-07`) security controls later closed at code level. |
| **M2** | `supplier.read`, `supplier.manage`, PO/GRN/Sales permissions | **Not present in M1 `V13`** | Exact M2 supplier permission definitions/descriptions to be included in planned **`V14`**; role grants remain separate. |
| **M1** | Proposed `users.read`, `users.manage`, `roles.manage`, `catalog.read`, `catalog.manage`, `inventory.read`, `inventory.receive`, `inventory.issue`, `inventory.adjust`, `audit.read`, `inventory.cost.read` | **Not seeded in `V13`** | M1 endpoints implemented against `.anyRequest().denyAll()`; Track A seeds moved to planned **`V14`** (not created yet). |

### 7.3 Security Incompatibilities to Resolve Before Coding
1. **Multi-Issuer `JwtDecoder` Requirement:** `WarehouseSecurity.jwtDecoder` currently picks only ONE decoder (`JWT_ISSUER` *or* `developmentKey` *or* fail). It must be refactored (compatibly) to route/dispatch by token `iss` (or composite validator) so `soledify-auth` local user tokens work **and** existing `soledify-development` (`scripts/warehouse_token.py`) tokens continue passing M3 integration tests.
2. **`WorkspaceAccess` (`GET /api/workspace`) Contract Extension:** Currently returns only 5 booleans (`warehouses, projects, canCreate, canManage, developmentData`). Extending it additively for M1 (`catalog, inventory, admin, audit`) and M2 (`suppliers, procurement, sales`) or pairing it with `/api/auth/me` must preserve existing fields so M3 React components and Playwright specs do not break.
3. **Frontend Sign-In (`main.tsx:87-121`):** Currently accepts only `"Access token"` -> `"Open workspace"` (`GET /api/workspace`). M1 username/password login must keep `"Access token"` / `"Open workspace"` accessible in dev/secondary mode (or update tests intentionally in coordination).

---

## 8. Shared Product & Inventory Contract Analysis

Inspected verbatim: `V1`, `V2`, `V3`, `V6`, `V10`, `V11`, `R__sample_warehouse_data.sql`, `LocalWarehouseInventory.java`, `LocalTransferInventory.java`, `ProjectReservationInventory.java`, `TransferService.java`, `ReservationService.java`, `DispatchService.java`, `BomController.java`.

1. **What Product ID M2 Should Reference (`products.id` vs `product_variants.id`):** **[Verified fact]**
   - All operational and inventory tables in the repo (`inventory`, `warehouse_inventory_positions`, `project_bom`, `bom_material_profiles`, `product_technical_profiles`, `product_recommendation_reviews`, `material_supplier_lead_times`) reference **`product_variants.id` (`variant_id`)**, NOT `products.id`.
   - **`product_variants.sku`** is `VARCHAR(64) NOT NULL UNIQUE`.
   - **[Proposal]:** M2 supplier item catalogs, purchase order lines, GRN lines, and sales order lines MUST store **`variant_id BIGINT` (`FK -> product_variants(id)`)** as the canonical SKU identifier (optionally alongside `sku` / `material` snapshot columns for immutable historical documents, matching `material_dispatch_items` in `V8`).
2. **How Variants Are Represented:** **[Verified fact]**
   - Stored in `product_variants` linked N:1 to `products` (`categories -> products -> product_variants`). Originally footwear-shaped (`size_system`, `shoe_size`, `colour`), made nullable in `V2:57-60`, and augmented 1:1 by optional `bom_material_profiles` (`V6`) and `product_technical_profiles` (`V10`, typed `family`, `manufacturer`, JSON `specifications`, `unit_price`, `currency`).
   - **[Unresolved / Gap]:** `products` and `product_variants` currently have **no `active`/`archived` boolean**, timestamps, or brand column (`products` has only `id, category_id, name, description`), which M1 Catalog (`§2.3`) requires adding via `V13+`.
3. **How Units Are Represented:** **[Verified fact]**
   - `product_variants.inventory_unit VARCHAR(20) NOT NULL DEFAULT 'each'` (`V2:61`). Examples in seed data: `'each'`, `'m'` (`R__sample_warehouse_data.sql:51`).
   - There is **no `units_of_measure` table**. Whole-unit validation is duplicated inline (`"each".equalsIgnoreCase(unit) && qty.stripTrailingZeros().scale() > 0`) in 4 places (`LocalTransferInventory:27`, `TransferService:187`, `ReservationService:290`, `DispatchService:227`).
   - **[Proposal]:** M1 should centralize a UoM reference/validator (`units_of_measure` or canonical UoM rules) while preserving `product_variants.inventory_unit` string compatibility for M3 queries.
4. **How Warehouse and Bin References Work:** **[Verified fact]**
   - `warehouses(id)` (`V2`) owns `warehouse_locations(id, warehouse_id, parent_id, code, name, kind)` with composite unique `(warehouse_id, id)` and `CHECK` enforcing `ZONE (parent NULL) -> RACK -> BIN (parent NOT NULL)`.
   - `warehouse_inventory_positions` (`V3`) enforces composite FK `(warehouse_id, location_id) -> warehouse_locations(warehouse_id, id)` and `UNIQUE (warehouse_id, location_id, variant_id)`. Both transfers and project reservations target **`position_id`** (`warehouse_inventory_positions.id`) or `(warehouse_id, location_id, variant_id)` with `'BIN'` validation (`TransferService:83-89`).
5. **Which Service Can Safely Accept Stock Receipts & Deductions:** **[Verified fact + Proposal]**
   - **Today:** **None exists for general M1/M2 stock receipts or sales deductions.** M3's `LocalWarehouseInventory.java:13` explicitly comments: `// Replace this read projection with Member 1's shared inventory service.` Currently M3 mutates balances inside `LocalTransferInventory` and `ProjectReservationInventory` using `warehouses ... FOR UPDATE` ascending locks and atomic SQL guards (`physical - unavailable - reserved >= :qty`).
   - **Target:** Member 1 must provide a shared `@Service` (e.g., `InventoryStockService`) using `JdbcClient` + `@Transactional` (`Propagation.MANDATORY` or `REQUIRED`), ascending warehouse/position lock order, and `BigDecimal` (`DECIMAL(16,3)`) quantities, which both M2 (GRN/Sales) and M3 (`TransferInventory`, `ProjectReservationInventory`) invoke instead of running raw SQL `UPDATE warehouse_inventory_positions` statements.
6. **Can `warehouse_stock_movements` Store a Source Type and Source Reference?** **[Verified fact]**
   - **Schema today (`V3:23-34`):** `position_id`, `movement_type VARCHAR(20)`, `quantity_delta DECIMAL(16,3) CHECK (quantity_delta <> 0)`, `reference VARCHAR(120)`, `actor VARCHAR(160)`, `occurred_at TIMESTAMP(6)`.
   - **Capability & Gap:** It does **not** currently have separate `source_type` and `source_reference` (or `idempotency_key`) columns — M3 packs prefixes into `reference` (`"TR-..."`, `"PD-..."`). Because `quantity_delta <> 0`, pure zero-delta events cannot be logged here.
   - **[Proposal]:** Add nullable/backfilled `source_type VARCHAR(30)`, `source_id VARCHAR(64)`, `reason_code VARCHAR(40)`, and `idempotency_key CHAR(36)` (or dedicated ledger columns/idempotency table) in a future M1 inventory migration (`V14+`) while preserving `movement_type` and `reference` so `LocalWarehouseInventory` and `V11.demand_forecasts` keep working untouched!
7. **Existing Transaction & Idempotency Protections:** **[Verified fact]**
   - Spring `@Transactional` / `TransactionTemplate` with `JdbcClient` on MySQL InnoDB (`V1`–`V11`), `warehouses ... FOR UPDATE` ascending locking in transfers/reservations/dispatches (`TransferService:288`, `ProjectReservationInventory:57`).
   - Workflow-specific idempotency tables exist **only** for M3 transfer receipts (`stock_transfer_receipts`), reservations (`project_reservation_requests`), and allocations/dispatches (`project_material_requests`) — keyed by `(parent_id, request_key)` + `actor` + SHA-256 `fingerprint`.
   - **Gap:** Transfer `create`/`approve`/`dispatch`, project CRUD, and general stock receipts/issues/adjustments have **no** shared idempotency table yet.

---

## 9. Procurement / GRN Integration Proposal **[Proposal]**

*(Exact M2 GRN schema/endpoints remain **[Unresolved / Assumption]** until M2 code is shared.)*

1. **M2 Responsibilities (Procurement Side):** Create/approve PO (`variant_id`, `ordered_qty`, expected `warehouse_id`, supplier reference), record physical GRN arrival + QC inspection (`accepted_qty`, `damaged_qty`, `rejected_qty`, target `warehouse_id` and `'BIN'` `location_id`), and validate PO over-receipt rules.
2. **M1 Integration Contract (`InventoryStockService.receiveStock`):**
   - Called inside the GRN confirmation `@Transactional` boundary (in-process modular monolith service call; idempotent via `(sourceType="GRN", sourceId, idempotencyKey)`).
   - Locks `warehouses` and `(warehouse_id, location_id, variant_id)` row (`FOR UPDATE`, inserting a `warehouse_inventory_positions` row if new to that bin, mirroring `LocalTransferInventory:59-65`).
   - Updates `physical = physical + accepted + damaged`, `unavailable = unavailable + damaged` (and decrements `incoming` only if PO confirmation previously incremented `incoming`), ensuring `available = physical - unavailable - reserved` increases **only by `accepted`**.
   - Appends immutable `warehouse_stock_movements` (`movement_type = 'RECEIPT'` for accepted stock, `'GRN_DAMAGED'` if damaged > 0) with actor derived from `SecurityContextHolder` (JWT `sub`), and emits an `audit_logs` event.
3. **M3 Forecasting Bonus:** Updating `warehouse_inventory_positions.available` immediately unblocks M3 BOM sourcing, reservations, and readiness views (`ProjectStock`, `ProjectReservationInventory`).

---

## 10. Sales / Dispatch Integration Proposal **[Proposal]**

*(Exact M2 Sales Order schema/endpoints remain **[Unresolved / Assumption]** until M2 code is shared.)*

Inspection of `V5`–`V8`, `ReservationService`, `DispatchService`, and `V11` reveals **two distinct outbound sales/fulfilment paths** that must NOT be conflated:

### Path A: Commercial / Direct Sales Orders (M2 -> M1 Inventory Core)
- **[Verified fact]** M3's `stock_reservations`, `material_allocations`, and `material_dispatches` (`V7`–`V8`) have `NOT NULL` foreign keys to `projects(id)` and `project_bom(id)`, so **M3's project dispatch tables cannot directly fulfil non-project commercial sales orders**.
- **[Proposal]:**
  1. M2 manages Sales Order headers/lines (`variant_id`, `quantity`, customer, requested warehouse) and customer authorization.
  2. At sales dispatch/issue confirmation (within M2 `@Transactional` boundary + `Idempotency-Key`), M2 calls M1 `InventoryStockService.issueForSale(...)`.
  3. M1 locks warehouse/position `FOR UPDATE`, verifies `physical - unavailable - reserved >= qty`, decrements `physical = physical - qty`, writes `warehouse_stock_movements` with **`movement_type = 'SALE'`** and negative `quantity_delta` (carrying `sourceType = 'SALES_ORDER'`, `sourceId`), and logs an audit event.
  4. **[Verified fact]** Writing `movement_type = 'SALE'` with `quantity_delta < 0` automatically feeds M3's `V11` `demand_forecasts` view (`WHERE m.movement_type IN ('DISPATCH','PROJECT_DISPATCH','SALE') AND m.quantity_delta < 0`), requiring **zero changes** to `V11` or `InsightsService`!

### Path B: Turnkey Solar Project Orders (M2 Customer/Order -> M3 Fulfilment -> M1 Stock Deduction)
- **[Verified fact]** `projects` (`V5`) already has `customer_ref VARCHAR(120)` and `customer_name VARCHAR(160)`, and `DevelopmentProjectCustomers.java:13` says: *"Replace with Member 2's customer directory when the shared API is available."*
- **[Proposal]:**
  1. Replace `DevelopmentProjectCustomers` with an M2 `CustomerDirectory` implementation so M3 links live M2 customers (`customer_ref`).
  2. When a sales order corresponds to a solar installation project, M3 executes its existing workflow: BOM -> `ReservationService` (`reserved += qty`, held until `expires_at`) -> `DispatchService.allocate` -> `DispatchService.dispatch`.
  3. Behind `ProjectReservationInventory.dispatch(...)`, refactor the direct `UPDATE warehouse_inventory_positions` SQL to invoke M1's `InventoryStockService.consumeReservedDispatch(...)` (`physical -= qty`, `reserved -= qty`, `movement_type = 'PROJECT_DISPATCH'`), guaranteeing atomic single-decrement stock deduction, rollback on item failure, and unified M1 movement/audit history.

---

## 11. Audit Ownership & Traceability

- **[Verified fact]** Today, audit history is fragmented across 5 module-local tables (`warehouse_activity` in `V2`, `stock_transfer_events` in `V4`, `project_activity` in `V5`, `project_bom_revisions` in `V6`, `project_reservation_events` in `V7`) plus `warehouse_stock_movements` (`V3`). M3's `WarehouseScope` / `ProjectController` actors are stored as `VARCHAR(160)` matching JWT `sub` (`users.subject` in `V12`).
- **[Proposal]** Member 1 owns a centralized append-only `audit_logs` table + `AuditEventPublisher` (`event_id`, `occurred_at`, `actor_subject`, `category`, `action`, `entity_type`, `entity_id`, `warehouse_id`, `project_id`, `outcome`, `correlation_id`, sanitized `metadata` JSON).
- M1 auth/RBAC/catalog/inventory mutations write directly to `audit_logs`; M2 procurement/sales and M3 transfers/projects/dispatches retain their domain history tables for domain UI timelines while emitting normalized events into `AuditEventPublisher` inside the same database transaction.
- Any `audit.read` endpoint remains blocked (`DEC-12`) until event-category separation (`AUTH_SECURITY` vs inventory/business events) and warehouse/project scope filtering are enforced server-side.

---

## 12. Risks & Unresolved Decisions

1. **[Unresolved — Blocker] Missing M2 Branch & Supplier Implementation:** M2 code (`suppliers`, `supplier.read`, `supplier.manage`, PO/GRN, sales orders, customers, supplier workspace flag) is completely absent from local and remote Git (`72af625`). Risk of `V12` migration numbering collision and unknown M2 API/security contracts until M2 pushes/shares its branch.
2. **[Unresolved — Security] `DEC-09` & `DEC-10` in M3:** `TransferService` lacks backend `approver != creator` enforcement; `LocalWarehouseInventory` exposes `inventoryValue` on `warehouse.read` and `warehouse.manage` GET endpoints; `WarehouseScope` & `ProjectController` couple creation to `warehouse.all` / `project.all` (`DEC-06`). (Detailed in [role-permission-matrix-proposal.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/role-permission-matrix-proposal.md).)
3. **[Unresolved — Schema] Legacy `V1.inventory` vs `V3.warehouse_inventory_positions`:** If M2 naively queries/updates `V1.inventory` instead of `warehouse_inventory_positions` / M1 `InventoryStockService`, M1/M2/M3 stock balances will split-brain.
4. **[Unresolved — Schema] `products.id` vs `product_variants.id`:** If M2 references `products.id` while M3 and `warehouse_inventory_positions` reference `product_variants.id`, joins and foreign keys will fail.
5. **[Unresolved — Policy] `DEC-01`, `DEC-02`, `DEC-03`, `DEC-04`, `DEC-05`, `DEC-07`, `DEC-08`, `DEC-11`, `DEC-12`:** Stock adjustment approval thresholds, `inventory.cost.read` eligibility, M2 `inventory.receive`/`issue` caller model, initial `catalog.manage`, Procurement/Sales `warehouse.read`, `dispatch.manage` ownership, `MANAGEMENT_VIEWER` `audit.read`/scopes, `INVENTORY_MANAGER` `warehouse.all`, and `audit.read` scoping.
6. **[Risk — `dev` Seed Coupling]:** Adding `NOT NULL` columns without defaults to `V1`–`V11` tables in `V13+` will break the 5 `db/dev/R__sample_*.sql` scripts.

---

## 13. Recommended Implementation Sequence

1. **Step 0 — Coordinated Flyway Registry (Applied):** Preserve M2's `V12__supplier_management.sql` (`checksum: -742688077`, `SHA-256: 6EFDFB2D43003156FD56F4E309D8914C1A375588E3A88EFF7E1987EBB0BC4B09`), rename M1 Core Identity/RBAC to `V13__core_identity_rbac.sql` (`SHA-256: 7D297B8A90A5EEB558186DC9B75456F48291C2BCA6899961A9A9D7BC2AA46D97`, unchanged SQL), and reserve `V14` (Track A + M2 exact supplier permission definitions), `V15` (audit logs), `V16` (catalogue lifecycle), and `V17` (inventory service ledger) as planned-only entries.
2. **Step 1 — Close M1 Policy & M3 Security Coordination (`DEC-01`–`DEC-12`):** Approve Track A `V13` permissions/mappings; coordinate M3 changes for `DEC-10` (backend cost redaction), `DEC-09` (backend transfer maker-checker), and `DEC-06` (`warehouse.create`/`project.create` split).
3. **Step 2 — M1 Phase 2 Auth & RBAC Runtime:** Implement `com.soledify.auth.*`, dual/multi-issuer `JwtDecoder` (`soledify-auth` with `tv`/`active` validation + preserved `soledify-development` / OIDC), `/api/auth/me`, user/role/scope admin APIs, login UI preserving dev token Playwright flow.
4. **Step 3 — M1 Catalog & Shared `InventoryStockService` (`V14+`):** Enhance `products`/`product_variants` cleanly (preserving `variant_id` & `inventory_unit`), implement transactional `InventoryStockService` over `warehouse_inventory_positions` + `warehouse_stock_movements` (with idempotency & `source_type`/`source_id`), and swap M3's `LocalWarehouseInventory`/`LocalTransferInventory`/`ProjectReservationInventory` adapters behind M1's service with full M3 regression verification.
5. **Step 4 — M2 Supplier, Procurement/GRN & Sales Integration:** Connect M2 `CustomerDirectory` into M3 `ProjectCustomers`, wire M2 GRN -> `InventoryStockService.receiveStock` and M2 Sales Dispatch -> `InventoryStockService.issueForSale` (`SALE` movements feeding `V11.demand_forecasts`), and map verified M2 permissions into `role_permissions`.
6. **Step 5 — Shared Audit (`audit_logs`) & Dashboard Summary:** Connect M1/M2/M3 audit publishers, enforce `audit.read` category/scope filters, and build dashboard summary endpoints.

---

## 14. Exact Files, Classes, Endpoints & Database Objects Inspected

- **Git & Database Metadata:** `git show-ref`, `git ls-remote origin`, `127.0.0.1:3307` (`soledify.flyway_schema_history`, `SHOW TABLES`, `SHOW DATABASES`), `.env` (key presence check only), `compose.yaml`, `application.properties`, `application-dev.properties`.
- **Migrations (`backend/src/main/resources/db/`):** `V1__create_inventory_schema.sql` through `V11__demand_forecasts.sql`, `V13__core_identity_rbac.sql` *(originally inspected under pre-coordination filename `V12__core_identity_rbac.sql`)*, plus `dev/R__sample_solar_projects.sql`, `R__sample_warehouse_data.sql`, `R__sample_z_project_bom.sql`, `R__sample_zz_technical_profiles.sql`, `R__sample_zzz_demand_history.sql`.
- **Backend Java (`com.soledify`):**
  - `SoledifyApplication.java`
  - `warehouse/WarehouseSecurity.java` (filter chain `/api/health`, `/api/forecasts`, `/api/insights/**`, `/api/workspace`, `/api/projects/**`, `/api/warehouses/**`, `/api/transfers/**`, `.anyRequest().denyAll()`, `jwtDecoder`, `requiredClaims`)
  - `warehouse/WorkspaceAccess.java` (`GET /api/workspace`)
  - `warehouse/WarehouseScope.java` (`warehouse.all`, `warehouse.manage`, `warehouse_ids`)
  - `warehouse/WarehouseController.java`, `warehouse/WarehouseService.java`, `warehouse/WarehouseModels.java`
  - `warehouse/WarehouseInventory.java`, `warehouse/LocalWarehouseInventory.java`
  - `warehouse/TransferInventory.java`, `warehouse/LocalTransferInventory.java`, `warehouse/TransferService.java`
  - `warehouse/ProjectReservationInventory.java`, `warehouse/ProjectStock.java`
  - `project/ProjectController.java`, `project/ProjectCustomers.java`, `project/BomController.java`, `project/ReservationController.java`, `project/ReservationService.java`, `project/ReservationExpiry.java`, `project/DispatchController.java`, `project/DispatchService.java`
- **Frontend & Scripts:** `frontend/src/main.tsx`, `scripts/warehouse_token.py`.
- **Docs:** `docs/architecture.md`, `docs/warehouse-phase-2.md`, `docs/integration-phase-10.md`, `docs/member-3-handoff.md`, `docs/member-1/authentication-rbac-design.md`, `docs/member-1/authentication-rbac-database.md`, `docs/member-1/role-permission-matrix-proposal.md`, `Soledify_Member_1_Primary_Development_Guide.docx`.

---

## 15. Verified Facts vs Proposals vs Assumptions Summary

- **Verified Facts:** All `V1`–`V12` SQL definitions; `soledify.flyway_schema_history` ranks `1`–`16` on port `3307`; absence of M2 branches/migrations/code locally and on `origin` (`72af625`); exact M3 security/JWT/scope/inventory/transfer/reservation/dispatch code paths and `V11.demand_forecasts` `'SALE'` expectation.
- **Proposals:** Sequential Flyway version reconciliation (`V12` M1 auth, `V13` M1 RBAC seed, `V14+` shared M1/M2 sequencing); dual-issuer `JwtDecoder`; `product_variants.id` as M2/M3 SKU FK; `InventoryStockService` replacing direct `warehouse_inventory_positions` SQL; Path A (direct M2->M1 `'SALE'`) vs Path B (M2 customer->M3 project dispatch); centralized `audit_logs`.
- **Assumptions / Unresolved Dependencies:** All internal details of M2's unseen branch (supplier schema, supplier UI/permissions, PO/GRN/SO entities and transaction boundaries), plus open decisions `DEC-01`–`DEC-12` in [role-permission-matrix-proposal.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/role-permission-matrix-proposal.md).

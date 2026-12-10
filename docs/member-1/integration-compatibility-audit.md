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
1. **Identity, Auth & DB-Backed RBAC:** Login/logout, user lifecycle (soft deactivation `active = FALSE`, no hard deletes), BCrypt password hashing, JWT issuance/validation, refresh-token persistence/rotation (`V13`), current-user endpoint, configurable DB roles/permissions, and `warehouse_ids` / `project_ids` scope assignments.
2. **Product & Material Master:** Authoritative catalog CRUD/search/pagination (`categories`, `products`, `product_variants`, `inventory_unit`, SKU uniqueness, technical profiles integration, soft deactivation).
3. **Inventory Core & Stock Service:** Single source of truth for warehouse/bin balances, availability math (`physical - unavailable - reserved`), immutable stock movement ledger, concurrency control, idempotency, and shared service methods for M2 receipts/issues and M3 transfers/reservations/dispatches.
4. **Shared Dashboard & Audit Foundation:** Common UI shell, KPI summaries (cost gated by policy), centralized append-only `audit_logs` service/API for all modules.

---

## 3. Verified M2 Implementation (`origin/feature/member2-procurement-sales`, `22463cf`)

- **Repository Audit Update (2026-12-09 — `[Verified fact]`):**
  - Fetched `origin/feature/member2-procurement-sales` (`22463cfc1f243e152ebdf9af16ea853fea33af4f`, common ancestor `72af625edc55c7afee3aec40f9c74601129f715c`). M1 stays on `feature/core-inventory` (`d545b65`, uncommitted M1 work untouched).
  - **Implemented M2 Modules Verified in Code:**
    - `com.soledify.supplier` (`SupplierController`, `SupplierService`, `SupplierModels`, `V12__supplier_management.sql`) + `frontend/src/supplier/Suppliers.tsx`.
    - `com.soledify.purchase` (`PurchaseOrderController`, `PurchaseOrderService`, `PurchaseOrderModels`, `PurchaseOrderRulesTest`, `V13__purchase_orders.sql` + `V14` alters) + `frontend/src/purchase-orders/PurchaseOrders.tsx`.
    - `com.soledify.grn` (`GrnController`, `GrnService`, `GrnModels`, `V14__purchase_order_enhancements_and_grn.sql`) + `frontend/src/grn/GoodsReceipts.tsx`.
    - `com.soledify.customer`, `com.soledify.sales`, `com.soledify.analytics`, `com.soledify.portal`, `com.soledify.export`, `com.soledify.shared` (`Authz`, `Member2Validation`), `ProjectCustomers.java` (`customers` table query + `DataAccessException` fallback), `V15`, `V16` (`employees`, `portal_interactions`), `R__sample_member2_data.sql`, and M2 frontend/test suites.
- **Identified Integration Conflicts & Missing Contracts (`[Identified Issue — Requires Coordination]`):**
  1. **Flyway `V13`–`V16` Version Collision:** While M2's `V12__supplier_management.sql` (`742` bytes LF / `762` bytes CRLF, CRLF SHA-256 `6EFDFB2D43003156FD56F4E309D8914C1A375588E3A88EFF7E1987EBB0BC4B09`, Flyway CRC32 `-742688077`) matches the agreed baseline, M2's branch also defines `V13__purchase_orders.sql` (with UTF-8 BOM), `V14__purchase_order_enhancements_and_grn.sql`, `V15__customers_quotations_sales_orders.sql`, and `V16__performance_and_portal_records.sql`, directly colliding with M1's `V13__core_identity_rbac.sql` and planned M1 `V14`–`V16`.
  2. **Direct Stock Balance Mutations & Movement/Lock/Idempotency Divergences:**
     - `GrnService.post()` mutates `warehouse_inventory_positions` directly (`ON DUPLICATE KEY UPDATE physical, unavailable, unit_cost`) and inserts `'RECEIPT'` and `'RECEIPT_DAMAGED'` (whereas M1 `InventoryModels.MovementType` uses `'GRN_DAMAGED'`) without `InventoryStockService` or `warehouses`/`positions` `FOR UPDATE` locking in `post()`.
     - `SalesOrderService.confirm()`/`.ship()`/`.cancel()` mutate `warehouse_inventory_positions` directly (incrementing/decrementing `outgoing` alongside `reserved`, and locking positions in `(physical - unavailable - reserved) DESC, id ASC` order instead of M1's ascending `id` lock order) and insert `'SALE'` directly into `warehouse_stock_movements`.
     - Zero `Idempotency-Key` replay guards or `AuditEventPublisher` events exist in `GrnService`, `PurchaseOrderService`, or `SalesOrderService`.
  3. **Shared-File Conflicts (`72af625` Divergence):** Both M1 and M2 modified `WarehouseSecurity.java` (M2 lacks M1 multi-issuer `JwtDecoder`, `/api/auth/**`, `/api/users/**`, `/api/roles/**`, `/api/catalog/**`, `/api/inventory/**`, `warehouse.create`, `project.create`), `WorkspaceAccess.java` (incompatible `Session` record shapes; M2 uses `warehouse.all` for `canCreate`), `frontend/src/main.tsx`, `frontend/src/styles.css`, and `scripts/warehouse_token.py`.
  4. **RBAC / Scope / Cost Redaction / Identity Gaps:**
     - M2 uses `17` new permissions (`supplier.read`, `supplier.manage`, `purchase_order.read`, `purchase_order.manage`, `purchase_order.approve`, `grn.*`, `customer.*`, `quotation.*`, `sales_order.*`, `analytics.*`, `portal.*`), none seeded in M1 `V13`.
     - `PurchaseOrderService.approve()` checks `!actor.equals(current.createdBy())` (`403`) without `.strip()`, does not check `submittedBy`, and has no `REJECT` state/endpoint; `SupplierController` lacks method-level `Authz` checks (HTTP filter only).
     - `AnalyticsService` (`overview`, `agingReport` — incl. `warehouse.read`/`warehouse.manage` access on `/api/reports/stock-aging`), `GrnService`, `SalesOrderService`, and `PurchaseOrderService` expose `unit_cost`/`inventoryValue` without `inventory.cost.read` gating and query across all warehouses without `WarehouseScope` (`warehouse_ids`).
     - `PortalService` allows unfiltered partner selection when `supplier_id`/`customer_id` JWT claims are null; `V16.employees` duplicates user directory fields (`subject`, `full_name`, `email`, `active`) alongside M1 `V13.users`.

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
| Planned `audit_logs` (`V15__audit_logs.sql`) | Planned `V15` *(not created)* | — | **Member 1** | Append-only centralized audit table, subject to approval & coordination gates (`GATE-03`, `DEC-12`). |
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

- **Verified Facts:** All `V1`–`V11` & M1 `V13` SQL definitions; M2 branch `origin/feature/member2-procurement-sales` (`22463cf`, branched from `72af625`, reported 100% complete by M2) verified with `V12`–`V16` + `R__sample_member2_data.sql` (`V12` CRLF SHA-256 `6EFDFB2D43003156FD56F4E309D8914C1A375588E3A88EFF7E1987EBB0BC4B09` / Flyway CRC32 `-742688077` matches agreed baseline; LF Git blob SHA-256 `A26ED928FEE4DFBC8370C58B4F36F35C0407DD2EC0E042C93679C8B50B1BD8F2`), exact `17` M2 permissions across all M2 controllers, `PurchaseOrderService.approve()` creator self-approval block (no `submittedBy`, no `REJECT` endpoint), M2 direct `warehouse_inventory_positions`/`warehouse_stock_movements` SQL in `GrnService.post()` & `SalesOrderService`, and shared-file divergences on `WarehouseSecurity`, `WorkspaceAccess`, `main.tsx`, `warehouse_token.py`, `ProjectCustomers`, and `pom.xml`; M1 Phases 1–4D verified (`InventoryStockService` 9-method Java contract, `UnitRules`, M3 `LocalTransferInventory`/`ProjectReservationInventory` adapters, Batch 4C `DEC-10` cost redaction, Batch 4D `DEC-09`/`DEC-06`/`DEC-07` enforcement).
- **Proposals:** Reconcile `V13`–`V16` collision by preserving M2 `V12` & M1 `V13`, placing mandatory coordinated RBAC seed at `V14`, planned M1 additions (`V15` audit logs, `V16` catalogue lifecycle, `V17` stock ledger/idempotency — justified per module readiness), and M2 tables at `V18`–`V21`; merge `WarehouseSecurity`, `WorkspaceAccess`, `main.tsx`, `warehouse_token.py`, `ProjectCustomers`, and `pom.xml`; cut over `GrnService.post()` (`'GRN_DAMAGED'` alignment vs `'RECEIPT_DAMAGED'`) and `SalesOrderService` (`reserveStock` / `consumeReservedStock` / ascending `positionId` locking) onto M1 `InventoryStockService`; add `WarehouseScope` (`warehouse_ids`), `DEC-10` cost redaction on M2 `AnalyticsService`/`StockReportService`, `AuditEventPublisher`, `SupplierController` method guards, and strict portal `supplier_id`/`customer_id` claim isolation.
- **Decisions Awaiting Approval:** Final `V14`–`V21` migration slots (`V16`/`V17` inclusion vs deferral), M2 role-permission grants in `V14` + `DEC-01`/`DEC-02`/`DEC-03`/`DEC-05`/`DEC-08`/`DEC-11`/`DEC-12`, `GrnService` `'GRN_DAMAGED'` vs `'RECEIPT_DAMAGED'` and `unit_cost` overwrite rule, `SalesOrderService` `outgoing` column semantics, `employees` (`V16`/`V21`) vs `users` (`V13`) identity unification, and portal non-claim access policy (`null` `supplier_id`/`customer_id`).

---

## 16. Consolidated M1–M2–M3 Integration Contract Audit (2026-12-10)

Audit performed strictly read-only across M1 `feature/core-inventory` (`d545b65` + `42` modified tracked / `23` untracked local files), M2 `origin/feature/member2-procurement-sales` (`22463cf`), and M3 baseline (`72af625` + Batch 4A–4D integration).

### 16.1 M1 Implementation Completion Inventory **[Verified fact]**

| Component | Package / Files | Status Today | Integration / Migration Gate |
| :--- | :--- | :--- | :--- |
| Auth, JWT, Refresh Rotation, Bootstrap | `com.soledify.auth.*` (`AuthController`, `AuthService`, `AuthRepository`, `JwtTokenService`, `LocalTokenValidator`, `InitialAdminBootstrap`), `frontend/src/auth/*` | Implemented & tested (`AuthAndRbacTest`, `test_auth_rbac_api.py`, `auth.spec.ts` `3` passed + `2` grant-gated skipped) | Requires merged `WarehouseSecurity` when integrating M2; DB auth bootstrap works against `V13` |
| User, Role, Scope & Permission Admin | `UserController`, `RoleController`, `PermissionController`, `RbacAdminService`, `frontend/src/admin/*` | Implemented & tested against explicit/test grants | **`GATE-01` (`V14`):** `V13.role_permissions` has `0` rows and only `16` M3 perms seeded; `9` active M1/Batch-4D perms + `17` M2 perms need `V14` |
| Product & Material Catalogue | `com.soledify.catalog.*` (`UnitRules`, `CatalogController`, `CatalogService`, `CatalogRepository`), `frontend/src/catalog/*` | Core CRUD, SKU uniqueness, `UnitRules`, BOM/Tech profiles, `inventory.cost.read` redaction complete (`CatalogTest`, `test_catalog_api.py`, `catalog.spec.ts`) | `/activate`, `/deactivate`, `?active=false` honestly return `501` until optional **`V16` (`GATE-07`)** |
| Core Inventory & `InventoryStockService` | `com.soledify.inventory.*` (`InventoryStockService`, `InventoryModels`, `InventoryService`, `InventoryRepository`, `InventoryController`), `frontend/src/inventory/*` | `9`-method shared transactional service + `8` read endpoints + read-only `/inventory` UI complete (`InventoryServiceTest`, `InventoryMySqlIntegrationTest`) | `adjustStock` unexposed pending `DEC-01`; `receive`/`issue` routes unexposed pending M2; durable DB `request_key` idempotency waits on **`V17` (`GATE-08`)** |
| M3 Integration (Batches 4A–4D) | `LocalTransferInventory`, `ProjectReservationInventory`, `TransferService`, `WarehouseScope`, `LocalWarehouseInventory`, `WarehouseController`, `InventoryCsv`, `ProjectController`, `Overview.tsx`, `WarehouseForm.tsx`, `Projects.tsx` | All stock mutations routed via `InventoryStockService`; Batch 4C `DEC-10` cost redaction & Batch 4D `DEC-09` maker-checker + `DEC-06` creation split complete | `V14` needed to seed `warehouse.create`, `project.create`, `inventory.cost.read` & approved Batch 4D grants (`DEC-07`); combined `V12+V13+V14` IT pending |
| Audit Event Abstraction | `com.soledify.audit.*` (`SecurityAuditEvent`, `AuditEventPublisher`, `SpringSecurityAuditPublisher`) | In-process `ApplicationEventPublisher` + sanitized SLF4J `AUDIT` logs working | Persistent `audit_logs` table waits on **`V15` (`GATE-03`)**; `GET /api/audit-events` & UI not implemented (`DEC-12`) |
| Shared Dashboard Shell & KPI API | `GET /api/dashboard/summary`, unified multi-module overview shell | **Not implemented** *(existing dashboard lives inside M3 `Overview.tsx` + `/api/inventory/summary`)* | Phase 5A (`Int-2`) |

### 16.2 Exact Authoritative `InventoryStockService` Contract **[Verified fact]**

All mutating operations execute inside caller JDBC transactions (`@Transactional`, `Propagation.REQUIRED` — rolling back atomically with M2/M3 SQL on exception):

1. `StockMutationResult receiveStock(ReceiptCommand(long warehouseId, long locationId, long variantId, BigDecimal acceptedQuantity, BigDecimal damagedQuantity, MovementType acceptedMovementType, BigDecimal unitCost, BigDecimal reorderLevel, String reference, String actor))`
   - Validates active warehouse (`FOR UPDATE` ascending `warehouseId`), `kind = 'BIN'` location in warehouse, variant existence & `UnitRules` decimal scale, `acceptedMovementType` in `{RECEIPT, TRANSFER_IN}` (defaults `RECEIPT`), `accepted + damaged > 0`.
   - Upserts position if missing (`ensurePositionExists` uses `ON DUPLICATE KEY UPDATE id = id` — does **not** overwrite existing `unit_cost`), locks position `FOR UPDATE`, adds `accepted + damaged` to `physical` and `damaged` to `unavailable`.
   - Inserts movements: `'RECEIPT'` (or `'TRANSFER_IN'`) `+accepted` and **`'GRN_DAMAGED'`** `+damaged`, publishes `STOCK_RECEIVED`.
2. `StockMutationResult issueStock(IssueCommand(long warehouseId, long locationId, long variantId, BigDecimal quantity, MovementType movementType, String reference, String actor))`
   - Requires `movementType` in `{SALE, DISPATCH}`, `quantity > 0` (`UnitRules`), active warehouse lock, `'BIN'` check, conditional deduct `physical = physical - qty` where `physical - unavailable - reserved >= qty` (`409 Conflict` if insufficient), writes `-qty` movement (`SALE` or `DISPATCH`, feeding `V11.demand_forecasts`), publishes `STOCK_ISSUED`.
3. `StockMutationResult adjustStock(AdjustCommand(long warehouseId, long locationId, long variantId, BigDecimal quantityDelta, boolean unavailableAdjustment, String reference, String actor))` *(service-only until `DEC-01`)* -> inserts `'ADJUSTMENT_IN'` / `'ADJUSTMENT_OUT'`.
4. `InventoryPositionView reserveStock(ReserveCommand(long positionId, BigDecimal delta, String actor))`
   - Positive `delta` locks warehouse with `requireActive = true`; negative `delta` (release/cancel/expire) permits inactive warehouses (`requireActive = false`). Updates `reserved = reserved + delta` within `[0, physical - unavailable]` (**does not modify `outgoing`**).
5. `StockMutationResult consumeReservedStock(ConsumeReservedCommand(long positionId, BigDecimal quantity, MovementType movementType, String reference, String actor))`
   - Requires outbound `movementType` (`!isDefaultPositive()`, defaults `PROJECT_DISPATCH`, accepts `SALE`/`DISPATCH`), active warehouse, deducts `physical -= qty` & `reserved -= qty` (**does not decrement `outgoing`**), inserts `-qty` movement.
6. `InventoryPositionView reserveForTransfer(TransferReserveCommand(long positionId, BigDecimal delta, String actor))` -> updates `reserved` AND `outgoing` symmetrically.
7. `StockMutationResult dispatchTransfer(TransferDispatchCommand(long sourcePositionId, long destinationWarehouseId, long destinationLocationId, BigDecimal quantity, String reference, String actor))` -> deducts `physical`, `reserved`, `outgoing`, upserts dest `incoming`, inserts `'TRANSFER_OUT'`.
8. `StockMutationResult receiveTransfer(TransferReceiveCommand(long sourcePositionId, long destinationWarehouseId, long destinationLocationId, BigDecimal receivedQuantity, BigDecimal damagedQuantity, BigDecimal missingQuantity, String reference, String actor))` -> decrements dest `incoming`, adds `received + damaged` to `physical` and `damaged` to `unavailable`, inserts `'TRANSFER_IN'` & `'TRANSFER_DAMAGED'`.
9. `void validateAvailableForTransfer(long sourceWarehouseId, long positionId, BigDecimal quantity)` -> locks active warehouse & position `FOR UPDATE` and validates `available >= quantity`.
- **Enum `InventoryModels.MovementType`:** `RECEIPT`, `GRN_DAMAGED`, `DISPATCH`, `PROJECT_DISPATCH`, `SALE`, `TRANSFER_OUT`, `TRANSFER_IN`, `TRANSFER_DAMAGED`, `ADJUSTMENT_IN`, `ADJUSTMENT_OUT`, `REVERSAL`.
- **Idempotency Limitation:** `V3.warehouse_stock_movements` has no `request_key` column today; M1 relies on caller DB locks/state transitions (`DRAFT -> POSTED`, `project_material_requests`, `stock_transfer_receipts`) until planned `V17` adds `stock_operation_requests`.

### 16.3 Exact 17 M2 Permissions & Security/Scope Gaps **[Verified fact]**

Verified across M2 `WarehouseSecurity`, `WorkspaceAccess`, `Authz`, and M2 controllers (`22463cf`):
- **17 M2 Permission Codes (all `0` seeded in M1 `V13`, no descriptions stored in M2 SQL):** `supplier.read`, `supplier.manage`, `purchase_order.read`, `purchase_order.manage`, `purchase_order.approve`, `grn.read`, `grn.manage`, `customer.read`, `customer.manage`, `quotation.read`, `quotation.manage`, `sales_order.read`, `sales_order.manage`, `analytics.read`, `analytics.manage`, `portal.supplier`, `portal.customer`.
- **Controller/Endpoint Matrix Gaps:**
  - `SupplierController` (`com.soledify.supplier`): **no `Authz` checks inside controller** (relies strictly on `WarehouseSecurity` HTTP matchers).
  - `StockReportController` & `AnalyticsController`: `/api/reports/stock-aging/**` and `/api/analytics/warehouses` allow `warehouse.read`/`warehouse.manage` alongside `analytics.*`; **`AnalyticsService.overview()` and `StockReportService.agingReport()` (plus PDF/Excel exports) query `SUM(physical * unit_cost)` and `unit_cost` without checking `inventory.cost.read` or filtering `WarehouseScope` (`warehouse_ids`)!**
  - `PurchaseOrderController`/`GrnController`/`QuotationController`/`SalesOrderController` warehouse selectors and queries list all active warehouses without `WarehouseScope` (`warehouse_ids`).
  - `PortalService.supplierDashboard` & `customerDashboard`: when `supplier_id` / `customer_id` JWT claims are `null` (default if user token lacks partner claim), callers holding `portal.supplier` / `portal.customer` receive full partner dropdowns and can specify `?supplierId=` / `?customerId=` or fall back to the first active partner row.
  - `PurchaseOrderService.approve()`: locks header `FOR UPDATE` and checks `actor.equals(current.createdBy())` (`403`), but does not `.strip()` actor/creator, ignores `submittedBy`, and exposes no PO `REJECT` endpoint.

### 16.4 Recommended Final Migration Sequence (`V12`–`V21`) **[Proposal]**

| Version | Script | Owner | Necessity Classification | Justification / Key Constraints |
| :--- | :--- | :---: | :--- | :--- |
| `V12` | `V12__supplier_management.sql` | M2 | **Existing Immutable** | Keep exact CRLF SHA-256 `6EFDFB2D...` / CRC32 `-742688077`. |
| `V13` | `V13__core_identity_rbac.sql` | M1 | **Existing Immutable** | Keep exact SHA-256 `7D297B8A...` (FKs on `warehouses`, `projects`). |
| `V14` | `V14__rbac_permissions_seed.sql` | Shared | **Mandatory Blocker** | Seeds unseeded M1/Batch-4D perms + all `17` M2 perms + approved `SUPER_ADMIN` & operational `role_permissions` grants (preserving `DEC-01`/`DEC-02`/`DEC-12` & M2 grant approval). |
| `V15` | `V15__audit_logs.sql` | M1 | **Required for Phase 5A Audit Persistence** | Needed to persist `AuditEventPublisher` events cleanly; optional for initial runtime boot if SLF4J audit log suffices temporarily, required before `GET /api/audit-events`. |
| `V16` | `V16__catalog_lifecycle.sql` | M1 | **Required Only for Soft-Deactivation UI** | Unblocks `/activate`, `/deactivate`, `?active=false` (currently clean `501`); not blocking M1+M2+M3 runtime merge. |
| `V17` | `V17__inventory_service_ledger.sql` | M1 | **Required Only for Durable HTTP `Idempotency-Key` & Ledger Extras** | `InventoryStockService` runs cleanly on `V3` today; needed only for `stock_operation_requests` replay & `before/after_physical`/`source_type` columns. |
| `V18` | `V18__purchase_orders.sql` *(was M2 `V13`)* | M2 | **Mandatory for M2** | Renumbered cleanly after M1 `V13`–`V17` (remove UTF-8 BOM if standardizing, SQL unchanged). |
| `V19` | `V19__purchase_order_enhancements_and_grn.sql` *(was M2 `V14`)* | M2 | **Mandatory for M2** | Adds PO/GRN FKs to `warehouses`, `warehouse_locations`, `product_variants`. |
| `V20` | `V20__customers_quotations_sales_orders.sql` *(was M2 `V15`)* | M2 | **Mandatory for M2** | Enables live `customers` (`ProjectCustomers`), quotes, SOs, `sales_order_allocations` -> `warehouse_inventory_positions`. |
| `V21` | `V21__performance_and_portal_records.sql` *(was M2 `V16`)* | M2 | **Mandatory for M2 Analytics/Portals** | Introduces `employees` (requires `DEC` reconciliation with `V13.users`) & `portal_interactions`. |

---

## 17. Batch 1 — Shared Foundation Integration Executed (2026-12-10)

Batch 1 integrated M2 (`22463cf`) and M1/M3 (`feature/core-inventory`) into one unified compiling, migrating, and regression-tested foundation without altering `V1`–`V11`, M2 `V12__supplier_management.sql`, or M1 `V13__core_identity_rbac.sql`, and without touching main `3307/soledify` or port `3306`.

### 17.1 Implemented Schema & Seed Reconciliation
- **Preserved Immutable Baseline:** `V12__supplier_management.sql` (`SHA-256: 6EFDFB2D43003156FD56F4E309D8914C1A375588E3A88EFF7E1987EBB0BC4B09`, Flyway checksum `-742688077`) and `V13__core_identity_rbac.sql` (`SHA-256: 7D297B8A90A5EEB558186DC9B75456F48291C2BCA6899961A9A9D7BC2AA46D97`, Flyway checksum `-1290946277`).
- **Created `V14__rbac_permissions_seed.sql` (`checksum: 916237036`):** Inserted the `9` unseeded M1/Batch-4D permissions (`users.read`, `users.manage`, `roles.manage`, `catalog.read`, `catalog.manage`, `inventory.read`, `inventory.cost.read`, `warehouse.create`, `project.create`) + all `17` M2 permissions (`supplier.*`, `purchase_order.*`, `grn.*`, `customer.*`, `quotation.*`, `sales_order.*`, `analytics.*`, `portal.*`) = **`42` total permissions** across `V13 + V14`. Seeded `role_permissions`: `SUPER_ADMIN` (`42`), `PROJECT_MANAGER` (`11`), `WAREHOUSE_MANAGER` (`10`), `MANAGEMENT_VIEWER` (`5`), `INVENTORY_MANAGER` (`3`), `PROCUREMENT_MANAGER` (`2` M1 reads only), `SALES_EXECUTIVE` (`2` M1 reads only). Left `inventory.adjust`, `inventory.receive`, `inventory.issue`, `audit.read`, and operational M2 role grants unassigned.
- **Imported M2 Migrations & Dev Seed (`V18`–`V21` + `R__sample_zzzz_member2_data.sql`):** Renumbered M2 `V13`–`V16` -> `V18__purchase_orders.sql` (BOM stripped), `V19__purchase_order_enhancements_and_grn.sql`, `V20__customers_quotations_sales_orders.sql`, `V21__performance_and_portal_records.sql` (added nullable `user_id` FK -> `users(id)` alongside `employees.subject`), and renamed `R__sample_member2_data.sql` -> `R__sample_zzzz_member2_data.sql` so Flyway executes it after `R__sample_warehouse_data.sql`. Optional M1 slots `V15`–`V17` remain intentionally open.

### 17.2 Security, Workspace, Identity & Module Integration
- **Shared Backend Files Reconciled:** Merged `WarehouseSecurity.java` (M1 multi-issuer `JwtDecoder` + `LocalTokenValidator` + M1/M3/Batch-4D routes + M2 routes), `WorkspaceAccess.java` (M1 + M2 session capabilities; `canCreate = warehouse.create`, non-dev portals gated on claim), `ProjectCustomers.java` (`customers` directory query with `dev` fallback), `pom.xml` (`openpdf:2.0.3`, `poi-ooxml:5.3.0`), `SupplierController.java` (method-level `Authz` checks added), `PortalService.java` / `SupplierPortalController.java` / `CustomerPortalController.java` (fail-closed `403` when `supplier_id`/`customer_id` claim absent in non-dev or without preview permission), and `PerformanceService.java` / `SalesOrderService.java` (`LEFT JOIN users u ON u.id = e.user_id` linking active state/profile).
- **Imported M2 Modules & Shared Frontend Files:** Integrated all `com.soledify.{supplier,purchase,grn,customer,sales,analytics,portal,export,shared}` backend sources + 4 M2 JUnit suites + 12 M2 React modules + `member2.spec.ts` + `scripts/test_member2_api.py`, reconciled `frontend/src/main.tsx`, `frontend/src/warehouse/api.ts`, `frontend/src/styles.css`, `playwright.config.ts`, `vite.config.js`, and `scripts/warehouse_token.py`.

### 17.3 Batch 1 Verification Results & Remaining Batch 2 Scope
- **Verified:** Isolated fresh (`soledify_auth_test:3307`) & upgrade (`V1`–`V11` -> `V12`–`V21` on `soledify_auth_upgrade_test:3307`) Flyway migrations passed (`24` applied entries, `success=1`); Maven unit suite `59` total (**`51` passed, `0` failed, `8` ITs skipped**); real MySQL Java IT (`SOLEDIFY_MYSQL_IT=true`) **`8/8` passed** (`InventoryMySqlIntegrationTest` `3/3`, `Phase4M3MySqlIntegrationTest` `5/5`); all `14` Python API suites (`test_member2_api.py` + `13` M1/M3 suites) **`42` passed, `0` failed, `1` skipped** (Windows Unix-socket test); Playwright E2E across all `14` specs (`auth`, `catalog`, `inventory`, `member2`, M3) **`20/20` passed**.
- **Completed subsequently in Batch 2:** Cut over `GrnService.post()` & `SalesOrderService` onto `InventoryStockService`, enforced `WarehouseScope` & `DEC-10` cost redaction across M2, added `V15__persistent_audit_logs.sql` + `GET /api/audit-events`, and implemented Unified Dashboard (`/api/dashboard/summary` & `/dashboard`); see §18 below.

---

## 18. Batch 2 — Inventory Authority & Business Workflow Integration Executed (2026-12-10)

Batch 2 eliminated every remaining direct inventory balance/movement SQL mutation outside M1 (`InventoryRepository`), unified `WarehouseScope` and `DEC-10` cost redaction across M2, delivered V15 persistent audit logging + `/api/audit-events`, and shipped the Unified Operations Dashboard without touching `V1`–`V14`, `V18`–`V21`, `3307/soledify`, or port `3306`.

### 18.1 Implemented Cross-Module Changes & Test Evidence
- **GRN Authoritative Receipt (`GrnService`, `GrnController`):** Replaced direct `INSERT/UPDATE` SQL on `warehouse_inventory_positions` and `warehouse_stock_movements` (eliminating invalid `'RECEIPT_DAMAGED'`) in `GrnService.post()` with deterministic variant-ordered `InventoryStockService.receiveStock(new ReceiptCommand(..., MovementType.RECEIPT, ...))`, writing `'RECEIPT'` and `'GRN_DAMAGED'`, initializing `unit_cost` only on new positions via `ensurePositionExists`, preserving existing `unit_cost`, locking `warehouses` `FOR UPDATE`, and rolling back PO/GRN state atomically on error.
- **Sales Order Authoritative Reservation & Shipment (`SalesOrderService`, `SalesOrderController`, `QuotationService`):** Replaced direct `reserved`/`outgoing`/`physical` and `warehouse_stock_movements` SQL in `confirm()`, `ship()`, and `cancel()` with `InventoryStockService.reserveStock` (`ReserveCommand`, using ascending `position.id ASC` locks and zero `outgoing` writes) and `consumeReservedStock` (`ConsumeReservedCommand(..., MovementType.SALE, ...)` feeding `V11.demand_forecasts`), while keeping `sales_order_allocations` isolated from M3 `stock_reservations` and allowing inactive-warehouse release on cancel.
- **Unified `WarehouseScope` & `DEC-10` Enforcement (`WarehouseScope`, `PurchaseOrderService`, `GrnService`, `QuotationService`, `SalesOrderService`, `AnalyticsModels`, `AnalyticsService`, `StockReportService`, `SalesInventoryAnalytics.tsx`, `SlowDeadStockReport.tsx`):** Promoted `WarehouseScope` to `public` with `optionalCondition` for nullable PO/Quotation warehouses and strict `condition` / `requireAccess` across all warehouse-bound endpoints & PDF/Excel exports; omitted `totalInventoryValue`, `unitCost`, `stockValue`, `deadStockValue`, `slowStockValue`, `healthyStockValue`, `NamedMetric.value` on inventory valuation panels, and `QuotationService.variants` fallback `pos.unit_cost` whenever `inventory.cost.read` is absent.
- **Persistent Audit Trail (`V15__persistent_audit_logs.sql`, `com.soledify.audit`, `AuditLogsPage.tsx`) & Unified Dashboard (`com.soledify.dashboard`, `DashboardPage.tsx`):** Created `V15__persistent_audit_logs.sql` (`audit_logs` table + 6 indexes), updated `SpringSecurityAuditPublisher` with secret-key sanitization + DB persistence (`AuthService.login` uses `noRollbackFor = ResponseStatusException.class` for failed-login capture), wired audit events into M2 (`SupplierService`, `PurchaseOrderService`, `GrnService`, `CustomerService`, `QuotationService`, `SalesOrderService`), exposed `GET /api/audit-events` gated strictly to `audit.read` / `roles.manage`, and implemented `GET /api/dashboard/summary` + `/dashboard` & `/admin/audit` views.
- **Optional `V16` / `V17` Evaluation:** Intentionally kept `V16` (catalogue soft-deactivation) and `V17` (durable HTTP `Idempotency-Key` ledger extensions) uncreated and reserved so existing PO/GRN/SO/BOM/Reservation state-machine guards remain intact without extra DDL risk in this sprint.
- **Verified Checks (Batch 2 Initial):** Offline Maven `67` (`56` passed, `0` failed, `11` MySQL ITs skipped); real MySQL ITs `11/11` passed (`InventoryMySqlIntegrationTest` `3/3`, `Phase4M3MySqlIntegrationTest` `5/5`, `Batch2CrossModuleMySqlIntegrationTest` `3/3`); fresh & `V1`–`V11` upgrade Flyway (`soledify_auth_test` & `soledify_auth_upgrade_test:3307`, `25` entries each, `V12=-742688077`, `V13=-1290946277`, `V14=916237036`, `V15=-464963168`); all `15` Python API suites (`45` passed, `1` Unix-socket skip, `0` failed); frontend `typecheck`/`lint`/`build` exit `0`; `15` Playwright E2E specs (`23/23` passed); `3307/soledify` untouched (`16` rows, max rank `16`).

### 18.2 Batch 2 Remaining Policy Gates
- Operational M2 role grants in `V14` (`PROCUREMENT_MANAGER`, `SALES_EXECUTIVE`), `DEC-01` (`inventory.adjust`), `DEC-02`/`DEC-11` (`inventory.cost.read` / `warehouse.all` expansion), `DEC-05` (`inventory.read` vs `warehouse.read`), and `DEC-12` (broader non-admin `audit.read` scoping) remain intentionally conservative and ungranted until explicit product sign-off.

### 18.3 Batch 2 Closure Verification — Targeted Cross-Module Safety (2026-12-10)
Following Batch 2 initial completion, targeted closure verification caught and resolved three remaining cross-module safety gaps cleanly without altering `V1`–`V15` or `V18`–`V21`:
1. **Sales Reservation Ownership & M3 Isolation (`PASS`):** Confirmed `sales_order_allocations` (M2 commercial ledger) and M3 `stock_reservations`/`project_reservation_requests`/`stock_transfers` remain cleanly separated on top of M1 `warehouse_inventory_positions.reserved` (`outgoing` touched exclusively by M3 transfers). Fixed `SalesOrderService.cancel()` (and aligned the Cancel button in `frontend/src/sales-orders/SalesOrders.tsx`) so `PARTIALLY_SHIPPED` sales orders can also be cancelled, releasing **only** `quantity - shipped_quantity` under `warehouses` + `allocations ORDER BY position_id ASC, id ASC FOR UPDATE` while retaining shipped allocation history (`quantity = shipped_quantity`). Verified in `Batch2CrossModuleMySqlIntegrationTest.partialShipmentThenCancelReleasesOnlyUnshippedAndIsolatesM3ReservationsAndTransfers` on shared inventory positions.
2. **Null Warehouse Scope Fail-Closed Enforcement (`PASS`):** Eliminated `WarehouseScope.optionalCondition()` (which previously exposed `warehouse_id IS NULL` records to empty-scope or single-warehouse users) and added `WarehouseScope.requireNullableAccess(warehouseId, notFoundMessage)`. `PurchaseOrderService`, `QuotationService`, and `GrnService` (`pendingPurchaseOrders`, `create`) now use strict `scope.condition(...)` / `requireNullableAccess(...)` plus `403 Forbidden` creation gating so unassigned (`warehouseId IS NULL`) PO/Quotation workflows remain usable only by `warehouse.all` callers (`SUPER_ADMIN`) and fail closed (`403`/`404`/`[]`) for zero-scope and single-warehouse users across list, detail, update, submit, approve, convert, and PDF/Excel export endpoints. Verified in `WarehouseRulesTest` and `Batch2CrossModuleMySqlIntegrationTest.nullWarehouseScopeAndAuditProjectScopeEnforceFailClosedAuthorization`.
3. **Audit & Dashboard Authorization (`PASS`):** Updated `AuditController` & `AuditService` to enforce **both** warehouse scope and project scope (`project.all` / `project_ids` / `projects.manager_subject`), reject explicit unauthorized `?projectId=` queries with `404`, and withhold unscoped `(warehouse_id IS NULL AND project_id IS NULL)` `AUTH`/`RBAC` events from non-global callers while preserving `SUPER_ADMIN` (`roles.manage` + `warehouse.all` + `project.all`) visibility, recursive metadata redaction, sanitized `LOGIN_FAILED` persistence, and SLF4J audit logging. Switched `DashboardService` PO and Quotation metrics from `optionalCondition` to strict `scope.condition`, confirming backend `inventory.cost.read` redaction and zero cross-scope leaks.
4. **Post-Closure Regression Verification (All Executed After Final Code Edit):** Offline Maven `70` (`57` passed, `0` failed, `13` env-gated MySQL ITs skipped); real MySQL ITs **`13/13` passed** (`Batch2CrossModuleMySqlIntegrationTest` `5/5`, `InventoryMySqlIntegrationTest` `3/3`, `Phase4M3MySqlIntegrationTest` `5/5`); fresh (`soledify_auth_test`) + upgrade (`V1`–`V11` -> `V12`–`V21` on `soledify_auth_upgrade_test`) Flyway passed (`25` applied entries each); all `15` Python API suites (`45` passed, `1` Windows Unix-socket skip, `0` failed); frontend `typecheck`/`lint`/`build` exit `0`; `15` Playwright E2E specs (**`23/23` passed**); main `3307/soledify` untouched (`16` rows, max rank `16`).

---

## 19. Final Implementation Integration & First Complete Working Version Status (2026-12-10)

### 19.1 Final Pass Fixes Applied
- **`WarehouseSecurity.java` (`/api/workspace`) & `frontend/src/main.tsx`:** Added `"audit.read"` to `/api/workspace` allowed authorities so an `audit.read`-only user does not hit `403` during session bootstrap, and updated `home` fallback routing to land on `/admin/audit` when `canViewAudit` is held without operational workspace sections.
- **`SupplierController.java`:** Added `@Tag(name = "Suppliers")` and `@SecurityRequirement(name = "warehouseBearer")` so all 27 M1/M2/M3 controllers advertise uniform bearer authentication and documentation in `/v3/api-docs` and Swagger UI.
- **Root Documentation (`README.md`, `docs/api.md`):** Updated local startup instructions and API route tables to cover the unified M1+M2+M3 modular monolith (`AUTH_JWT_SIGNING_KEY`, `SOLEDIFY_BOOTSTRAP_ADMIN_*`, M1/M2/M3 routes, and `dev` token compatibility).
- **Dedicated Audit & Dashboard Authorization Tests:** Extended `AuditSanitizationTest` (`4/4`) and `Batch2CrossModuleMySqlIntegrationTest` (`7/7`) proving `audit.read` warehouse/project/global `(NULL, NULL)` isolation, pagination consistency, `DashboardService` warehouse + project (`manager_subject`/`project_ids`) isolation, `DEC-10` cost redaction, and empty-state safety.

### 19.2 Integration Matrix (First Working Version vs Remaining Gates)
- **Implemented & Integrated (Verified Working Together):**
  - M1 Auth/JWT/Refresh/RBAC Admin (`V13`, `V14`), Catalogue (`product_variants.id`, `UnitRules`, `V10` profile cost gating), Core Inventory & `InventoryStockService` (`V3`), V15 Persistent Audit Trail + `GET /api/audit-events`, Unified Operations Dashboard (`/api/dashboard/summary` & `/dashboard`).
  - M3 Warehouses/Bins, Transfers (`DEC-09` maker-checker), Projects/BOM (`ProjectCustomers` wired to `customers`), Reservations (`ProjectReservationInventory`), Dispatch (`InventoryStockService`), Readiness, Recommendations, Insights, Forecasts (`V11` fed by M1 `PROJECT_DISPATCH`/`DISPATCH` & M2 `SALE`).
  - M2 Suppliers, Purchase Orders (`purchase_order.approve` maker-checker), GRNs (`InventoryStockService.receiveStock` with `RECEIPT`/`GRN_DAMAGED`), Customers, Quotations, Sales Orders (`reserveStock`/`consumeReservedStock(SALE)` + partial-ship cancel), Analytics/Stock Aging (`DEC-10` + `WarehouseScope`), Performance (`employees.user_id -> users(id)`), Supplier/Customer Portals (`supplier_id`/`customer_id` claim isolation).
- **Deferred / Blocked Pending Policy or Environment Gates:**
  - `V14` M2 operational role grants (`Appr-1`), `DEC-01` (`adjustStock` REST/UI exposure), `DEC-02`/`DEC-11` (`inventory.cost.read`/`warehouse.all` broadening), `DEC-05` (`inventory.read` vs `warehouse.read`), `DEC-08` (`MANAGEMENT_VIEWER`), `DEC-12` (non-admin `audit.read`), `DEC-03` (standalone HTTP receive/issue routes).
  - Production/deployment gates: `GATE-04` (`AUTH_COOKIE_SECURE=true`), `GATE-06` live `3307/soledify` release cutover, and full `scripts/test_local_stack.sh` CI verification (including `SOLEDIFY_TEST_DB_SOCKET` MySQL trigger fault injection on Linux/Docker).
  - All genuine unresolved items are isolated in [docs/M1_REMAINING_BLOCKERS_AND_HANDOFF.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/M1_REMAINING_BLOCKERS_AND_HANDOFF.md).

---

## 20. M1 Scope Completion Program (`V16`, `V17`, Dashboard & Blocker Handoff — 2026-12-10)

Building cleanly on baseline commit `72463a4aabaeb444f6512650a3b9d7d0c3ec5cb5` without altering `V1`–`V15`, `V18`–`V21`, `3307/soledify`, or port `3306`, M1 completed all remaining non-blocked technical items from `Soledify_Member_1_Primary_Development_Guide.docx`:

### 20.1 Implemented Technical Deliverables
- **`V16__catalog_lifecycle.sql` (`SHA-256: 94F8304E355E40DF8F289412BD19E1D9DBFEE4CFF8C03D038612439E9482AEED`, checksum `1692610362`):** Added `active` lifecycle columns + indexes to `categories`, `products`, `product_variants` plus `products.brand`; replaced `501` stubs in `CatalogService`/`CatalogController`; implemented cascading category/product deactivation, `409 Conflict` inactive-parent activation/creation guards, `CATEGORY_*`/`PRODUCT_*`/`VARIANT_*` audit events; filtered/guarded active SKUs across M3 `BomController`/`ProductRecommendations` and M2 `PurchaseOrderService`/`QuotationService`/`SalesOrderService` (`409` on new writes, preserving historical records); updated `CatalogPage.tsx`, `ProductDetailPage.tsx`, and `catalog/api.ts`.
- **`V17__inventory_service_ledger.sql` (`SHA-256: 6D5AA67449AE16D8215923323C2BB13C208027AE66A0820F68B5777D7B477DA0`, checksum `-1895604572`):** Added `stock_operation_requests` durable idempotency table + `warehouse_stock_movements.{source_type, source_id, reason_code, before_physical, after_physical, request_key}`; implemented warehouse-serialized durable replay / SHA-256 `409` conflict / atomic TX rollback cleanup in `InventoryService`; wired `"GRN:<id>:LINE:<lineId>"` keys in `GrnService.post()`; updated `InventoryPage.tsx` (`Before -> After` physical column & source reference) and `inventory/api.ts`.
- **`DashboardPage.tsx`:** Added server timestamp `Last updated: {timestamp(value.generatedAt)}` display (`M1 Guide §3`).
- **Blocker Separation:** Created [M1_REMAINING_BLOCKERS_AND_HANDOFF.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/M1_REMAINING_BLOCKERS_AND_HANDOFF.md) isolating all remaining unapproved policies (`DEC-01`, `Appr-1`/`DEC-02`/`DEC-05`/`DEC-08`/`DEC-11`/`DEC-12`, `DEC-03`) and environment/cutover gates (`GATE-04`, `GATE-06`, Linux trigger CI).

### 20.2 Verified Post-Implementation Test Matrix (2026-12-10)
- **Frontend (`npm run typecheck`, `npm run lint`, `npm run build`):** Exit `0` (`dist/assets/index-CHC-lSQy.js 585.15 kB`).
- **Offline Maven (`mvn.cmd -o test` + ByteBuddy `-javaagent`):** `75` run, `59` passed, `0` failed, `16` skipped (`SOLEDIFY_MYSQL_IT=true`-gated ITs). Includes `CatalogTest` `5/5`, `InventoryServiceTest` `8/8`, `AuthAndRbacTest` `8/8`, `AuditSanitizationTest` `4/4`.
- **Real Isolated MySQL Integration (`run_mysql_it.py` on `soledify_auth_test:3307`):** `16/16` passed (`InventoryMySqlIntegrationTest` `4/4`, `Phase4M3MySqlIntegrationTest` `5/5`, `Batch2CrossModuleMySqlIntegrationTest` `7/7`).
- **Fresh & Upgrade Flyway (`verify_batch2_e2e.py` on `soledify_auth_test` & `soledify_auth_upgrade_test:3307`):** Both reached `27` successful Flyway entries (`V1`–`V21` + `6` `R__sample_*`), preserving `V12` (`-742688077`) and `V13` (`-1290946277`).
- **Python API Suites (`verify_batch2_e2e.py` + updated `test_catalog_api.py`):** All `15` suites (`46` tests: `45` passed, `0` failed, `1` skipped for Linux-only `SOLEDIFY_TEST_DB_SOCKET`); post-update `scripts/test_catalog_api.py` `2/2` passed (`2.143s`), verifying `V16` toggle/filter/cascade plus `409` rejection across M2 PO/Quotation/SalesOrder and M3 BOM.
- **Playwright E2E (`run_playwright_batch2.py` across `15` specs):** **`23/23` passed (`44.3s`)**, including `catalog.spec.ts` V16 lifecycle filter/toggle test.
- **Protected Main DB (`3307/soledify`):** Untouched at `16:16:9` (`V1`–`V11`).

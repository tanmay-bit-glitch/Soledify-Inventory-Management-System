# Member 1 — Remaining Blockers & Handoff Register

This register documents decisions from the pre-integration branch. The [current integration guide](../README.md#stock-corrections-and-procurement) records the implemented adjustment policy, operational role grants, and supported database upgrade path.

**Repository:** `https://github.com/tanmay-bit-glitch/Soledify-Inventory-Management-System`
**Branch:** `feature/core-inventory` (baseline published commit `72463a4aabaeb444f6512650a3b9d7d0c3ec5cb5` + completed V16/V17/dashboard working-tree implementation)
**Source of Truth:** `Soledify_Member_1_Primary_Development_Guide.docx` (§1–§18, Appendix A–B)
**Scope of This Document:** Isolates **only** the genuinely unresolved M1 items that cannot be completed or final-verified autonomously because they require explicit business/security policy decisions, live deployment/production infrastructure, or protected main-database release cutover. All technical M1 implementation work within autonomous scope (including **V16 Catalogue Lifecycle** and **V17 Durable Inventory Idempotency & Movement Ledger**) is complete and verified against isolated MySQL 8.4 (`soledify_auth_test` & `soledify_auth_upgrade_test` on port `3307`).

---

## Summary Index of Remaining Items

| Blocker ID | Original M1 Scope Area | Category | Status | Owner / Approver Needed |
| :--- | :--- | :--- | :--- | :--- |
| **BLK-01 (`DEC-01`)** | Stock Adjustment REST API, UI & `inventory.adjust` | Unresolved Business Policy | **Partially implemented** (Service + ledger complete; HTTP route/UI/DB grant withheld) | Project Coordinator / Business Owner + M1/M3 |
| **BLK-02 (`Appr-1`, `DEC-02`, `DEC-05`, `DEC-08`, `DEC-11`, `DEC-12`)** | Pending Operational Role Grants & Data Scope Policies | Unresolved Security Policy | **Awaiting approval** (Server-side enforcement complete; DB `role_permissions` left conservative) | Project Coordinator / Product Security Owner + M1/M2/M3 |
| **BLK-03 (`DEC-03`)** | Generic Ad-Hoc HTTP Receipt/Issue Endpoints (`inventory.receive` / `inventory.issue`) | Unresolved Architecture / Product Policy | **Awaiting approval** (M2 GRN/SO & M3 flows wired directly to `InventoryStockService`) | M1 + M2 + Project Coordinator |
| **BLK-04 (`GATE-06`)** | Protected Main Database (`3307/soledify`) Migration Cutover (`V12`–`V21`) | Protected Environment Restriction | **Blocked by DB-safety rule** (Verified on isolated fresh & upgrade DBs; main DB untouched at `V11`) | Release / QA Member |
| **BLK-05 (`GATE-04`, `Final-1`)** | Linux/Docker CI Trigger Fault Test, HTTPS Deployment & M2/M3 Peer Sign-Off | External QA / Environment | **Blocked by environment / handover** (Windows workstation run complete) | Final QA & Deployment Member + M2/M3 |

---

## Detailed Blocker Specifications

### 1. `BLK-01` — Stock Adjustment Workflow, Approval Rules & `inventory.adjust` (`DEC-01`)

1. **Original M1 requirement:** `Soledify_Member_1_Primary_Development_Guide.docx` §2.2 (`INVENTORY_MANAGER`: *"manage stock adjustments subject to approval policy"*), §2.4 (*"Define adjustment reasons and require actor, timestamp and reference. High-risk adjustments may require approval according to a configurable policy."* / *"Default policy: reject a transaction that would make eligible physical or available stock negative."*), §7 (`POST /api/v1/stock/adjustments` / equivalent `/api/inventory/adjustments`), §9, §17 (*"Are stock adjustments subject to approval, and above what thresholds?"*).
2. **Current status:** **Partially implemented** — Service primitive, V3 invariant checks, V17 ledger/idempotency, and unit/MySQL verification are complete; HTTP route, UI workflow, approval threshold rules, and `inventory.adjust` DB permission grant remain **Blocked pending business/security policy approval**. Zero M2/M3 modules currently call `adjustStock`, and `/api/inventory/adjust*` remains unexposed (`denyAll()`).
3. **What was attempted & verified:**
   - Verified `InventoryStockService.adjustStock(AdjustCommand)` in [InventoryService.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/inventory/InventoryService.java): `@Transactional(REQUIRED)` with `warehouses ORDER BY id FOR UPDATE` -> `executeIdempotentMutation("ADJUST", ...)` -> `validateBinLocation(..., 'BIN')` -> `UnitRules` decimal validation -> `lockPositionByKey` -> atomic invariant SQL (`physical + delta >= 0 AND physical + delta >= unavailable + reserved`, plus `unavailable + delta >= 0` when `unavailableAdjustment = true`).
   - Enriched `STOCK_ADJUSTED` audit metadata in [InventoryService.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/inventory/InventoryService.java) with `beforePhysical`, `afterPhysical`, and `reasonCode` (when supplied), reusing `SpringSecurityAuditPublisher` -> `V15.audit_logs`.
   - Added unit coverage ([InventoryServiceTest.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/test/java/com/soledify/inventory/InventoryServiceTest.java) `9/9`) and real MySQL 8.4 coverage ([InventoryMySqlIntegrationTest.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/test/java/com/soledify/inventory/InventoryMySqlIntegrationTest.java) `5/5`: positive auto-create + `ADJUSTMENT_IN`, negative `409` on missing/over-limit, `unavailableAdjustment`, `ADJUST` replay/`409` payload mismatch/rollback key cleanup, and `ADJUSTMENT_OUT` ledger persistence).
   - Preserved `InventoryPage.tsx` (`ADJUSTMENT_IN` / `ADJUSTMENT_OUT` movement filters only; no unapproved mutation form) and withheld `inventory.adjust` from [V14__rbac_permissions_seed.sql](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/resources/db/migration/V14__rbac_permissions_seed.sql).
4. **Specific problem / Unresolved policy decisions (`DEC-01`):** Public HTTP/UI exposure is blocked until business & security owners approve six concrete rules:
   - **D1 — Approval mode (`PROPOSAL — NOT APPROVED`):** Immediate execution vs two-step maker-checker (`approver != creator`).
   - **D2 — Quantity/value thresholds (`PROPOSAL — NOT APPROVED`):** Whether any adjustment or only adjustments exceeding a threshold / negative reductions require secondary approval.
   - **D3 — Required reason codes (`PROPOSAL — NOT APPROVED`):** Exact controlled reason enum vs free-form text (service currently trims optional `reasonCode <= 64` chars).
   - **D4 — Negative stock rule (`PROPOSAL — NOT APPROVED`):** Confirm strict rejection of negative physical/available stock (`409 Conflict`, currently enforced).
   - **D5 — Role grants (`PROPOSAL — NOT APPROVED`):** Exact roles granted `inventory.adjust` (and `inventory.adjust.approve` if two-step) under warehouse scope.
   - **D6 — Audit mechanism (`PROPOSAL — NOT APPROVED`):** Confirm reusing `V15.audit_logs` (`STOCK_ADJUSTED` + optional `ADJUSTMENT_REQUESTED`/`APPROVED`/`REJECTED`).
5. **Exact remaining coding (after policy approval):**
   - Forward Flyway migration (`V22+`) seeding `inventory.adjust` (plus `stock_adjustment_requests` table & `inventory.adjust.approve` if maker-checker is chosen) and approved `role_permissions` mappings.
   - `InventoryController` REST endpoint (`POST /api/inventory/adjustments` and optional `/approve`/`/reject`), request DTO with `@NotBlank` reason/reference validation, and `WarehouseSecurity` matcher (`inventory.adjust` + `WarehouseScope.requireAccess`).
   - Frontend adjustment form/drawer in `InventoryPage.tsx` & `inventory/api.ts` gated by `inventory.adjust` + API/Playwright tests.
6. **Affected files/modules:**
   - [InventoryStockService.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/inventory/InventoryStockService.java), [InventoryService.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/inventory/InventoryService.java), [InventoryController.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/inventory/InventoryController.java)
   - [WarehouseSecurity.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/WarehouseSecurity.java), [WorkspaceAccess.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/WorkspaceAccess.java)
   - [InventoryPage.tsx](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/inventory/InventoryPage.tsx), [frontend/src/inventory/api.ts](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/inventory/api.ts)
   - Future forward Flyway migration (`V22+`)
7. **Impact:** Authorized managers cannot perform manual stock write-offs, cycle-count corrections, or quarantine reclassifications through UI/HTTP until `DEC-01` is approved (commercial GRN receipts, sales dispatches, project transfers/dispatches remain unaffected).
8. **Recommended options (`PROPOSAL — NOT APPROVED`):**
   - **Approval & Thresholds:** Two-step maker-checker via `stock_adjustment_requests` for negative/write-off or above-threshold adjustments (or uniformly for all manual adjustments), enforcing `approver != creator` across all roles including `SUPER_ADMIN`.
   - **Reason Codes:** Require one controlled reason code (`CYCLE_COUNT`, `DAMAGE_QUARANTINE`, `DAMAGE_WRITEOFF`, `QUARANTINE_RELEASE`, `OPENING_BALANCE`, `AUDIT_CORRECTION`) alongside `reference`.
   - **Negative Stock:** Keep strict `409 Conflict` rejection (`physical >= unavailable + reserved >= 0`).
   - **Roles & Scope:** Propose `inventory.adjust` for `INVENTORY_MANAGER` (propose, warehouse-scoped) and `SUPER_ADMIN` (propose + approve under `approver != creator`); exclude `MANAGEMENT_VIEWER`, `PROCUREMENT_MANAGER`, and `SALES_EXECUTIVE`.
   - **Audit:** Reuse `SpringSecurityAuditPublisher` (`V15.audit_logs`, `STOCK_ADJUSTED` already emits `beforePhysical`, `afterPhysical`, `reasonCode`).
9. **Verification required (after implementing HTTP/UI):** Offline JUnit + MySQL concurrency/rollback tests on approval workflow (`403` self-approval, `403` out-of-scope warehouse, threshold checks), `scripts/test_inventory_api.py`, and Playwright adjustment E2E.
10. **Dependencies:** Explicit approval of `D1`–`D6` (`DEC-01`) before creating `V22+` or exposing HTTP/UI routes.

---

### 2. `BLK-02` — Pending Operational Role Grants & Scope/Cost Policy Decisions (`Appr-1`, `DEC-02`, `DEC-05`, `DEC-08`, `DEC-11`, `DEC-12`)

1. **Original M1 requirement:** `Soledify_Member_1_Primary_Development_Guide.docx` §2.2 (RBAC role bundles across `SUPER_ADMIN`, `INVENTORY_MANAGER`, `WAREHOUSE_MANAGER`, `PROJECT_MANAGER`, `PROCUREMENT_MANAGER`, `SALES_EXECUTIVE`, `MANAGEMENT_VIEWER`), §3 (`KPI summary` cost approval, §17 open questions), §4 (`audit.read` visibility).
2. **Current status:** **Awaiting approval** (DB tables in `V13`, all `42` permission definitions in `V14`, conservative baseline `SUPER_ADMIN`/`WAREHOUSE_MANAGER`/`PROJECT_MANAGER`/`INVENTORY_MANAGER` grants, and server-side RBAC/scope/cost redaction across M1/M2/M3 are complete and verified; sensitive non-admin & M2 operational `role_permissions` rows are intentionally omitted).
3. **What was attempted:**
   - Implemented complete permission-based authorization, `WarehouseScope` row-filtering (`requireNullableAccess`), `ProjectController.Access`, `AuditController`/`AuditService` strict warehouse+project+`(NULL, NULL)` isolation, and `DEC-10` server-side valuation redaction (`inventory.cost.read`).
   - Seeded conservative safe grants in [V14__rbac_permissions_seed.sql](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/resources/db/migration/V14__rbac_permissions_seed.sql) and documented every open policy question in [role-permission-matrix-proposal.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/role-permission-matrix-proposal.md).
4. **Specific problem:** Granting sensitive permissions (`inventory.cost.read`, `warehouse.all`, `audit.read`, `warehouse.read` vs `inventory.read`, and `17` M2 procurement/sales/analytics permissions) to non-admin roles without sign-off violates explicit governance rules prohibiting unilateral role-grant invention.
5. **Affected files/modules:**
   - [V14__rbac_permissions_seed.sql](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/resources/db/migration/V14__rbac_permissions_seed.sql) *(immutable once applied; add any newly approved grants in `V22+`)*
   - [role-permission-matrix-proposal.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/role-permission-matrix-proposal.md)
   - [AuditService.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/audit/AuditService.java) & [DashboardService.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/dashboard/DashboardService.java)
6. **Impact:** In real DB-backed local login (`/api/auth/login`), only `SUPER_ADMIN` users receive M2 procurement/sales/analytics permissions, `inventory.cost.read`, `warehouse.all`, `project.all`, and `audit.read`, unless an admin manually assigns custom roles/permissions through `/admin/roles` & `/admin/users`.
7. **Recommended resolution *(defaults proposed for approval)*:**
   - **`Appr-1` (M2 operational role grants):** Grant `PROCUREMENT_MANAGER` -> `supplier.{read,manage}`, `purchase_order.{read,manage,approve}`, `grn.{read,manage}`, `analytics.read` (with explicit `user_warehouse_scopes`); grant `SALES_EXECUTIVE` -> `customer.{read,manage}`, `quotation.{read,manage}`, `sales_order.{read,manage}`, `analytics.read` (explicit `user_warehouse_scopes`).
   - **`DEC-02` (`inventory.cost.read`):** Keep `SUPER_ADMIN` only unless finance/management oversight requires granting `inventory.cost.read` to `INVENTORY_MANAGER` and/or `MANAGEMENT_VIEWER`.
   - **`DEC-05` (`warehouse.read` for Procurement/Sales):** Keep `PROCUREMENT_MANAGER` & `SALES_EXECUTIVE` on M1 `catalog.read` + `inventory.read` unless they specifically need M3 warehouse/forecast pages (safe now that `DEC-10` redacts costs).
   - **`DEC-08` (`MANAGEMENT_VIEWER`):** Keep read-only & explicitly scoped by default; optionally add `purchase_order.read`, `quotation.read`, `sales_order.read`, `analytics.read` (and `*.all` only if executive company-wide read access is approved).
   - **`DEC-11` (`INVENTORY_MANAGER` global visibility):** Keep explicit `user_warehouse_scopes` by default rather than granting `warehouse.all`.
   - **`DEC-12` (`audit.read`):** Seed `audit.read` permission in a forward `V22+` migration; grant initially to `SUPER_ADMIN` only (optionally `INVENTORY_MANAGER` scoped to non-AUTH/non-RBAC warehouse events, already enforced by `AuditService`).
   - Apply approved grants in a new forward migration (`V22__approved_role_grants.sql`) — never modify `V13` or `V14`.
8. **Verification required:** Re-run `scripts/test_auth_rbac_api.py`, `scripts/test_member2_api.py`, `Batch2CrossModuleMySqlIntegrationTest`, and `frontend/tests/auth.spec.ts` / `member2.spec.ts` signing in via `/api/auth/login` as each seeded functional role.
9. **Dependencies:** Sign-off from Product Owner / Security Owner, M2 lead, and M3 lead on the 6 policy decisions above.

---

### 3. `BLK-03` — Standalone HTTP Stock Receipt & Issue Endpoints (`DEC-03` / `inventory.receive`, `inventory.issue`)

1. **Original M1 requirement:** `Soledify_Member_1_Primary_Development_Guide.docx` §7 (`POST /api/v1/stock/receipts; POST /api/v1/stock/issues`), §9 (*"calling member calls the shared stock service in the same backend transaction or uses a documented internal API"*), Appendix A.
2. **Current status:** **Awaiting approval** (in-process authoritative Java service calls `InventoryStockService.receiveStock`, `issueStock`, `consumeReservedStock` ARE implemented, durable-idempotent with V17, and integrated by M2 GRN & Sales Orders and M3 Transfers/Dispatch; standalone HTTP routes & DB permissions `inventory.receive`/`inventory.issue` remain unexposed).
3. **What was attempted:**
   - Implemented `receiveStock`, `issueStock`, `reserveStock`, `consumeReservedStock`, `reserveForTransfer`, `dispatchTransfer`, and `receiveTransfer` in `InventoryService` + integrated M2 `GrnService.post()`, M2 `SalesOrderService` (`confirm`/`ship`/`cancel`), and M3 `LocalTransferInventory` / `ProjectReservationInventory` cleanly in shared transactions.
4. **Specific problem:** Exposing unvalidated direct `POST /api/inventory/receive` and `POST /api/inventory/issue` HTTP endpoints risks letting users bypass M2 Purchase Order/GRN quality checks and Sales Order commercial allocation rules if all workflows run inside one modular monolith.
5. **Affected files/modules:** [InventoryController.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/inventory/InventoryController.java), [V14__rbac_permissions_seed.sql](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/resources/db/migration/V14__rbac_permissions_seed.sql), [role-permission-matrix-proposal.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/role-permission-matrix-proposal.md).
6. **Impact:** Minimal functional impact — all legitimate business receipts (GRN), sales shipments (Sales Orders), project dispatches (DispatchService), and transfers (TransferService) execute through `InventoryStockService` automatically. Only direct ad-hoc HTTP receipt/issue without a parent PO/SO/Transfer document is unavailable.
7. **Recommended resolution *(recommendation)*:** **Close `DEC-03` by keeping GRN (`M2`), Sales Order (`M2`), Project Dispatch (`M3`), and Transfers (`M3`) as the sole public HTTP entrypoints for stock receipts/issues**, documenting `InventoryStockService` as M1's authoritative internal service contract per `M1 Guide §6 / §9` (and reserving `POST /api/inventory/adjustments` under `BLK-01` for legitimate non-commercial stock corrections). Only expose `/api/inventory/receive` & `/api/inventory/issue` HTTP endpoints if external third-party ERP webhooks are added later.
8. **Verification required:** None beyond existing Batch 2 & V17 MySQL integration tests if keeping internal-service-only boundary; otherwise HTTP contract + `403`/`409` idempotency API tests.
9. **Dependencies:** Confirmation from Project Coordinator and M2 lead (`DEC-03`).

---

### 4. `BLK-04` — Protected Main Development Database Cutover (`127.0.0.1:3307/soledify`) (`GATE-06`)

1. **Original M1 requirement:** `Soledify_Member_1_Primary_Development_Guide.docx` §5 (*"Migrations: Flyway + Maven; version all schema changes"*), §14 F, §15 (*"Application builds and runs using the documented setup on a clean development environment"*).
2. **Current status:** **Blocked by database-safety rule** (all migrations `V1`–`V21` including `V16__catalog_lifecycle.sql` and `V17__inventory_service_ledger.sql` plus `6` repeatable seeds verified cleanly on both fresh `soledify_auth_test` and upgrade `soledify_auth_upgrade_test`; main `3307/soledify` schema intentionally untouched at `V1`–`V11`, `16` Flyway entries).
3. **What was attempted:**
   - Validated monotonic fresh install (`V1`–`V21`) and M3 upgrade path (`V1`–`V11` + M3 repeatables -> `V12`–`V21` + `R__sample_zzzz_member2_data.sql`) against isolated MySQL 8.4 schemas on port `3307`.
   - Verified `3307/soledify` remains untouched (`16:16:9`).
4. **Specific problem:** Direct modification/migration of `3307/soledify` is explicitly forbidden during feature development until the release/QA team takes a backup and approves cutting over the main dev DB (alongside configuring initial `SOLEDIFY_BOOTSTRAP_ADMIN_*` credentials in `.env` if DB-backed login is enabled there).
5. **Affected files/modules:** `backend/src/main/resources/db/migration/V12__*.sql` through `V21__*.sql`, `backend/src/main/resources/db/dev/R__sample_*.sql`, `.env` / [compose.yaml](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/compose.yaml).
6. **Impact:** Main dev schema `soledify` on port `3307` is still on the M3 `V11` baseline; starting the Spring Boot app against `soledify` without backup/cutover will migrate `V12`–`V21` onto it for the first time.
7. **Recommended resolution:** Back up `3307/soledify` (`mysqldump`), configure `AUTH_JWT_SIGNING_KEY` and one-time `SOLEDIFY_BOOTSTRAP_ADMIN_*` in `.env`, then start `mvn spring-boot:run -Dspring-boot.run.profiles=dev` against `3307/soledify` (or launch a clean Docker Compose database volume) and inspect `flyway_schema_history`.
8. **Verification required:** Confirm `27` successful Flyway entries (`version` up to `21`, `V12=-742688077`, `V13=-1290946277`, `V16=1692610362`, `V17=-1895604572`, `success=1` for all rows) and login smoke check.
9. **Dependencies:** Release / QA / Team sign-off before migrating the shared `3307/soledify` database.

---

### 5. `BLK-05` — Linux/Docker Trigger Fault Injection Test, Production TLS Config & Peer Handover Sign-Off (`GATE-04`, `Final-1`)

1. **Original M1 requirement:** `Soledify_Member_1_Primary_Development_Guide.docx` §10 (*"Use HTTPS in deployed environments"*), §12 (*"dispatch rollback"*), §14 J–K, §15, §18 (*"Final handover reviewed by Members 2 and 3"*).
2. **Current status:** **Blocked by OS environment & external peer review**.
3. **What was attempted:**
   - Executed `scripts/test_cross_module_api.py` (`1` passed, `1` skipped) plus Java Spring `@Transactional` real-MySQL fault-injection tests in [InventoryMySqlIntegrationTest.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/test/java/com/soledify/inventory/InventoryMySqlIntegrationTest.java) (`4/4` passed) and [Batch2CrossModuleMySqlIntegrationTest.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/test/java/com/soledify/inventory/Batch2CrossModuleMySqlIntegrationTest.java) (`7/7` passed).
   - Configured `AUTH_COOKIE_SECURE` environment flag in backend (`false` in local HTTP `.env.example`, toggleable to `true` in production TLS).
4. **Specific problem:**
   - `scripts/test_cross_module_api.py::test_03_dispatch_rollback_and_replay_on_mysql_trigger_failure` requires `SOLEDIFY_TEST_DB_SOCKET` (a Linux/Docker Unix-domain socket for disposable MySQL client fault triggers) and skips on Windows (`1 skipped` out of `46` Python API tests).
   - Production HTTPS cookie (`AUTH_COOKIE_SECURE=true`), Docker clean-host run (`scripts/test_local_stack.sh`), and formal M2/M3 peer handover sign-off cannot be completed inside the Windows local development workspace alone.
5. **Affected files/modules:** [scripts/test_cross_module_api.py](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/scripts/test_cross_module_api.py), `scripts/test_local_stack.sh`, [.env.example](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/.env.example).
6. **Impact:** Core Java TX rollback and idempotency ARE verified on Windows via real MySQL Spring ITs, but the full Linux/Docker CI runner (`scripts/test_local_stack.sh`) and TLS cookie verification remain to be run by the QA/deployment team member on Linux/CI before production release.
7. **Recommended resolution:** Run `scripts/test_local_stack.sh` in Linux/WSL2/Docker CI to execute all `46/46` Python API tests with zero skips, test `docker compose up` with TLS termination + `AUTH_COOKIE_SECURE=true`, and collect M2 & M3 sign-off on the M1 handover checklist.
8. **Verification required:** `scripts/test_local_stack.sh` exiting `0` (`test_cross_module_api.py` `2/2` passed, `0 skipped`), TLS cookie `Secure` flag check in deployment, and M2/M3 review confirmation.
9. **Dependencies:** Linux/Docker CI environment and M2/M3 team members' final review.

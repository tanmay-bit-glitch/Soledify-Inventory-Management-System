# Phase 4 — Batch 4D: Maker-Checker & Permission Alignment Decision Review

Status: **Batch 4D Implemented & Verified (Approved Decisions: `DEC-09`, `DEC-06`, `DEC-07`, Initial Safety Policies); Core Identity Migration Coordinated at `V13` (`V13__core_identity_rbac.sql`); Batch 4E Remains Pending**. `V1`–`V11` and M2's `V12__supplier_management.sql` (`checksum: -742688077`) were untouched, no `V14`–`V17` migration was created, and zero manual `role_permissions` rows were written to any database.

---

## 1. Pre-Implementation Audit Baseline vs. Current Implemented State

> **Document Structure Note:** Sections **1–8.2** below preserve the **pre-implementation Batch 4D audit findings** captured before Batch 4D code changes were approved and applied. Current **Approved Decisions**, **Implemented & Verified Behavior** (including `DEC-09`, `DEC-06`, `DEC-07`, `V13__core_identity_rbac.sql`, and post-Batch-4D `Projects.tsx` creation form alignment), **Deferred Decisions**, and **Remaining Follow-Ups** are recorded in **Sections 8.3, 9, and 10**.

### 1.1 HTTP Security Filter Chain & JWT Claims *(Pre-Implementation Baseline -> Updated in §8.3)*
- **[`WarehouseSecurity.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/WarehouseSecurity.java)** (`security()`, `jwtDecoder()`):
  - Maps JWT `"permissions"` array claim directly to `SimpleGrantedAuthority` (`hasAuthority(...)`), requiring `aud` to contain `"soledify-warehouse"`, non-null `exp`, and non-blank `sub <= 160` chars.
  - Preserves dual/multi-issuer support (`soledify-auth` via `JwtTokenService` with `uid`/`tv`/`active` validation, `soledify-development` dev HMAC key in `dev` profile, and OIDC `JWT_ISSUER`).
  - `/api/transfers/**` only requires `hasAnyAuthority("warehouse.read", "warehouse.manage")` at the HTTP filter layer; granular `transfer.*` checks occur inside `TransferService`.
  - *(Pre-Batch-4D baseline; updated in §8.3)* `/api/projects/**` now routes `POST /api/projects` to `hasAuthority("project.create")` and `/api/warehouses/**` now routes `POST /api/warehouses` to `hasAuthority("warehouse.create")` ahead of `project.manage` / `warehouse.manage` catch-alls.
- **[`WorkspaceAccess.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/WorkspaceAccess.java)** (`session()`):
  - *(Pre-Batch-4D baseline: `canCreate` previously checked `manage && permissions.contains("warehouse.all")`; Batch 4D updated `canCreate` in §8.3 to `permissions.contains("warehouse.create")`.)*

### 1.2 Scope & Resource Creation Checks *(Pre-Implementation Baseline -> Updated in §8.3)*
- **[`WarehouseScope.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/WarehouseScope.java)** (`from()`, `canAccess()`, `requireAccess()`, `requireCreation()`):
  - `all = hasPermission(auth, "warehouse.all")` bypasses `warehouse_ids` row filtering.
  - `canViewCost = hasPermission(auth, "inventory.cost.read")` gates Batch 4C `inventoryValue` visibility.
  - *(Pre-Batch-4D baseline; updated in §8.3)* `requireCreation()` now enforces `warehouse.create` rather than `warehouse.all`.
- **[`ProjectController.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/project/ProjectController.java)** (`Access.from()`, `create()`, `edit()`):
  - `Access.global = authorities.contains("project.all")` bypasses `manager_subject = :actor OR id IN (:ids)`.
  - *(Pre-Batch-4D baseline; updated in §8.3)* `create()` now requires `project.create` (`Overview.canCreate = access.create`), defaults `manager_subject` to `access.actor` when omitted, and restricts assigning a different manager without `project.all`.
  - `edit()` rejects manager reassignment unless `project.all`, explicit `project_ids`, or `actor` equals target `managerSubject`.

### 1.3 Transfer, Reservation & Dispatch Services
- **[`TransferService.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/TransferService.java)** + **[`TransferController.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/TransferController.java)** + **[`TransferModels.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/TransferModels.java)**:
  - `TransferModels.Action.permission()` (`line 24–31`): `SUBMIT, CANCEL -> "transfer.create"`; `APPROVE, REJECT -> "transfer.approve"`; `DISPATCH, IN_TRANSIT -> "transfer.dispatch"`; `RECEIVE, COMPLETE -> "transfer.receive"`.
  - `TransferService.create` checks `"transfer.create"`, `scope.requireAccess(sourceId)` & `scope.requireAccess(destinationId)`, persists `created_by = scope.actor()`, and writes `CREATE` event to `stock_transfer_events`.
  - `TransferService.transition` locks `stock_transfers` (`FOR UPDATE`), checks `Action.permission()` & `Action.allowedFrom(status)`, executes `LocalTransferInventory` -> `InventoryStockService`, updates `status`, and logs `stock_transfer_events`.
  - `TransferService.detail` (`line 259–260`) computes `Detail.actions` solely from `permissions.contains(action.permission())` and `action.allowedFrom(status)`.
- **[`ReservationController.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/project/ReservationController.java)** + **[`ReservationService.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/project/ReservationService.java)** + **[`ReservationExpiry.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/project/ReservationExpiry.java)**:
  - Requires project visibility (`ProjectController.requireProject`) + `warehouse.read`/`warehouse.manage` (`ProjectReservationInventory.visibleWarehouseIds`) + `"reservation.create"` (`POST`/`PUT`) or `"reservation.release"` (`POST .../release`). `ReservationExpiry.sweep()` runs on `@Scheduled` and expires via `ReservationService.expire(..., "system")`.
- **[`DispatchController.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/project/DispatchController.java)** + **[`DispatchService.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/project/DispatchService.java)**:
  - Requires project visibility + `warehouse.read`/`warehouse.manage` + `"dispatch.manage"` for `allocate`, `cancel`, and `dispatch`.

### 1.4 M1 Identity & RBAC Implementation (`com.soledify.auth`)
- **[`V13__core_identity_rbac.sql`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/resources/db/migration/V13__core_identity_rbac.sql)** *(renamed byte-for-byte from `V12__core_identity_rbac.sql`, `SHA-256: 7D297B8A90A5EEB558186DC9B75456F48291C2BCA6899961A9A9D7BC2AA46D97`, to coordinate with M2 `V12__supplier_management.sql`)*: Seeds the 7 roles (`SUPER_ADMIN`, `INVENTORY_MANAGER`, `WAREHOUSE_MANAGER`, `PROJECT_MANAGER`, `PROCUREMENT_MANAGER`, `SALES_EXECUTIVE`, `MANAGEMENT_VIEWER`), all `16` M3 permissions, and **`0` `role_permissions` rows** (FKs reference `V2.warehouses` and `V5.projects`).
- **[`AuthService.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/auth/AuthService.java)**, **[`JwtTokenService.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/auth/JwtTokenService.java)**, **[`RbacAdminService.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/auth/RbacAdminService.java)**, **[`InitialAdminBootstrap.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/auth/InitialAdminBootstrap.java)**:
  - Enforces DB-backed authority evaluation (`findUserActivePermissionCodes`), immutable `sub = "usr-<uuid>"` claims, immediate revocation (`tv` increment on role/scope change), and serialized `SUPER_ADMIN` anti-lockout (`lockRoleByCode("SUPER_ADMIN")`).

---

## 2. Existing Role–Permission Assignments

- **In `V13__core_identity_rbac.sql` (`Existing behavior`):**
  - `roles` table contains the `7` functional roles.
  - `permissions` table contains ONLY the `16` M3 permission codes (`warehouse.*`, `transfer.*`, `project.*`, `bom.manage`, `reservation.*`, `dispatch.manage`, `recommendations.*`).
  - `role_permissions` table is **intentionally empty (`0` rows)** until planned **`V14`** / Batch 4E after migration integration (`GATE-01`).
  - M1 permissions (`users.read`, `users.manage`, `roles.manage`, `catalog.read`, `catalog.manage`, `inventory.read`, `inventory.cost.read`, `inventory.adjust`, `inventory.receive`, `inventory.issue`, `audit.read`) and M2 supplier permission definitions (`V14`) are **not yet seeded in `V13.permissions` or `role_permissions`**.
- **In `dev` test runners (`warehouse_token.py` / M3 API & E2E suites) (`Existing behavior`):**
  - M3 integration tests mint `soledify-development` JWTs granting M3 permissions directly in claims (`test_warehouse_api.py`, `test_transfer_api.py`, `test_reservation_api.py`, `test_cross_module_api.py`, `transfers.spec.ts`).

---

## 3. Maker-Checker Investigation & Gap Analysis *(Pre-Implementation Audit — Resolved for Creator Check in §8.3)*

### Transfer Lifecycle & Actor Persistence Trace

| Stage | Endpoint & Service Method | Actor Stored? | Existing Guard | Gap? |
| :--- | :--- | :--- | :--- | :--- |
| **Create (`DRAFT`)** | `POST /api/transfers` -> `TransferService.create` | `stock_transfers.created_by` + `stock_transfer_events ('CREATE', actor)` | `transfer.create` + both warehouse scopes | None |
| **Submit (`PENDING_APPROVAL`)** | `POST /api/transfers/{id}/submit` -> `transition(SUBMIT)` | `stock_transfer_events ('SUBMIT', actor)` *(no dedicated column on `stock_transfers`)* | `transfer.create` + `status == DRAFT` + available check | Must check latest `SUBMIT` event actor too! |
| **Approve (`APPROVED`)** | `POST /api/transfers/{id}/approve` -> `transition(APPROVE)` | `stock_transfer_events ('APPROVE', actor)` | `transfer.approve` + `status == PENDING_APPROVAL` + `lockTransfer` | **CRITICAL GAP (`DEC-09`)**: No `approver != createdBy` or `approver != submitter` check (`200 OK` on self-approval, including single-actor `SUPER_ADMIN`!). |
| **Reject (`REJECTED`)** | `POST /api/transfers/{id}/reject` -> `transition(REJECT)` | `stock_transfer_events ('REJECT', actor)` | `transfer.approve` + `reason` required + `status == PENDING_APPROVAL` | Policy decision needed (`DEC-09` scope): whether maker can self-reject or must use `CANCEL`. |
| **Cancel (`CANCELLED`)** | `POST /api/transfers/{id}/cancel` -> `transition(CANCEL)` | `stock_transfer_events ('CANCEL', actor)` | `transfer.create` + `status IN (DRAFT, PENDING_APPROVAL, APPROVED)` | None (no bypass into `APPROVED`/`DISPATCHED`; releases reservation if `APPROVED`). |
| **Dispatch (`DISPATCHED`)** | `POST /api/transfers/{id}/dispatch` -> `transition(DISPATCH)` | `stock_transfer_events ('DISPATCH', actor)` + `warehouse_stock_movements.actor` | `transfer.dispatch` + `status == APPROVED` | Cannot bypass `APPROVED`. |
| **In-Transit (`IN_TRANSIT`)** | `POST /api/transfers/{id}/in-transit` -> `transition(IN_TRANSIT)` | `stock_transfer_events ('IN_TRANSIT', actor)` | `transfer.dispatch` + `status == DISPATCHED` | None |
| **Receive (`IN_TRANSIT`/`RECEIVED`)** | `POST /api/transfers/{id}/receive` -> `TransferService.receive` | `stock_transfer_receipts.actor` + `stock_transfer_events ('RECEIVE', actor)` + movements | `transfer.receive` + `status == IN_TRANSIT` + `Idempotency-Key` | Cannot bypass `APPROVED`/`DISPATCHED`. |
| **Complete (`COMPLETED`)** | `POST /api/transfers/{id}/complete` -> `transition(COMPLETE)` | `stock_transfer_events ('COMPLETE', actor)` | `transfer.receive` + `status == RECEIVED` | None |

### Direct Answers to Section 3 Verification Questions
1. **Original creator persisted?** **Yes** (`stock_transfers.created_by VARCHAR(160) NOT NULL`), immutable after `create()`. Submitter identity is persisted in `stock_transfer_events` (`action = 'SUBMIT'`).
2. **Approver identity reliably available?** **Yes** (`scope.actor()`, derived from validated JWT `sub`, guaranteed non-blank `<= 160` chars by `WarehouseSecurity.requiredClaims`). Under M1 local auth, `sub` is an immutable `usr-<uuid>`, not a mutable username.
3. **Backend prevents self-approval?** **No** (`Existing behavior`). Neither `TransferController` nor `TransferService` compares `scope.actor()` against `created_by` or `SUBMIT` actor.
4. **Concurrent requests bypass risk?** Under `lockTransfer` (`SELECT id FROM stock_transfers WHERE id = :id FOR UPDATE` at `TransferService.java:228`), concurrent `APPROVE`/`CANCEL`/`SUBMIT`/`REJECT` calls on the same transfer are serialized at row lock acquisition. Once `transition` checks maker-checker **after** `lockTransfer`, concurrent self-approval or race-before-submit cannot bypass it.
5. **Protected at service layer vs controller/UI?** Currently NO protection exists at any layer. Enforcing inside `TransferService.transition` (not merely filtering `Detail.actions` in UI) is mandatory; `TransferService.detail` should ALSO hide `APPROVE` (and `REJECT` if symmetric) from `Detail.actions` when `scope.actor()` is creator/submitter.
6. **Can `SUPER_ADMIN` bypass?** Not once enforced universally in `TransferService.transition` (our recommendation checks subject equality cleanly without any role or permission exemption!).
7. **System-driven transitions / expiry separate?** Yes — transfers have NO automated expiry scheduler; only `ReservationExpiry` runs as `"system"`. Because `transfer.*` actions always run from authenticated user JWTs (`scope.actor()`), system actions cannot collide.
8. **Data model sufficiency (`V4`) vs additive migration:** `V4` **already contains** `stock_transfers.created_by` and `stock_transfer_events(transfer_id, action, actor)`. Checking `transfer.createdBy().equals(scope.actor())` **plus** querying latest `'SUBMIT'` actor in `stock_transfer_events` inside `TransferService.transition` requires **no mandatory schema change**. Adding optional denormalized `submitted_by` / `approved_by` columns later (`V17+`) is purely a reporting optimization (`Deferred / requires team coordination`).
9. **Existing API & tests impacted by maker-checker enforcement:** Enabling `approver != creator/submitter` (`403`) breaks 4 single-actor test suites unless coordinated to dual actors:
   - [`scripts/test_transfer_api.py`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/scripts/test_transfer_api.py) (`self.manager` creates, submits, approves, and rejects in `test_01`–`test_04`)
   - [`scripts/test_reservation_api.py`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/scripts/test_reservation_api.py) (`test_reservation_and_transfer_cannot_both_claim_same_stock`, line 107–115)
   - [`scripts/test_cross_module_api.py`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/scripts/test_cross_module_api.py) (`test_partial_transfer_becomes_project_stock_and_dispatch`, line 75–79)
   - [`frontend/tests/transfers.spec.ts`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/tests/transfers.spec.ts) (`WAREHOUSE_E2E_MANAGER_TOKEN` signs in once and clicks Create -> Submit -> Approve, line 5–16)

---

## 4. Recommended Backend Maker-Checker Design

- **Recommendation Label:** *Proposed recommendation — Requires user approval + Member 3 / team test alignment (`DEC-09`).*
- **Enforcement Rule inside `TransferService.transition(WarehouseScope scope, long id, Action action, ...)`:**
  1. Keep `lockTransfer(scope, id)` (`FOR UPDATE`) and `Action.allowedFrom(transfer.status())` first.
  2. When `action == Action.APPROVE` *(and `Action.REJECT` if symmetric self-review blocking is approved — recommend blocking `APPROVE` strictly, and optionally `REJECT` so creators use `CANCEL` instead)*:
     - Look up `latestSubmitter = db.sql("SELECT actor FROM stock_transfer_events WHERE transfer_id = :id AND action = 'SUBMIT' ORDER BY id DESC LIMIT 1")`.
     - Reject with `403 FORBIDDEN` (`"Transfer approver must differ from the creator and submitter."`) if `scope.actor().equalsIgnoreCase(transfer.createdBy())` **or** `latestSubmitter.filter(s -> s.equalsIgnoreCase(scope.actor())).isPresent()`.
  3. Apply **universally** — zero exemption for `warehouse.all` or `SUPER_ADMIN`.
  4. In `TransferService.detail(Transfer transfer, Set<String> permissions, String actor)`: suppress `APPROVE` (and `REJECT` if symmetric) from returned `Detail.actions` when `actor` is creator or latest submitter so M3 UI aligns cleanly with `403` enforcement.
  5. Keep `approve` transaction (`@Transactional`, `lockActiveWarehouses` -> `InventoryStockService.reserveForTransfer`) completely atomic.

---

## 5. Scope, Creation & Permission Alignment Analysis

### 5.1 Separating Global Scope, Resource Creation, Assignment & Operations

| Capability Type | Current Mechanism (`Existing behavior`) | Observed Coupling / Defect | Proposed Recommendation |
| :--- | :--- | :--- | :--- |
| **Global Read/Manage Scope** | `warehouse.all`, `project.all` | Bypasses row-level `warehouse_ids` / `project_ids` isolation AND is overloaded to gate creation (`POST /api/warehouses`, `POST /api/projects`) + project manager reassignment. | Retain `warehouse.all` and `project.all` **strictly** for organization-wide visibility bypass (`WarehouseScope.canAccess`, `ProjectController.Access.filter`). *Requires user approval (`DEC-06`).* |
| **Resource Creation** | `warehouse.manage` + `warehouse.all` (`WarehouseScope.requireCreation`); `project.manage` + `project.all` (`ProjectController.create`) | `PROJECT_MANAGER` cannot create projects (`403`) without gaining `project.all` (which breaks all project confidentiality). Scoped `WAREHOUSE_MANAGER` cannot create sites without `warehouse.all`. | Introduce dedicated `warehouse.create` and `project.create` permissions (`DEC-06`, unseeded until approved) and add `canCreate` flags decoupled from `*.all` (`WorkspaceAccess`, `ProjectController`). **Note on scoped creators:** `ProjectController.create` already supports scoped creators cleanly if `managerSubject = actor` (via `manager_subject = :actor` in `Access.filter()`); for `warehouse.create`, scoped creation requires either `warehouses.manager_subject = actor` visibility fallback or DB scope insertion + token refresh (`Requires team coordination`). |
| **Assigned Resource Management** | `warehouse.manage` + `warehouse_ids`; `project.manage` + `user_project_scopes` / `manager_subject` | Safely isolated per site/project as long as `*.all` is not granted unnecessarily. | Keep row-level `user_warehouse_scopes`, `user_project_scopes`, and `manager_subject` unchanged (`Approved behavior`). |
| **Operational Stock/Workflow Execution** | `transfer.*`, `bom.manage`, `reservation.*`, `dispatch.manage`, future M2 `inventory.receive` / `inventory.issue`, gated `inventory.adjust` | Clean operational verbs, except `dispatch.manage`, `transfer.create` (`PROJECT_MANAGER`), `recommendations.approve` (`DEC-07`), and `transfer.approve` (`DEC-09`) need final role ownership & maker-checker sign-off. | Keep operations distinct from `warehouse.all`/`project.all` and resolve role ownership explicitly below. |

> **Compatibility Constraint:** Do NOT alter JWT claim formats (`permissions`, `warehouse_ids`, `project_ids`, `roles`, `uid`, `tv`, `sub`) or `warehouse_token.py` dev-token semantics during Batch 4D/4E.

---

## 6. Per-Permission Enforcement & Proposed Role Alignment (7 Functional Roles)

*Governance notice: No role grant below is deployed in DB yet (`V13.role_permissions` remains empty at `0` rows). Each entry distinguishes `Existing behavior` (reflecting Batch 4D code where implemented), `Approved decision`, `Requires user approval / Pending V14`, and `Deferred / requires team coordination`.*

| Permission | Current Enforcement (`Existing behavior`) | Current Seeded Grants (`V13`) | Safe to Grant in `V14`? | Approved Policy / Deferred Role Matrix Status |
| :--- | :--- | :--- | :--- | :--- |
| `users.read`, `users.manage`, `roles.manage` | `UserController`, `RoleController`, `PermissionController`, `WarehouseSecurity` | None in `V13` | **Yes** (`Track A`) | `SUPER_ADMIN` only (*Proposed recommendation — Track A `V14` candidate*). |
| `catalog.read` | `CatalogController`, `WarehouseSecurity` | None in `V13` | **Yes** (`Track A`) | All 7 roles (*Proposed recommendation — Track A `V14` candidate; cost `unitPrice` remains gated by `inventory.cost.read`*). |
| `catalog.manage` | `CatalogController`, `WarehouseSecurity` | None in `V13` | **Yes** (`Approved DEC-04`) | **Approved initial safety policy (`DEC-04`):** `SUPER_ADMIN` only initially (`INVENTORY_MANAGER` remains on `catalog.read`). DB seeding pending `V14`. |
| `inventory.read` | `InventoryController`, `WarehouseSecurity`, `WorkspaceAccess` | None in `V13` | **Yes** (`Track A`) | All 7 roles (*Proposed recommendation; row-scoped via `warehouse_ids` unless `warehouse.all`; valuation redacted without `inventory.cost.read`*). |
| `inventory.cost.read` | `WarehouseScope`, `LocalWarehouseInventory`, `InventoryCsv`, `InventoryService`, `CatalogService` | None in `V13` | **Yes (`DEC-10` code complete)** | **Approved initial policy (`DEC-02`):** `SUPER_ADMIN` only initially (`DENY` for `WAREHOUSE_MANAGER`, `PROJECT_MANAGER`, `SALES_EXECUTIVE`); non-admin eligibility (`INVENTORY_MANAGER`, `PROCUREMENT_MANAGER`, `MANAGEMENT_VIEWER`) remains **Deferred**. DB seeding pending `V14`. |
| `warehouse.read` | `WarehouseSecurity`, `WarehouseController`, `TransferController`, `InsightsService`, `ProjectStock`, `ProjectReservationInventory` | None in `V13` | **Yes (`DEC-10` closed cost risk)** | `SUPER_ADMIN` (`Track A`), plus **Proposed recommendation (`Pending V14 approval`)**: unlock for `INVENTORY_MANAGER`, `WAREHOUSE_MANAGER`, `PROJECT_MANAGER`, `MANAGEMENT_VIEWER` (`DEC-10` enforced server-side). `PROCUREMENT_MANAGER` / `SALES_EXECUTIVE` remain **Deferred (`DEC-05`)**. |
| `warehouse.manage` | `WarehouseSecurity`, `WarehouseController` | None in `V13` | **Yes** | `SUPER_ADMIN`, `WAREHOUSE_MANAGER` (scoped via `user_warehouse_scopes`) (*Proposed recommendation*). |
| `warehouse.all` | `WarehouseScope` (all-sites bypass only; decoupled from creation in Batch 4D) | None in `V13` | **Only for `SUPER_ADMIN`** | **Approved initial safety policy:** `SUPER_ADMIN` only; `INVENTORY_MANAGER`: **Deferred (`DEC-11`)** (explicit scopes default); all other roles `DENY`. |
| `warehouse.create` | **Implemented (Batch 4D):** `WarehouseSecurity`, `WarehouseScope.requireCreation`, `WorkspaceAccess`, `WarehouseService.create` | None in `V13` | **Yes (`Approved DEC-06`)** | **Approved & Implemented (`DEC-06`):** Independent creation right assigning creator `user_warehouse_scopes` transactionally. Candidate `V14` role grant (`WAREHOUSE_MANAGER` / `SUPER_ADMIN`) awaits Batch 4E `V14` finalization. |
| `transfer.create` | `TransferService`, `TransferController`, `BomController` | None in `V13` | **Yes (`Approved DEC-07`)** | **Approved policy (`DEC-07`):** `WAREHOUSE_MANAGER` (plus `SUPER_ADMIN` per Track A). DB grant pending `V14`. |
| `transfer.approve` | **Implemented (Batch 4D):** `TransferModels.Action` (`APPROVE`, `REJECT`), `TransferService` maker-checker (`actor != createdBy` under `FOR UPDATE`; `CANCEL` retained) | None in `V13` | **Yes (`Approved DEC-07/09`)** | **Approved & Code-Enforced (`DEC-09` + `DEC-07`):** `WAREHOUSE_MANAGER` (with creator-based maker-checker blocking self-approve/self-reject universally, incl. `SUPER_ADMIN`). Submitter-vs-creator case remains a deferred follow-up (§3.1). DB grant pending `V14`. |
| `transfer.dispatch`, `transfer.receive` | `TransferModels.Action` (`DISPATCH`/`IN_TRANSIT`, `RECEIVE`/`COMPLETE`) | None in `V13` | **Yes** | `SUPER_ADMIN`, `WAREHOUSE_MANAGER` (*Proposed recommendation*). |
| `project.read` | `WarehouseSecurity`, `ProjectController`, `InsightsService`, reservation/dispatch filters | None in `V13` | **Yes** | `SUPER_ADMIN`, `PROJECT_MANAGER`, `MANAGEMENT_VIEWER` (*Proposed recommendation*). |
| `project.manage` | `WarehouseSecurity`, `ProjectController`, `BomController`, `RecommendationController` | None in `V13` | **Yes** | `SUPER_ADMIN`, `PROJECT_MANAGER` (*Proposed recommendation*). |
| `project.all` | `ProjectController.Access` (all-projects bypass + foreign manager assignment; decoupled from creation in Batch 4D) | None in `V13` | **Only for `SUPER_ADMIN`** | **Approved initial safety policy:** `SUPER_ADMIN` only; **DENY** for `PROJECT_MANAGER` & `MANAGEMENT_VIEWER` (`DEC-06`, `DEC-08`). |
| `project.create` | **Implemented (Batch 4D):** `WarehouseSecurity`, `ProjectController.create` / `overview`, `Projects.tsx` optional manager inputs | None in `V13` | **Yes (`Approved DEC-06`)** | **Approved & Implemented (`DEC-06`):** Split from `project.all`, defaults `manager_subject = creator`. Candidate `V14` role grant (`PROJECT_MANAGER` / `SUPER_ADMIN`) awaits Batch 4E `V14` finalization. |
| `bom.manage`, `reservation.create`, `reservation.release` | `BomController`, `ReservationController` | None in `V13` | **Yes** | `SUPER_ADMIN`, `PROJECT_MANAGER` (*Proposed recommendation*). |
| `dispatch.manage` | `DispatchController` (allocate, cancel allocation, record project dispatch) | None in `V13` | **Yes (`Approved DEC-07`)** | **Approved policy (`DEC-07`):** `WAREHOUSE_MANAGER` (plus `SUPER_ADMIN` per Track A). DB grant pending `V14`. |
| `recommendations.read` | `RecommendationController` | None in `V13` | **Yes** | `SUPER_ADMIN`, `PROJECT_MANAGER`, `MANAGEMENT_VIEWER` (*Proposed recommendation*). |
| `recommendations.approve` | `RecommendationController` | None in `V13` | **Yes (`Approved DEC-07`)** | **Approved policy (`DEC-07`):** `PROJECT_MANAGER` (plus `SUPER_ADMIN` per Track A). DB grant pending `V14`. |
| `inventory.adjust` | Service-only `InventoryStockService.adjustStock`; no REST endpoint (`DEC-01`) | None in `V13` | **NO (`DEC-01` deferred)** | **Deferred:** Until adjustment threshold / approval workflow policy (`DEC-01`) is approved. |
| `inventory.receive`, `inventory.issue` | Service-only `InventoryStockService` (`receiveStock`, `issueStock`); no REST endpoint (`DEC-03`) | None in `V13` | **NO (`DEC-03` deferred / M2)** | **Deferred (`TBD (M2)`):** Until Member 2 confirms GRN & Sales contracts (`Phase 5B`). |
| `audit.read` | No HTTP endpoint yet (`GATE-03` + `DEC-12` deferred) | None in `V13` | **NO (`DEC-12` deferred)** | **Deferred:** Until planned `V15 audit_logs` table (`GATE-03`) and category/row scoping (`DEC-12`, `DEC-08`) are approved. |

---

## 7. M1 / M2 / M3 Ownership Boundaries

- **Member 1 Owned:** `Auth`/`RBAC` runtime, JWT issuance (`JwtTokenService`), `user_warehouse_scopes` & `user_project_scopes` persistence, `/api/catalog/**`, `/api/inventory/**`, `InventoryStockService`, audit abstraction, and unified `V13` / planned `V14`–`V17` migration coordination (`GATE-01`..`GATE-08`).
- **Member 3 Owned (Coordinated Batch 4D/4E):** `TransferService.transition` / `Detail.actions` maker-checker (`DEC-09`), `WarehouseScope.requireCreation` / `ProjectController.create` / `WorkspaceAccess` creation split (`DEC-06`), M3 API/Playwright dual-actor & scope test updates, and `Projects.tsx` optional manager input alignment.
- **Member 2 Owned (Blocked until Phase 5B):** `inventory.receive`, `inventory.issue`, procurement/sales roles & contracts (`DEC-03`), `DEC-05` (`PROCUREMENT_MANAGER` / `SALES_EXECUTIVE` `warehouse.read` need).

---

## 8. Implementation Plan & Applied Batch 4D Changes

### 8.1 Pre-Implementation Plan *(Historical Pre-Approval Snapshot — Implemented in §8.3)*
1. **Maker-Checker (`DEC-09`):** Planned updating `TransferService.transition` and `TransferService.detail` (`Detail.actions`), plus dual-actor updates in `test_transfer_api.py`, `test_reservation_api.py`, `test_cross_module_api.py`, and `transfers.spec.ts`. *(Approved scope: creator-only check on `APPROVE` and `REJECT`; submitter-vs-creator nuance retained as deferred follow-up in §3.1.)*
2. **Creation Split (`DEC-06`):** Planned adding `warehouse.create` & `project.create` checks in `WarehouseScope.requireCreation()`, `WorkspaceAccess.session()`, `ProjectController.create()`, `ProjectController.overview()`, scoped-creator handling, and updates to `WarehouseRulesTest`, `test_warehouse_api.py`, `test_project_api.py`.

### 8.2 Schema / Migration Impact *(Coordinated `V12`–`V17`)*
- **Maker-Checker (`DEC-09`):** **No new table/column strictly required** (`V4.stock_transfers.created_by` and `stock_transfer_events` already persist both creator and submitter). Optional denormalized `submitted_by`/`approved_by` columns can wait or be omitted (`Deferred / requires team coordination`).
- **Permissions & Seed (Planned `V14` / Batch 4E — Not Created Yet):** Planned forward-only migration `V14__rbac_permissions_seed.sql` (following M2's `V12__supplier_management.sql` and M1's `V13__core_identity_rbac.sql`) to insert unseeded permission codes (`users.*`, `roles.manage`, `catalog.*`, `inventory.read`, `inventory.cost.read`, `warehouse.create`, `project.create`, plus M2's exact supplier permission definitions) and approved `role_permissions` (keeping M2 role grants separate). Zero modifications to `V1`–`V11`, M2 `V12`, or `V13`.

### 8.3 Batch 4D Implemented & Tested Changes
  - **[`WarehouseSecurity.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/WarehouseSecurity.java):** Added `POST /api/projects` -> `hasAuthority("project.create")` and `POST /api/warehouses` -> `hasAuthority("warehouse.create")` ahead of catch-all `project.manage` / `warehouse.manage` rules, and included `warehouse.create` / `project.create` in `/api/workspace`.
  - **[`WorkspaceAccess.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/WorkspaceAccess.java):** Updated `Session.canCreate` to evaluate `permissions.contains("warehouse.create")` (decoupled from `warehouse.all` and `warehouse.manage`).
  - **[`WarehouseScope.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/WarehouseScope.java) & [`WarehouseService.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/WarehouseService.java):** `WarehouseScope.requireCreation()` enforces `warehouse.create` (rejecting `warehouse.all` alone with `403`). `WarehouseService.overview()` returns `scope.canCreate()`, and `WarehouseService.create()` executes `assignCreatorScope(id, scope.actor())` inside the same transaction (`INSERT IGNORE INTO user_warehouse_scopes ... SELECT id, :warehouseId, :actor, UTC_TIMESTAMP(6) FROM users WHERE subject = :actor`). Local JWT `/api/auth/refresh` includes the new warehouse in `warehouse_ids`, and [`WarehouseForm.tsx`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/warehouse/WarehouseForm.tsx) / [`main.tsx`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/main.tsx) / [`frontend/src/auth/api.ts`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/auth/api.ts) refresh local sessions immediately after creation before navigating. *(Limitation: stateless `soledify-development` dev tokens without `warehouse.all` do not refresh claims post-create.)*
  - **[`ProjectController.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/project/ProjectController.java) & [`Projects.tsx`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/projects/Projects.tsx):** `Access` and `Overview.canCreate` evaluate `project.create`; `create()` requires `project.create` (not `project.all`), defaults `manager_subject` to `access.actor` (and `manager_name` from `users.display_name` / `access.actor`) when omitted/blank, and rejects explicit foreign `managerSubject` assignments with `403 FORBIDDEN` unless `project.all` is held. In `Projects.tsx`, `managerName` and `managerSubject` inputs are optional when creating a project while remaining `required` (with preserved defaults) when editing an existing project.
  - **[`TransferService.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/TransferService.java):** `transition()` checks `isCreatorRestricted(action, transfer, scope.actor())` after `lockTransfer` (`FOR UPDATE`) and `allowedFrom(status)`, returning HTTP `403` `ProblemDetail` when the creator attempts `APPROVE` or `REJECT` regardless of `SUPER_ADMIN` or `warehouse.all`. `detail(WarehouseScope, Transfer, Set<String>)` suppresses `APPROVE`/`REJECT` from `Detail.actions` for the creator while keeping `CANCEL`.

### 3.1 Submitter vs. Creator Nuance (`Existing behavior` Preserved)
- In `TransferService.transition()`, `SUBMIT` requires `transfer.create` and does not restrict `SUBMIT` to `transfer.createdBy()`. Therefore, a second `transfer.create` user can submit another user's draft (so `stock_transfer_events` `'SUBMIT'` actor can differ from `stock_transfers.created_by`).
- Per the approved Batch 4D policy (`DEC-09`), backend enforcement checks `stock_transfers.created_by` (the original creator) for `APPROVE` and `REJECT` rather than silently expanding the policy to also block distinct submitters. **Security implication:** If a workflow allows User A to save a draft and User B (`transfer.create`) to submit it, User B is not blocked by creator-only checks from also approving/rejecting User A's draft; blocking both creator and latest `SUBMIT` actor remains an explicit follow-up option if team policy later requires dual control on submitters too.

### 3.2 Approved Policy Matrix vs. Pending Database Deployment (Batch 4E)
- **Approved Policies Recorded (Code-Enforced Where Applicable, Pending Batch 4E DB Seeding):**
  - `DEC-09` (maker-checker on `APPROVE`/`REJECT` vs `created_by`, `CANCEL` retained, universal incl. `SUPER_ADMIN`), `DEC-06` (`warehouse.create` & `project.create`), `DEC-07` (`transfer.create` & `transfer.approve` & `dispatch.manage` -> `WAREHOUSE_MANAGER`; `recommendations.approve` -> `PROJECT_MANAGER`), and initial safety policies (`catalog.manage`, `inventory.cost.read`, `warehouse.all`, `project.all` -> `SUPER_ADMIN` only initially; `MANAGEMENT_VIEWER` read-only and explicitly scoped; `warehouse.read` never implies `inventory.cost.read`).
- **Database Grant Deployment Distinction & Agreed Sequence (`V12`–`V17`):** M2 keeps `V12__supplier_management.sql` (`checksum: -742688077`, `SHA-256: 6EFDFB2D43003156FD56F4E309D8914C1A375588E3A88EFF7E1987EBB0BC4B09`), and M1's `V13__core_identity_rbac.sql` (`SHA-256: 7D297B8A90A5EEB558186DC9B75456F48291C2BCA6899961A9A9D7BC2AA46D97`) retains `0` `role_permissions` rows. Planned migrations `V14` (Track A RBAC permission seeds incl. M2 exact supplier permission definitions, keeping role grants separate), `V15` (audit logs), `V16` (catalogue lifecycle), and `V17` (inventory service ledger) are **planning entries only (not created)**. Combined fresh/upgrade DB verification awaits integration (`soledify_auth_test` / `soledify_auth_upgrade_test` ran prior to `V12 -> V13` renumbering).

---

## 9. Batch 4D Verification Summary (Passed After Final Edits)

- **Offline Backend Suite (`mvn -B -o -DargLine="-javaagent:.../byte-buddy-agent-1.17.8.jar" test` / `package`):** `52` total (`44` passed across 13 unit classes including `TransferMakerCheckerTest` `1/1` & `WarehouseRulesTest` `7/7`, `8` MySQL ITs skipped offline when `SOLEDIFY_MYSQL_IT` unset; `test` re-verified after `V12 -> V13` rename). *(Note: an earlier offline Maven run without explicit `-javaagent` stalled on `AuthAndRbacTest` due to Windows sandbox blocking Mockito/ByteBuddy self-attach pipe.)*
- **Real MySQL 8.4 Integration Tests (historical pre-coordination `soledify_auth_test:3307`, `SPRING_PROFILES_ACTIVE=dev`, `SOLEDIFY_MYSQL_IT=true`):** `8/8` passed (`InventoryMySqlIntegrationTest` `3/3`, `Phase4M3MySqlIntegrationTest` `5/5`, verifying creator self-approve/self-reject `403`, `SUPER_ADMIN` & `warehouse.all` non-bypass, concurrent `APPROVE` under `FOR UPDATE`, `warehouse.create` -> `user_warehouse_scopes` + `/api/auth/refresh` `warehouse_ids` claim, and `project.create` default `manager_subject`). *Note: ran prior to M2 `V12` integration; combined `V12 (M2) -> V13 (M1)` MySQL IT verification awaits Batch 4E.*
- **All 13 Python API Suites (historical pre-coordination `soledify_auth_upgrade_test:3307`):** `38` tests (`37` passed across `test_auth_rbac_api.py`, `test_transfer_api.py`, `test_warehouse_api.py`, `test_project_api.py`, `test_reservation_api.py`, `test_cross_module_api.py`, and all other M1/M3 suites; `1` skipped `test_second_dispatch_write_failure_rolls_back_and_same_key_retries` on Windows without `SOLEDIFY_TEST_DB_SOCKET`).
- **Frontend Checks (`npm.cmd run typecheck`, `lint`, `build`):** Re-verified cleanly in sequence after `Projects.tsx` manager-field alignment (see `frontend` build verification).
- **Playwright E2E (`npx.cmd playwright test --workers=1`, historical pre-coordination `soledify_auth_upgrade_test:3307`, Chrome):** `17` passed across all 13 specs (`warehouses.spec.ts` `3/3`, dual-actor `transfers.spec.ts` `1/1`, `projects.spec.ts` `1/1`, `reservations.spec.ts` `1/1`, `dispatches.spec.ts` `1/1`, `bom.spec.ts` `1/1`, `readiness.spec.ts` `1/1`, `recommendations.spec.ts` `1/1`, `insights.spec.ts` `1/1`, `cross-module.spec.ts` `1/1`, `catalog.spec.ts` `2/2`, `inventory.spec.ts` `2/2`, and `auth.spec.ts` dev-token test `1/1`); `2` `auth.spec.ts` credential tests skipped because `SOLEDIFY_E2E_AUTH_USER`/`PASSWORD` were omitted to keep `V13.role_permissions` unseeded (`0` manual DB role grants).

---

## 10. Post-Batch 4D Status: Approved vs. Deferred Decisions & Follow-Ups

| Category | Decision / Item | Current State & Remaining Scope |
| :--- | :--- | :--- |
| **Approved & Implemented (`DEC-09`)** | Universal maker-checker on transfers | Creator (`created_by`) cannot `APPROVE` or `REJECT` (incl. `SUPER_ADMIN` / `warehouse.all`); `CANCEL` retained; enforced under `FOR UPDATE`; UI hides `APPROVE`/`REJECT` for creator. |
| **Approved & Implemented (`DEC-06`)** | `warehouse.create` & `project.create` separation | Split from `warehouse.all` / `project.all`; transactional `user_warehouse_scopes` + `/api/auth/refresh`; `project.create` defaults `manager_subject = creator`; `Projects.tsx` creation form leaves manager inputs optional. DB permission seeding awaits planned `V14`. |
| **Approved & Policy Recorded (`DEC-07`, `DEC-04`, Initial Safety)** | Role ownership & initial `SUPER_ADMIN`-only policies | `transfer.create`, `transfer.approve`, `dispatch.manage` -> `WAREHOUSE_MANAGER`; `recommendations.approve` -> `PROJECT_MANAGER`; `catalog.manage`, `inventory.cost.read`, `warehouse.all`, `project.all` -> `SUPER_ADMIN` only initially. DB `role_permissions` seeding awaits Batch 4E (`V14`). |
| **Approved & Implemented (`DEC-10`)** | Warehouse cost redaction | Server-side `inventory.cost.read` gating in `LocalWarehouseInventory`, `WarehouseModels`, `InventoryCsv`, and `Overview.tsx`. |
| **Deferred Follow-Up (`DEC-09` Nuance)** | Distinct submitter vs. creator on transfers | A second `transfer.create` user can `SUBMIT` User A's draft without being blocked by creator-only checks on `APPROVE`/`REJECT`. Retain creator-only rule for Batch 4D; address dual submitter control only if future policy requires it. |
| **Deferred Decisions (`Batch 4E / Phase 5+`)** | Unresolved policy & cross-module gates | `DEC-01` (`inventory.adjust`), `DEC-02` (non-admin `inventory.cost.read`), `DEC-03` (M2 `inventory.receive`/`issue` & supplier role grants), `DEC-05` (Procurement/Sales `warehouse.read`), `DEC-08` (`MANAGEMENT_VIEWER` `audit.read` & scopes), `DEC-11` (`INVENTORY_MANAGER` `warehouse.all`), `DEC-12` (`audit.read` categories/scoping), and combined `V12 -> V13 -> V14` DB testing (`GATE-06`). |

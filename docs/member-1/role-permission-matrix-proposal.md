# Member 1 — Role-Permission Matrix & RBAC Proposal (Security-Corrected Revision)

**Status:** Proposed Revision — Pending Explicit User Approval & ChatGPT Review (Read-Only Analysis; Not Yet Approved, Seeded, or Implemented)  
**Branch:** `feature/core-inventory` (baseline `72af625`)  
**Primary Authority:** `Soledify_Member_1_Primary_Development_Guide.docx` (§2.2, §3, §4, §9, §10, §17)  
**Design & Schema Context:**  
- [authentication-rbac-design.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/authentication-rbac-design.md)  
- [authentication-rbac-database.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/authentication-rbac-database.md)  
- [V13__core_identity_rbac.sql](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/resources/db/migration/V13__core_identity_rbac.sql) *(renamed byte-for-byte from `V12__core_identity_rbac.sql` to preserve M2's `V12__supplier_management.sql`)*

---

## 1. Classification Legend

Every statement, permission assignment, and design choice in this proposal uses one of five classifications:

| Label | Meaning |
| :--- | :--- |
| **Documented requirement** | Explicitly required by `Soledify_Member_1_Primary_Development_Guide.docx` or `EDI-DOCS.docx` (not yet seeded into `role_permissions`). |
| **Existing implementation constraint** | Already enforced in Member 3 backend/frontend code or seeded in `V13__core_identity_rbac.sql`. |
| **Approved architecture decision** | Prior Phase 1 architectural/schema decision recorded in `authentication-rbac-design.md` and `authentication-rbac-database.md` (does NOT pre-approve any `role_permissions` mapping). |
| **Proposed implementation detail** | Member 1 RBAC proposal within documented constraints; **requires explicit user approval** before any planned `V14` seeding or implementation. |
| **Unresolved decision** | Policy question, M2 contract dependency, or M3 coordination item (`TBD`) that MUST remain unseeded and deferred (`V14+` / `V18+`) until closed. |

> **Core Governance Rule:** No `role_permissions` mapping in this document is already approved or seeded. Every proposed `V14` assignment remains a **candidate requiring explicit user approval**, no `TBD` or coordination-dependent assignment may enter `V14`, and every role—including `SUPER_ADMIN`—receives permissions strictly through explicit database rows in `role_permissions` rather than automatic wildcards.

---

## 2. Preserved Roles & Responsibilities (7 Seeded Roles)

All seven functional roles defined in `Soledify_Member_1_Primary_Development_Guide.docx` (§2.2) (**Documented requirement**) and seeded unchanged in `V13__core_identity_rbac.sql` (`roles`, lines 118–125) (**Existing implementation constraint**) are preserved:

> **DB-Backed RBAC Constraint (§2.2 — Documented requirement):**  
> *"Do not hardcode assumptions that every company will use these exact roles. Store role-permission relationships in the database or the existing authorization provider. Keep role names and permission codes documented and stable."*  
> Backend authorization checks MUST validate **permission authorities** (`hasAuthority(...)`), never hardcoded role names (`hasRole(...)`).

| Role Code (`V13`) | Display Name (§2.2) | Documented Access Responsibilities (§2.2) | Initial Scope & Capability Posture |
| :--- | :--- | :--- | :--- |
| `SUPER_ADMIN` | Super Admin | *"User/role administration and all system permissions."* | Receives **approved permissions via database-backed `role_permissions` mappings** (not automatic access to unresolved/future permissions). `transfer.approve` deferred (`DEC-09`); `catalog.manage` is a proposed initial policy requiring user approval (`DEC-04`). |
| `INVENTORY_MANAGER` | Inventory Manager | *"Read catalogue and stock; manage stock adjustments subject to approval policy; view inventory reports."* | **Explicit `user_warehouse_scopes` default** while `DEC-11` (`warehouse.all`) is open; `warehouse.read` deferred pending `DEC-10`; `catalog.manage` denied initially (`DEC-04`); `inventory.adjust` deferred pending `DEC-01`. |
| `WAREHOUSE_MANAGER` | Warehouse Manager | *"Read warehouse stock and execute only permitted warehouse operations; Member 3 owns transfer workflow."* | Strictly scoped via `user_warehouse_scopes`; `warehouse.read` deferred pending `DEC-10`; `transfer.approve` deferred until M3 implements and tests backend maker-checker enforcement (`DEC-09`). |
| `PROJECT_MANAGER` | Project Manager | *"Read product availability and project-related material status; Member 3 owns project workflow."* | Scoped via `manager_subject` / `user_project_scopes` + `user_warehouse_scopes`. `warehouse.read` deferred pending `DEC-10`. **No `project.all` workaround**; **cannot currently create projects** until M3 implements `project.create` (`DEC-06`). |
| `PROCUREMENT_MANAGER` | Procurement Manager | *"Read product master and availability; Member 2 owns purchase/procurement actions."* | Read-only catalog and core availability (`catalog.read`, `inventory.read`); `warehouse.read` deferred (`DEC-05` / `DEC-10`); `inventory.receive` and M2 procurement actions `TBD (M2)`. |
| `SALES_EXECUTIVE` | Sales Executive | *"Read product catalogue and permitted availability; Member 2 owns sales actions."* | Read-only catalog and permitted availability (`catalog.read`, `inventory.read` + `user_warehouse_scopes`); `warehouse.read` deferred (`DEC-05` / `DEC-10`); `inventory.issue` and M2 sales actions `TBD (M2)`. |
| `MANAGEMENT_VIEWER` | Management / Viewer | *"Read-only dashboard and reports allowed by policy."* | Strictly read-only; **no automatic `warehouse.all` or `project.all` global scopes** (`DEC-08`); `warehouse.read` deferred pending `DEC-10`. |

---

## 3. Permission Inventory & Enforcement Audit

### 3.1 Preserved Existing Member 3 Permissions (`16` Seeded in `V13`) + Batch 4D Creation Splits (`2` Code-Enforced, Awaiting `V14`)

All `16` original M3 permission codes remain preserved in `V13__core_identity_rbac.sql` (**Existing implementation constraint**), alongside `warehouse.create` and `project.create` implemented in Batch 4D (`DEC-06`, awaiting `V14` permission seeding):

| # | Permission Code | Exact Code Enforcement Points Observed | Current Coupling, Batch 4D Status & Governance |
| :---: | :--- | :--- | :--- |
| 1 | `warehouse.read` | `WarehouseSecurity.java`, `WarehouseController`, `TransferController`, `ProjectReservationInventory`, `ProjectStock`, `InsightsService` | **Cost exposure closed in code (`DEC-10`, Batch 4C):** Server-side `inventory.cost.read` redaction implemented in `LocalWarehouseInventory`, `WarehouseModels`, `WarehouseController`, `InventoryCsv`. Non-admin DB grant remains deferred pending `V14`. |
| 2 | `warehouse.manage` | `WarehouseSecurity.java` (PUT/POST `/api/warehouses/{id}`, `/deactivate`, `/locations`, warehouse GETs); `WarehouseScope`; `WorkspaceAccess` | Allows warehouse updates/locations in assigned warehouses (`POST /api/warehouses` split to `warehouse.create` in Batch 4D). Valuation fields gated by `inventory.cost.read` (`DEC-10`). |
| 3 | `warehouse.all` | `WarehouseScope.java` (`all = warehouse.all`, bypasses `warehouse_ids` read/manage isolation; no longer grants creation) | **Approved & Implemented (`DEC-06`, Batch 4D):** Global visibility only; does **not** permit `POST /api/warehouses` (`warehouse.create` required). Initial safety policy: `SUPER_ADMIN` only (DB grant pending `V14`). |
| 4 | `transfer.create` | `TransferController.java` (`/api/transfers/capabilities`), `TransferModels.Action` (`SUBMIT`, `CANCEL`), `TransferService.create`, `BomController` | Filter chain requires `warehouse.read` or `warehouse.manage`; `TransferService` requires both source & destination warehouses in `WarehouseScope`. **Approved policy (`DEC-07`):** `WAREHOUSE_MANAGER` (plus `SUPER_ADMIN` per Track A; DB grant pending `V14`). |
| 5 | `transfer.approve` | `TransferModels.Action` (`APPROVE`, `REJECT`), `TransferService.transition` & `detail` (creator-only maker-checker enforced under `FOR UPDATE`) | **Maker-checker approved & implemented (`DEC-09`, Batch 4D):** creator (`created_by`) gets `403` on `APPROVE`/`REJECT` (no `SUPER_ADMIN` or `warehouse.all` bypass) and `Detail.actions` omits `APPROVE`/`REJECT` while keeping `CANCEL`. **Approved policy (`DEC-07`):** `WAREHOUSE_MANAGER` (creator-vs-submitter nuance retained as deferred follow-up; DB grant pending `V14`). |
| 6 | `transfer.dispatch` | `TransferModels.Action` (`DISPATCH`, `IN_TRANSIT`) + `/api/transfers/**` + both warehouses in `WarehouseScope` | Warehouse outbound transfer dispatch. |
| 7 | `transfer.receive` | `TransferModels.Action` (`RECEIVE`, `COMPLETE`) + `/api/transfers/**` + both warehouses in `WarehouseScope` | Warehouse inbound transfer receipt. |
| 8 | `project.read` | `WarehouseSecurity.java` (project, reservation, allocation, dispatch, recommendation GETs); `InsightsService` | Controls project views plus project risk panel and demand forecast inputs in `InsightsService`. |
| 9 | `project.manage` | `WarehouseSecurity.java` (`PUT /api/projects/{id}`, `/api/projects/*/bom/**` mutations); `BomController`; `RecommendationController`; `ProjectController` | Paired with `bom.manage` for BOM writes and with `recommendations.read`/`recommendations.approve` for review requests (`POST /api/projects` split to `project.create` in Batch 4D). |
| 10 | `project.all` | `ProjectController.Access` (`global = project.all` bypasses `manager_subject = :actor OR id IN (:ids)` visibility; no longer grants creation) | **Approved & Implemented (`DEC-06`, Batch 4D):** Global visibility & foreign-manager assignment only; `POST /api/projects` requires `project.create`. Initial safety policy: `SUPER_ADMIN` only (DB grant pending `V14`). |
| 11 | `bom.manage` | `BomController.java` (`POST/PUT/DELETE /api/projects/{id}/bom`, `POST .../import`) | Always paired with `project.manage`. |
| 12 | `reservation.create` | `ReservationController.java` (`POST` and `PUT /api/projects/{id}/reservations`) | Requires project access (`project.read`/`project.manage`) + warehouse access (`warehouse.read`/`warehouse.manage` + `WarehouseScope` via `ProjectReservationInventory`). |
| 13 | `reservation.release` | `ReservationController.java` (`POST /api/projects/{id}/reservations/{id}/release`) | Releases active reservations back to available warehouse stock. |
| 14 | `dispatch.manage` | `DispatchController.java` (`POST /api/projects/{id}/allocations`, `POST .../allocations/{id}/cancel`, `POST /api/projects/{id}/dispatches`) | Requires project access (`project.read`/`project.manage`) and `WarehouseScope`. **Approved policy (`DEC-07`):** `WAREHOUSE_MANAGER` (DB grant pending `V14`). |
| 15 | `recommendations.read` | `RecommendationController.java` (`GET .../recommendations`, `GET .../reviews`) | Paired with `project.read` / `project.manage`. |
| 16 | `recommendations.approve` | `RecommendationController.java` (`POST .../reviews/{reviewId}/decision`; also satisfies `requireRead`) | Engineering/review sign-off authority. **Approved policy (`DEC-07`):** `PROJECT_MANAGER` (DB grant pending `V14`). |
| 17 | `warehouse.create` *(Batch 4D — Unseeded in `V13`, Pending `V14`)* | `WarehouseSecurity.java` (`POST /api/warehouses`, `/api/workspace`), `WarehouseScope.requireCreation`, `WorkspaceAccess.session`, `WarehouseService.create` | **Approved & Implemented (`DEC-06`, Batch 4D):** Decoupled from `warehouse.all`; transactionally inserts `user_warehouse_scopes` for local creator + refreshes local JWT. Candidate `V14` role grant awaits Batch 4E approval (`SUPER_ADMIN` / `WAREHOUSE_MANAGER` unfinalized). |
| 18 | `project.create` *(Batch 4D — Unseeded in `V13`, Pending `V14`)* | `WarehouseSecurity.java` (`POST /api/projects`, `/api/workspace`), `ProjectController.create` / `overview`, `Projects.tsx` | **Approved & Implemented (`DEC-06`, Batch 4D):** Decoupled from `project.all`; defaults `manager_subject = creator` when omitted and blocks foreign manager assignment unless `project.all` is held. Candidate `V14` role grant awaits Batch 4E approval (`SUPER_ADMIN` / `PROJECT_MANAGER` unfinalized). |

### 3.2 Member 1 Permissions (`11` Codes: `7` Implemented in Code, `4` Proposed/Deferred — None Seeded in `V13`, Awaiting Planned `V14`+)

Includes the `10` M1 codes from [authentication-rbac-design.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/authentication-rbac-design.md) plus **`inventory.cost.read`** (`0` seeded in `V13`; `7` enforced in M1/Batch 4C–4D runtime code: `users.read`, `users.manage`, `roles.manage`, `catalog.read`, `catalog.manage`, `inventory.read`, `inventory.cost.read`; `4` proposed/deferred: `inventory.receive`, `inventory.issue`, `inventory.adjust`, `audit.read` — bringing total unique documented permissions across §§3.1–3.2 to **`29`** [`16` in `V13` + `9` implemented in code awaiting `V14` + `4` proposed/deferred], plus M2's external supplier permission definitions to be registered in `V14` without inventing role grants):

| # | Permission Code | Track / Implementation Status | Intended Scope & Enforcement Meaning | Source / Governance Basis |
| :---: | :--- | :---: | :--- | :--- |
| 19 | `users.read` | **Track A (Code Implemented; Seed Pending `V14`)** | Read user list, profiles, assigned roles, and `user_warehouse_scopes` / `user_project_scopes`. | §2.2 (`SUPER_ADMIN`), §7.1 (**Implemented; `V14` seed requires approval**) |
| 20 | `users.manage` | **Track A (Code Implemented; Seed Pending `V14`)** | Create/update/deactivate users, assign/revoke roles and scopes, force token revocation (`tv` increment / session revoke). | §2.2 (`SUPER_ADMIN`), §7.1 (**Implemented; `V14` seed requires approval**) |
| 21 | `roles.manage` | **Track A (Code Implemented; Seed Pending `V14`)** | View/create/update custom roles and DB-backed `role_permissions` mappings. | §2.2 DB-backed RBAC, §7.1 (**Implemented; `V14` seed requires approval**) |
| 22 | `catalog.read` | **Track A (Code Implemented; Seed Pending `V14`)** | Read non-cost Product Master fields (SKUs, categories, UoMs, reorder levels, active/archived status). Cost fields gated by `inventory.cost.read`. | §2.3, §2.2 (**Implemented; `V14` seed requires approval**) |
| 23 | `catalog.manage` | **Track A (`DEC-04` Code Implemented; Seed Pending `V14`)** | Create/update/archive products, categories, UoMs, and reorder thresholds. **Approved initial safety policy (`DEC-04`, Batch 4D):** restricted to `SUPER_ADMIN` only initially (`INVENTORY_MANAGER` stays `catalog.read`). | §2.3, §7.2 (**Approved initial policy `DEC-04`; `V14` seed pending**) |
| 24 | `inventory.read` | **Track A (Code Implemented; Seed Pending `V14`)** | Read non-cost inventory quantities (`on_hand`, `reserved`, `available`), warehouse/bin breakdown, stock movements, and low-stock alerts. | §2.4, §3 (**Implemented; `V14` seed requires approval**) |
| 25 | `inventory.receive` | **Track C (`M2` — Deferred)** | Record inbound stock receipts (`STOCK_IN` / GRN-triggered stock credit). Deferred for **all** roles (`TBD (M2)`) until Member 2 confirms contracts. | §2.4, §9 (**Unresolved decision `DEC-03`**) |
| 26 | `inventory.issue` | **Track C (`M2` — Deferred)** | Record outbound non-transfer stock issues (`STOCK_OUT` / sales dispatch debit). Deferred for **all** roles (`TBD (M2)`) until Member 2 confirms contracts. | §2.4, §9 (**Unresolved decision `DEC-03`**) |
| 27 | `inventory.adjust` | **Track B (`DEC-01` — Deferred)** | Propose/apply stock adjustments (`ADJUSTMENT`) with reason code and immutable ledger entry. Deferred from planned `V14` until `DEC-01` approval threshold/workflow resolves. | §2.4, §2.2, §17 (**Unresolved decision**) |
| 28 | `audit.read` | **Track B (`DEC-12` — Deferred)** | Read centralized audit log records subject to category and scope filtering. Proposed policy decision deferred until `DEC-12` / `DEC-08` policy and audit-data scope rules are explicitly approved (`V15+`). | §4, §7 (**Proposed policy decision**) |
| 29 | `inventory.cost.read` | **Track B & D (`DEC-02` / `DEC-10` — Code Implemented; Seed Pending `V14`)** | Authorizes backend API serialization of `unit_cost`, `inventory_value`, and valuation rollups across M1 (`Catalog`, `Inventory`) and M3 (`LocalWarehouseInventory`, `InventoryCsv`). **Approved initial safety policy (`DEC-02` Batch 4D):** `SUPER_ADMIN` only initially; non-admin eligibility remains **Deferred**. | §3, §17, Batch 4C/4D (**Implemented; `V14` seed pending**) |

---

## 4. Revised Role–Permission Matrix (7 Roles × 29 Permissions)

### Cell Legend
- **`ALLOW (Doc)` / `ALLOW (M3)` / `ALLOW (Prop)`** — Proposed `V14` candidate (`0` rows seeded in `V13`); requires final Batch 4E `V14` approval before DB seeding.
- **`ALLOW (Approved DEC-07)` / `ALLOW (Approved Init)`** — Role policy approved in Batch 4D; DB seeding pending `V14`.
- **`DENY`** — Denied under least privilege.
- **`DENY (SCOPE)`** — Denied global override (`*.all`); access is strictly row-level scoped (`user_warehouse_scopes`, `user_project_scopes`, or `manager_subject`).
- **`TBD (...)`** — **Deferred / Unresolved (`Track B`, `Track C`, or `Pending V14 Approval`)**. Excluded from DB grants until resolved.

| Permission Code | `SUPER_ADMIN` | `INVENTORY_MANAGER` | `WAREHOUSE_MANAGER` | `PROJECT_MANAGER` | `PROCUREMENT_MANAGER` | `SALES_EXECUTIVE` | `MANAGEMENT_VIEWER` |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **M1 Identity & RBAC** | | | | | | | |
| `users.read` | `ALLOW (Doc)` | `DENY` | `DENY` | `DENY` | `DENY` | `DENY` | `DENY` |
| `users.manage` | `ALLOW (Doc)` | `DENY` | `DENY` | `DENY` | `DENY` | `DENY` | `DENY` |
| `roles.manage` | `ALLOW (Doc)` | `DENY` | `DENY` | `DENY` | `DENY` | `DENY` | `DENY` |
| **M1 Catalog, Core Inventory, Audit & Cost** | | | | | | | |
| `catalog.read` | `ALLOW (Doc)` | `ALLOW (Doc)` | `ALLOW (Prop)` | `ALLOW (Doc)` | `ALLOW (Doc)` | `ALLOW (Doc)` | `ALLOW (Prop)` |
| `catalog.manage` | `ALLOW (Prop)`** | `DENY` | `DENY` | `DENY` | `DENY` | `DENY` | `DENY` |
| `inventory.read` | `ALLOW (Doc)` | `ALLOW (Doc)` | `ALLOW (Doc)` | `ALLOW (Doc)` | `ALLOW (Doc)` | `ALLOW (Doc)`* | `ALLOW (Doc)` |
| `inventory.receive` | `TBD (M2)` | `TBD (M2)` | `TBD (M2)` | `TBD (M2)` | `TBD (M2)` | `TBD (M2)` | `TBD (M2)` |
| `inventory.issue` | `TBD (M2)` | `TBD (M2)` | `TBD (M2)` | `TBD (M2)` | `TBD (M2)` | `TBD (M2)` | `TBD (M2)` |
| `inventory.adjust` | `TBD (DEC-01)` | `TBD (DEC-01)` | `DENY` | `DENY` | `DENY` | `DENY` | `DENY` |
| `audit.read` | `TBD (DEC-12)` | `TBD (DEC-12)` | `DENY` | `DENY` | `DENY` | `DENY` | `TBD (DEC-08)` |
| `inventory.cost.read` *(Not Approved/Seeded)* | `TBD (DEC-02)` | `TBD (DEC-02)` | `DENY` | `DENY` | `TBD (DEC-02)` | `DENY` | `TBD (DEC-02)` |
| **M3 Warehouse & Transfers** | | | | | | | |
| `warehouse.read` | `ALLOW (Doc)` | `TBD (DEC-10)` | `TBD (DEC-10)` | `TBD (DEC-10)` | `TBD (DEC-05 / DEC-10)` | `TBD (DEC-05 / DEC-10)` | `TBD (DEC-10)` |
| `warehouse.manage` | `ALLOW (Doc)` | `DENY` | `ALLOW (M3)`*** | `DENY` | `DENY` | `DENY` | `DENY` |
| `warehouse.all` | `ALLOW (Approved Init)` | `TBD (DEC-11)` | `DENY (SCOPE)` | `DENY (SCOPE)` | `DENY (SCOPE)` | `DENY (SCOPE)` | `DENY (SCOPE)` |
| `warehouse.create` | `TBD (DEC-06 V14)` | `DENY` | `TBD (DEC-06 V14)` | `DENY` | `DENY` | `DENY` | `DENY` |
| `transfer.create` | `ALLOW (Doc)` | `DENY` | `ALLOW (Approved DEC-07)` | `DENY` | `DENY` | `DENY` | `DENY` |
| `transfer.approve` | `ALLOW (Approved DEC-09)` | `DENY` | `ALLOW (Approved DEC-07/09)` | `DENY` | `DENY` | `DENY` | `DENY` |
| `transfer.dispatch` | `ALLOW (Doc)` | `DENY` | `ALLOW (M3)` | `DENY` | `DENY` | `DENY` | `DENY` |
| `transfer.receive` | `ALLOW (Doc)` | `DENY` | `ALLOW (M3)` | `DENY` | `DENY` | `DENY` | `DENY` |
| **M3 Projects, BOM, Reservations, Recommendations** | | | | | | | |
| `project.read` | `ALLOW (Doc)` | `DENY` | `DENY` | `ALLOW (M3)` | `DENY` | `DENY` | `ALLOW (Prop)` |
| `project.manage` | `ALLOW (Doc)` | `DENY` | `DENY` | `ALLOW (M3)` | `DENY` | `DENY` | `DENY` |
| `project.all` | `ALLOW (Approved Init)` | `DENY` | `DENY` | `DENY (SCOPE)` | `DENY` | `DENY` | `DENY (SCOPE)` |
| `project.create` | `TBD (DEC-06 V14)` | `DENY` | `DENY` | `TBD (DEC-06 V14)` | `DENY` | `DENY` | `DENY` |
| `bom.manage` | `ALLOW (Doc)` | `DENY` | `DENY` | `ALLOW (M3)` | `DENY` | `DENY` | `DENY` |
| `reservation.create` | `ALLOW (Doc)` | `DENY` | `DENY` | `ALLOW (M3)` | `DENY` | `DENY` | `DENY` |
| `reservation.release` | `ALLOW (Doc)` | `DENY` | `DENY` | `ALLOW (M3)` | `DENY` | `DENY` | `DENY` |
| `dispatch.manage` | `ALLOW (Doc)` | `DENY` | `ALLOW (Approved DEC-07)` | `DENY` | `DENY` | `DENY` | `DENY` |
| `recommendations.read` | `ALLOW (Doc)` | `DENY` | `DENY` | `ALLOW (M3)` | `DENY` | `DENY` | `ALLOW (Prop)` |
| `recommendations.approve` | `ALLOW (Doc)` | `DENY` | `DENY` | `ALLOW (Approved DEC-07)` | `DENY` | `DENY` | `DENY` |

**Table Notes:**
- `*` `SALES_EXECUTIVE` `inventory.read` enforces row-level `user_warehouse_scopes` ("permitted availability" per §2.2).
- `**` `catalog.manage` on `SUPER_ADMIN` is a **proposed initial policy (`DEC-04`) requiring explicit user approval**, not a direct guide §2.2 grant.
- `***` `WAREHOUSE_MANAGER` `warehouse.manage`: `WarehouseSecurity.java:59-71` currently accepts `warehouse.manage` as well as `warehouse.read` on warehouse GET endpoints. Under approved `DEC-10` (Phase 4 Batch 4C), M3 `LocalWarehouseInventory`, `WarehouseModels`, `WarehouseController`, and `InventoryCsv` now gate valuation fields strictly on `inventory.cost.read` regardless of whether access was granted via `warehouse.read` or `warehouse.manage`.

---

## 5. Role-by-Role Rationale & Policy Rules

### 5.1 `SUPER_ADMIN`
- **Database-Backed Grant Principle (**Approved architecture decision** / **Proposed**):** `SUPER_ADMIN` receives **all approved permissions solely through explicit rows in `role_permissions`** (never via a code wildcard or automatic access to future/unresolved permissions).
- **Proposed `V13` Candidate Assignments (Pending User Approval):**
  - Track A M1 (6): `users.read`, `users.manage`, `roles.manage`, `catalog.read`, `catalog.manage` *(proposed initial policy pending approval per `DEC-04`, not a direct guide requirement)*, `inventory.read`.
  - Existing M3 (15): `warehouse.read` (retained for `SUPER_ADMIN` only), `warehouse.manage`, `warehouse.all`, `transfer.create`, `transfer.dispatch`, `transfer.receive`, `project.read`, `project.manage`, `project.all`, `bom.manage`, `reservation.create`, `reservation.release`, `dispatch.manage`, `recommendations.read`, `recommendations.approve`.
- **Deferred Even for `SUPER_ADMIN` Until Closed (`V14+`):**
  - `transfer.approve` (`TBD (DEC-09)` — deferred for **every role, including `SUPER_ADMIN`**, until Member 3 implements and tests backend maker-checker enforcement; the `approver != creator` invariant applies to **all** users including `SUPER_ADMIN`).
  - `inventory.receive`, `inventory.issue` (`TBD (M2)` — deferred until Member 2 confirms its stock-movement contract).
  - `inventory.adjust` (`TBD (DEC-01)` — deferred until adjustment workflow/threshold policy is finalized).
  - `audit.read` (`TBD (DEC-12)` — proposed policy decision; see Section 5.7).
  - `inventory.cost.read` (`TBD (DEC-02)` — not yet approved or seeded).
- **Guardrails:** Enforce anti-lockout invariants (cannot self-disable or remove/demote the last active `SUPER_ADMIN`); log all admin/RBAC changes in `audit_logs`.

### 5.2 `INVENTORY_MANAGER`
- **Proposed `V13` Candidate Assignments (Pending User Approval):** `catalog.read`, `inventory.read` (scoped via explicit `user_warehouse_scopes`).
- **`warehouse.read` Deferred (`DEC-10`):** Deferred from `V13` until Member 3 implements and tests backend cost redaction on `LocalWarehouseInventory` (so M3 valuation exposure policy closes cleanly before non-admin `warehouse.read` grants).
- **`warehouse.all` Removed While `DEC-11` Is Open:** `warehouse.all` is marked `TBD (DEC-11)` and **NOT granted** in the initial baseline. **Recommended initial default:** assign explicit `user_warehouse_scopes` entries per Inventory Manager until `DEC-11` confirms whether company-wide `warehouse.all` is intended.
- **`catalog.manage` Denied Initially (`DEC-04`):** Restricted to `SUPER_ADMIN` as a proposed initial policy (requiring user approval), aligned with Guide §2.2 (*"Read catalogue and stock"*).
- **Deferred Decisions:**
  - `inventory.adjust` (`TBD (DEC-01)`): Guide §2.2 mentions stock adjustments *"subject to approval policy"* and §17 leaves thresholds/workflow unresolved. Removed from Track A and `V13` until `DEC-01` closes.
  - `audit.read` (`TBD (DEC-12)`): Proposed policy grant (scoped to inventory/ledger audit events); pending explicit approval.
  - `inventory.cost.read` (`TBD (DEC-02)`): Pending §17 cost-visibility decision.
  - `transfer.approve` (`TBD (DEC-09)`): Deferred until M3 implements and tests backend maker-checker enforcement.
- **Denied:** `users.*`, `roles.manage`, `inventory.receive`, `inventory.issue` (`TBD (M2)`), `warehouse.manage`, `transfer.create/dispatch/receive`, `project.*`, `bom.manage`, `reservation.*`, `dispatch.manage`, `recommendations.*`.

### 5.3 `WAREHOUSE_MANAGER`
- **Proposed `V13` Candidate Assignments (Pending User Approval):** `catalog.read`, `inventory.read`, `warehouse.manage`, `transfer.create`, `transfer.dispatch`, `transfer.receive`, all strictly scoped to `user_warehouse_scopes`.
- **`warehouse.read` Deferred (`DEC-10`):** Deferred from `V13` until Member 3 implements and tests backend cost redaction (`LocalWarehouseInventory`). Note: because M3 `WarehouseSecurity` also accepts `warehouse.manage` on `GET /api/warehouses/**`, Member 3's backend cost redaction (`DEC-10`) MUST apply to `warehouse.manage` callers as well before issuing tokens with `LocalWarehouseInventory` access.
- **`transfer.approve` Approved & Enforced in Code (`DEC-09`, `DEC-07` — DB Seeding Pending `V14`):**
  - *(Historical Pre-Batch 4D Note: `TransferService` previously lacked maker-checker validation, so `transfer.approve` was withheld from all roles until implemented.)*
  - **Implemented State (Batch 4D):** `TransferService.transition` now enforces universal creator-only maker-checker (`approver != createdBy` -> `403`, incl. `SUPER_ADMIN` and `warehouse.all`) under `FOR UPDATE` on `APPROVE` and `REJECT` while retaining `CANCEL`, and `Detail.actions` hides `APPROVE`/`REJECT` for the creator. Under `DEC-07`, `WAREHOUSE_MANAGER` is approved for `transfer.approve` (`V14` DB seeding pending Batch 4E; creator-vs-submitter nuance retained as a deferred policy follow-up).
- **Deferred / Denied:** `warehouse.all` (`DENY (SCOPE)`), `warehouse.create` (`TBD (DEC-06 V14)`), `inventory.adjust` (`DENY`), `inventory.cost.read` (`DENY`), `inventory.receive` & `inventory.issue` (`TBD (M2)`), `dispatch.manage` (`ALLOW (Approved DEC-07)`, DB grant pending `V14`), `audit.read` (`DENY`), `users.*`, `roles.manage`, `catalog.manage`, `project.*`, `bom.manage`, `reservation.*`, `recommendations.*`.

### 5.4 `PROJECT_MANAGER`
- **Proposed `V14` Candidate Assignments (`0` rows seeded in `V13`):** `catalog.read`, `inventory.read`, `project.read`, `project.manage`, `bom.manage`, `reservation.create`, `reservation.release`, `recommendations.read`, `recommendations.approve` (`Approved DEC-07`) — scoped to `manager_subject = :actor`, `user_project_scopes`, and `user_warehouse_scopes`.
- **`warehouse.read` Deferred (`DEC-10`):** Backend cost redaction is now implemented in Batch 4C; non-admin `warehouse.read` grant in planned `V14` awaits Batch 4E finalization.
- **Project Creation Separation (`DEC-06` Implemented in Batch 4D — `V14` Role Grant Pending):**
  - `project.all` remains **`DENY (SCOPE)`**. Batch 4D implemented `project.create` in `WarehouseSecurity`, `ProjectController.create`, and `Projects.tsx` (defaulting `manager_subject = :actor` and requiring optional manager inputs on create) so `PROJECT_MANAGER` can create projects without `project.all` once `project.create` is seeded in planned `V14`.
- **Deferred / Denied:** `transfer.create` (`DENY`, `DEC-07`), `dispatch.manage` (`DENY`, `DEC-07` assigned to `WAREHOUSE_MANAGER`), `inventory.receive` & `inventory.issue` (`TBD (M2)`), `inventory.cost.read` (`DENY`), `catalog.manage`, `inventory.adjust`, `audit.read`, `warehouse.manage`, `warehouse.all`, `warehouse.create`, `users.*`, `roles.manage`.

### 5.5 `PROCUREMENT_MANAGER` & `SALES_EXECUTIVE`
- **Proposed `V13` Candidate Assignments (Pending User Approval):** `catalog.read` and `inventory.read` (for `SALES_EXECUTIVE`, scoped to `user_warehouse_scopes`).
- **`inventory.receive` and `inventory.issue` (`TBD (M2)`):** Kept **unresolved (`TBD (M2)`) across all roles (including `SUPER_ADMIN`)** until Member 2 confirms how GRN stock-in and sales dispatch stock-out integrate (direct caller JWT permission vs internal service invocation after M2 PO/SO checks). No M2 permission codes are invented.
- **Deferred / Denied:** `warehouse.read` (`TBD (DEC-05 / DEC-10)`), `inventory.cost.read` (`TBD (DEC-02)` for `PROCUREMENT_MANAGER`, `DENY` for `SALES_EXECUTIVE`), `catalog.manage` (`DENY`), `inventory.adjust` (`DENY`), `audit.read` (`DENY`), all `warehouse.manage`/`*.all`/`transfer.*`/`project.*`/`users.*`/`roles.manage` (`DENY`).

### 5.6 `MANAGEMENT_VIEWER`
- **Strictly Read-Only & No Automatic Global Scopes:**
  - **Proposed `V13` Candidate Assignments (Pending User Approval):** `catalog.read`, `inventory.read`, `project.read`, `recommendations.read`.
  - **`warehouse.read` Deferred (`DEC-10`):** Deferred from `V13` until Member 3 implements and tests backend cost redaction (`LocalWarehouseInventory`).
  - **Explicitly Denied:** All mutations/approvals (`users.*`, `roles.manage`, `catalog.manage`, `inventory.adjust`, `warehouse.manage`, `transfer.*`, `project.manage`, `bom.manage`, `reservation.*`, `dispatch.manage`, `recommendations.approve`) AND **`warehouse.all` and `project.all` (`DENY (SCOPE)`)**. Management viewers use explicit `user_warehouse_scopes` and `user_project_scopes` unless a future policy exception is explicitly approved (`DEC-08`).
  - **Deferred:** `audit.read` (`TBD (DEC-08)`), `inventory.cost.read` (`TBD (DEC-02)`), `inventory.receive` & `inventory.issue` (`TBD (M2)`).

### 5.7 `audit.read` — Proposed Policy Classification & Audit-Data Scope Rules (`DEC-12`)
- **Reclassification:** Guide §4 requires centralized audit logging (`audit_logs`), whereas Guide §2.2 does **not** grant `audit.read` directly to specific functional roles. Therefore, **all `audit.read` assignments are Proposed Policy Decisions (`TBD (DEC-12)` / `TBD (DEC-08)`), NOT documented baseline grants**, and remain pending explicit approval before seeding (`V14+`).
- **Suggested Initial Assignments (Pending Approval):** `SUPER_ADMIN` (full audit logs), `INVENTORY_MANAGER` (inventory/catalog/ledger audit events only), `MANAGEMENT_VIEWER` (optional executive summary audit events only if approved in `DEC-08`), and `DENY` for all other roles.
- **Mandatory Audit-Data Scope Rules (Required Before Enabling `audit.read`):**
  1. **Event-Category Separation:** Partition audit records by domain (`AUTH_SECURITY`, `USER_RBAC_ADMIN`, `CATALOG`, `INVENTORY_LEDGER`, `WAREHOUSE_TRANSFER`, `PROJECT_M3`). Do **not** expose `AUTH_SECURITY` or `USER_RBAC_ADMIN` records (IPs, login failures, token revocations, user role edits) to non-admin roles (`INVENTORY_MANAGER` / `MANAGEMENT_VIEWER`).
  2. **Row-Level Scope Filtering:** For users without `warehouse.all` / `project.all`, filter warehouse/stock/project audit entries to `user_warehouse_scopes` and `user_project_scopes` / `manager_subject`.
  3. **Sensitive-Field Redaction:** Never log secrets, password hashes, raw JWTs, or refresh tokens in `audit_logs`; mask/omit cost fields in audit payloads unless the caller also holds `inventory.cost.read`.

---

## 6. Cross-Cutting Controls & Member 3 Coordination

### 6.1 Backend-Enforced Cost Visibility (`inventory.cost.read` — `DEC-02`, `DEC-10` Implemented Batch 4C)
- **Backend Enforcement Required:** Hiding cost figures in frontend React views (`Overview.tsx`, `InventoryPanels.tsx`) provides **zero security**, because any authenticated user with API access can read raw HTTP JSON responses directly.
- **Implemented State:** M1 `/api/catalog/**` and `/api/inventory/**` plus M3 `LocalWarehouseInventory`, `WarehouseModels`, `WarehouseController`, and `InventoryCsv` now redact `unitPrice` / `unitCost` / `inventoryValue` / `totalInventoryValue` server-side unless the caller holds `inventory.cost.read` (`DEC-10` closed; `DEC-02` non-admin DB role eligibility remains open).

### 6.2 Separating Creation Permissions from Global Scope (`warehouse.all` / `project.all` — `DEC-06` Implemented Batch 4D)
- *(Historical Pre-Batch 4D Note: `WarehouseScope.requireCreation` and `ProjectController.create` previously required `warehouse.all` / `project.all`.)*
- **Implemented State (Batch 4D + Form Alignment):** `warehouse.create` and `project.create` are enforced in `WarehouseSecurity`, `WarehouseScope`, `WorkspaceAccess`, `WarehouseService`, and `ProjectController`, with transactional `user_warehouse_scopes` insert + local `/api/auth/refresh` (`WarehouseForm.tsx`), default `manager_subject = :actor` on `project.create`, and optional manager inputs on creation in `Projects.tsx` (preserving required manager inputs on edit).

### 6.3 Backend Maker-Checker Enforcement for Transfers (`DEC-09` Implemented Batch 4D)
- **Implemented Invariant:** `TransferService.transition` enforces universal `actor != transfer.createdBy()` (`403 Forbidden`, incl. `SUPER_ADMIN` and `warehouse.all`) under `FOR UPDATE` on `APPROVE` and `REJECT` (keeping `CANCEL`), and `TransferService.detail` suppresses `APPROVE`/`REJECT` from `Detail.actions` for the creator (`TransferDetails.tsx`). Distinct `SUBMIT` actor vs. creator checks remain a documented deferred policy follow-up.

---

## 7. Finalization Readiness (Tracks A–D)

| Track | Scope & Included Items | Status |
| :--- | :--- | :--- |
| **Track A — Proposed `V14` Candidates (Pending Batch 4E Approval)** | **M1 Permissions (`6`):** `users.read`, `users.manage`, `roles.manage`, `catalog.read`, `catalog.manage` (`DEC-04` initial `SUPER_ADMIN`-only policy approved Batch 4D), `inventory.read`, plus M1/M3 `V14` permission definitions (`warehouse.create`, `project.create`, `inventory.cost.read`) and M2 exact supplier permission definitions (keeping role grants separate). | **Pending Batch 4E `V14` Migration Approval** |
| **Track B — Policy Decisions Pending (M1)** | `inventory.adjust` (`DEC-01`); `audit.read` (`DEC-12` / `DEC-08`); `inventory.cost.read` non-admin eligibility (`DEC-02` — `SUPER_ADMIN` only initially approved Batch 4D); `INVENTORY_MANAGER` `warehouse.all` (`DEC-11`). | **Deferred (`V14+` / `V15+`)** |
| **Track C — Member 2 Coordination** | `inventory.receive` and `inventory.issue` (`TBD (M2)`), M2 supplier role grants, and future M2 PO/SO permissions (`V12` supplier schema not yet integrated on this branch). | **Blocked on M2 Integration (`DEC-03`)** |
| **Track D — Member 3 Coordination** | `DEC-10` cost redaction (Batch 4C), `DEC-09` creator maker-checker (Batch 4D), `DEC-06` `warehouse.create` & `project.create` split (Batch 4D + `Projects.tsx`), and `DEC-07` policy ownership (`transfer.create`, `transfer.approve`, `dispatch.manage` -> `WAREHOUSE_MANAGER`; `recommendations.approve` -> `PROJECT_MANAGER`). | **Code & Policy Complete (DB Seed Pending Batch 4E `V14`)** |

---

## 8. Updated Decision Register

| ID | Topic / Conflict | Modules | Status | Current Rule / Next Action |
| :---: | :--- | :---: | :--- | :--- |
| **DEC-01** | Stock adjustment approval threshold & workflow (§17) | M1 | **Unresolved** | `inventory.adjust` removed from Track A & planned `V14`; deferred until thresholds & approval states are defined. |
| **DEC-02** | `inventory.cost.read` eligibility (`§3`, `§17`) | M1 / M3 | **Partial Policy Approved (Batch 4D)** | **Approved initial safety policy (Batch 4D):** `SUPER_ADMIN` only initially (`DENY` for `WAREHOUSE_MANAGER`, `PROJECT_MANAGER`, `SALES_EXECUTIVE`). Non-admin eligibility (`INVENTORY_MANAGER`, `PROCUREMENT_MANAGER`, `MANAGEMENT_VIEWER`) remains open. **Deployed DB grant:** `0` rows (`V13` empty; pending Batch 4E planned `V14`). |
| **DEC-03** | `inventory.receive` & `inventory.issue` contracts (`§9` vs M2) | M1 / M2 | **Unresolved** | Marked `TBD (M2)` for **all 7 roles including `SUPER_ADMIN`** until M2 confirms GRN/SO contracts. |
| **DEC-04** | Initial `catalog.manage` restriction (`SUPER_ADMIN` only) | M1 | **Approved Initial Policy (Batch 4D)** | Restricted to `SUPER_ADMIN` initially (`DENY` for `INVENTORY_MANAGER`). **Deployed DB grant:** pending Batch 4E (planned `V14`). |
| **DEC-05** | `warehouse.read` for `PROCUREMENT_MANAGER` / `SALES_EXECUTIVE` | M1 / M3 | **Unresolved** | Excluded from planned `V14`; keep on M1 `inventory.read` unless M3 views are needed. Non-admin `warehouse.read` never implies `inventory.cost.read` (`DEC-10`). |
| **DEC-06** | Decoupling `project.create` / `warehouse.create` from `*.all` | M1 / M3 | **Approved & Implemented (Batch 4D — Seeding Pending 4E)** | Code enforces `warehouse.create` & `project.create` (never substituted by `warehouse.all`/`project.all`), inserts `user_warehouse_scopes` on warehouse creation, and defaults `manager_subject = creator` on project creation. **Deployed DB seed:** pending Batch 4E (planned `V14`). |
| **DEC-07** | `dispatch.manage`, `transfer.create`, `transfer.approve`, `recommendations.approve` | M1 / M3 | **Approved Policy (Batch 4D — Seeding Pending 4E)** | Approved operational mapping: `transfer.create`, `transfer.approve` (post-`DEC-09`), and `dispatch.manage` -> `WAREHOUSE_MANAGER`; `recommendations.approve` -> `PROJECT_MANAGER`. **Deployed DB grant:** pending Batch 4E (planned `V14`). |
| **DEC-08** | `MANAGEMENT_VIEWER` `audit.read` & scoped vs global read | M1 / M3 | **Unresolved** | Strictly read-only and explicitly scoped (`*.all` denied); non-admin `warehouse.read` permitted after `DEC-10` without `inventory.cost.read`; `audit.read` deferred (`DEC-12`). |
| **DEC-09** | Transfer maker-checker & `transfer.approve` across **all roles** | M1 / M3 | **Approved & Implemented (Batch 4D — Seeding Pending 4E)** | Universal `actor != createdBy` (`403` `ProblemDetail` for `APPROVE`/`REJECT`, `Detail.actions` hidden, `CANCEL` retained, no `SUPER_ADMIN` or `warehouse.all` bypass) implemented & verified in `TransferService` (`SUBMIT` actor vs `created_by` nuance documented). **Deployed DB grant:** pending Batch 4E (planned `V14`). |
| **DEC-10** | Backend `inventoryValue` redaction in M3 `LocalWarehouseInventory` | M1 / M3 | **Approved & Implemented (Batch 4C)** | Server-side `inventory.cost.read` gating implemented in `WarehouseScope`, `WarehouseModels` (`@JsonInclude(NON_NULL)`), `LocalWarehouseInventory`, `WarehouseController`, `InventoryCsv`, and `Overview.tsx` (covering `warehouse.read` & `warehouse.manage`). No role was automatically granted `inventory.cost.read` (`DEC-02`); non-admin `warehouse.read` remains deferred pending post-`V13` migration approval. |
| **DEC-11** | `warehouse.all` for `INVENTORY_MANAGER` | M1 / M3 | **Unresolved** | Removed from proposed `INVENTORY_MANAGER` grant; default to explicit `user_warehouse_scopes` until confirmed. |
| **DEC-12** | `audit.read` policy approval & audit-data scope rules | M1 | **Unresolved** | Reclassified as proposed policy decision (`TBD`), excluded from planned `V14` until category/row scoping is approved. |

---

## 9. Explicit Security Risks *(Updated Post-Batch 4C/4D)*

1. **Creator Maker-Checker Enforced (`DEC-09` Code Mitigated in Batch 4D — `V14` DB Seed & Submitter Follow-Up Open):** `TransferService.transition` now enforces `actor != transfer.createdBy()` (`403`, universal incl. `SUPER_ADMIN` and `warehouse.all`) on `APPROVE` and `REJECT` under `FOR UPDATE`, and `Detail.actions` omits `APPROVE`/`REJECT` for creators. Remaining items: seeding `transfer.approve` in planned `V14`, and deciding later whether distinct `transfer.create` submitters should also be blocked from approving another user's draft.
2. **Backend Cost Exposure in M3 (`DEC-02`, `DEC-10` — Code Mitigated in Batch 4C):** Server-side `inventory.cost.read` redaction in `LocalWarehouseInventory` / `WarehouseModels` / `InventoryCsv` is now implemented across `warehouse.read` and `warehouse.manage` paths (`DEC-10`), while role grants for `inventory.cost.read` (`DEC-02`) and non-admin `warehouse.read` seeding remain deferred until forward migration approval.
3. **Global Scope Over-Privilege (`DEC-06`, `DEC-11`, `DEC-08`):** Using `project.all` or `warehouse.all` as a shortcut for entity creation (`POST /api/projects`, `POST /api/warehouses`), `INVENTORY_MANAGER` convenience, or `MANAGEMENT_VIEWER` convenience bypasses all site/project isolation.
4. **Unvalidated Stock Mutations (`DEC-03`, `DEC-01`):** Exposing `inventory.receive`, `inventory.issue`, or unapproved `inventory.adjust` before M2 PO/SO workflows or §17 adjustment thresholds are defined enables unvalidated stock inflation/shrinkage.
5. **Unscoped Audit Log Leakage (`DEC-12`):** Granting `audit.read` without event-category and row-scope filtering risks exposing authentication metadata, user administration history, and cost values to non-admin roles.
6. **Admin Lockout:** Must prevent `SUPER_ADMIN` self-deactivation or removing the last active `SUPER_ADMIN`.

---

## 10. Implementation Dependencies

- **M1 Phase 2 (Auth & DB-Backed RBAC):** Depends on explicit user sign-off of Section 11 (`V14` Track A permission definitions — keeping role grants separate), `UserDetails` / `tv` / `active` validation, and populating JWT `permissions`, `warehouse_ids`, and `project_ids` from DB tables (`V13__core_identity_rbac.sql`) without disturbing M3 filter chains.
- **M1 Catalog & Core Inventory:** Depends on Track A (`catalog.read`, `catalog.manage`, `inventory.read`); `inventory.adjust` endpoints/workflows blocked on `DEC-01`; cost DTO fields blocked on `DEC-02`.
- **M1 Audit Endpoint:** Blocked on `DEC-12` category/scope design and approval.
- **Member 2 Modules:** Hard blocker for `inventory.receive`, `inventory.issue`, and PO/SO RBAC (`DEC-03`). Planned `V14` includes M2's exact supplier permission definitions & descriptions while keeping role grants separate (`V12__supplier_management.sql`, `checksum: -742688077`, `SHA-256: 6EFDFB2D43003156FD56F4E309D8914C1A375588E3A88EFF7E1987EBB0BC4B09` remains M2's untouched baseline).
- **Member 3 Coordination:** Code-level `DEC-10`, `DEC-09`, `DEC-06`, and `DEC-07` changes are implemented in Batches 4C–4D; DB permission/role seeding (`V14+`) awaits coordinated Batch 4E migration integration.

---

## 11. Coordinated Migration Strategy (`V12`–`V17` — Never Rewrite History or Modify `V13`)

1. **Preserve M2 `V12` and M1 `V13` Intact:** Member 2 retains `V12__supplier_management.sql` (`Flyway checksum: -742688077`, `SHA-256: 6EFDFB2D43003156FD56F4E309D8914C1A375588E3A88EFF7E1987EBB0BC4B09`). Member 1 core identity/RBAC is `V13__core_identity_rbac.sql` (`SHA-256: 7D297B8A90A5EEB558186DC9B75456F48291C2BCA6899961A9A9D7BC2AA46D97`, byte-for-byte identical SQL, FKs on `V2.warehouses` and `V5.projects`).
2. **Implemented `V14__rbac_permissions_seed.sql` & Coordinated Sequence (`V14`–`V21`, Batch 1 — 2026-12-10):**
   - **`V14` (Implemented & Verified, `checksum: 916237036`):** Seeds the `9` missing M1/Batch-4D permissions (`users.read`, `users.manage`, `roles.manage`, `catalog.read`, `catalog.manage`, `inventory.read`, `inventory.cost.read`, `warehouse.create`, `project.create`) + all `17` M2 permissions (`supplier.*`, `purchase_order.*`, `grn.*`, `customer.*`, `quotation.*`, `sales_order.*`, `analytics.*`, `portal.*`) = **`42` total permissions** across `V13 + V14`.
   - **Seeded Baseline Role Grants in `V14`:** `SUPER_ADMIN` (`42`), `PROJECT_MANAGER` (`11`, incl. `warehouse.read` post-`DEC-10`, `project.create`, `recommendations.approve`), `WAREHOUSE_MANAGER` (`10`, incl. `warehouse.create`, `transfer.create`, `transfer.approve` post-`DEC-09`, `dispatch.manage`), `MANAGEMENT_VIEWER` (`5`, read-only explicit scopes, zero `*.all` or `inventory.cost.read`), `INVENTORY_MANAGER` (`3`: `catalog.read`, `inventory.read`, `warehouse.read`), `PROCUREMENT_MANAGER` (`2`: `catalog.read`, `inventory.read`), `SALES_EXECUTIVE` (`2`: `catalog.read`, `inventory.read`).
   - **Intentionally Left Unassigned:** `inventory.adjust` (`DEC-01`), `inventory.receive` & `inventory.issue` (`DEC-03`), `audit.read` (`DEC-12`), non-admin `catalog.manage` (`DEC-04`), non-admin `inventory.cost.read` (`DEC-02`), non-admin `warehouse.all`/`project.all` (`DEC-06`/`DEC-08`/`DEC-11`), `DEC-05` (`PROCUREMENT_MANAGER`/`SALES_EXECUTIVE` `warehouse.read`), and all operational M2 role grants (`supplier.*`, `purchase_order.*`, `grn.*`, `customer.*`, `quotation.*`, `sales_order.*`, `analytics.*`, `portal.*` for non-admin roles).
   - **`V15`–`V17` (M1, Reserved Slots — Not Created):** `V15` (`audit_logs` `GATE-03`), `V16` (catalogue lifecycle `GATE-07`), `V17` (inventory ledger/idempotency `GATE-08`).
   - **`V18`–`V21` (M2, Implemented & Verified):** Renumbered M2 `V13`–`V16` -> `V18` (`purchase_orders`), `V19` (`grn`), `V20` (`customers`, `quotations`, `sales_orders`), `V21` (`employees` linked to `users(id)`, `portal_interactions`).

### Historical Reference — Earlier Pre-Coordination `V13` Seed Candidate Draft (Superseded Slot; Moved to Planned `V14` Role-Grant Separation Review)

- **New Permissions to Insert in `permissions` (6 total — Track A only):**
  1. `users.read`
  2. `users.manage`
  3. `roles.manage`
  4. `catalog.read`
  5. `catalog.manage` *(proposed initial `SUPER_ADMIN`-only policy per `DEC-04` — requires explicit user approval)*
  6. `inventory.read`
  *(All 16 M3 permissions already exist in `permissions` from `V13__core_identity_rbac.sql` and are preserved unchanged.)*

- **Proposed `role_permissions` Mappings in Historical Draft (45 total across 7 roles — superseded by Batch 4D & coordinated `V14` role-grant separation review):**
  - **`SUPER_ADMIN` (21 mappings):**
    - Track A M1 (6): `users.read`, `users.manage`, `roles.manage`, `catalog.read`, `catalog.manage`, `inventory.read`
    - Existing M3 (15): `warehouse.read`, `warehouse.manage`, `warehouse.all`, `transfer.create`, `transfer.dispatch`, `transfer.receive`, `project.read`, `project.manage`, `project.all`, `bom.manage`, `reservation.create`, `reservation.release`, `dispatch.manage`, `recommendations.read`, `recommendations.approve`
    - *(Excluded/deferred for `SUPER_ADMIN`: `transfer.approve` (`DEC-09`), `inventory.receive` (`M2`), `inventory.issue` (`M2`), `inventory.adjust` (`DEC-01`), `audit.read` (`DEC-12`), `inventory.cost.read` (`DEC-02`).)*
  - **`INVENTORY_MANAGER` (2 mappings):**
    - `catalog.read`, `inventory.read` *(scoped via explicit `user_warehouse_scopes`; `warehouse.read` deferred via `DEC-10`; `warehouse.all` deferred via `DEC-11`; `inventory.adjust` deferred via `DEC-01`)*
  - **`WAREHOUSE_MANAGER` (6 mappings):**
    - `catalog.read`, `inventory.read`, `warehouse.manage`, `transfer.create`, `transfer.dispatch`, `transfer.receive` *(scoped via `user_warehouse_scopes`; `warehouse.read` deferred via `DEC-10`; `transfer.approve` deferred via `DEC-09`)*
  - **`PROJECT_MANAGER` (8 mappings):**
    - `catalog.read`, `inventory.read`, `project.read`, `project.manage`, `bom.manage`, `reservation.create`, `reservation.release`, `recommendations.read` *(`warehouse.read` deferred via `DEC-10`; `project.all` denied—cannot create projects until `DEC-06`)*
  - **`PROCUREMENT_MANAGER` (2 mappings):**
    - `catalog.read`, `inventory.read`
  - **`SALES_EXECUTIVE` (2 mappings):**
    - `catalog.read`, `inventory.read` *(scoped via `user_warehouse_scopes`)*
  - **`MANAGEMENT_VIEWER` (4 mappings):**
    - `catalog.read`, `inventory.read`, `project.read`, `recommendations.read` *(read-only; no `warehouse.all` or `project.all`; `warehouse.read` deferred via `DEC-10`)*

3. **Deferred Follow-Up Migrations (`V14+`):**
   - **M3 Cost Redaction & Role-Unlock Migration (`DEC-10` Implemented + `DEC-02` Open):** With backend cost redaction (`DEC-10`) now implemented and verified across `LocalWarehouseInventory`, `WarehouseModels`, `InventoryCsv`, and `Overview.tsx` (covering both `warehouse.read` and `warehouse.manage`), unlock `warehouse.read` for `INVENTORY_MANAGER`, `WAREHOUSE_MANAGER`, `PROJECT_MANAGER`, and `MANAGEMENT_VIEWER` (and `PROCUREMENT_MANAGER` / `SALES_EXECUTIVE` if `DEC-05` approves) in the approved planned `V14+` migration, alongside `inventory.cost.read` once `DEC-02` approves eligible roles.
   - **M3 Maker-Checker Migration (`DEC-09`):** After Member 3 implements and tests backend `approver != creator` enforcement for all users (including `SUPER_ADMIN`) in `TransferService`, grant `transfer.approve` to approved transfer-approving roles (`SUPER_ADMIN`, and `WAREHOUSE_MANAGER` and/or `INVENTORY_MANAGER` as decided).
   - **M3 Scope & Workflow Migration (`DEC-06`, `DEC-07`):** Seed `warehouse.create`, `project.create`, and resolved `DEC-07` mappings (`dispatch.manage`, `PROJECT_MANAGER -> transfer.create`, `recommendations.approve`) after coordinated M3 changes.
   - **Policy Migration(s) (`DEC-01`, `DEC-11`, `DEC-12`, `DEC-08`):** Seed `inventory.adjust`, `audit.read` (with category & row scoping), and `INVENTORY_MANAGER -> warehouse.all` only after explicit policy approval.
   - **M2 Migration (`DEC-03`):** Seed `inventory.receive`, `inventory.issue`, and verified M2 domain permissions once Member 2 confirms its stock-movement contracts.

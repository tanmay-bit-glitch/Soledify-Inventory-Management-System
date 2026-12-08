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

### 3.1 Preserved Existing Member 3 Permissions (16 Seeded in `V13`)

All 16 M3 permission codes remain preserved unchanged in `V13__core_identity_rbac.sql` (**Existing implementation constraint**):

| # | Permission Code | Exact Code Enforcement Points Observed | Current Coupling & Unresolved Risks |
| :---: | :--- | :--- | :--- |
| 1 | `warehouse.read` | `WarehouseSecurity.java:59-62,70-73` (`GET /api/forecasts`, `GET /api/insights`, `/api/workspace`, `GET /api/warehouses`, `GET /api/warehouses/**`, `/api/transfers`, `/api/transfers/**`); `ProjectReservationInventory.java:23-24`; `ProjectStock.java:77-78`; `InsightsService.java:130` | **Cost exposure (`DEC-10`):** `LocalWarehouseInventory.java:34,57,65` returns `inventoryValue` (`physical * unit_cost`) and `Overview.tsx:19` renders `Inventory value` to every caller. Deferred from unseeded `V13` for all non-admin roles until approved in planned `V14` (`DEC-10` code now complete). |
| 2 | `warehouse.manage` | `WarehouseSecurity.java:74` (non-GET `/api/warehouses`, `/api/warehouses/**` including `POST /api/warehouses`, `PUT /api/warehouses/{id}`, `POST .../deactivate`, `POST .../locations`); `WarehouseScope.java:13`; `WorkspaceAccess.java:23,26` | Allows warehouse mutations in assigned warehouses; `POST /api/warehouses` also requires `warehouse.all`. Note: `WarehouseSecurity.java:59-71` also accepts `warehouse.manage` on warehouse GETs, so M3 `DEC-10` cost redaction must cover `LocalWarehouseInventory` regardless of which permission granted read access. |
| 3 | `warehouse.all` | `WarehouseScope.java` (`all = warehouse.all`, bypasses `warehouse_ids` read/manage isolation; no longer grants creation) | **Resolved (`DEC-06`, Batch 4D):** Global visibility only; does **not** permit `POST /api/warehouses` (`warehouse.create` required). Initial policy: `SUPER_ADMIN` only. |
| 4 | `transfer.create` | `TransferController.java:41` (`/api/transfers/capabilities`), `TransferModels.java:26` (`SUBMIT`, `CANCEL`), `TransferService.java:76` (`POST /api/transfers`), `BomController.java:93` (`Options.canTransfer`) | Filter chain requires `warehouse.read` or `warehouse.manage`; `TransferService.java:80-81,296-300` requires both source & destination warehouses in `WarehouseScope`. Approved policy (`DEC-07`): `WAREHOUSE_MANAGER` (pending Batch 4E DB seed). |
| 5 | `transfer.approve` | `TransferModels.java:27` (`APPROVE`, `REJECT`), `TransferService.transition` & `detail` (maker-checker enforced under `FOR UPDATE`) | **Maker-checker implemented (`DEC-09`, Batch 4D):** creator (`created_by`) gets `403` on `APPROVE`/`REJECT` (no `SUPER_ADMIN` or `warehouse.all` bypass) and `Detail.actions` omits `APPROVE`/`REJECT` while keeping `CANCEL`. Approved policy (`DEC-07`): `WAREHOUSE_MANAGER` (DB grant pending Batch 4E planned `V14`). |
| 6 | `transfer.dispatch` | `TransferModels.java:28` (`DISPATCH`, `IN_TRANSIT`) + `/api/transfers/**` filter chain + both warehouses in `WarehouseScope` | Warehouse outbound transfer dispatch. |
| 7 | `transfer.receive` | `TransferModels.java:29` (`RECEIVE`, `COMPLETE`) + `/api/transfers/**` filter chain + both warehouses in `WarehouseScope` | Warehouse inbound transfer receipt. |
| 8 | `project.read` | `WarehouseSecurity.java:60-68` (`GET /api/insights`, `/api/workspace`, `/api/projects/*/reservations/**`, `/api/projects/*/allocations/**`, `/api/projects/*/dispatches/**`, `/api/projects/*/bom/*/recommendations/**`, `GET /api/projects`, `GET /api/projects/**`); `InsightsService.java:181-183` | Controls project views plus project risk panel and demand forecast inputs in `InsightsService`. |
| 9 | `project.manage` | `WarehouseSecurity.java:69` (`POST /api/projects`, `PUT /api/projects/{id}`, `/api/projects/*/bom/**` mutations); `BomController.java:342-343`; `RecommendationController.java:58` (`POST .../reviews`); `ProjectController.java:183-185` (`CANCELLED` cancels project reservations) | Paired with `bom.manage` for BOM writes and with `recommendations.read`/`recommendations.approve` to request recommendation reviews. |
| 10 | `project.all` | `ProjectController.java` (`Access.global = project.all` bypasses `manager_subject = :actor OR id IN (:ids)` visibility; no longer grants creation) | **Resolved (`DEC-06`, Batch 4D):** Global visibility & foreign-manager assignment only; `POST /api/projects` requires `project.create`. Initial policy: `SUPER_ADMIN` only. |
| 11 | `bom.manage` | `BomController.java:341-344` (`POST/PUT/DELETE /api/projects/{id}/bom`, `POST .../import`) | Always paired with `project.manage`. |
| 12 | `reservation.create` | `ReservationController.java:41,78,95` (`POST` and `PUT /api/projects/{id}/reservations`) | Requires project access (`project.read`/`project.manage`) + warehouse access (`warehouse.read`/`warehouse.manage` + `WarehouseScope` via `ProjectReservationInventory`). |
| 13 | `reservation.release` | `ReservationController.java:42,104` (`POST /api/projects/{id}/reservations/{id}/release`) | Releases active reservations back to available warehouse stock. |
| 14 | `dispatch.manage` | `DispatchController.java:94-99` (`POST /api/projects/{id}/allocations`, `POST .../allocations/{id}/cancel`, `POST /api/projects/{id}/dispatches`) | Requires both project access (`project.read`/`project.manage`) and `WarehouseScope`. Role boundary (`PROJECT_MANAGER` vs `WAREHOUSE_MANAGER`) is `DEC-07`. |
| 15 | `recommendations.read` | `RecommendationController.java:81-84` (`GET .../recommendations`, `GET .../reviews`) | Paired with `project.read` / `project.manage`. |
| 16 | `recommendations.approve` | `RecommendationController.java:68,82` (`POST .../reviews/{reviewId}/decision`; also satisfies `requireRead`) | Engineering/review sign-off authority; distinct from general project edits (`DEC-07`). |

### 3.2 Proposed Member 1 Permissions (11 Proposed Codes — Not Yet Approved or Seeded)

Includes the 10 M1 codes from [authentication-rbac-design.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/authentication-rbac-design.md) plus **`inventory.cost.read`** (**none yet approved or seeded in `V13`**):

| # | Proposed Code | Track | Intended Scope & Enforcement Meaning | Source / Governance Basis |
| :---: | :--- | :---: | :--- | :--- |
| 17 | `users.read` | **Track A** | Read user list, profiles, assigned roles, and `user_warehouse_scopes` / `user_project_scopes`. | §2.2 (`SUPER_ADMIN`), §7.1 (**Proposed — requires user approval**) |
| 18 | `users.manage` | **Track A** | Create/update/deactivate users, assign/revoke roles and scopes, force token revocation (`tv` increment / session revoke). | §2.2 (`SUPER_ADMIN`), §7.1 (**Proposed — requires user approval**) |
| 19 | `roles.manage` | **Track A** | View/create/update custom roles and DB-backed `role_permissions` mappings. | §2.2 DB-backed RBAC, §7.1 (**Proposed — requires user approval**) |
| 20 | `catalog.read` | **Track A** | Read non-cost Product Master fields (SKUs, categories, UoMs, reorder levels, active/archived status). Cost fields gated by `inventory.cost.read`. | §2.3, §2.2 (**Proposed — requires user approval**) |
| 21 | `catalog.manage` | **Track A (`DEC-04`)** | Create/update/archive products, categories, UoMs, and reorder thresholds. **Proposed initial policy:** restricted to `SUPER_ADMIN` only (**requires explicit user approval; not a direct guide requirement**). | §2.3, §7.2 (**Proposed initial policy — requires user approval**) |
| 22 | `inventory.read` | **Track A** | Read non-cost inventory quantities (`on_hand`, `reserved`, `available`), warehouse/bin breakdown, stock movements, and low-stock alerts. | §2.4, §3 (**Proposed — requires user approval**) |
| 23 | `inventory.receive` | **Track C (`M2`)** | Record inbound stock receipts (`STOCK_IN` / GRN-triggered stock credit). Deferred for **all** roles (`TBD (M2)`) until Member 2 confirms contracts. | §2.4, §9 (**Unresolved decision**) |
| 24 | `inventory.issue` | **Track C (`M2`)** | Record outbound non-transfer stock issues (`STOCK_OUT` / sales dispatch debit). Deferred for **all** roles (`TBD (M2)`) until Member 2 confirms contracts. | §2.4, §9 (**Unresolved decision**) |
| 25 | `inventory.adjust` | **Track B (`DEC-01`)** | Propose/apply stock adjustments (`ADJUSTMENT`) with reason code and immutable ledger entry. Deferred from planned `V14` until `DEC-01` approval threshold/workflow resolves. | §2.4, §2.2, §17 (**Unresolved decision**) |
| 26 | `audit.read` | **Track B (`DEC-12`)** | Read centralized audit log records subject to category and scope filtering. Proposed policy decision deferred until `DEC-12` / `DEC-08` policy and audit-data scope rules are explicitly approved (`V15+`). | §4, §7 (**Proposed policy decision**) |
| 27 | `inventory.cost.read` | **Track B & D (`DEC-02`)** | **Not yet approved or seeded.** Authorize backend API serialization of `unit_cost`, `inventory_value`, and valuation rollups across M1 and (via M3 coordination) M3 DTOs. | §3, §17, security review (**Proposed / Unresolved decision**) |

> **Batch 4D Implemented Creation Permissions (Code Complete — Unseeded in `V13`, Pending Batch 4E Planned `V14`):**  
> `warehouse.create` and `project.create` are enforced in backend code (`WarehouseSecurity`, `WarehouseScope`, `WarehouseService`, `WorkspaceAccess`, `ProjectController`) and decoupled from `warehouse.all` and `project.all` (`DEC-06`). Neither code exists yet in `V13.permissions`; both await Batch 4E planned forward migration seeding (`V14`).

---

## 4. Revised Role–Permission Matrix (7 Roles × 27 Permissions)

### Cell Legend
- **`ALLOW (Doc)`** — Proposed `V13` candidate directly aligned with a **Documented requirement** (§2.2 / §2.3 / §2.4 / §10); **requires explicit user approval before `V13` seeding**.
- **`ALLOW (M3)`** — Proposed `V13` candidate matching an **Existing implementation constraint** in Member 3 runtime code; **requires explicit user approval before `V13` seeding**.
- **`ALLOW (Prop)`** — Proposed `V13` candidate representing a **Proposed implementation detail / proposed initial policy**; **requires explicit user approval before `V13` seeding**.
- **`DENY`** — Denied under least privilege.
- **`DENY (SCOPE)`** — Denied global override (`*.all`); access is strictly row-level scoped (`user_warehouse_scopes`, `user_project_scopes`, or `manager_subject`).
- **`TBD (...)`** — **Deferred / Unresolved (`Track B`, `Track C`, or `Track D`)**. Excluded from `V13` until its referenced decision or cross-member coordination is closed.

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
| `warehouse.all` | `ALLOW (Doc)` | `TBD (DEC-11)` | `DENY (SCOPE)` | `DENY (SCOPE)` | `DENY (SCOPE)` | `DENY (SCOPE)` | `DENY (SCOPE)` |
| `transfer.create` | `ALLOW (Doc)` | `DENY` | `ALLOW (Approved DEC-07)` | `DENY` | `DENY` | `DENY` | `DENY` |
| `transfer.approve` | `ALLOW (After DEC-09)` | `DENY` | `ALLOW (Approved DEC-07/09)` | `DENY` | `DENY` | `DENY` | `DENY` |
| `transfer.dispatch` | `ALLOW (Doc)` | `DENY` | `ALLOW (M3)` | `DENY` | `DENY` | `DENY` | `DENY` |
| `transfer.receive` | `ALLOW (Doc)` | `DENY` | `ALLOW (M3)` | `DENY` | `DENY` | `DENY` | `DENY` |
| **M3 Projects, BOM, Reservations, Recommendations** | | | | | | | |
| `project.read` | `ALLOW (Doc)` | `DENY` | `DENY` | `ALLOW (M3)` | `DENY` | `DENY` | `ALLOW (Prop)` |
| `project.manage` | `ALLOW (Doc)` | `DENY` | `DENY` | `ALLOW (M3)` | `DENY` | `DENY` | `DENY` |
| `project.all` | `ALLOW (Approved Init)` | `DENY` | `DENY` | `DENY (SCOPE)` | `DENY` | `DENY` | `DENY (SCOPE)` |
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
- **`transfer.approve` Deferred Pending Backend Maker-Checker (`DEC-09`):**
  - **Self-Approval Risk:** Granting both `transfer.create` and `transfer.approve` to `WAREHOUSE_MANAGER` (or any single user) allows initiating and self-approving transfers.
  - **No Existing Safeguard:** `TransferService` currently performs **no** `approver_subject != creator_subject` check. **Frontend restrictions or role separation alone are NOT sufficient, and a documented future safeguard is NOT an existing control.**
  - **Rule:** Keep `transfer.approve` **`TBD (DEC-09)` (deferred from `V13` for all roles including `SUPER_ADMIN`)** until Member 3 implements and tests backend maker-checker enforcement (`approver != creator / submitter`) in `TransferService`.
- **Deferred / Denied:** `warehouse.all` (`DENY (SCOPE)`), `inventory.adjust` (`DENY`), `inventory.cost.read` (`DENY`), `inventory.receive` & `inventory.issue` (`TBD (M2)`), `dispatch.manage` (`TBD (DEC-07)`), `audit.read` (`DENY`), `users.*`, `roles.manage`, `catalog.manage`, `project.*`, `bom.manage`, `reservation.*`, `recommendations.*`.

### 5.4 `PROJECT_MANAGER`
- **Proposed `V13` Candidate Assignments (Pending User Approval):** `catalog.read`, `inventory.read`, `project.read`, `project.manage`, `bom.manage`, `reservation.create`, `reservation.release`, `recommendations.read` — scoped to `manager_subject = :actor`, `user_project_scopes`, and `user_warehouse_scopes`.
- **`warehouse.read` Deferred (`DEC-10`):** Deferred from `V13` until Member 3 implements and tests backend cost redaction. **Consequence until `DEC-10` closes:** M3 `ProjectStock`, `ProjectReservationInventory`, and `InsightsService` warehouse stock availability lookups (which check `warehouse.read` / `warehouse.manage`) remain unavailable to `PROJECT_MANAGER` in `V13` until M3 backend cost redaction is implemented and tested.
- **Explicit Limitation on Project Creation (`DEC-06`):**
  - `project.all` is **`DENY (SCOPE)`**. **Do NOT grant `project.all` to `PROJECT_MANAGER` merely as a workaround to enable `POST /api/projects`**, because `project.all` bypasses project isolation across every project in the system and allows reassigning `managerSubject`.
  - **Current Runtime Consequence:** Because M3 `ProjectController.java:152-153` requires `project.all` for `POST /api/projects`, **`PROJECT_MANAGER` CANNOT currently create new projects without the Member 3 `project.create` coordination change (`DEC-06`)** (only `SUPER_ADMIN` can create projects until M3 splits `project.create` from `project.all`).
- **Deferred / Denied:** `transfer.create`, `dispatch.manage`, `recommendations.approve` (`TBD (DEC-07)`); `inventory.receive` & `inventory.issue` (`TBD (M2)`); `inventory.cost.read` (`DENY`); `catalog.manage`, `inventory.adjust`, `audit.read`, `warehouse.manage`, `warehouse.all`, `users.*`, `roles.manage`.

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

### 6.1 Backend-Enforced Cost Visibility (`inventory.cost.read` — `DEC-02`, `DEC-10`)
- **Backend Enforcement Required:** Hiding cost figures in frontend React views (`Overview.tsx`, `InventoryPanels.tsx`) provides **zero security**, because any authenticated user with API access can read raw HTTP JSON responses directly.
- **M1 Requirement:** M1 `/api/products`, `/api/inventory`, and `/api/dashboard` endpoints MUST filter out `unit_cost`, `inventory_value`, and cost rollups **inside backend DTO serialization / query projections** unless the caller holds `inventory.cost.read` (still unapproved and unseeded).
- **M3 Coordination (`DEC-10` — Mandatory Before Non-Admin `warehouse.read`):** In existing M3 code, `LocalWarehouseInventory.java:34,57,65` populates `inventoryValue` inside `StockPosition` (`WarehouseModels.java:87`) for any `warehouse.read` (or `warehouse.manage` via `WarehouseSecurity.java:59-71`) caller, and `Overview.tsx:19` displays it. **Member 3 must implement and test backend cost redaction before `warehouse.read` (or `LocalWarehouseInventory` access) is granted to non-admin roles.**

### 6.2 Separating Creation Permissions from Global Scope (`warehouse.all` / `project.all` — `DEC-06`)
- **Observed M3 Coupling:**
  - `WarehouseScope.java:24,28,44-48` (`requireCreation()`) and `WorkspaceAccess.java:26` require `warehouse.all` + `warehouse.manage` for `POST /api/warehouses`.
  - `ProjectController.java:152-153` requires `project.all` for `POST /api/projects`.
- **Required Fix & M3 Coordination:**
  1. Introduce dedicated creation permissions (`warehouse.create` and `project.create` — unapproved/unseeded) completely separate from `warehouse.all` and `project.all`.
  2. Update `WarehouseScope`, `WorkspaceAccess`, `WarehouseController`/`WarehouseService`, and `ProjectController` (plus M3 authorization tests and frontend capability flags) so creation does not confer organization-wide visibility/reassignment rights.
  3. Auto-bind or track creator ownership cleanly (`manager_subject = :actor` for new projects; explicit scope assignment for new warehouses) so scoped managers can operate on what they create without seeing unrelated records.

### 6.3 Backend Maker-Checker Enforcement for Transfers (`DEC-09`)
- **Universal Invariant:** Member 3 coordination is required to implement and test an authoritative backend rule in `TransferService.transition` (and hide blocked actions in `TransferService.detail` `Detail.actions`) blocking `APPROVE` (and optionally `REJECT`) with `403 Forbidden` when `scope.actor()` equals `stock_transfers.created_by` or the latest `'SUBMIT'` actor in `stock_transfer_events` (both already persisted in `V4`, requiring no mandatory schema change — see [phase-4-batch-4d-decision-review.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/phase-4-batch-4d-decision-review.md)).
- **Scope of Rule:** This backend invariant MUST apply to **all users, including `SUPER_ADMIN`**. **Do NOT rely on frontend button hiding or role separation alone.** Until implemented and tested in Member 3's backend, `transfer.approve` remains deferred for **every role, including `SUPER_ADMIN`**.

---

## 7. Finalization Readiness (Tracks A–D)

| Track | Scope & Included Items | Status |
| :--- | :--- | :--- |
| **Track A — Proposed `V13` Candidates (Pending Explicit User Approval)** | **M1 Permissions (6):** `users.read`, `users.manage`, `roles.manage`, `catalog.read`, `catalog.manage` *(proposed initial `SUPER_ADMIN`-only policy per `DEC-04`)*, `inventory.read`.<br>**Proposed `role_permissions` Mappings (45 total):** exact `ALLOW` cells in Section 4 (`SUPER_ADMIN` retains `warehouse.read`; **excludes** `transfer.approve`, non-admin `warehouse.read`, `inventory.adjust`, `audit.read`, `inventory.cost.read`, `inventory.receive`, `inventory.issue`, `dispatch.manage` on non-admins, `INVENTORY_MANAGER -> warehouse.all`). | **Proposed Candidate — Requires User Approval** |
| **Track B — Policy Decisions Pending (M1)** | `inventory.adjust` (`DEC-01` threshold/approval workflow); `audit.read` (`DEC-12` / `DEC-08` category/scope approval); `inventory.cost.read` (`DEC-02` role eligibility); `INVENTORY_MANAGER` `warehouse.all` (`DEC-11` — defaults to explicit scopes). | **Deferred (`V14+`)** |
| **Track C — Member 2 Coordination** | `inventory.receive` and `inventory.issue` for **all 7 roles including `SUPER_ADMIN`** (`TBD (M2)`), plus any future M2 PO/SO permissions. | **Blocked on M2 Contracts (`V14+`)** |
| **Track D — Member 3 Coordination** | Non-admin `warehouse.read` + backend `LocalWarehouseInventory` cost redaction (`DEC-10`); `transfer.approve` for **all roles including `SUPER_ADMIN`** + tested backend maker-checker in `TransferService` (`DEC-09`); `warehouse.create` & `project.create` split from `*.all` (`DEC-06`); `dispatch.manage`, `PROJECT_MANAGER` `transfer.create`, `recommendations.approve` (`DEC-07`); `PROCUREMENT_MANAGER` / `SALES_EXECUTIVE` `warehouse.read` (`DEC-05` / `DEC-10`). | **Blocked on M3 Code & Tests (`V14+`)** |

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

## 9. Explicit Security Risks

1. **Unmitigated Self-Approval Risk on Transfers (`DEC-09`):** `TransferService` currently lacks backend maker-checker validation (`approver != creator`). Frontend checks or role separation alone are insufficient, so `transfer.approve` is deferred for every role including `SUPER_ADMIN` until M3 implements and tests the backend check.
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

1. **Preserve M2 `V12` and M1 `V13` Intact:** Member 2 retains `V12__supplier_management.sql` (`Flyway checksum: -742688077`, `SHA-256: 6EFDFB2D43003156FD56F4E309D8914C1A375588E3A88EFF7E1987EBB0BC4B09`). Member 1 core identity/RBAC is `V13__core_identity_rbac.sql` (`SHA-256: 7D297B8A90A5EEB558186DC9B75456F48291C2BCA6899961A9A9D7BC2AA46D97`, byte-for-byte identical SQL, FKs on `V2.warehouses` and `V5.projects`). Existing isolated DBs containing the old pre-coordination M1 `V12` history must **not** be treated as proof of the new `V12 -> V13` sequence, and existing Flyway histories must **never** be rewritten.
2. **Planned Forward Migrations (`V14`–`V17` — Planning Entries Only, Not Created):**
   - **`V14` (Coordinated, Planned — Not Created):** Track A RBAC permission seeds, **including Member 2's exact supplier permission definitions and descriptions**, with **role grants kept strictly separate from permission definitions** (no role grants assigned/invented here; combined fresh-install & upgrade tests run after migration integration).
   - **`V15` (M1, Planned — Not Created):** Append-only `audit_logs` DDL (`GATE-03`).
   - **`V16` (M1, Planned — Not Created):** Catalogue lifecycle extensions (`active`, `brand` — `GATE-07`).
   - **`V17` (M1, Planned — Not Created):** Inventory service ledger & idempotency (`stock_operation_requests`, movement metadata — `GATE-08`).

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

# Member 1 — Authentication & RBAC Architecture Design

**Project:** Soledify Inventory Management System  
**Branch:** `feature/core-inventory` (branched from `origin/feature/warehouse-projects-ai` at `72af625`)  
**Owner:** Member 1 (Core Platform & Inventory)  
**Primary Functional Authority:** `Soledify_Member_1_Primary_Development_Guide.docx` (v1.0, 7 December 2026)  
**Status:** Phase 1 Auth & RBAC Runtime Implemented; Core Identity/RBAC Migration Coordinated at `V13` ([V13__core_identity_rbac.sql](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/resources/db/migration/V13__core_identity_rbac.sql), renamed byte-for-byte from `V12__core_identity_rbac.sql` to preserve M2's `V12__supplier_management.sql`); Planned Track A RBAC Permission Seeds (`V14`) and Persistent `audit_logs` (`V15`) Not Created Yet  

---

## Classification Legend & Source Hierarchy

### Source-of-Truth Hierarchy Used
1. **`Soledify_Member_1_Primary_Development_Guide.docx`** — primary authority for Member 1 functional requirements.
2. **`EDI-DOCS.docx`** — broader project/team context.
3. **Existing repository documentation & code** (`README.md`, `docs/*.md`, `backend/`, `frontend/`, `scripts/`, `V1`–`V11`) — actual architecture, integration conventions, and Member 3 compatibility constraints.
4. **Approved architectural decisions** — explicit implementation defaults approved for Member 1 where requirements leave technical choices open.

### Statement Labels
Every significant requirement, constraint, and design element is labeled with one of:
- **Documented requirement** — explicitly required by `Soledify_Member_1_Primary_Development_Guide.docx` (or `README.md`/`docs/`).
- **Existing implementation constraint** — verified directly in the repository at commit `72af625`.
- **Approved architecture decision** — explicitly approved by the user/project owner.
- **Proposed implementation detail** — Member 1 engineering proposal; not an explicit requirement unless labeled as such.
- **Unresolved decision** — open contradiction, ambiguity, or cross-member contract requiring confirmation before coding.

> **Pagination Note on DOCX Citations:** `Soledify_Member_1_Primary_Development_Guide.docx` contains a single explicit page break after the title/cover block (`p.1`); the remaining body relies on dynamic Word pagination without stored page numbers in `word/document.xml`. Therefore, all guide references cite **exact section headings/numbers** (`§1`–`§18`, `Appendix A`–`B`) rather than invented page numbers.

---

## 1. Documented Member 1 Requirements

Directly extracted from `Soledify_Member_1_Primary_Development_Guide.docx` and `EDI-DOCS.docx`:

1. **Identity & Authentication Ownership (§1, §2.1):**
   - **Documented requirement:** Integrate login and logout with the existing authentication architecture; do not invent a second identity system if one already exists (§2.1).
   - **Documented requirement:** Provide a stable user identity: immutable user ID, display name, email/username, active/disabled state, and assigned roles (§2.1).
   - **Documented requirement:** Hash passwords with a modern adaptive password hashing algorithm when local credentials are in scope; never store plaintext or reversible passwords (§2.1).
   - **Documented requirement:** Validate authentication on every protected backend request; frontend route guards improve UX only and are not security controls (§2.1, §10).
   - **Documented requirement:** Define token/session mechanism, expiry, refresh/logout behavior, issuer, audience, subject/user ID, and role/permission claim names (§2.1, §16).
   - **Documented requirement:** Provide a current-user endpoint (illustrated as `GET /api/v1/auth/me`) so all frontend modules can retrieve the signed-in user's identity and permissions (§2.1, §7).
   - **Documented requirement:** Ensure disabled users cannot continue accessing protected operations after the agreed revocation/session policy takes effect (§2.1).
2. **RBAC & Administration (§1, §2.2, §7, §8):**
   - **Documented requirement:** Enforce authorization centrally and server-side; permissions are the fine-grained contract, while roles are configurable bundles of permissions stored in the database or existing authorization provider (§2.2).
   - **Documented requirement:** Do not hardcode assumptions that every company uses identical role names; keep role names and permission codes documented and stable (§2.2).
   - **Documented requirement:** Provide user, role, and permission administration APIs (`GET /users`, `GET /roles`, `GET /permissions`, etc.) subject to policy, and never return password hashes, tokens, secrets, or unrestricted user records (§2.2, §7, §7.2).
   - **Documented requirement:** Preserve historical references by deactivating referenced users rather than hard-deleting them (§8.1).
3. **Cross-Domain Authorization & Scope Requirements (§2.3, §2.4, §4, §9, §10):**
   - **Documented requirement:** Apply least privilege (read-only dashboard access must not imply stock adjustment or approval permissions) and validate permitted warehouse/project scope on requested resources (§10).
   - **Documented requirement:** Actor identity for stock mutations and audit logs must be derived from the authenticated backend context, never trusted from arbitrary client input (§9).
   - **Documented requirement:** Record security-relevant actions (login success/failure where appropriate, user/role changes, permission-sensitive operations) in append-only audit logs without storing passwords, tokens, secrets, or unnecessary personal data (§4).
4. **Testing & Deliverables (§12.1, §12.2, §14A):**
   - **Documented requirement:** Backend tests must cover valid login, invalid credentials, expired/invalid token, disabled user, and role authorization (`403` for forbidden actions); frontend tests must cover login/logout navigation, protected routes, and permission-aware navigation.
5. **Context from `EDI-DOCS.docx`:**
   - **Documented requirement:** Notes a 4-person team summary (`Asmita` = M1 core system, inventory, and dashboard; `Tanmay` = M3 almost done; `Sanchita`; `Shivam` = documentation) and instructs Member 1 to gather detailed inputs from Member 3 (`Tanmay`). No technical auth rules are defined in `EDI-DOCS.docx`.

---

## 2. Requirement Traceability Matrix

| Requirement ID | Exact Guide Section | Requirement in Plain Language | Required System Behavior | Proposed Implementation Component | Status |
| --- | --- | --- | --- | --- | --- |
| `M1-AUTH-01` | `§2.1` | Reuse existing authentication architecture; no second identity system. | Extend `WarehouseSecurity` JWT filter chain rather than replacing M3 auth. | `WarehouseSecurity.java` + `com.soledify.auth.*` | Implemented |
| `M1-AUTH-02` | `§2.1`, `§8` | Stable user identity with immutable ID, display name, email/username, active state, roles. | `users` table with immutable `subject`, unique `username`/`email`, `display_name`, `active`. | `V13__core_identity_rbac.sql` (`users`), `AuthRepository` | Implemented |
| `M1-AUTH-03` | `§2.1` | Adaptive password hashing; no plaintext or reversible passwords. | Hash passwords with BCrypt (`BCryptPasswordEncoder`); never serialize `password_hash`. | `PasswordConfig`, `AuthService`, `RbacAdminService` | Implemented |
| `M1-AUTH-04` | `§2.1`, `§10` | Validate auth on every protected backend request; UI guards are UX only. | `SecurityFilterChain` + multi-issuer `JwtDecoder` validate every `/api/**` request (except explicit public routes). | `WarehouseSecurity.java`, `JwtTokenService` (`LocalTokenValidator`) | Implemented |
| `M1-AUTH-05` | `§2.1`, `§16` | Agree token mechanism, expiry, refresh/logout, issuer, audience, claims. | 15m access JWT + 7d `HttpOnly` rotated refresh token; separate `soledify-auth` issuer; M3 claims preserved. | `JwtTokenService`, `AuthService`, `AuthController` | Implemented |
| `M1-AUTH-06` | `§2.1`, `§7` | Current-user endpoint for all frontend modules. | `GET /api/auth/me` returns identity, roles, permissions, and warehouse/project scopes. | `AuthController.me()` (`AuthService.me()`) | Implemented |
| `M1-AUTH-07` | `§2.1` | Disabled users cannot continue accessing protected operations. | Block disabled users on login/refresh AND immediately invalidate locally issued access JWTs via `tv` + `active` + `subject` DB check. | `AuthService`, `JwtTokenService` (`LocalTokenValidator`) | Implemented (Approved Option A) |
| `M1-RBAC-01` | `§2.2` | Server-side central RBAC; permissions as contract; DB-backed configurable roles. | `roles`, `permissions`, `role_permissions`, `user_roles`; `JwtAuthenticationConverter` maps `permissions`. | `V13__core_identity_rbac.sql`, `RoleController`, `WarehouseSecurity` | Implemented |
| `M1-RBAC-02` | `§2.2` | Support the 7 functional role profiles without hardcoding role names in logic. | Seed 7 configurable roles in DB (`V13`); controllers check permission strings (`hasAuthority`), never role names. | `V13` role seed + `WarehouseSecurity` + M1 controllers (`V14` seed planned) | Runtime Implemented (`V14` Seed Planned) |
| `M1-USER-01` | `§7`, `§7.2`, `§8.1`, `§14A` | Admin user/role/permission management; no hard-delete of referenced users; safe DTOs. | `/api/users/*`, `/api/roles/*`, `/api/permissions`; soft disable (`active=false`); optimistic `version`. | `UserController`, `RoleController`, `PermissionController`, `RbacAdminService` | Implemented |
| `M1-SCOPE-01` | `§10`, M3 Handoff | Enforce permitted warehouse and project scopes server-side. | Store `user_warehouse_scopes` & `user_project_scopes`; emit `warehouse_ids` & `project_ids` claims consumed by M3. | `V13` scope tables + `JwtTokenService` + M3 `WarehouseScope`/`Access` | Implemented |
| `M1-CAT-01` | `§2.2`, `§2.3`, `§7` | Product master read/write access separation (`Inventory`/`Procurement`/`Sales`/`Project` read vs catalog management). | Gate catalog read vs write endpoints behind `catalog.read` vs `catalog.manage` (for Catalog phase). | `WarehouseSecurity` + future `com.soledify.catalog` | Deferred to Catalog Phase |
| `M1-INV-01` | `§2.2`, `§2.4`, `§9` | Inventory mutations authorized by permission; actor derived from authenticated JWT. | Derive actor from `auth.getName()`; gate reads/receipts/issues/adjustments by granular inventory permissions. | `WarehouseSecurity` + future `com.soledify.inventory` | Deferred to Inventory Phase |
| `M1-AUD-01` | `§4`, `§7.2`, `§10`, `§12.1` | Audit login failures/successes and user/role changes without secrets/PII; paginated permission-protected search. | Emit sanitized auth/RBAC audit events via `AuditEventPublisher` into `SpringSecurityAuditPublisher`; persistent `audit_logs` DDL + search endpoint deferred. | `SecurityAuditEvent`, `AuditEventPublisher`, `SpringSecurityAuditPublisher` | Write Abstraction Implemented (`audit_logs` DDL Deferred) |
| `M1-API-01` | `§7`, `§7.1`, `§7.2` | Consistent REST API, HTTP codes (`400/401/403/404/409`), ISO-8601 UTC timestamps, pagination, safe errors. | Use repo `/api/*` + `ProblemDetail` + `Page(items, total, page, size)` + UTC ISO-8601; document `/api/v1` deviation. | `AuthValidation`, `WarehouseValidation`, M1 controllers | Implemented (Deviation Noted) |
| `M1-UI-01` | `§2.1`, `§3`, `§12.2` | Login/logout UI, permission-aware navigation, protected routes, responsive restrained UI. | Username/password login + preserved dev token flow; `AuthContext` + `<RequirePermission>` + admin pages using `ui.tsx`. | `main.tsx`, `warehouse/api.ts`, `auth/*`, `admin/*` | Implemented |
| `M1-TEST-01` | `§12.1`, `§12.2` | Unit, API integration, and Playwright tests for auth, RBAC, disabled users, UI login/logout/guards. | JUnit (`AuthAndRbacTest`, `WarehouseSecurityMultiIssuerTest`) + `scripts/test_auth_rbac_api.py` + `frontend/tests/auth.spec.ts`. | `backend/src/test`, `scripts/`, `frontend/tests/` | Phase 1 Verified (Isolated DB) |

---

## 3. Existing Repository Constraints

All items below are **Existing implementation constraints** verified directly in the repository at `72af625`:

1. **Security Filter Chain (`WarehouseSecurity.java:40-84`):**
   - Stateless (`SessionCreationPolicy.STATELESS`), CSRF disabled.
   - `JwtAuthenticationConverter` reads JWT claim `"permissions"` (collection of non-blank strings) and maps each verbatim to `SimpleGrantedAuthority`.
   - Public routes: `DispatcherType.ERROR`, `/api/health`, `/v3/api-docs/**`, `/swagger-ui/**`, `/swagger-ui.html`.
   - Ends with `.anyRequest().denyAll()` — every new Member 1 endpoint must be explicitly added to `authorizeHttpRequests`.
2. **Existing `JwtDecoder` (`WarehouseSecurity.java:87-120`):**
   - Checks `JWT_ISSUER` (OIDC discovery) first; otherwise in `dev` profile checks `WAREHOUSE_DEV_SIGNING_KEY` (`HmacSHA256`, expected `iss = "soledify-development"`); otherwise throws `BadJwtException`.
   - Requires `aud` to contain `soledify.security.audience` (`soledify-warehouse`), non-null `exp`, and non-blank `sub` (`<= 160` chars).
3. **API & Error Format (`docs/api.md`, `application.properties:12`, `WarehouseValidation.java:13-24`):**
   - Routes use unversioned `/api/...` (not `/api/v1/...`).
   - Responses return raw DTOs or `Page(items, total, page, size)` (not `{ "data": ..., "meta": ... }`).
   - Errors use RFC 9457 `application/problem+json` (`ProblemDetail`); `WarehouseValidation` scopes `MethodArgumentNotValidException` `"errors"` formatting via `assignableTypes = { ... }` for M3's 7 controllers only.
4. **Object-Level Scope & Creation Implementation (Updated Phase 4 Batch 4D):**
   - `WarehouseScope.java:9-59` & `WarehouseService.java`: `warehouse.all` bypasses `warehouse_ids` read/manage isolation; `requireCreation()` requires dedicated `warehouse.create` (`403` otherwise, never substituted by `warehouse.all`), and warehouse creation inserts an explicit `user_warehouse_scopes` grant for the creator (`users.subject = scope.actor()`) in the same transaction so refreshed local JWTs reflect the new scope.
   - `ProjectController.java`: `project.all` bypasses `manager_subject = :actor OR id IN (:ids)` visibility; `create()` requires dedicated `project.create` (not `project.all`), defaults `manager_subject` to `actor` when omitted, and enforces `403` on foreign manager assignment unless `project.all` is held.
   - `TransferService.java`: enforces universal maker-checker (`actor != createdBy` -> `403` on `APPROVE`/`REJECT` under `FOR UPDATE`, with `APPROVE`/`REJECT` omitted from `Detail.actions` for the creator and `CANCEL` preserved).
   - `ProjectReservationInventory.java:22-30` & `ProjectStock.java:76-80`: Expose warehouse stock to project flows only when token also carries `warehouse.read` or `warehouse.manage`.
5. **Existing Capability & Dev Tooling:**
   - `WorkspaceAccess.java:18-40`: `GET /api/workspace` returns `Session(warehouses, projects, canCreate, canManage, admin, catalog, canManageCatalog, inventory, developmentData)` where `canCreate` evaluates `warehouse.create`.
   - `scripts/warehouse_token.py`: Mints HS256 dev tokens (`iss="soledify-development"`, `aud=["soledify-warehouse"]`) for all M3 API tests (`test_*_api.py`) and E2E setup (`README.md:78-80`).
6. **Frontend Sign-In & Playwright Constraint (`main.tsx:87-121`, `frontend/tests/*.spec.ts`):**
   - `main.tsx` stores `{ token, overview }` in `useState` and attaches `Bearer <token>` in `api.ts:100-119`.
   - All 10 Playwright specs sign in using `page.getByLabel('Access token').fill(...)` and `page.getByRole('button', { name: 'Open workspace' }).click()`.
7. **Schema Constraint (`V1`–`V11`):**
   - `V2`–`V8` store actor/manager subjects in `VARCHAR(160)` columns (`projects.manager_subject` is `utf8mb4_0900_as_cs`).
   - `V1`–`V11` contain no `users`, `roles`, `permissions`, or `refresh_tokens` tables and must never be edited.

---

## 4. Approved Architecture Decisions

All items below are **Approved architecture decisions**:

1. **Authentication & Persistence:** Database-backed users; username/password login; BCrypt password hashing; 15-minute access JWT lifetime; persisted refresh tokens stored as hashes with rotation and reuse detection; logout revokes refresh token; disabled users cannot log in or refresh; retain existing manual development JWT workflow as a secondary development option; no public self-registration.
2. **JWT Compatibility & Signing Separation:** Preserve `iss`, `aud`, `sub`, `exp`, `permissions`, `warehouse_ids`, `project_ids`; preserve `soledify-warehouse` audience, M3 permission strings, M3 scope checks, `/api/workspace`, and `scripts/warehouse_token.py`; introduce separate local-auth config (`AUTH_JWT_SIGNING_KEY`, `AUTH_JWT_ISSUER=soledify-auth`) without repurposing external `JWT_ISSUER` or `WAREHOUSE_DEV_SIGNING_KEY`; additive claims allowed only if non-breaking.
3. **Disabled-User Immediate Invalidation (Option A Approved):** Locally issued access JWTs include token-version claim `tv`; every authenticated local-token request checks `users.active = TRUE` and `users.token_version = claim.tv` directly in the DB (no delay-inducing cache); disabling an account or changing/resetting password increments `token_version` and invalidates active access tokens immediately; M3 development tokens and external OIDC tokens retain their existing validation path without DB user lookup.
4. **Refresh-Token Transport & Lifetime:** Deliver refresh tokens via `HttpOnly` cookie (`Secure` in production, `SameSite=Lax` where compatible, restricted `Path=/api/auth`, cleared on logout), protected against CSRF via `Origin`/`Referer` validation on `/api/auth/refresh` and `/api/auth/logout`; 7-day (`P7D`) configurable initial default lifetime; hashed storage + rotation + reuse detection.
5. **Initial Administrator Bootstrap:** Controlled, auditable first-admin creation with zero hardcoded default passwords and zero committed credentials (separate dev vs production flows).
6. **Frontend:** Standard username/password login UI while preserving `"Access token"` and `"Open workspace"` selectors for the secondary development flow and Playwright compatibility.
7. **Database Migrations:** `V1`–`V11` remain untouched; `V12` is reserved for Member 2 supplier management; Member 1's core identity/RBAC schema lives at `V13__core_identity_rbac.sql`; planned coordinated additions (`role_permissions` seed, `audit_logs`, etc.) begin at `V14+`.

---

## 5. Role & Permission Matrix

### 5.1 Verification of Guide Roles (`Soledify_Member_1_Primary_Development_Guide.docx` §2.2)
The guide explicitly defines **7 suggested functional roles** (not `ADMIN`, `MANAGER`, `STAFF`, `VIEWER`) and requires storing role-permission mappings in the database rather than hardcoding role assumptions:

1. **`Super Admin`** (`SUPER_ADMIN`) — *"User/role administration and all system permissions."*
2. **`Inventory Manager`** (`INVENTORY_MANAGER`) — *"Read catalogue and stock; manage stock adjustments subject to approval policy; view inventory reports."*
3. **`Warehouse Manager`** (`WAREHOUSE_MANAGER`) — *"Read warehouse stock and execute only permitted warehouse operations; Member 3 owns transfer workflow."*
4. **`Project Manager`** (`PROJECT_MANAGER`) — *"Read product availability and project-related material status; Member 3 owns project workflow."*
5. **`Procurement Manager`** (`PROCUREMENT_MANAGER`) — *"Read product master and availability; Member 2 owns purchase/procurement actions."*
6. **`Sales Executive`** (`SALES_EXECUTIVE`) — *"Read product catalogue and permitted availability; Member 2 owns sales actions."*
7. **`Management / Viewer`** (`MANAGEMENT_VIEWER`) — *"Read-only dashboard and reports allowed by policy."*

### 5.2 Complete Role-Permission Matrix

Legend for assignment basis:
- **D** = **Directly required by guide** (§2.2 explicit description).
- **M** = **Reasonable mapping** of a documented responsibility to repository/proposed permissions (**Proposed implementation detail**).
- **P** = **Additional proposed permission** requiring confirmation (**Proposed implementation detail**).
- **U** = **Unresolved / Open overlap** (not assigned by default or requires team confirmation).
- `—` = Not assigned (least privilege).

| Permission Code | Origin | Super Admin | Inventory Mgr | Warehouse Mgr | Project Mgr | Procurement Mgr | Sales Exec | Management / Viewer |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| **Member 1 Proposed Permissions** | | | | | | | | |
| `users.read` | Proposed (`M1-RBAC`) | **D** | — | — | — | — | — | — |
| `users.manage` | Proposed (`M1-RBAC`) | **D** | — | — | — | — | — | — |
| `roles.manage` | Proposed (`M1-RBAC`) | **D** | — | — | — | — | — | — |
| `catalog.read` | Proposed (`M1-CAT`) | **D** | **M** | **P** | **M** | **M** | **M** | **P** |
| `catalog.manage` | Proposed (`M1-CAT`) | **D** | **U** *(note 1)* | — | — | — | — | — |
| `inventory.read` | Proposed (`M1-INV`) | **D** | **M** | **M** | **M** | **M** | **M** | **P** |
| `inventory.receive` | Proposed (`M1-INV`) | **D** | **U** *(note 2)* | **U** *(note 2)* | — | **U** *(note 2)* | — | — |
| `inventory.issue` | Proposed (`M1-INV`) | **D** | **U** *(note 2)* | — | — | — | **U** *(note 2)* | — |
| `inventory.adjust` | Proposed (`M1-INV`) | **D** | **M** *(subject to §17 approval)* | — | — | — | — | — |
| `audit.read` | Proposed (`M1-AUD`) | **D** | **P** *(inventory reports/audit)* | — | — | — | — | **P** *(policy)* |
| **Existing Member 3 Permissions (Preserved Verbatim)** | | | | | | | | |
| `warehouse.read` | Existing M3 | **D** | **P** *(read warehouse stock/reports)* | **M** | **M** *(availability lookup)* | **P** *(note 3)* | **P** *(note 3)* | **M** |
| `warehouse.manage` | Existing M3 | **D** | — | **M** | — | — | — | — |
| `warehouse.all` | Existing M3 | **D** | **U** *(scope)* | **U** *(scoped by `warehouse_ids`)* | **U** *(scope)* | **U** *(scope)* | **U** *(scope)* | **M** *(or scoped)* |
| `transfer.create` | Existing M3 | **D** | — | **M** | **U** *(note 4)* | — | — | — |
| `transfer.approve` | Existing M3 | **D** | — | **M** *(note 4)* | — | — | — | — |
| `transfer.dispatch` | Existing M3 | **D** | — | **M** | — | — | — | — |
| `transfer.receive` | Existing M3 | **D** | — | **M** | — | — | — | — |
| `project.read` | Existing M3 | **D** | — | — | **M** | — | — | **M** |
| `project.manage` | Existing M3 | **D** | — | — | **M** | — | — | — |
| `project.all` | Existing M3 | **D** | — | — | **U** *(assigned via `project_ids`/manager)* | — | — | **M** *(or scoped)* |
| `bom.manage` | Existing M3 | **D** | — | — | **M** | — | — | — |
| `reservation.create` | Existing M3 | **D** | — | — | **M** | — | — | — |
| `reservation.release` | Existing M3 | **D** | — | — | **M** | — | — | — |
| `dispatch.manage` | Existing M3 | **D** | — | **U** *(note 5)* | **M** *(or Warehouse Mgr; note 5)* | — | — | — |
| `recommendations.read` | Existing M3 | **D** | — | — | **M** | — | — | **M** |
| `recommendations.approve` | Existing M3 | **D** | — | — | **U** *(engineering reviewer role?)* | — | — | — |
| **Member 2 Permissions** | *Pending M2* | *(Open)* | — | — | — | *(Open for M2)* | *(Open for M2)* | *(Open)* |

**Notes on Unresolved Role Overlaps (Do Not Guess Without Confirmation):**
1. **`catalog.manage`:** Guide §2.2 does not explicitly name which manager role creates/edits SKUs; only `Super Admin` has "all system permissions". Needs confirmation whether `Inventory Manager` also receives `catalog.manage`.
2. **`inventory.receive` & `inventory.issue`:** Guide §9 states Member 2 calls GRN (`Receive`) and Sales issue (`Issue`). Confirm whether these permissions belong to `Procurement Manager` / `Sales Executive` (via M2 workflows), `Warehouse Manager`, or `Inventory Manager`.
3. **`warehouse.read` for Procurement/Sales:** Required in M3's `ProjectStock` if viewing warehouse-level stock via M3 routes; Member 1's `/api/inventory` endpoints will use `inventory.read`.
4. **`transfer.create` for Project Manager & `transfer.approve` segregation:** M3's `BomController` checks `transfer.create` for "Request stock transfer" from a BOM line. Confirm whether `Project Manager` may create transfer drafts and whether `transfer.approve` should be separated from `transfer.create`.
5. **`dispatch.manage` & `recommendations.approve`:** Confirm whether project dispatch is executed by `Project Manager` or `Warehouse Manager`, and whether `recommendations.approve` belongs to an engineering reviewer rather than `Project Manager`.
6. **Cost visibility (§17):** `WarehouseInventory` currently returns `inventoryValue` to any `warehouse.read` user. Confirm whether `Management / Viewer` or other roles may see cost/valuation data.

---

## 6. Core Identity Data Model (`V13__core_identity_rbac.sql`)

**Existing implementation constraint:** Inspecting `V1`–`V11` confirms no user, role, permission, or token tables exist. `V2` (`warehouses`) and `V5` (`projects`) already exist and store `manager_subject VARCHAR(160)` (`utf8mb4_0900_as_cs` on `projects`). Under the agreed Flyway sequence, `V12` is Member 2's `V12__supplier_management.sql` (`checksum: -742688077`, `SHA-256: 6EFDFB2D43003156FD56F4E309D8914C1A375588E3A88EFF7E1987EBB0BC4B09`), and Member 1's identity migration sits at **`V13__core_identity_rbac.sql`** (`SHA-256: 7D297B8A90A5EEB558186DC9B75456F48291C2BCA6899961A9A9D7BC2AA46D97`, byte-for-byte identical to the pre-coordination file). `V1`–`V11` and M2's `V12` are preserved untouched; `V14`–`V17` remain planned entries only.

Tables defined in `V13__core_identity_rbac.sql` (`InnoDB`, `utf8mb4`):

```mermaid
erDiagram
    users ||--o{ user_roles : has
    roles ||--o{ user_roles : assigned_to
    roles ||--o{ role_permissions : grants
    permissions ||--o{ role_permissions : included_in
    users ||--o{ user_warehouse_scopes : scoped_to
    warehouses ||--o{ user_warehouse_scopes : permits
    users ||--o{ user_project_scopes : scoped_to
    projects ||--o{ user_project_scopes : permits
    users ||--o{ refresh_tokens : owns
    refresh_tokens |o--o| refresh_tokens : rotated_to
```

1. **`users`**
   - `id BIGINT AUTO_INCREMENT PRIMARY KEY`
   - `subject VARCHAR(160) COLLATE utf8mb4_0900_as_cs NOT NULL UNIQUE` — immutable ID used in JWT `sub` and M3 `manager_subject`/`actor` columns; never reused even after disablement.
   - `username VARCHAR(80) NOT NULL UNIQUE`
   - `email VARCHAR(160) NOT NULL UNIQUE`
   - `display_name VARCHAR(120) NOT NULL`
   - `password_hash VARCHAR(255) NOT NULL`
   - `active BOOLEAN NOT NULL DEFAULT TRUE`
   - `token_version BIGINT NOT NULL DEFAULT 1` — incremented on disable, forced sign-out, or password change/reset.
   - `must_change_password BOOLEAN NOT NULL DEFAULT FALSE`
   - `version BIGINT NOT NULL DEFAULT 0` — optimistic lock for `PUT /api/users/{id}`.
   - `last_login_at DATETIME(6) NULL`
   - `disabled_at DATETIME(6) NULL`, `disabled_by VARCHAR(160) NULL`
   - `created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6))`
   - `updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6))`
   - Index: `INDEX idx_users_active_name (active, display_name)`
   - **Deletion policy:** No hard delete (`DELETE` blocked by FK/service policy) to preserve audit/history integrity (`§8.1`); users are deactivated via `active = FALSE`.

2. **`roles`**
   - `id BIGINT AUTO_INCREMENT PRIMARY KEY`
   - `code VARCHAR(64) NOT NULL UNIQUE`
   - `name VARCHAR(120) NOT NULL`
   - `description VARCHAR(500) NULL`
   - `system_role BOOLEAN NOT NULL DEFAULT FALSE`
   - `active BOOLEAN NOT NULL DEFAULT TRUE`
   - `version BIGINT NOT NULL DEFAULT 0`
   - `created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6))`
   - `updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6))`

3. **`permissions`**
   - `id BIGINT AUTO_INCREMENT PRIMARY KEY`
   - `code VARCHAR(80) COLLATE utf8mb4_0900_as_cs NOT NULL UNIQUE` *(case-sensitive collation matches JWT authority comparisons)*
   - `name VARCHAR(120) NOT NULL`
   - `description VARCHAR(240) NOT NULL`
   - `module VARCHAR(40) NOT NULL`
   - `created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6))`
   - `updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6))`
   - Index: `INDEX idx_permissions_module (module, code)`

4. **`role_permissions`**
   - `role_id BIGINT NOT NULL`, `permission_id BIGINT NOT NULL`
   - `assigned_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6))`
   - `PRIMARY KEY (role_id, permission_id)`
   - `CONSTRAINT fk_role_permissions_role FOREIGN KEY (role_id) REFERENCES roles (id)`
   - `CONSTRAINT fk_role_permissions_permission FOREIGN KEY (permission_id) REFERENCES permissions (id)`
   - Index: `INDEX idx_role_permissions_permission (permission_id)`

5. **`user_roles`**
   - `user_id BIGINT NOT NULL`, `role_id BIGINT NOT NULL`
   - `assigned_by VARCHAR(160) COLLATE utf8mb4_0900_as_cs NOT NULL`, `assigned_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6))`
   - `PRIMARY KEY (user_id, role_id)`
   - `CONSTRAINT fk_user_roles_user FOREIGN KEY (user_id) REFERENCES users (id)`
   - `CONSTRAINT fk_user_roles_role FOREIGN KEY (role_id) REFERENCES roles (id)`
   - Index: `INDEX idx_user_roles_role (role_id)`

6. **`user_warehouse_scopes` & `user_project_scopes`**
   - `user_warehouse_scopes(user_id BIGINT NOT NULL, warehouse_id BIGINT NOT NULL, assigned_by VARCHAR(160) COLLATE utf8mb4_0900_as_cs NOT NULL, assigned_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)), PRIMARY KEY (user_id, warehouse_id))` with FKs to `users(id)` and `warehouses(id)`.
   - `user_project_scopes(user_id BIGINT NOT NULL, project_id BIGINT NOT NULL, assigned_by VARCHAR(160) COLLATE utf8mb4_0900_as_cs NOT NULL, assigned_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)), PRIMARY KEY (user_id, project_id))` with FKs to `users(id)` and `projects(id)`.
   - **Lifecycle constraint:** If a warehouse or project is deactivated/completed, scope rows remain harmlessly (or can be updated by an admin); scopes only take effect when `warehouse.all` / `project.all` is not held by the user's roles.

7. **`refresh_tokens`**
   - `id BIGINT AUTO_INCREMENT PRIMARY KEY`
   - `user_id BIGINT NOT NULL` (`FK -> users(id)`)
   - `family_id CHAR(36) NOT NULL`
   - `token_hash CHAR(64) NOT NULL UNIQUE` — SHA-256 hex digest of raw 256-bit token
   - `issued_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6))`
   - `expires_at DATETIME(6) NOT NULL`
   - `revoked_at DATETIME(6) NULL`
   - `revoked_reason VARCHAR(40) NULL` (`ROTATED`, `LOGOUT`, `REUSE_DETECTED`, `USER_DISABLED`, `PASSWORD_CHANGED`, `ADMIN_RESET`)
   - `replaced_by_id BIGINT NULL` (`FK -> refresh_tokens(id)`)
   - `created_ip VARCHAR(64) NULL`, `user_agent VARCHAR(240) NULL`
   - Indexes: `INDEX idx_refresh_tokens_user_active (user_id, revoked_at, expires_at)`, `INDEX idx_refresh_tokens_family (family_id)`, `INDEX idx_refresh_tokens_expires (expires_at)`

---

## 7. Proposed API Contract & Compatibility Deviation

### 7.1 Explicit Compatibility Deviation: `/api/v1` + `{data, meta}` vs. Repository `/api` + `ProblemDetail`
- **Documented requirement (`M1 Guide §7, §7.1, §7.2`):** Illustrates `/api/v1/...` paths and a custom `{ "data": {...}, "meta": {"requestId": "..."} }` / `{ "error": {...} }` JSON envelope, while explicitly stating: *"Endpoint names below are illustrative; adapt to existing repository conventions and agree the final version with the team."*
- **Existing implementation constraint (`docs/api.md`, `WarehouseValidation.java`, `application.properties:12`):** All 49 existing Member 3 endpoints use unversioned `/api/...` paths, return raw DTOs or `Page(items, total, page, size)`, and return RFC 9457 `application/problem+json` `ProblemDetail` (with an `"errors"` field map on `400` validation failures).
- **Compatibility Decision (**Proposed implementation detail**):**
  1. **Use `/api/...` and `ProblemDetail` + `Page(items, total, page, size)`** across all Member 1 endpoints so frontend `api.ts`, M3 controllers, and OpenAPI schemas remain 100% uniform.
  2. **Do not break or re-prefix existing M3 routes.**
  3. **Team Communication Action:** Communicate this alignment explicitly to Member 2 and Member 3 (and confirm no external consumer requires `/api/v1` before implementation).

### 7.2 Documented vs. Proposed Endpoints

- **Explicitly required by M1 Guide (§2.1, §7):**
  - Login, logout, current-user (`/api/auth/login`, `/api/auth/logout`, `/api/auth/me`)
  - User, role, and permission query/administration (`/api/users`, `/api/roles`, `/api/permissions`)
- **Proposed implementation details (not literally named in the guide, required by approved architecture & M3 integration):**
  - `POST /api/auth/refresh`, `POST /api/auth/change-password`
  - `GET /api/users/directory`, `POST/PUT /api/users/{id}`, `POST /api/users/{id}/disable`, `POST /api/users/{id}/enable`, `PUT /api/users/{id}/roles`, `PUT /api/users/{id}/scopes`, `POST /api/users/{id}/reset-password`
  - `POST/GET/PUT /api/roles/{id}`

#### Endpoint Specifications (`/api/auth/*`, `/api/users/*`, `/api/roles/*`, `/api/permissions/*`)

| Method & Path | Security / Permission | Request | Success Response | Error Cases |
| --- | --- | --- | --- | --- |
| `POST /api/auth/login` | `permitAll()` | `{ identifier, password }` (`@NotBlank`) | `200`: `{ accessToken, tokenType: "Bearer", expiresIn: 900, user }` + `Set-Cookie` refresh cookie | `400` validation; `401` invalid credentials or disabled user |
| `POST /api/auth/refresh` | `permitAll()` + Origin check + refresh cookie | *(Reads `HttpOnly` refresh cookie)* | `200`: `{ accessToken, tokenType: "Bearer", expiresIn: 900, user }` + rotated `Set-Cookie` | `401` missing/expired/revoked/reused cookie or disabled user; `403` invalid `Origin` |
| `POST /api/auth/logout` | `permitAll()` + Origin check (if cookie present) | Optional `{ allSessions?: boolean }` | `204` + cleared `Set-Cookie` (`Max-Age=0`) | `403` invalid `Origin` |
| `GET /api/auth/me` | Authenticated JWT | — | `200`: `{ subject, username, email, displayName, active, mustChangePassword, roles, permissions, warehouseScope, projectScope, source }` | `401` missing/invalid/expired/revoked JWT |
| `POST /api/auth/change-password` | Locally authenticated user | `{ currentPassword, newPassword }` | `204` *(revokes refresh tokens + increments `tv`)* | `400` weak/same password; `401` wrong `currentPassword`; `403` non-local token |
| `GET /api/users/directory` | `users.read` \| `users.manage` \| `warehouse.manage` \| `project.manage` | `?search=&page=0&size=20` | `200`: `Page<{ id, subject, displayName }>` (active users only) | `401`, `403` |
| `GET /api/users` | `users.read` \| `users.manage` | `?search=&active=&role=&page=0&size=20` | `200`: `Page<UserSummary>` *(no `passwordHash`)* | `401`, `403` |
| `POST /api/users` | `users.manage` | `{ username, email, displayName, initialPassword, roleIds, warehouseIds, projectIds }` | `201` + `Location` + `UserDetail` | `400`, `403`, `409` duplicate username/email |
| `GET /api/users/{id}` | `users.read` \| `users.manage` | — | `200`: `UserDetail` | `401`, `403`, `404` |
| `PUT /api/users/{id}` | `users.manage` | `{ displayName, email, version }` | `200`: `UserDetail` | `400`, `403`, `404`, `409` stale `version` or duplicate email |
| `POST /api/users/{id}/disable` | `users.manage` | `{ version }` | `200`: `UserDetail` *(revokes tokens + increments `tv`)* | `403`, `404`, `409` self-disable / last `SUPER_ADMIN` / stale `version` |
| `POST /api/users/{id}/enable` | `users.manage` | `{ version }` | `200`: `UserDetail` | `403`, `404`, `409` |
| `PUT /api/users/{id}/roles` | `users.manage` | `{ roleIds, version }` | `200`: `UserDetail` | `400`, `403`, `404`, `409` self-lockout / last `SUPER_ADMIN` |
| `PUT /api/users/{id}/scopes` | `users.manage` | `{ warehouseIds, projectIds, version }` | `200`: `UserDetail` | `400` unknown warehouse/project ID, `403`, `404`, `409` |
| `POST /api/users/{id}/reset-password` | `users.manage` | `{ temporaryPassword, mustChangePassword, version }` | `204` *(revokes refresh tokens + increments `tv`)* | `400`, `403`, `404`, `409` |
| `GET /api/roles` | `users.read` \| `roles.manage` | `?page=0&size=20` | `200`: `Page<RoleSummary>` | `401`, `403` |
| `POST /api/roles` | `roles.manage` | `{ code, name, description, permissionCodes }` | `201`: `RoleDetail` | `400`, `403`, `409` duplicate code |
| `GET /api/roles/{id}` | `users.read` \| `roles.manage` | — | `200`: `RoleDetail` | `401`, `403`, `404` |
| `PUT /api/roles/{id}` | `roles.manage` | `{ name, description, active, permissionCodes, version }` | `200`: `RoleDetail` *(optional: increment `tv` for affected users or rely on 15m TTL + refresh)* | `400`, `403`, `404`, `409` |
| `GET /api/permissions` | `users.read` \| `roles.manage` | — | `200`: `List<PermissionItem>` | `401`, `403` |

---

## 8. Authentication, Token Lifecycle & Initial Admin Bootstrap

### 8.1 Multi-Source Signing & Verification Separation (**Approved architecture decision** + **Proposed implementation detail**)
- **Local issuer properties (separate from OIDC `JWT_ISSUER` and dev `WAREHOUSE_DEV_SIGNING_KEY`):**
  - `AUTH_JWT_ISSUER` (default `soledify-auth`)
  - `AUTH_JWT_SIGNING_KEY` (`>= 32` bytes for HS256; required whenever local login is enabled; **never** falls back to `JWT_ISSUER`)
  - `AUTH_ACCESS_TOKEN_TTL=PT15M` (15 minutes)
  - `AUTH_REFRESH_TOKEN_TTL=P7D` (7 days initial default, configurable via env)
- **Claims emitted on locally issued access JWT:**
  - Standard/M3-compatible claims: `iss` (`soledify-auth`), `aud` (`["soledify-warehouse"]`), `sub` (`users.subject`), `iat`, `exp` (`now + 15m`), `permissions` (`List<String>`), `warehouse_ids` (`List<Long>`), `project_ids` (`List<Long>`).
  - Additive M1 claims (ignored by M3): `uid` (`users.id`), `tv` (`users.token_version`), `roles` (`List<String>`).
- **Multi-Issuer `JwtDecoder` Routing:** Inspect JWT `iss` claim safely before signature verification and dispatch to:
  1. Local `NimbusJwtDecoder` (when `iss == AUTH_JWT_ISSUER` and `AUTH_JWT_SIGNING_KEY` configured).
  2. External OIDC `NimbusJwtDecoder.withIssuerLocation(JWT_ISSUER)` (when `JWT_ISSUER` is non-blank and matches `iss`).
  3. Existing Development `NimbusJwtDecoder` (when `dev` profile active, `WAREHOUSE_DEV_SIGNING_KEY` configured, and `iss == "soledify-development"`).

### 8.2 Refresh Token Rotation & Reuse Detection (**Approved architecture decision**)
- On login: generate 32-byte `SecureRandom` Base64URL opaque token, store `SHA-256` hex digest in `refresh_tokens` with a new `family_id`, and return via `Set-Cookie: soledify_refresh=...; HttpOnly; SameSite=Lax; Path=/api/auth; Max-Age=604800` (`; Secure` when HTTPS/non-local).
- On `POST /api/auth/refresh`:
  1. Lock matching `refresh_tokens` row (`SELECT ... FOR UPDATE`) by `token_hash`.
  2. If row is revoked (`revoked_at IS NOT NULL`) → **reuse detected**: revoke entire `family_id` (`revoked_reason = 'REUSE_DETECTED'`), emit audit event, clear cookie, return `401`.
  3. If expired or `users.active = FALSE` → revoke row/family, clear cookie, return `401`.
  4. Otherwise mark old row `revoked_at = UTC_TIMESTAMP(6)` (`revoked_reason = 'ROTATED'`), insert new row in same `family_id` (`replaced_by_id`), re-query user's **current** active roles, permissions, and warehouse/project scopes, issue fresh 15-minute access JWT + rotated cookie.

### 8.3 Initial Administrator Bootstrap (**Approved architecture decision** + **Proposed implementation detail**)
- **No hardcoded default passwords and no committed credentials.** No `INSERT INTO users` in `V13__core_identity_rbac.sql`.
- **Development (`dev` profile):**
  - `db/dev/R__sample_core_users.sql` may insert fictional `DEMO` / `dev-*` users (matching `dev-warehouse-manager`, `dev-project-manager`, `dev-priya`, `dev-arjun`, `dev-meera`) **only** with either a local dev-only setup or disabled password login unless explicitly configured via `SOLEDIFY_DEV_ADMIN_PASSWORD` / bootstrap command. **Proposed implementation detail:** Even in `dev`, generate/set local admin password via environment variable or bootstrap CLI rather than committing a known password in `V13` or repeatable seeds.
- **Production / Clean Database Bootstrap:**
  - Provide a controlled one-time Spring `ApplicationRunner` / CLI bootstrap mode triggered only when:
    1. `users` table has **zero** `SUPER_ADMIN` accounts (`COUNT(*) = 0`), AND
    2. Explicit bootstrap env vars are provided at startup (`SOLEDIFY_BOOTSTRAP_ADMIN_USERNAME`, `SOLEDIFY_BOOTSTRAP_ADMIN_EMAIL`, `SOLEDIFY_BOOTSTRAP_ADMIN_PASSWORD` — validated for minimum complexity), OR interactive CLI prompt.
  - Creates the initial `SUPER_ADMIN` with `must_change_password = TRUE`, writes an `INITIAL_ADMIN_BOOTSTRAPPED` audit entry, and logs only the created `subject`/username (never the password). Once a `SUPER_ADMIN` exists, the bootstrapper is a permanent no-op.

---

## 9. Immediate Invalidation Policy (**Approved Decision**)

- **Approved architecture decision:** Locally issued access JWTs include `tv` (`users.token_version`) and are checked against `users.active` and `users.token_version` on **every** authenticated request, with **zero caching** that could delay invalidation.
- **Scope isolation:** Applies **exclusively** when `jwt.getIssuer()` matches `AUTH_JWT_ISSUER` (`soledify-auth`). Tokens issued by `scripts/warehouse_token.py` (`iss = "soledify-development"`) and external OIDC (`JWT_ISSUER`) skip this DB check and retain their exact existing stateless validation.
- **Database Lookup & Performance Implications:**
  - **Query:** `SELECT active, token_version FROM users WHERE id = :uid` (single primary-key lookup on `BIGINT PRIMARY KEY`, `O(1)` InnoDB clustered index read, `< 0.5 ms` on local/LAN MySQL 8.4).
  - **Failure behavior:** If user row is missing, `active = FALSE`, or `token_version != claim("tv")`, throw `InsufficientAuthenticationException` / `BadCredentialsException` so `WarehouseSecurity`'s `AuthenticationEntryPoint` returns `401 Unauthorized` (`ProblemDetail`).
  - **Account-wide invalidation triggers:** Disabling a user (`POST /api/users/{id}/disable`), admin password reset, or self password change atomically increments `users.token_version = token_version + 1` and revokes all active rows in `refresh_tokens` for that `user_id` inside one `@Transactional` operation.
  - **Scaling note:** At current modular-monolith team scale, 1 PK lookup per authenticated API request is negligible compared to the business SQL queries already executed by controllers/services; if future throughput requires optimization, only synchronized distributed invalidation (never uncoordinated local TTL caching) would be permissible.

---

## 10. Frontend Integration

- **Sign-In Screen (`frontend/src/main.tsx` / `frontend/src/auth/`):**
  - Default view (**Proposed implementation detail**): Username/Email + Password form calling `POST /api/auth/login` (`credentials: 'include'`), storing `accessToken` + user profile in React memory (`AuthProvider` + `AccessContext`).
  - Secondary development flow (**Approved architecture decision**): A `"Development access token"` option (shown in `dev` mode / toggleable panel) preserving the **exact label `"Access token"`** and **exact button `"Open workspace"`** calling `GET /api/workspace` so all 10 existing Playwright tests in `frontend/tests/*.spec.ts` continue passing without modification.
  - **Verification caveat:** In Playwright specs, `page.getByLabel('Access token')` must be immediately reachable on `/warehouses` (or exposed cleanly without requiring an extra hidden click if M3 specs are kept unmodified — **Proposed implementation detail:** render the `"Development access token"` section directly below or as an expanded/accessible fieldset when `import.meta.env.DEV` is true, or verify exact Playwright locator behavior during Milestone 5!).
- **Safe Access-Token Handling & Refresh Flow (`frontend/src/warehouse/api.ts`):**
  - Access JWT stays strictly in React state/memory (never `localStorage`).
  - On page reload, `App` performs one silent `POST /api/auth/refresh` (`credentials: 'include'`) before showing `SignIn` (skipped if user explicitly signed out or in dev-token mode).
  - When `apiResponse` receives `401` on a locally-authenticated session, use a single in-flight refresh promise mutex (`refreshInFlight`) to call `POST /api/auth/refresh` once, retry the failed request with the new Bearer token, or clear session and show `SignIn` if refresh fails.
- **Navigation & Route Guards:**
  - Derive sidebar visibility and `<RequirePermission>` route guards from `GET /api/auth/me` `permissions` (plus `/api/workspace` compatibility), adding `Users & Roles` navigation for `users.read`/`users.manage`/`roles.manage`.

---

## 11. Security Considerations

1. **CSRF / Origin Protection for Cookie Endpoints (`POST /api/auth/refresh`, `POST /api/auth/logout`):**
   - Because refresh tokens travel in an `HttpOnly` cookie and `WarehouseSecurity` disables Spring's CSRF token filter for stateless Bearer routes, `/api/auth/refresh` and `/api/auth/logout` **must** validate the HTTP `Origin` (or `Referer` fallback) header against an explicit allowed-origins list (`AUTH_ALLOWED_ORIGINS`, default `http://127.0.0.1:5173,http://localhost:5173`) and require a non-simple custom header (e.g., `X-Requested-With: fetch`) or `Content-Type: application/json` to block cross-site form submissions.
2. **Cookie Attributes:**
   - `HttpOnly`: Prevents JavaScript/XSS access to refresh tokens.
   - `SameSite=Lax`: Allows normal top-level navigation while blocking cross-site POSTs in modern browsers.
   - `Path=/api/auth`: Cookie is never sent on `/api/warehouses`, `/api/projects`, or `/api/users` calls.
   - `Secure`: Enabled via configurable property `soledify.auth.cookie-secure=${AUTH_COOKIE_SECURE:false}` (`false` only for local HTTP `127.0.0.1`, **`true` in HTTPS deployments**).
3. **Credential & Error Hygiene:**
   - BCrypt (`BCryptPasswordEncoder`) for passwords; SHA-256 for random 256-bit refresh tokens.
   - Identical `401` message (`"Invalid credentials."`) for invalid login attempts; never return `password_hash`, `token_hash`, or raw refresh token in logs or audit metadata.
4. **Input Validation & SQL Safety:**
   - Parameterized `JdbcClient` queries only; Jakarta Bean Validation (`@NotBlank`, `@Email`, `@Size`, `@Pattern`) handled via `ProblemDetail` (`errors` map).

---

## 12. Member 3 Compatibility

- **Zero changes to M3 business packages (`com.soledify.warehouse` operational services, `com.soledify.project`) or `V1`–`V11`.**
- All **16** M3 permission strings remain case-sensitive and unchanged.
- `scripts/warehouse_token.py` and `WAREHOUSE_DEV_SIGNING_KEY` (`iss="soledify-development"`) remain intact for M3's 11 Python API suites.
- `GET /api/workspace` keeps all 5 existing response properties (`warehouses`, `projects`, `canCreate`, `canManage`, `developmentData`).
- `WarehouseScope` (`warehouse_ids`, `warehouse.all`, `warehouse.create`) and `ProjectController.Access` (`project_ids`, `project.all`, `project.create`, `manager_subject`) work seamlessly with locally issued JWTs populated from `user_warehouse_scopes`, `user_project_scopes`, and `users.subject` (`V13__core_identity_rbac.sql` leaves `role_permissions` at `0` rows; `V14`–`V17` remain planned).
- M3's 10 Playwright specs remain compatible via preserved `"Access token"` / `"Open workspace"` controls.

---

## 13. Member 2 Integration Points *(Updated Batch 1 — 2026-12-10)*

- **Integrated Shared Foundation & Batch 2 Workflows:** M2 modules (`supplier`, `purchase`, `grn`, `customer`, `sales`, `analytics`, `portal`, `export`) and all **`17` M2 permissions** are integrated into `WarehouseSecurity` (preserving M1 multi-issuer `JwtDecoder` + `LocalTokenValidator`), `WorkspaceAccess`, fail-closed `PortalService`, `V14__rbac_permissions_seed.sql` + `V15__persistent_audit_logs.sql` + `V18`–`V21` (`V21.employees.user_id` -> `users(id)`), authoritative `InventoryStockService` calls from `GrnService` and `SalesOrderService`, M2 `WarehouseScope` & `DEC-10` cost gating, `GET /api/audit-events` (`audit.read`/`roles.manage`), and `GET /api/dashboard/summary`.
- **Remaining Policy Gates:** `SUPER_ADMIN` receives all `42` active system permissions via `V14`, while operational M2 role grants (`PROCUREMENT_MANAGER`, `SALES_EXECUTIVE`), `inventory.receive`/`issue`, `inventory.adjust` (`DEC-01`), non-admin `audit.read` (`DEC-12`), and optional `V16`/`V17` migrations remain deferred until explicit policy/schema sign-off.

---

## 14. Implementation Phases

*(Do not begin until this revised design is reviewed and unresolved items are confirmed.)*

| Phase | Deliverables | Dependencies |
| --- | --- | --- |
| **Phase 1: Database (`V13`)** | `V13__core_identity_rbac.sql` (renamed byte-for-byte from `V12__core_identity_rbac.sql`; FK dependencies on `V2.warehouses` and `V5.projects`) | Coordinated with M2 `V12__supplier_management.sql` (`checksum: -742688077`); `V14` permission seeds (incl. M2 exact supplier definitions; role grants separate) planned, not created. |
| **Phase 2: Backend Auth & Immediate Invalidation** | `PasswordConfig`, `JwtTokenService`, multi-issuer `JwtDecoder`, `LocalUserAccessValidator` (Option A `tv` + `active`), `AuthService`/`AuthController` (`/login`, `/refresh`, `/logout`, `/me`, `/change-password`), Origin check, bootstrap runner, `WarehouseSecurity` & `WarehouseValidation` updates | Phase 1 + `.env` `AUTH_JWT_SIGNING_KEY` setup. |
| **Phase 3: User, Role & Scope Admin APIs** | `UserController`, `RoleController`, `PermissionController`, `/api/users/directory`, self-lockout/disable guards, `SecurityAuditPublisher` hook | Phase 2. |
| **Phase 4: Backend Security & Regression Suite** | JUnit unit tests + `scripts/test_auth_rbac_api.py` (login, `401`/`403`, refresh rotation/reuse, immediate invalidation on disable, RBAC CRUD) + full M3 regression on disposable DB | Phases 2–3. |
| **Phase 5: Frontend Auth & Admin UI** | Login + silent refresh + dev token toggle (`Access token` / `Open workspace`), `AuthContext`, permission-aware sidebar & routes, Users & Roles admin UI, Playwright tests + M3 E2E regression | Phase 3–4. |

---

## 15. Risks & Unresolved Matters

### Technical Risks
1. **Playwright Selector Visibility Risk:** If `"Access token"` is hidden behind a collapsed toggle or different route when `dev` mode runs, existing M3 Playwright tests will time out waiting for `getByLabel('Access token')`. *Mitigation:* Render the development token panel visibly/accessible on `/warehouses` / SignIn in `dev` profile (or verify all 10 specs before merging).
2. **`HttpOnly` Cookie Proxy/Origin Alignment:** Vite dev proxy (`127.0.0.1:5173 -> 127.0.0.1:8080`) keeps cookies same-origin in local dev, so `SameSite=Lax` works cleanly. If production ever serves frontend and API on different domains, `SameSite=None; Secure` + CORS `allowCredentials` would be required.
3. **Role-Edit Immediate Effect:** Disabling a user increments `token_version` immediately; deciding whether editing a *role's* permissions should also increment `token_version` for all users in that role vs waiting up to 15 minutes (`exp` / refresh) should be explicit (**Proposed:** increment `token_version` for users assigned to the modified role when permissions are removed).

### Unresolved Matters Requiring Confirmation
1. **Team API Envelope Decision (§7.1):** Confirm with Members 2 & 3 that `/api/...` + `ProblemDetail` (repository standard) is accepted over `/api/v1` + `{data, meta}`.
2. **Exact Role-Permission Assignments (§5.2 Notes 1–6):** Confirm `catalog.manage` for `Inventory Manager`, ownership of `inventory.receive` / `inventory.issue` (`Warehouse` vs `Inventory` vs `Procurement`/`Sales`), `transfer.create` for `Project Manager`, `dispatch.manage`, `recommendations.approve`, and cost-view policy.
3. **10 Proposed M1 Permission Names (§5.2):** Confirm final spelling of `users.read`, `users.manage`, `roles.manage`, `catalog.read`, `catalog.manage`, `inventory.read`, `inventory.receive`, `inventory.issue`, `inventory.adjust`, `audit.read`.
4. **Member 2 Permissions & `V12`/`V13` Coordination:** M2 keeps `V12__supplier_management.sql` (`checksum: -742688077`, `SHA-256: 6EFDFB2D43003156FD56F4E309D8914C1A375588E3A88EFF7E1987EBB0BC4B09`); M1 moved core identity/RBAC to `V13__core_identity_rbac.sql` (`V14` planned for permission definitions including M2 exact supplier codes/descriptions, keeping role grants separate).
5. **Development-Profile Initial Users:** Confirm whether `db/dev/R__sample_core_users.sql` should seed demo users with a documented dev env-var password or only via the bootstrap runner.

---

## 16. Phase 1 Implementation & Verification Record

The Phase 1 Authentication, RBAC Runtime, Session Management, Bootstrap, Audit Abstraction, and Frontend UI milestone has been implemented in the modular monolith while leaving `V1`–`V11` and M2's `V12__supplier_management.sql` untouched (`V13__core_identity_rbac.sql` SQL unchanged at `SHA-256: 7D297B8A90A5EEB558186DC9B75456F48291C2BCA6899961A9A9D7BC2AA46D97`), without creating `V14`–`V17` yet, and without modifying the running `soledify` development database or rewriting any existing Flyway history. *(Historical Phase 1 isolated DB tests ran against pre-coordination `V12` ordering and must be re-verified on combined `V12 (M2) -> V13 (M1)` fresh and upgrade schemas after integration.)*

### Implemented Files
- **Audit Persistence & Retrieval (`com.soledify.audit` & `V15__persistent_audit_logs.sql`):** `SecurityAuditEvent.java`, `AuditEventPublisher.java`, `SpringSecurityAuditPublisher.java` (structured SLF4J audit logging + sanitized `audit_logs` DB persistence), `AuditService.java`, `AuditController.java` (`GET /api/audit-events` gated to `audit.read`/`roles.manage`).
- **Backend Auth & RBAC (`com.soledify.auth`):** `AuthProperties.java`, `LocalTokenValidator.java`, `AuthModels.java`, `AuthValidation.java`, `PasswordConfig.java`, `AuthRepository.java`, `JwtTokenService.java`, `AuthService.java`, `RbacAdminService.java`, `InitialAdminBootstrap.java`, `AuthController.java`, `UserController.java`, `RoleController.java`, `PermissionController.java`.
- **Shared Security & Configuration:** `WarehouseSecurity.java` (multi-issuer `JwtDecoder` routing `AUTH_JWT_ISSUER`, `JWT_ISSUER`, and `dev` `soledify-development` plus explicit route authorization), `WorkspaceAccess.java` (added `boolean admin` while keeping all 5 existing fields), `application.properties`, `.env.example`.
- **Frontend Auth & Admin UI (`frontend/src/`):** `auth/api.ts`, `auth/SignInPage.tsx`, `auth/AccountPage.tsx`, `admin/UsersPage.tsx`, `admin/RolesPage.tsx`, `warehouse/api.ts` (`registerTokenRefresher` `401` single-flight retry hook), `main.tsx` (silent initial refresh, `AuthContext`, preserved `"Access token"` / `"Open workspace"` controls), `styles.css`.
- **Tests:** `AuthAndRbacTest.java`, `WarehouseSecurityMultiIssuerTest.java`, `scripts/test_auth_rbac_api.py`, `frontend/tests/auth.spec.ts`.

### Environment Configuration & Bootstrap Usage
- Required for local JWT sign-in: `AUTH_JWT_SIGNING_KEY` (minimum 32 UTF-8 bytes for HS256).
- Optional runtime tuning: `AUTH_JWT_ISSUER` (`soledify-auth`), `AUTH_ACCESS_TOKEN_TTL` (`PT15M`), `AUTH_REFRESH_TOKEN_TTL` (`P7D`), `AUTH_REFRESH_COOKIE_NAME` (`soledify_refresh`), `AUTH_COOKIE_SECURE` (`false` locally, `true` under HTTPS), `AUTH_COOKIE_SAME_SITE` (`Lax`), `AUTH_ALLOWED_ORIGINS` (`http://127.0.0.1:5173,http://localhost:5173`).
- Optional initial admin bootstrap: set `SOLEDIFY_BOOTSTRAP_ADMIN_USERNAME`, `SOLEDIFY_BOOTSTRAP_ADMIN_EMAIL`, and `SOLEDIFY_BOOTSTRAP_ADMIN_PASSWORD` (>= 12 chars) alongside `SOLEDIFY_BOOTSTRAP_ADMIN_DISPLAY_NAME`; when `users` has zero `SUPER_ADMIN` accounts, `InitialAdminBootstrap` creates the account with `must_change_password = TRUE`. Omit these variables after initialization.
- Note on CSRF origin validation: `POST /api/auth/refresh` requires an allowed `Origin` or `Referer`, or `X-Requested-With`; `POST /api/auth/logout` validates `Origin`/`Referer` if supplied and clears the `HttpOnly` refresh cookie (`Path=/api/auth`) idempotently.

### Verification Summary (Isolated `soledify_auth_test` on Port `3307`) & Security Hardening
- **Security Hardening Updates:**
  - *Concurrent last-`SUPER_ADMIN` serialization:* [AuthRepository.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/auth/AuthRepository.java) and [RbacAdminService.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/auth/RbacAdminService.java) lock `roles WHERE code = 'SUPER_ADMIN' FOR UPDATE` before locking the target `users` row and perform a locking read in `countActiveSuperAdmins()` (`FOR UPDATE`), eliminating simultaneous multi-admin disable/demotion races while preserving optimistic locking and `roles -> users` deadlock-free order.
  - *Cross-tab refresh coordination:* [frontend/src/auth/api.ts](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/auth/api.ts) and [main.tsx](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/main.tsx) coordinate `/api/auth/refresh` and `/api/auth/logout` across tabs using `navigator.locks` (`soledify-auth-refresh`, `12s` request timeout), module-level `inFlightRefresh` deduplication, and `BroadcastChannel` (`soledify-auth-session`) sign-out/invalidation propagation while preserving server-side rotation and reuse detection. *(Non-localhost plain HTTP contexts lack Secure Context `navigator.locks`; TLS + `AUTH_COOKIE_SECURE=true` is tracked in `GATE-04`.)*
  - *Logout CSRF & input hygiene:* `AuthService.logout` enforces CSRF Origin/Referer/custom-header checks whenever a refresh cookie or `allSessions` flag is present; `LOGIN_FAILED` unknown identifiers log `"unknown"` instead of untrusted user input; `AuthValidation` handles `ConstraintViolationException` as `400 ProblemDetail`.
- **Deferred Register:** All unresolved RBAC policy items, M2/M3 integration gates, and deployment requirements are maintained centrally in [member-1-master-development-roadmap.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/member-1-master-development-roadmap.md) (`Section 8: Deferred Decisions, Known Limitations and Future Integration Gates`).
- **Backend JUnit (`mvn -o test package`):** `24` tests passed (`AuthAndRbacTest` `8`, `WarehouseSecurityMultiIssuerTest` `2`, M3 suites `14`; `0` failures/skipped).
- **Frontend Build Checks:** `npm run typecheck`, `npm run lint`, and `npm run build` passed.
- **Isolated MySQL API & Bootstrap (`soledify_auth_test`):** Verified `InitialAdminBootstrap` creation (`must_change_password = 1`) and `scripts/test_auth_rbac_api.py` (`3` suites passing, including `test_03_concurrent_last_super_admin_protection` simultaneous disable & demote `[200, 409]` races).
- **Playwright E2E (`frontend/tests/auth.spec.ts`):** `3` passed (preserved dev `"Access token"` sign-in; credential login, reload session restore, `Users` / `Roles` / `Account` nav, `390px` viewport, sign-out; concurrent dual-tab reloads without false reuse revocation & cross-tab sign-out propagation).

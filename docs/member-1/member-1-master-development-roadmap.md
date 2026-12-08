# Member 1 — Master Development Roadmap & Technical Implementation Blueprint

**Project:** Soledify Inventory Management System (Solar Inventory & Project Material Management)  
**Branch Inspected:** `feature/core-inventory` (HEAD `72af625edc55c7afee3aec40f9c74601129f715c`, matching `origin/feature/warehouse-projects-ai`)  
**Scope & Nature:** Strictly read-only validation, architectural blueprint & dependency-ordered roadmap (no code, migrations, tests, configs, or databases modified).  
**Primary Requirement Authorities:** `Soledify_Member_1_Primary_Development_Guide.docx` (§1–§18, Appendix A–B), `EDI-DOCS.docx`, [README.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/README.md)  
**Supporting Baseline Docs:** [docs/api.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/api.md), [docs/architecture.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/architecture.md), [docs/member-3-handoff.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-3-handoff.md), [authentication-rbac-design.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/authentication-rbac-design.md), [authentication-rbac-database.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/authentication-rbac-database.md), [role-permission-matrix-proposal.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/role-permission-matrix-proposal.md), [integration-compatibility-audit.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/integration-compatibility-audit.md).

---

## Revision Note (Validation & Refinement Pass)

This finalized revision validates the initial roadmap against every M3 backend rule, SQL migration (`V1`–`V12` + `R__sample_*`), Python API suite, JUnit suite, and Playwright E2E spec:
1. **Closed Test-Suite Inspection Gaps (Section 2.3):** Audited `WarehouseRulesTest.java`, `scripts/test_*.py`, `frontend/tests/*.spec.ts`, and `BomController.java` — surfacing exact test assertions that M1/M3 changes directly impact (notably single-actor `transfer.approve` in `test_transfer_api.py` & `transfers.spec.ts`, `403` `warehouse.all` creation assertions in `WarehouseRulesTest` & `test_warehouse_api.py`, direct-URL `"Access token"` sign-in in all 10 Playwright specs, `requestedPrice`/`priceDifference` assertions in `test_recommendation_api.py`, and MySQL trigger rollback in `test_cross_module_api.py`).
2. **Removed Unnecessary Phase Splitting & False Blockers:** Consolidated the small audit-only stage into **Phase 1 (Auth, RBAC & Audit Write Foundation)** and clarified that Auth/RBAC code + isolated tests can be built and tested **before** `V13` final production role grants are seeded.
3. **Refined Catalogue & UoM Architecture (Section 4):** Verified that `categories`, `products`, and `product_variants` (`variant_id` + `inventory_unit`) already anchor all M3 tables/views; recommended centralizing UoM validation in Java (`UnitRules`) and extending existing tables in place rather than prematurely creating a separate `units_of_measure` table unless dynamic admin-defined units are explicitly requested.
4. **Clarified Shared `InventoryStockService` Contract & Phase Independence (Sections 5–7):** Specified exact transactional locking, `DataSource` participation (required by `test_cross_module_api.py`), idempotency, additive schema hooks, and explicit `[A]–[E]` dependency tags.

---

## Executive Summary

1. **System Reality Today ([Verified fact]):** Soledify runs as a **Spring Boot 3.5.16 (Java 21) + JdbcClient + Flyway + MySQL 8.4 + React 19 / TypeScript 6 / Vite 7 / Tailwind CSS 4** modular monolith (`backend/pom.xml`, `frontend/package.json`, `README.md`). Member 3's 11 phases (`V1`–`V11`, `R__sample_*`, 25 Java files, 18 React files, 5 JUnit suites, 11 Python API suites, 10 Playwright specs) are complete at commit `72af625` and deployed on local MySQL `127.0.0.1:3307/soledify` (ranks `1`–`16` in `flyway_schema_history`).
2. **Inventory Architecture Truth ([Verified fact]):** Member 1 does **not** build a parallel stock balance table. M3 already built `warehouse_inventory_positions` and `warehouse_stock_movements` (`V3`, keyed by `(warehouse_id, location_id, variant_id)` with `product_variants.id`), deprecated `V1.inventory`, and left integration seams (`LocalWarehouseInventory.java:13`: *"Replace this read projection with Member 1's shared inventory service"*; `LocalTransferInventory`; `ProjectReservationInventory`). Member 1 assumes authoritative ownership of catalog master + stock balances/movements via a shared transactional `InventoryStockService` preserving M3 lock order, check constraints, and views (`V9.project_material_coverage`, `V11.demand_forecasts`).
3. **M1 & M2 Status ([Verified fact — Updated for Flyway Coordination]):** M1 has renamed its core identity migration from pre-coordination `V12` to [V13__core_identity_rbac.sql](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/resources/db/migration/V13__core_identity_rbac.sql) (prior isolated `soledify_auth_test` & `soledify_auth_upgrade_test` runs on port `3307` validated the pre-coordination file and are **not** proof of coordinated `V12 -> V13` execution; **not** yet applied to `soledify`, and role grants remain empty pending `V14`). Under M1+M2 Flyway coordination, `V12` belongs to Member 2 (`V12__supplier_management.sql`, `Flyway checksum: -742688077`, `SHA-256: 6EFDFB2D43003156FD56F4E309D8914C1A375588E3A88EFF7E1987EBB0BC4B09`; not present on `feature/core-inventory`). Remaining M1–M2 slots are reserved as `V14` (RBAC/supplier permissions seed), `V15` (`audit_logs`), `V16` (catalogue lifecycle), `V17` (inventory ledger), and `V18+` (M2 downstream).
4. **Validated Build Sequence ([Proposal]):**
   - **Phase 0:** Non-coding governance lock (M2 `V12` / M1 `V13` / `V14`–`V17` slot reservation, `/api` alignment, Track A `V14` sign-off).
   - **Phase 1:** Authentication, DB-Backed RBAC Runtime & Audit Write Foundation (multi-issuer `JwtDecoder`, Option A `tv`/`active`, `/api/auth/*`, `/api/users/*`, `/api/roles/*`, `/api/permissions`, `audit_logs` + `AuditEventPublisher`, Sign-In/Admin UI; `V14` default `role_permissions` seed gated on approval).
   - **Phase 2:** Product & Material Master (`categories`, `products`, `product_variants` extensions, centralized `UnitRules`, soft deactivation, technical profiles, cost gating).
   - **Phase 3:** Authoritative Inventory Core & Shared `InventoryStockService` (over `warehouse_inventory_positions` & `warehouse_stock_movements`, idempotency, locking, `inventory.read` APIs/UI; `adjustStock` held on `DEC-01`).
   - **Phase 4:** Member 3 Adapter Cutover & Coordinated Security/Test Updates (`DEC-10`, `DEC-09`, `DEC-06`, `DEC-07`, updated M3 tests, full regression).
   - **Phase 5:** Unified Dashboard Shell, Audit Search (`DEC-12`) & Member 2 Integration (`V12` + `V18+`, `ProjectCustomers`, GRN/Sales `'SALE'` wiring).
   - **Phase 6:** Full Cross-Module Regression (`test_local_stack.sh`), OpenAPI/Diagrams & Final Handover (`§14`, `§15`, `§18`).

---

## 1. Original Project Requirements Baseline

Verified directly in `Soledify_Member_1_Primary_Development_Guide.docx` (§1–§18, Appendix A–B), `EDI-DOCS.docx`, and `README.md` **[Verified fact]**:
- **Stack & Modular Monolith Rule (`§5`, `§6`, `§15`):** Extend existing Java 21 / Spring Boot / JDBC / Flyway / MySQL 8.4 / React / Vite / Tailwind repository. Do not switch ORMs (keep `JdbcClient`), DB engines, or build a second app. Schema changes only via Flyway.
- **Identity & RBAC (`§2.1`, `§2.2`):** DB-backed immutable `subject`, BCrypt passwords, JWT + current-user `/me`, immediate/agreed disabled-user invalidation, server-side `hasAuthority(...)` RBAC using configurable DB `role_permissions` over the 7 documented roles (`SUPER_ADMIN`, `INVENTORY_MANAGER`, `WAREHOUSE_MANAGER`, `PROJECT_MANAGER`, `PROCUREMENT_MANAGER`, `SALES_EXECUTIVE`, `MANAGEMENT_VIEWER`). Never trust client-supplied actor IDs.
- **Catalogue (`§2.3`):** Unique SKU, categories, consistent UoMs (never mix units), variants & typed solar technical profiles, search/filter/pagination, soft deactivation preserving historical references.
- **Inventory Core (`§2.4`, `§9`, `Appendix A & B`):** Single source of truth for `physical`, `reserved`, `available`, `in-transit`, `damaged/quarantined`; decimal quantities (`DECIMAL`); reject negative stock by default; row-level locking/concurrency (`409`); idempotency keys; immutable movement ledger; shared service called by M2 (GRN/Sales) and M3 (Transfers/Reservations/Dispatch).
- **Dashboard & Audit (`§3`, `§4`):** Restrained corporate UI (`styles.css` navy `#243d5d` / orange `#e47d24`), server-derived KPIs (cost/value gated by policy `§3`, `§17`), append-only audit log (`event_id`, `occurred_at`, `actor_user_id`, `action`, `entity_type`, `entity_id`, `outcome`, `correlation_id`, sanitized `metadata`), paginated permission-protected audit search.
- **Definition of Done (`§14`, `§15`, `§18`):** Working APIs + UI, Flyway migrations, unit/API/Playwright test evidence, clean-env reproducibility, OpenAPI & docs, no committed secrets/real PII, M2/M3 handover sign-off.

---

## 2. Member 3 Architecture, Schema & Test Protection Audit

### 2.1 Authoritative Schema & Ownership (`V1`–`V11`) **[Verified fact]**
- **Catalog (`V1`, `V2`, `V6`, `V10`):** `categories(id, name UNIQUE)`, `products(id, category_id, name, description)`, `product_variants(id, product_id, sku UNIQUE, size_system NULL, shoe_size NULL, colour NULL, inventory_unit NOT NULL DEFAULT 'each')`, `bom_material_profiles(variant_id PK)`, `product_technical_profiles(variant_id PK, family, manufacturer, specifications JSON, unit_price, currency)`.
- **Inventory (`V1` deprecated, `V3` active):** `V1.inventory` is unused. `V3.warehouse_inventory_positions` (`warehouse_id`, `location_id`, `variant_id` unique; `DECIMAL(16,3)` `physical >= 0`, `unavailable >= 0`, `reserved >= 0`, `physical >= unavailable + reserved`, `incoming >= 0`, `outgoing >= 0`, `reorder_level >= 0`, `DECIMAL(16,2) unit_cost >= 0`) and `V3.warehouse_stock_movements` (`position_id`, `movement_type VARCHAR(20)`, `quantity_delta <> 0`, `reference VARCHAR(120)`, `actor VARCHAR(160)`, `occurred_at`).
- **Warehouses (`V2`):** `warehouses`, `warehouse_locations` (`ZONE -> RACK -> BIN`, composite `uq_location_identity(warehouse_id, id)`), `warehouse_activity`. M3 owns this master (`M1 Guide §16`).
- **Workflows & Views (`V4`–`V11`):** `stock_transfers` + `stock_transfer_receipts` (`V4`), `projects` (`manager_subject utf8mb4_0900_as_cs`, `customer_ref`, `V5`), `project_bom` (`V6`), `stock_reservations` + `project_reservation_requests` (`V7`), `material_allocations` + `material_dispatches` + `project_material_requests` (`V8`), `project_material_coverage` view (`V9`), `product_recommendation_reviews` (`V10`), `material_supplier_lead_times` + `demand_forecasts` view (`V11`, aggregating `movement_type IN ('DISPATCH','PROJECT_DISPATCH','SALE')` where `quantity_delta < 0`).

### 2.2 API, Security & Frontend Conventions **[Verified fact]**
- **Security Filter Chain (`WarehouseSecurity.java:40-84`):** Stateless JWT Bearer resource server (`ProblemDetail` `401`/`403`), `permissions` claim mapped 1:1 to `SimpleGrantedAuthority`, ends with `.anyRequest().denyAll()`.
- **Validation Advice (`WarehouseValidation.java:13-24`):** `@RestControllerAdvice(assignableTypes = { 7 M3 controllers })` wraps `MethodArgumentNotValidException` field errors under `ProblemDetail` property `"errors"`. M1 controllers MUST be included or advice generalized so client field-error rendering matches.
- **Dev Seeds (`application-dev.properties`):** Loads `classpath:db/dev/R__sample_*.sql` *after* versioned migrations; any `V12+` additions to M3 tables (including M2 `V12` and M1 `V13+`) MUST not break `R__sample_*` inserts.

### 2.3 Existing Test-Suite Audit: Protected Behaviors & M1 Impact **[Verified fact]**

| Suite Inspected | Exact Behavior Protected | What M1 / Integration Changes Would Break It |
| :--- | :--- | :--- |
| **`WarehouseRulesTest.java`** (JUnit, 5 tests) | `PALLET_POSITIONS` integer vs `CUBIC_METRES` fractional validation; CSV formula neutralization (`InventoryCsv`); `WarehouseScope.requireCreation()` throws `403` when `warehouse.all == false` (`L36-43`). | Splitting `warehouse.create` from `warehouse.all` (`DEC-06`) **breaks L36-43** unless test & `WarehouseScope` update together. |
| **`BomCsvTest`, `CompatibilityRulesTest`, `ForecastRulesTest`, `ReadinessMathTest`** (JUnit, 9 tests) | CSV BOM parsing, solar spec hard/soft compatibility rules, 8-week demand estimation, readiness %, delay risk (`README.md`, `member-3-handoff.md:68`). | Preserved intact if M1 keeps `product_variants` + `product_technical_profiles` schemas intact. |
| **`scripts/test_warehouse_api.py`** | `401` on missing/expired(`-120s`)/wrong-`aud` JWT; `403` on missing `warehouse.manage` or `warehouse.all` (`L67,74`); `404` out-of-scope site; empty `warehouse_ids` -> `total=0`; `ProblemDetail` `"errors"` key (`L102`); `409` stale `version`; `ZONE->RACK->BIN` checks; `WAREHOUSE_*` activity log. | Breaking `soledify-development` HS256 JWT validation, dropping `"errors"` in validation responses, or changing `warehouse.all` creation without coordinated test update (`L74`). |
| **`scripts/test_transfer_api.py`** | Full `DRAFT -> COMPLETED` transfer state machine; `physical/reserved/available/incoming` arithmetic; `409` deactivating warehouse with active transfers; concurrent `ThreadPoolExecutor` receipt `Idempotency-Key` replay & `409` differing payload; concurrent `approve` race (`[200,409]`). **Uses single token (`cls.manager`) for `submit` + `approve` (`L17,60`).** | Changing `LocalTransferInventory` SQL lock/balance semantics OR enabling `DEC-09` (`approver != creator`) in `TransferService` **without updating `test_transfer_api.py` (and `test_reservation_api.py`, `test_cross_module_api.py`) to use a distinct approver token**. |
| **`scripts/test_project_api.py` & `test_bom_api.py`** | `401/403/404/409`; `managerSubject` case-sensitive match (`"Test-Manager"` vs `"test-manager"`); `customerRef` validation (`DEMO-C01`); `each` fractional rejection (`1.5 -> 400`); atomic BOM CSV import rollback; `bom/materials` returning `variantId`; CSV export escaping. | Changing `projects.manager_subject` collation/case, replacing `ProjectCustomers` without migrating or supporting test refs during transition, or breaking `GET /bom/materials`. |
| **`scripts/test_reservation_api.py`** | Multi-warehouse partial reservations; `Idempotency-Key` replay/conflict; `each` scale check (`0.5 -> 400`); `ReservationExpiry` 2s sweep (`actor="system"`); `ThreadPoolExecutor` race between `reservation` & `transfer approve` (`[(201,409),(409,200)]`). | M1 `InventoryStockService` failing to serialize reservation vs transfer on the same `warehouses`/`position` row lock, or removing `"system"` expiry actor. |
| **`scripts/test_dispatch_api.py` & `test_cross_module_api.py`** | Allocation -> partial dispatch (`PROJECT_DISPATCH` `-2`/`-4` movements); concurrent dispatch `Idempotency-Key` replay; single-warehouse dispatch rule; **`BEFORE INSERT ON material_dispatch_items` fault trigger (`test_cross_module_api.py:121-160`)** proving allocation + reservation + BOM + `warehouse_inventory_positions` + `warehouse_stock_movements` all roll back in one DB transaction and replay cleanly. | Implementing `InventoryStockService` over HTTP instead of an in-process `@Transactional` service sharing the JDBC `DataSource` (would break rollback in `test_cross_module_api.py`), or omitting `PROJECT_DISPATCH` movements. |
| **`scripts/test_recommendation_api.py` & `test_insights_api.py`** | `product_technical_profiles` ranking + `requestedPrice` (`8950`) & `priceDifference` (`-200`) (`L35,43`); `recommendations.approve` `403` for non-approver; 8-week `demand_forecasts` + `material_supplier_lead_times`. | Enforcing `DEC-02` cost hiding on `ProductRecommendations` (`requestedPrice`/`priceDifference`) without coordinating `test_recommendation_api.py`. |
| **All 10 `frontend/tests/*.spec.ts`** (`warehouses`, `projects`, `transfers`, `dispatches`, `cross-module`, etc.) | Navigate directly to `/`, `/warehouses`, `/transfers`, `/projects`, `/insights`; expect `"Access token"` label + `"Open workspace"` button **immediately at that URL**; check nav hiding (`--projects-only` hides `Warehouses`), mobile `390px` zero overflow (`warehouses.spec.ts:70`), single-user transfer `Approve` button (`transfers.spec.ts:16`). | Hiding `"Access token"` behind a closed click/route or forcing redirect to `/login` losing target route; `DEC-09` single-user approval test without updating `transfers.spec.ts`. |

---

## 3. Authentication & RBAC Implementation Boundaries (Preserving Approved Architecture)

Per [authentication-rbac-design.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/authentication-rbac-design.md) (**Authoritative**) and [role-permission-matrix-proposal.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/role-permission-matrix-proposal.md), cleanly decomposed into 8 orthogonal boundaries:

| Component | Scope & Responsibility | Build/Test Independence vs `V14` |
| :--- | :--- | :--- |
| **1. DB Foundation (`V13`)** | **Moved to `V13` (`V13__core_identity_rbac.sql`)** (`users`, `roles`, `permissions`, `user_roles`, `role_permissions`, `user_warehouse_scopes` FK->`warehouses(id)`, `user_project_scopes` FK->`projects(id)`, `refresh_tokens`; 7 roles, 16 M3 perms; untouched `V1`–`V11`; sequenced after M2 `V12__supplier_management.sql`). | Coordinated (applied after M2 `V12`; historical isolated M1-`V12` runs are not proof of `V13`). |
| **2. Authentication Runtime & Audit Hook** | `PasswordConfig` (BCrypt), `AuthController`/`AuthService` (`/api/auth/login`, `/api/auth/me`, `/api/auth/change-password`), Option A `LocalUserAccessValidator` (PK check `users.active=TRUE AND users.token_version=tv` with zero delay cache), `audit_logs` + `AuditEventPublisher` logging auth/admin events. | **Can be built & tested BEFORE `V14` final matrix** using integration-test seed data. |
| **3. Refresh-Token Lifecycle** | 256-bit `SecureRandom` token -> SHA-256 `token_hash` in `refresh_tokens`, `family_id` rotation, replay/reuse detection revoking entire family, `HttpOnly`/`SameSite=Lax`/`Path=/api/auth`/`Secure` (env-gated) cookie, `Origin`/`Referer` + custom-header CSRF check on `/refresh` and `/logout`. | **Fully independent** of `V14` grants and M2/M3. |
| **4. Local JWT Issuance & Validation** | HS256 `AUTH_JWT_SIGNING_KEY`, `AUTH_JWT_ISSUER=soledify-auth`, 15m `exp`, preserving `aud=["soledify-warehouse"]`, `sub` (`users.subject`), `permissions`, `warehouse_ids`, `project_ids` + additive `uid`, `tv`, `roles`. | **Fully independent** of `V14` final grants. |
| **5. M3 Dev Token & OIDC Compatibility** | Multi-issuer `JwtDecoder` inspecting `iss`: routes `soledify-auth` -> local key + Option A DB check; `JWT_ISSUER` -> OIDC; `dev` `soledify-development` -> `WAREHOUSE_DEV_SIGNING_KEY` (zero DB user check). Preserves `scripts/warehouse_token.py` & `/api/workspace` 5 existing booleans. | **Critical preservation rule**; independently testable against existing M3 suites. |
| **6. User, Role & Permission Admin APIs** | `/api/users/*` (create, edit with `version`, disable/enable with `tv++`, roles, `warehouse_ids`/`project_ids` scopes, password reset), `/api/users/directory` (for M3 manager assignment), `/api/roles/*` (DB-configurable custom roles), `/api/permissions`, anti-self-lockout & last-`SUPER_ADMIN` guards. | Mechanics & `roles.manage` / `users.manage` tests run **before** finalizing all 7 default `role_permissions` grants (`V14`). |
| **7. Frontend Login & Session Handling** | React memory `accessToken` (never `localStorage`), Login form, silent `/api/auth/refresh` on boot + `401` single-flight refresh mutex, **preserving visible `"Access token"` + `"Open workspace"` controls at current URL when `import.meta.env.DEV`**, `<RequirePermission>` guards, Admin UI. | Can be tested against all 10 existing Playwright specs + new auth specs immediately. |
| **8. Initial Admin Bootstrap & `V14` Seed** | Controlled one-time `ApplicationRunner` / CLI creating initial `SUPER_ADMIN` when zero exist (`SOLEDIFY_BOOTSTRAP_ADMIN_*`, `must_change_password=TRUE`); zero hardcoded passwords. **`V14` production role grants remain deferred until user explicitly approves Track A (`role-permission-matrix-proposal.md` §11).** | Bootstrapper independent; `V14` production seeding gated on approval. |

---

## 4. Validated Catalogue Architecture

Grounded directly in `V1`, `V2`, `V6`, `V10`, `BomController`, `ProductRecommendations`, `LocalWarehouseInventory`, and `M1 Guide §2.3` **[Verified fact + Architectural validation]**:

1. **Existing Entities (`V1`, `V2`):** `categories`, `products`, and `product_variants` **already exist**. Do **not** create competing `catalog_items` or `master_products` tables.
2. **Variant-to-Stock Relationship (Canonical Identifier):**
   - `products` holds shared family/model info (`id`, `category_id`, `name`, `description`), while **`product_variants.id` (`variant_id`)** + **`product_variants.sku`** (`VARCHAR(64) UNIQUE`) is the **sole SKU/stock identity** referenced by `warehouse_inventory_positions`, `project_bom`, `bom_material_profiles`, `product_technical_profiles`, `product_recommendation_reviews`, `material_supplier_lead_times`, and legacy `V1.inventory`.
   - **Rule for M2 & M3:** Every procurement line, GRN line, supplier catalog record, sales order line, BOM line, and stock balance MUST reference **`product_variants.id` (`variant_id`)**.
3. **Current Unit Representation & Whether a Separate `units_of_measure` Table Is Needed:**
   - Currently represented solely via `product_variants.inventory_unit VARCHAR(20) NOT NULL DEFAULT 'each'` (`V2:61`, e.g. `'each'`, `'m'` in `R__sample_warehouse_data.sql:51`), with duplicate `"each"` whole-number checks in 4 Java classes (`LocalTransferInventory:27`, `TransferService:187`, `BomController:276`, `ReservationService:290`, `DispatchService:227`).
   - **Architectural Validation — No Duplicate UoM Table Required By Default:** Guide §2.3 requires a controlled UoM list and consistent unit validation (`GET /api/units`). Creating a new FK-enforced `units_of_measure` table is **not strictly necessary** and risks breaking `R__sample_*` SQL inserts if mis-ordered; instead, **centralize a controlled UoM registry/enum (`UnitRules`: `each`, `piece`, `set`, `m`, `kg`, `box` with `allowFractional` & `maxScale` rules)** exposed via `GET /api/units` and enforced uniformly across `CatalogService`, `InventoryStockService`, and M3 services—while continuing to store the canonical code in `product_variants.inventory_unit`! *(Only introduce a DB `units_of_measure` lookup table later if admins need runtime creation of custom UoMs.)*
4. **Safe Non-Breaking Extensions to Existing Tables (`V16+` — Planned):**
   - Extend `products` & `product_variants` additively with safe defaults so `R__sample_*` and M3 inserts stay valid: e.g., `products.active BOOLEAN NOT NULL DEFAULT TRUE`, `products.brand VARCHAR(120) NULL`, `products.created_at / updated_at`, `product_variants.active BOOLEAN NOT NULL DEFAULT TRUE`, `product_variants.created_at / updated_at`, `categories.active BOOLEAN NOT NULL DEFAULT TRUE`. Keep `size_system`, `shoe_size`, `colour` nullable (`V2:57-60`) for footwear vs solar compatibility.
5. **SKU Uniqueness, Soft Deactivation & Validation:**
   - `product_variants.sku` already enforces `UNIQUE` (`409` on `DuplicateKeyException`); validate non-blank pattern/length, UoM membership in `UnitRules`, and typed JSON validation on `product_technical_profiles` (`PV_MODULE`, `INVERTER`, `DC_CABLE`, matching `CompatibilityRules`).
   - **Soft deactivation (`active = FALSE`):** Preserve historical references (`warehouse_stock_movements`, `project_bom`, `material_dispatch_items`, future PO/SO lines) by disallowing hard `DELETE` on referenced products/variants; deactivated variants remain readable in historical views/reports while rejected when adding new BOM lines, POs, SOs, or transfers.
6. **Fields Needed by M2 & M3:**
   - **M3 needs:** `variant_id`, `product_id`, `sku`, `products.name` (`material`), `categories.name`, `inventory_unit`, `bom_material_profiles.specifications`, `product_technical_profiles` (`family`, `manufacturer`, `specifications`, `unit_price`, `currency`), plus new `active` status to filter selectors.
   - **M2 needs:** `variant_id`, `sku`, `products.name`, `brand`, `categories`, `inventory_unit`, `active`, optional catalog `unit_price`/`cost` (gated by `inventory.cost.read` for roles per `DEC-02`).

---

## 5. Refined Shared Inventory Service Design (`InventoryStockService`)

Built directly around `V3.warehouse_inventory_positions` and `V3.warehouse_stock_movements`, `LocalTransferInventory`, and `ProjectReservationInventory` **[Verified fact + Proposal]**:

1. **Authoritative Balance & Reservation-Aware Availability:**
   - Single table of record: `warehouse_inventory_positions` (`UNIQUE (warehouse_id, location_id, variant_id)`, `DECIMAL(16,3)`). Never use `V1.inventory`.
   - Enforced DB invariants: `physical >= 0`, `unavailable >= 0`, `reserved >= 0`, `physical >= unavailable + reserved`, `incoming >= 0`, `outgoing >= 0`.
   - Formula: `available = physical - unavailable - reserved`. `unavailable` holds damaged/quarantined units; `incoming`/`outgoing` track in-transit/pending outbound transfer holds.
2. **In-Process Transactional Contract & Locking Strategy:**
   - Must live in the same Spring Boot application (`com.soledify.inventory.InventoryStockService`), sharing the same `JdbcClient` / `DataSource` and participating in caller transactions (`@Transactional(propagation = Propagation.REQUIRED)` or `MANDATORY` for callers that pre-lock workflows). **This is mandatory so M3's `test_cross_module_api.py` multi-item rollback and M2 GRN/SO atomicity commit or roll back together with domain records.**
   - **Deadlock-free locking:** Always lock `warehouses` in **ascending `warehouse_id` order** (`SELECT active FROM warehouses WHERE id IN (:ids) ORDER BY id FOR UPDATE`, matching `TransferService:288` & `ProjectReservationInventory:57`), then lock/update `warehouse_inventory_positions` in ascending `position_id` order (`FOR UPDATE`) and apply atomic conditional `UPDATE ... WHERE physical - unavailable - reserved >= :qty` (returning `409 Conflict` if `changed != 1`).
3. **Movement Types, Ledger Columns & Additive Schema Extensions (`V17+` — Planned):**
   - Preserve `V3.warehouse_stock_movements` (`position_id`, `movement_type`, `quantity_delta <> 0`, `reference`, `actor`, `occurred_at`) so `LocalWarehouseInventory.movements()` and `V11.demand_forecasts` keep working without rewrite.
   - **Verified movement types:** `'RECEIPT'`, `'GRN_DAMAGED'`, `'SALE'` *(required for `V11.demand_forecasts`!)*, `'PROJECT_DISPATCH'`, `'TRANSFER_OUT'`, `'TRANSFER_IN'`, `'TRANSFER_DAMAGED'`, `'ADJUSTMENT_IN'`, `'ADJUSTMENT_OUT'`, `'REVERSAL'`.
   - **Recommended additive DB changes (`V17+`, nullable for backward compatibility):**
     - Add `source_type VARCHAR(30) NULL`, `source_id VARCHAR(64) NULL`, `reason_code VARCHAR(40) NULL`, `before_physical DECIMAL(16,3) NULL`, `after_physical DECIMAL(16,3) NULL`, `request_key CHAR(36) NULL` on `warehouse_stock_movements` + index `(source_type, source_id)`.
     - Add `stock_operation_requests (operation_scope VARCHAR(32), request_key CHAR(36), actor VARCHAR(160) COLLATE utf8mb4_0900_as_cs, fingerprint CHAR(64), result_reference VARCHAR(120), created_at DATETIME(6), PRIMARY KEY (operation_scope, request_key))` matching M3's `project_material_requests` idempotency pattern!
4. **Core Operations Contract (Internal Java Interface + M1 REST Endpoints):**
   - **`receiveStock` (M2 GRN / Initial Stock):** Validates active warehouse & `'BIN'` `warehouse_locations`, upserts `warehouse_inventory_positions` (`ON DUPLICATE KEY UPDATE`), adds `accepted` + `damaged` to `physical`, adds `damaged` to `unavailable`, records `'RECEIPT'` (`+accepted`) / `'GRN_DAMAGED'` (`+damaged`), idempotent by `(GRN, request_key)`.
   - **`issueStock` (M2 Sales Dispatch):** Validates active warehouse, checks UoM via `UnitRules`, decrements `physical` where `physical - unavailable - reserved >= qty`, records **`movement_type = 'SALE'`** (`-qty`) feeding `V11.demand_forecasts`, idempotent by `(SALE, request_key)`.
   - **`reserveStock` / `releaseReservation` / `consumeReservedDispatch` (M3 Adapter Replacement):** Backs `ProjectReservationInventory` with identical SQL balance semantics + `PROJECT_DISPATCH` ledger entry + `AuditEventPublisher`.
   - **`dispatchTransfer` / `receiveTransfer` (M3 Transfer Adapter Replacement):** Backs `TransferInventory` preserving `reserved`/`outgoing`/`incoming`/`TRANSFER_OUT`/`TRANSFER_IN`/`TRANSFER_DAMAGED` semantics.
   - **`adjustStock` (Inventory Control — Gated on `DEC-01`):** Accepts signed delta + mandatory `reasonCode` + optional `approvalRef`, blocks negative `available`/`physical` (`physical + delta >= unavailable + reserved`), writes `ADJUSTMENT_IN`/`ADJUSTMENT_OUT` + `audit_logs`. **Endpoint & approval state machine stay unexposed until `DEC-01` resolves.**
5. **Transaction Rollback & Audit Behavior:** Every mutation derives `actor` from authenticated `SecurityContext` (or explicit `"system"` for `ReservationExpiry`), updates `warehouse_inventory_positions`, writes `warehouse_stock_movements`, records `stock_operation_requests` (if keyed), and calls `AuditEventPublisher.publish(...)` in **one** transaction.

---

## 6. Refined Dependency-Aware Implementation Phases

Each milestone is tagged by its exact dependency class:
- **`[A]`** Safe for M1 to build independently now
- **`[B]`** Requires internal M1 policy decision (`DEC-01`, `DEC-02`, `DEC-04`, `DEC-11`, `DEC-12`)
- **`[C]`** Requires Member 3 coordination (`DEC-06`, `DEC-07`, `DEC-09`, `DEC-10`)
- **`[D]`** Requires Member 2 coordination (`DEC-03`, supplier/GRN/SO branch)
- **`[E]`** Must wait for an earlier M1 phase

---

### Phase 0 — Pre-Implementation Governance Gate (`[B][D]`, No Code Yet)
- **Scope:** Freeze shared contracts before writing migrations or controllers.
- **Deliverables:** User sign-off on Track A `V14` matrix (`DEC-04` included) + `/api` `ProblemDetail` alignment (`authentication-rbac-design.md` §7.1); M1+M2 Flyway slot agreement (`V12` M2 suppliers, `V13` M1 core identity, `V14`–`V17` planned M1, `V18+` M2 downstream).
- **Non-Blocking Clarification:** Auth/RBAC runtime engineering (`Phase 1` design & Java/React code) does **not** need `DEC-01`, `DEC-02`, `DEC-03`, `DEC-09`, `DEC-10`, or M2 to start.

---

### Phase 1 — Authentication, DB-Backed RBAC & Audit Write Foundation (`[A]`, `[B]` for `V14` seed)
- **Substantial Scope:** Complete working Auth + User/Role/Scope Admin + Security Audit Write Pipeline + Login/Admin Frontend, preserving 100% M3 compatibility.
- **Deliverables:**
  1. Planned `V14__rbac_permissions_seed.sql` (`[B]` gated on Track A sign-off: M1 permissions, exact M2 supplier permission definitions/descriptions without cross-team role-grant assumptions, M3/Batch 4D permissions, and approved `role_permissions`; `V12` M2 & `V13` M1 untouched) + planned `V15__audit_logs.sql` (`[A]` append-only `audit_logs` table).
  2. `com.soledify.audit` (`AuditEvent`, `AuditEventPublisher` internal write service — **write-side only**; `GET /api/audit-events` held until `DEC-12` in Phase 5).
  3. `com.soledify.auth`: `PasswordConfig`, `JwtTokenService`, multi-issuer `JwtDecoder` (`soledify-auth` + `soledify-development` + `JWT_ISSUER`), Option A `LocalUserAccessValidator`, `RefreshTokenService` + Origin CSRF filter, `AuthController` (`/login`, `/refresh`, `/logout`, `/me`, `/change-password`), `UserController` (`/api/users/*`, `/directory`), `RoleController`, `PermissionController`, bootstrap admin runner, broadened `WarehouseValidation`.
  4. Frontend: `AuthProvider`, Login UI + silent refresh + `401` single-flight mutex, **visible `"Access token"`/`"Open workspace"` dev toggle at requested URL**, `<RequirePermission>`, Users/Roles/Scopes admin pages (`ui.tsx`/`styles.css`).
- **Dependencies:** `Phase 0` for `V14` seeding; zero M2/M3 blockers for runtime code.
- **Acceptance Criteria & Essential Tests:** JUnit unit tests (password hashing, JWT validation, Option A `tv` mismatch, anti-lockout, Origin check); Python `test_auth_rbac_api.py` (login, `401`, refresh rotation/reuse revocation, immediate `401` on user disable, `403`, `/users`, `/roles`, `/directory`); Playwright auth/admin specs + **all 10 existing M3 Playwright specs & 11 M3 Python API suites still passing**.
- **Done Condition:** Real DB users can log in, refresh, manage users/roles/scopes, be immediately revoked on disable, emit `audit_logs` entries, and zero M3 dev-token regressions occur.

---

### Phase 2 — Product & Material Master (`[A]`, `[E]` Phase 1, `[B]` `DEC-02`/`DEC-04`)
- **Substantial Scope:** Authoritative Catalog CRUD, variant & technical profile management, centralized UoM validation, and soft deactivation.
- **Deliverables:**
  1. Planned `V16__catalog_lifecycle.sql` (`[A]` additive `active`, `brand`, timestamps on `categories`, `products`, `product_variants` preserving `R__sample_*`).
  2. `com.soledify.catalog`: `UnitRules` (shared UoM validation across catalog/inventory/M3), `CatalogController` & `CatalogService` (`/api/categories`, `/api/units`, `/api/products`, `/api/variants/{id}/technical-profile`, soft deactivate/activate), enforcing `catalog.read` vs `catalog.manage`, omitting `unit_price` unless `inventory.cost.read` (`DEC-02`).
  3. Frontend (`frontend/src/catalog/*`): Product/Variant/Category catalog pages with search, filters, pagination, and `catalog.manage`-gated forms.
- **Dependencies:** `[E]` Phase 1 (Auth/RBAC + `AuditEventPublisher`), `[B]` `DEC-02` for `unit_price` visibility (if unresolved, safely omit `unit_price` on new catalog endpoints while preserving M3 `ProductRecommendations`).
- **Acceptance Criteria & Essential Tests:** JUnit (`UnitRules`, SKU/profile validation); `scripts/test_catalog_api.py` (duplicate SKU `409`, invalid UoM/fractional `'each'` `400`, deactivated variant blocked from new assignments while historical reads work, `403` without `catalog.manage`); Playwright catalog spec.
- **Done Condition:** Canonical `product_variants.id` catalog APIs/UI complete, tested, and emitting `audit_logs`.

---

### Phase 3 — Core Inventory & Transactional Stock Service (`[A]` core + read, `[E]` Phases 1–2, `[B]` `DEC-01`/`DEC-02`)
- **Substantial Scope:** Implement M1's shared transactional `InventoryStockService` over `V3` tables + cross-warehouse inventory & movement ledger APIs/UI.
- **Deliverables:**
  1. Planned `V17__inventory_service_ledger.sql` (`[A]` nullable `source_type`, `source_id`, `reason_code`, `before_physical`, `after_physical`, `request_key` on `warehouse_stock_movements` + `stock_operation_requests` idempotency table).
  2. `com.soledify.inventory`: Public `InventoryStockService` (`receiveStock`, `issueStock`, `reserveStock`, `releaseReservation`, `dispatchTransfer`, `receiveTransfer`, `consumeReservedDispatch`, conditional `adjustStock` held unexposed until `DEC-01` closes), ascending `FOR UPDATE` locking, atomic SQL checks, `AuditEventPublisher` emission.
  3. `InventoryController` (`/api/inventory`, `/api/inventory/availability`, `/api/stock-movements`, `/api/inventory/low-stock`) enforced by `inventory.read` + `WarehouseScope`, cost redacted server-side unless `inventory.cost.read` (`DEC-02`).
  4. Frontend (`frontend/src/inventory/*`): Cross-warehouse stock view, low-stock view, movement ledger explorer.
- **Dependencies:** `[E]` Phases 1 & 2 (`product_variants.id`, `UnitRules`, `WarehouseScope`, `AuditEventPublisher`). Note: `adjustStock` REST workflow `[B]` waits on `DEC-01`.
- **Acceptance Criteria & Essential Tests:** Multithreaded concurrency tests proving simultaneous reservations/issues cannot drive `available < 0`; idempotency tests (replay returns same outcome, mutated payload returns `409`); rollback test (failed movement rolls back `warehouse_inventory_positions` + `audit_logs`); `test_inventory_api.py` + Playwright inventory spec.
- **Done Condition:** Single authoritative stock mutation/query core passes concurrency, idempotency, rollback, and scope tests.

---

### Phase 4 — Member 3 Integration Cutover & Coordinated Security Fixes (`[C]`, `[E]` Phase 3)
- **Substantial Scope:** Wire M3 warehouse/transfer/reservation/dispatch onto M1 `InventoryStockService` and execute coordinated M3 security & test updates (completely independent of M2!).
- **Deliverables:**
  1. Refactor `LocalWarehouseInventory`, `LocalTransferInventory`, and `ProjectReservationInventory` (`[C]`) to delegate to `InventoryStockService` & `UnitRules` within the same `DataSource` transaction.
  2. Coordinated M3 PRs + test updates (`[C]`):
     - **`DEC-10`:** Server-side `inventoryValue` redaction in `LocalWarehouseInventory` (both `warehouse.read` & `warehouse.manage`) + conditional UI display in `Overview.tsx` + `test_recommendation_api.py` alignment if `unit_price` gated.
     - **`DEC-09`:** Authoritative backend `approver != creator / submitter` (`403`) in `TransferService` for all roles including `SUPER_ADMIN` + dual-actor updates in `test_transfer_api.py`, `test_reservation_api.py`, `test_cross_module_api.py`, and `transfers.spec.ts`.
     - **`DEC-06` & `DEC-07`:** Split `warehouse.create` / `project.create` from `warehouse.all` / `project.all` in `WarehouseScope`, `WorkspaceAccess`, `ProjectController`, and `WarehouseRulesTest` / `test_warehouse_api.py` / `test_project_api.py`; confirm `dispatch.manage` / `transfer.create` / `recommendations.approve`.
  3. Planned forward migration (`V14__rbac_permissions_seed.sql`, sequencing after `V12` + `V13`) unlocking `warehouse.read` (non-admin roles), `transfer.approve` (all approved roles), `warehouse.create`, `project.create`, and `DEC-07` grants.
- **Dependencies:** `[E]` Phase 3 + `[C]` Member 3 agreement/review on `DEC-06`, `DEC-07`, `DEC-09`, `DEC-10` and M3 test updates.
- **Acceptance Criteria & Essential Tests:** ALL M3 JUnit tests (14+ updated), ALL 11 M3 Python API suites (including `test_cross_module_api.py` trigger rollback), and ALL 10 Playwright specs pass against the integrated M1+M3 backend.

---

### Phase 5 — Unified Dashboard, Audit Search (`[B]`) & Member 2 Integration (`[D]`)
- **Two Parallelizable Workstreams:**
  - **Stream 5A — Unified Dashboard Shell & Audit Query (`[E]` Phases 1–3, `[B]` `DEC-02`/`DEC-12`):**
    - `GET /api/dashboard/summary` (server-derived M1 stock KPIs + M3 warehouse/transfer/project aggregates + cost gating `DEC-02` + `lastUpdatedAt` UTC; gracefully flags M2 procurement/sales as unconnected when M2 absent).
    - Unified shell/navigation & Dashboard page (`frontend/src/dashboard/*`, `styles.css`).
    - `GET /api/audit-events` + Audit UI (`[B]` gated on `DEC-12` category & row-scope rules).
    - Tests: `test_dashboard_api.py` (reconciling KPI totals with DB), `test_audit_api.py` (verifying category isolation & warehouse/project scoping), Playwright specs.
  - **Stream 5B — Member 2 Integration (`[D]` Blocked on M2 Branch):**
    - Sequence after M2 `V12__supplier_management.sql` (`Flyway checksum: -742688077`) + M1 `V13` + M1 `V14`–`V17`, placing M2 downstream migrations onto `V18+` (zero collision on `V12` or `V13`).
    - Connect M2 `CustomerDirectory` into M3 `ProjectCustomers`; wire GRN -> `InventoryStockService.receiveStock` and Sales Dispatch -> `InventoryStockService.issueStock` (`'SALE'` feeding `V11.demand_forecasts`); populate `material_supplier_lead_times`; wire M2 dashboard summary widgets; seed M2 permissions & resolve `DEC-03` (`inventory.receive` / `inventory.issue`) via new migration.
    - Cross-member integration tests (`test_m2_m1_m3_api.py`: PO/GRN stock-in -> M3 reservation/dispatch -> Sales `'SALE'` stock-out -> forecast update).

---

### Phase 6 — Full System Verification, Documentation & Handover (`[E]` Completed Phases)
- **Deliverables (`§14`, `§15`, `§18`):**
  1. Run full `scripts/test_local_stack.sh` (disposable MySQL fresh + upgrade Flyway migrations, JUnit, Python API suites, typecheck/lint/build, Playwright E2E).
  2. Export/verify OpenAPI (`/v3/api-docs`), update ERD & stock-movement diagrams, update `README.md`, `.env.example`, and publish M1 Handover Report with exact test evidence, security checklist, and any explicitly deferred scope.

---

## 7. Practical Ordered Implementation Checklist

### Completed Foundation, Analysis & Phase 1 Runtime *(Done)*
- [x] **Done-1:** Audited repo, M3 `V1`–`V11`, `soledify.flyway_schema_history`, M2 branch absence (`72af625`), and all JUnit/API/Playwright suites.
- [x] **Done-2:** Authored [authentication-rbac-design.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/authentication-rbac-design.md), [authentication-rbac-database.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/authentication-rbac-database.md), [role-permission-matrix-proposal.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/role-permission-matrix-proposal.md), [integration-compatibility-audit.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/integration-compatibility-audit.md).
- [x] **Done-3:** Created core identity RBAC DDL on branch `feature/core-inventory` (originally authored at `V12` and verified historically in isolation on `soledify_auth_test` & `soledify_auth_upgrade_test:3307`; now coordinated and moved unchanged byte-for-byte to [V13__core_identity_rbac.sql](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/resources/db/migration/V13__core_identity_rbac.sql), `SHA-256: 7D297B8A90A5EEB558186DC9B75456F48291C2BCA6899961A9A9D7BC2AA46D97`, to follow M2's agreed `V12__supplier_management.sql`). *(Note: prior isolated `M1 V12` runs are historical and not proof of coordinated `V12 -> V13` execution.)*
- [x] **Done-4 (`Impl-1a` — Phase 1 Auth, RBAC & Audit Abstraction):** Implemented `com.soledify.audit` (`SecurityAuditEvent`, `AuditEventPublisher`, `SpringSecurityAuditPublisher`), multi-issuer `JwtDecoder`, Option A `tv`/`active` validation (`JwtTokenService`), `AuthController`, `UserController`, `RoleController`, `PermissionController`, `InitialAdminBootstrap`, `AuthValidation`, Sign-In/Account/Users/Roles UI (preserving visible `"Access token"`/`"Open workspace"`), JUnit (`24` passing), `scripts/test_auth_rbac_api.py`, and `frontend/tests/auth.spec.ts` against isolated `soledify_auth_test` *(pre-coordination schema baseline)*.
- [x] **Done-5 (`Impl-2a` — Phase 2 Catalogue Runtime & UI):** Implemented `com.soledify.catalog` (`UnitRules`, `CatalogModels`, `CatalogRepository`, `CatalogService`, `CatalogController`, `CatalogValidation`), `WarehouseSecurity` & `WorkspaceAccess` `/api/catalog/**` integration, `frontend/src/catalog/*` directory & detail pages (`/catalog`, `/catalog/products/:id`), [catalogue-implementation.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/catalogue-implementation.md), `CatalogTest` (`5` tests), `scripts/test_catalog_api.py`, and `frontend/tests/catalog.spec.ts` against pre-coordination schema on `soledify_auth_test`.
- [x] **Done-6 (`Impl-3a` — Phase 3 Inventory Core Service, Read APIs & UI):** Implemented `com.soledify.inventory` (`InventoryModels`, `InventoryStockService`, `InventoryRepository`, `InventoryService`, `InventoryController`, `InventoryValidation`), `WarehouseSecurity` & `WorkspaceAccess` `/api/inventory/**` integration, read-only `frontend/src/inventory/*` UI (`/inventory` with `inventory.read` & `inventory.cost.read` gating and `adjustStock` held unexposed on `DEC-01`), [inventory-core-implementation.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/inventory-core-implementation.md), `InventoryServiceTest` (`4` tests), `InventoryMySqlIntegrationTest` (`3` real-MySQL concurrency/rollback tests), `scripts/test_inventory_api.py`, and `frontend/tests/inventory.spec.ts` against pre-coordination schema on `soledify_auth_test`.
- [x] **Done-7 (`Phase 4 Preparation + Batches 4A & 4B` — M3 Adapter Cutover):** Completed contract audit ([phase-4-m3-integration-plan.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/phase-4-m3-integration-plan.md)), standardized M1 `InventoryService` warehouse-before-position lock ordering and narrow inactive-warehouse exceptions for compensating release/cancel/in-transit receipt, and cut over all stock/reservation mutations in `LocalTransferInventory` and `ProjectReservationInventory` onto `InventoryStockService` with explicit actor/system attribution (`38/38` offline unit tests, `6/6` real-MySQL integration tests on `soledify_auth_test`, and `13/13` M3+M1 Python API suites on isolated `soledify_auth_upgrade_test:3307`, with Unix-socket fault test covered on Windows by `Phase4M3MySqlIntegrationTest`). *Batches 4C–4E (`Int-1` remaining work) stay open.*
- [x] **Done-8 (`Phase 4 Batch 4C` — `DEC-10` Approved Warehouse Cost Redaction & Final Audit):** Enforced server-side `inventory.cost.read` redaction in `WarehouseScope`, `WarehouseModels` (`@JsonInclude(NON_NULL)` omitting `inventoryValue` from unauthorized `StockSummary`/`StockPosition` JSON), `LocalWarehouseInventory`, `WarehouseController`, and `InventoryCsv` (omitting CSV valuation column when unauthorized), updated `Overview.tsx` & `frontend/src/warehouse/api.ts` to show `'Restricted'` / `'Requires inventory.cost.read'`, without automatically granting `inventory.cost.read` to any role (`42/42` offline unit tests including `WarehouseCostRedactionTest` `3/3` & `WarehouseRulesTest` `6/6`, `6/6` real-MySQL ITs, `13` M3+M1 Python API suites including `test_warehouse_api.py` `6/6`, frontend `typecheck`/`lint`/`build`, and `6/6` M3 + `3/3` auth Playwright specs). Completed final read-only cost-exposure audit across `InsightsService`/`InsightsController`, warehouse exports, `BomController`, `TransferController`, and `ProductRecommendations` (separate catalog engineering `unit_price`): zero remaining inventory-valuation exposure found. *Batches 4D–4E (`Int-1` remaining work) remain open.*
- [x] **Done-9 (`Phase 4 Batch 4D` Audit & Decision Review — Audit-Only, Requires Approval):** Completed read-only audit of M3 transfer maker-checker (`DEC-09`), scope vs creation (`DEC-06`), 7-role permission alignment (`DEC-07`, `DEC-02`, `DEC-04`, `DEC-05`, `DEC-08`, `DEC-11`), and M1/M2/M3 ownership boundaries in [phase-4-batch-4d-decision-review.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/phase-4-batch-4d-decision-review.md). Verified `V4` already stores `stock_transfers.created_by` and `stock_transfer_events` (`SUBMIT`) under `lockTransfer` (`FOR UPDATE`), coordinated `V13.role_permissions` (originally tested at pre-coordination `V12`) remains empty (`0` rows), zero code/migration/DB changes were made, and Batch 4D/4E implementation remains blocked pending user approval (`Int-1`).
- [x] **Done-10 (`Phase 4 Batch 4D` Implementation — Approved `DEC-09`, `DEC-06`, `DEC-07` & Safety Policies):** Implemented universal `approver != createdBy` (`403` `ProblemDetail` for `APPROVE`/`REJECT`, `Detail.actions` hidden, `CANCEL` retained, `SUBMIT` actor vs `created_by` nuance documented) in [`TransferService.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/TransferService.java); split `warehouse.create` and `project.create` from `*.all` across [`WarehouseSecurity.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/WarehouseSecurity.java), [`WarehouseScope.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/WarehouseScope.java), [`WarehouseService.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/WarehouseService.java) (in-transaction `user_warehouse_scopes` insert + local `/api/auth/refresh` + [`WarehouseForm.tsx`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/warehouse/WarehouseForm.tsx) refresh), [`WorkspaceAccess.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/WorkspaceAccess.java), and [`ProjectController.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/project/ProjectController.java) (default `manager_subject = creator`); updated dual-actor M3 tests; recorded approved `DEC-07` & initial `SUPER_ADMIN`-only policies without altering `V1`–`V11` or `V13` or writing manual DB `role_permissions` grants. Verified (against pre-coordination isolated MySQL test DBs): offline Maven `52` (`44/44` unit tests via explicit `-javaagent`, `8` MySQL ITs skipped), real-MySQL `8/8` (`soledify_auth_test:3307`), all `13` Python API suites (`37` passed, `1` socket skip on Windows without `SOLEDIFY_TEST_DB_SOCKET`), frontend `typecheck`/`lint`/`build`, and `17/19` Playwright specs (`2` credential `auth.spec.ts` tests skipped without DB role grants).

### Pending Approvals & Phase 1 / 2 Migration Cutover
- [ ] **Appr-1 (`Phase 0`):** Approve this finalized roadmap + `/api` `ProblemDetail` convention + coordinated `V14` baseline (6 M1 perms + exact M2 supplier permission definitions/descriptions, `DEC-04` `catalog.manage` on `SUPER_ADMIN` only, approved `role_permissions`).
- [ ] **Appr-2 (`DEC-01`, `DEC-02`, `DEC-11`, `DEC-12`):** Decide stock-adjustment approval thresholds (`DEC-01`), `inventory.cost.read` eligible roles (`DEC-02`), `INVENTORY_MANAGER` `warehouse.all` vs explicit scopes (`DEC-11`), and `audit.read` category/scope rules (`DEC-12`, `DEC-08`).
- [ ] **Impl-1b (`Phase 1` DB Cutover & `audit_logs`):** After integrating M2 `V12__supplier_management.sql` (`Flyway checksum: -742688077`) + M1 `V13__core_identity_rbac.sql`, apply planned `V14__rbac_permissions_seed.sql` + `V15__audit_logs.sql` (wiring persistent `audit_logs` sink behind `AuditEventPublisher`), and run fresh + upgrade combined Flyway verification and full M3 `R__sample_*` regression stack (never rewrite existing Flyway histories).

### Subsequent Implementation Phases
- [ ] **Impl-2b (`Phase 2` Lifecycle Migration):** Approve and apply planned additive `active`/`brand` column migration (`V16__catalog_lifecycle.sql`, `catalogue-implementation.md` §7) and wire persistent `deactivate`/`activate` toggles in `CatalogService` (preserving `V1`–`V11`, M2 `V12`, `V13`).
- [ ] **Impl-3b (`Phase 3` Idempotency & Ledger DDL):** Approve and apply planned additive `stock_operation_requests` and `warehouse_stock_movements` column migration (`V17__inventory_service_ledger.sql`, [inventory-core-implementation.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/inventory-core-implementation.md) §7 / `GATE-08`) and wire durable `request_key` replay checks.

### Integration-Dependent Work *(Coordinated With M3 & M2)*
- [ ] **Int-1 (`Phase 4` Remaining Batch 4E — `V14` Migration Cutover & M2 Coordination):** Author and sequence planned forward migration `V14__rbac_permissions_seed.sql` (following M2 `V12` + M1 `V13`) for M1/M3 permission seeding (`role_permissions`, `warehouse.create`, `project.create`, approved `DEC-07` & initial safety policies) plus M2's exact supplier permission definitions/descriptions (without assuming role grants across team boundaries), alongside remaining open policy gates (`DEC-01`, `DEC-02`, `DEC-03`, `DEC-05`, `DEC-08`, `DEC-11`, `DEC-12`, `GATE-07`, `GATE-08`), run combined fresh + upgrade `check_upgrade.py` after M2 integration, and execute full `scripts/test_local_stack.sh` regression (`Batches 4A–4D` already complete in `Done-7`..`Done-10`).
- [ ] **Int-2 (`Phase 5A` — Dashboard & Audit Query):** Implement `GET /api/dashboard/summary` + unified shell/Dashboard (`DEC-02` gated, graceful when M2 absent) + `GET /api/audit-events` / Audit UI (after `DEC-12`).
- [ ] **Int-3 (`Phase 5B` — M2 Coordination):** Sync M2 branch (including M2 `V12__supplier_management.sql`), sequence M2 downstream migrations onto `V18+`, wire `ProjectCustomers`, PO/GRN -> `receiveStock`, Sales -> `issueStock` (`'SALE'`), `material_supplier_lead_times`, M2 dashboard summary, and M2 supplier role-grant resolution (`DEC-03`).

### Final Testing & Handover
- [ ] **Final-1 (`Phase 6`):** Run full `scripts/test_local_stack.sh` (fresh + upgrade DBs, dispatch rollback, M1/M2/M3 API + Playwright suites), build/lint/typecheck, verify OpenAPI, update ERDs/`README.md`/`.env.example`, and complete `M1 Guide §18` handover review.

---

## 8. Deferred Decisions, Known Limitations and Future Integration Gates

This register consolidates every unresolved policy decision, integration dependency, deployment gate, and resolved/bounded security limitation across Member 1 (refer to [role-permission-matrix-proposal.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/role-permission-matrix-proposal.md) for the full Track A–D RBAC breakdown and [authentication-rbac-design.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/authentication-rbac-design.md) for Phase 1 runtime details).

> **Priority Distinction:** Items **GATE-01**, **GATE-02**, **GATE-03**, and **GATE-04** affect live Phase 1 cutover, audit compliance, or HTTPS production deployment directly. Items **DEC-01**–**DEC-12** and **GATE-05**–**GATE-06** are phased feature or cross-module integration gates (Phases 2–6) and must not be forced prematurely without domain or team evidence.

### 8.1 Phase 1 Cutover, Security Configuration & Hardening Boundaries

#### `GATE-01` — Planned `V14` Permissions & Initial Approved `role_permissions` Seed
- **Current Situation & Evidence:** [V13__core_identity_rbac.sql](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/resources/db/migration/V13__core_identity_rbac.sql) (renamed unchanged from pre-coordination `V12`; references `warehouses(id)` and `projects(id)`) seeds the 7 roles and 16 existing M3 permissions only. M1 permissions (`users.read`, `users.manage`, `roles.manage`, `catalog.read`, `catalog.manage`, `inventory.read`), M3/Batch 4D additions, and M2 supplier permissions (`supplier.*`) are not yet in `permissions`, and `role_permissions` has zero rows. [InitialAdminBootstrap.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/auth/InitialAdminBootstrap.java) assigns `SUPER_ADMIN` only, so an initial admin receives `403` on `/api/workspace`, `/api/users/**`, `/api/roles/**`, and `/api/permissions` on a `V13`-only schema.
- **Why Not Resolved Yet:** Track A permission baseline and initial `catalog.manage` restriction (`DEC-04`) await explicit owner approval alongside agreed post-`V12`/`V13` cutover; M1 policy forbids silently hardcoding role-permission assumptions in `V13` or Java.
- **Information / Dependencies Needed:** Explicit sign-off on Track A + Batch 4D grants (`role-permission-matrix-proposal.md` §11) and M2's exact supplier permission names/descriptions (while keeping role grants separate).
- **Possible Approaches:** Author planned forward-only `V14__rbac_permissions_seed.sql` (following M2 `V12__supplier_management.sql` + M1 `V13__core_identity_rbac.sql`, never modifying `V1`–`V13` or creating `V14` until approved).
- **Risks of Premature Implementation:** Granting unapproved permissions or hardcoded `SUPER_ADMIN` role bypasses violates DB-driven RBAC (`M1 Guide §2.2`) and risks migration checksum drift.
- **Required Phase / Milestone:** **Phase 1 / Batch 4E Cutover Blocker** (after M2 `V12` + M1 `V13` integration).
- **Acceptance Criteria:** `V14` reviewed, fresh + upgrade Flyway paths verified cleanly after `V12` + `V13`, and bootstrapped `SUPER_ADMIN` accesses `/api/workspace`, `/api/users`, `/api/roles`, and `/api/permissions` without manual SQL injection.
- **Status:** **Blocked** *(Operational cutover blocker; runtime code ready)*.

#### `GATE-02` — Final Seven-Role Permission Matrix Sign-Off
- **Current Situation & Evidence:** [role-permission-matrix-proposal.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/role-permission-matrix-proposal.md) separates Track A (proposed baseline), Track B (M1 policy decisions `DEC-01`/`DEC-02`/`DEC-11`/`DEC-12`), Track C (M2 contracts `DEC-03`), and Track D (M3 coordination `DEC-05`–`DEC-10`).
- **Why Not Resolved Yet:** Over half the deferred cells depend on unresolved M2 contracts, M3 backend controls (cost redaction and transfer maker-checker), or organizational thresholds.
- **Information / Dependencies Needed:** Owner approval of Track A plus progressive closure of `DEC-01`–`DEC-12` across M1, M2, and M3.
- **Possible Approaches:** Staged migrations (`V14` baseline first, followed by scoped migrations as `DEC-*` and M2/M3 gates close).
- **Risks of Premature Implementation:** Exposing unredacted cost data (`DEC-10`), transfer self-approval (`DEC-09`), global `*.all` shortcuts (`DEC-06`/`DEC-08`/`DEC-11`), or unvalidated stock mutations (`DEC-01`/`DEC-03`).
- **Required Phase / Milestone:** Track A at Phase 1 / Batch 4E Cutover; Tracks B–D in Phases 2–5.
- **Acceptance Criteria:** Every cell across all 7 roles resolves from `TBD` to `ALLOW`/`DENY` with tested backend enforcement.
- **Status:** **Ready for Review** *(Track A)* / **Deferred** *(Tracks B–D)*.

#### `GATE-03` — Persistent `audit_logs` Storage & Planned `V15` Migration
- **Current Situation & Evidence:** [AuditEventPublisher.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/audit/AuditEventPublisher.java) and [SpringSecurityAuditPublisher.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/audit/SpringSecurityAuditPublisher.java) publish sanitized events to Spring's event bus and structured SLF4J logs; no database `audit_logs` table exists in `V1`–`V13`.
- **Why Not Resolved Yet:** `V15__audit_logs.sql` (planning only; not yet created) sequences after M2 `V12`, M1 `V13`, and planned `V14__rbac_permissions_seed.sql`, and awaits `DEC-12` category/scope alignment.
- **Information / Dependencies Needed:** Integration of `V12` + `V13` and approval of `V14` first so planned `V15__audit_logs.sql` (append-only columns, indexes, category enum) sequences cleanly, plus `DEC-12` category rules for queryability.
- **Possible Approaches:** Add planned `V15__audit_logs.sql` and a `@Transactional(propagation = REQUIRED)` / `JdbcClient` listener implementing persistent writes behind existing `AuditEventPublisher` with zero controller refactoring.
- **Risks of Premature Implementation:** Creating `audit_logs` prematurely or before `V12`–`V14` integration risks Flyway checksum/order drift or rework if `DEC-12` alters category/scope columns.
- **Required Phase / Milestone:** Phase 1 DB Cutover / Phase 2 (`write` sink before catalog/inventory mutations); search API (`GET /api/audit-events`) in Phase 5A.
- **Acceptance Criteria:** `V15__audit_logs.sql` applied cleanly; auth, RBAC, and domain mutations persist sanitized rows atomically and roll back with failed transactions (where transactional).
- **Status:** **Deferred** *(Write abstraction complete; DDL planned at `V15`)*.

#### `GATE-04` — Production `AUTH_COOKIE_SECURE=true` Requirement
- **Current Situation & Evidence:** [application.properties](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/resources/application.properties#L16) and [AuthProperties.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/auth/AuthProperties.java#L34) default `soledify.auth.cookie-secure=${AUTH_COOKIE_SECURE:false}` so plain HTTP local `127.0.0.1` dev/tests receive the refresh cookie.
- **Why Not Resolved Yet:** Local stack and E2E suites run on plain HTTP `127.0.0.1`; flipping the property default unconditionally without environment separation would break local dev setups.
- **Information / Dependencies Needed:** Production/staging environment profile configuration (`prod` profile or deployment secret/env manifest).
- **Possible Approaches:** Enforce `AUTH_COOKIE_SECURE=true` in deployment manifests and/or add a `prod` Spring profile enforcing `cookieSecure = true` and startup validation against non-HTTPS `AUTH_ALLOWED_ORIGINS`.
- **Risks of Premature Implementation / Omission:** Deploying to production with `AUTH_COOKIE_SECURE=false` exposes the `soledify_refresh` cookie if a plaintext HTTP downgrade occurs.
- **Required Phase / Milestone:** Deployment / Production Readiness (Phase 6 & staging/prod deployment).
- **Acceptance Criteria:** Deployed HTTPS configuration emits `Set-Cookie: ...; HttpOnly; Secure; SameSite=Lax; Path=/api/auth`.
- **Status:** **Open** *(Production deployment requirement; non-blocking for local HTTP dev)*.

#### `SEC-01` *(Resolved with Explicit Scope)* — Concurrent Last-`SUPER_ADMIN` Serialization
- **Current Situation & Evidence:** Fixed in [AuthRepository.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/auth/AuthRepository.java#L354-L374) and [RbacAdminService.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/auth/RbacAdminService.java#L114-L165): `disableUser` and `assignRoles` acquire an exclusive lock on `roles WHERE code = 'SUPER_ADMIN' FOR UPDATE` before locking the target `users` row, and `countActiveSuperAdmins()` performs a `FOR UPDATE` locking read (`ORDER BY u.id`) instead of an unlocked snapshot `COUNT`. Verified with [test_auth_rbac_api.py](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/scripts/test_auth_rbac_api.py) `test_03_concurrent_last_super_admin_protection` (`[200, 409]` on simultaneous disable and demote races against MySQL 8.4 `soledify_auth_test`).
- **Why Closed Without Migration / Future Note:** Solved entirely within existing `V13` schema (`roles.code` unique index) preserving `roles -> users` lock order and optimistic `version` checks. **Known operational constraint:** Assumes future code never hard-deletes/renames the `'SUPER_ADMIN'` row and acquires `roles` locks before `users` locks.
- **Required Phase / Milestone:** Completed in Phase 1 Security Hardening.
- **Acceptance Criteria:** Met (`test_03_concurrent_last_super_admin_protection` passes on MySQL 8.4).
- **Status:** **Resolved** *(Verified)*.

#### `SEC-02` *(Resolved with Explicit Browser Fallback Boundary)* — Cross-Tab Refresh Coordination
- **Current Situation & Evidence:** Fixed in [frontend/src/auth/api.ts](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/auth/api.ts) and [main.tsx](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/main.tsx): module-level `inFlightRefresh` deduplicates same-tab calls, `navigator.locks.request('soledify-auth-refresh')` with a `12s` abort timeout serializes `/api/auth/refresh` and `/api/auth/logout` across tabs on the same origin without weakening server-side rotation or reuse revocation, and `BroadcastChannel('soledify-auth-session')` propagates `LOGOUT` / `SESSION_ENDED` immediately across open tabs. Verified with Playwright [auth.spec.ts](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/tests/auth.spec.ts) concurrent multi-tab reload + sign-out test.
- **Known Limitation / Fallback:** `navigator.locks` requires a browser Secure Context (`https://` or `http://127.0.0.1` / `localhost`). If the app were ever served over plain HTTP on a non-localhost hostname without TLS, `navigator.locks` is unavailable (`withCrossTabAuthLock` falls back to uncoordinated requests, so simultaneous reloads across tabs could still trigger legitimate server reuse revocation).
- **Required Phase / Milestone:** Completed in Phase 1 Security Hardening (TLS covered by `GATE-04` in production).
- **Acceptance Criteria:** Met (`auth.spec.ts` `3 passed`).
- **Status:** **Resolved** *(Verified; relies on TLS `Secure Context` outside localhost)*.

---

### 8.2 Member 1 Internal Policy Decisions (`DEC-01`, `DEC-02`, `DEC-04`, `DEC-11`, `DEC-12`)

#### `DEC-01` — Stock Adjustment Thresholds & Maker-Checker Approval Workflow
- **Current Situation & Evidence:** `M1 Guide §2.2` grants `INVENTORY_MANAGER` adjustment rights *"subject to approval policy"*, while `§17` leaves approval thresholds/states undefined. `inventory.adjust` is excluded from `V13` and planned `V14`.
- **Why Not Resolved Yet:** Thresholds (quantity/value ceiling requiring supervisor approval) and whether adjustments use single-step reason codes vs multi-step `PENDING -> APPROVED` workflow require business policy confirmation.
- **Information / Dependencies Needed:** Approval rule definition (auto-approve ceiling, mandatory reason codes, approver separation policy).
- **Possible Approaches:** Expose `POST /api/inventory/adjustments` in Phase 3 either with immediate validated adjustment + reason code below threshold and `approval_status = PENDING_APPROVAL` above threshold.
- **Risks of Premature Implementation:** Allowing unchecked ad-hoc stock adjustments permits unreviewed shrinkage or balance manipulation.
- **Required Phase / Milestone:** Phase 3 (`InventoryStockService.adjustStock` REST exposure).
- **Acceptance Criteria:** Documented threshold rule, `inventory.adjust` seeded, backend enforcement + `audit_logs` tests passing.
- **Status:** **Deferred** *(Business policy required before Phase 3 adjustment endpoint)*.

#### `DEC-02` & `DEC-10` — Inventory Cost Visibility (`inventory.cost.read`) & M3 Backend Cost Redaction
- **Current Situation & Evidence:** `M1 Guide §3, §17` gates cost/valuation KPIs behind policy. `DEC-10` has now been **approved and implemented** across Phase 4 Batch 4C: M3 `WarehouseScope`, `WarehouseModels` (`@JsonInclude(NON_NULL)`), `LocalWarehouseInventory`, `WarehouseController`, `InventoryCsv`, and `Overview.tsx` omit/redact `inventoryValue` (and M1 `Catalog` / `Inventory` redact `unitPrice` / `unitCost` / `inventoryValue` / `totalInventoryValue`) unless `inventory.cost.read` is present in the caller's authorities. No role has been granted `inventory.cost.read` yet (`DEC-02` remains unresolved).
- **Why Not Resolved Yet (`DEC-02` Role Grants Only):** Code-level backend cost redaction (`DEC-10`) is complete for both `warehouse.read` and `warehouse.manage` callers; `DEC-02` (deciding which roles receive `inventory.cost.read` via DB seed) and unlocking non-admin `warehouse.read` via planned forward migration (`V14__rbac_permissions_seed.sql`) still require approval.
- **Information / Dependencies Needed:** Policy confirmation of cost-eligible roles (`SUPER_ADMIN`, optionally `INVENTORY_MANAGER` / `PROCUREMENT_MANAGER` / `MANAGEMENT_VIEWER`) and migration cutover (`V14`) for seeding `inventory.cost.read` and non-admin `warehouse.read`.
- **Possible Approaches:** Enforce cost filtering in backend SQL projections/DTO serialization across M1 (`Catalog`, `Inventory`, `Dashboard`) and M3 (`LocalWarehouseInventory`, `InventoryCsv`), never purely in React UI.
- **Risks of Premature Implementation:** Granting `inventory.cost.read` or non-admin `warehouse.read` in migrations before policy approval exposes unintended pricing/valuation data.
- **Required Phase / Milestone:** Phase 2 (`Catalog` `unit_price`), Phase 3 (`Inventory`), Phase 4 Batch 4C (`DEC-10` code complete), Phase 4 Batch 4D (initial `SUPER_ADMIN`-only policy approved), Phase 4 Batch 4E (planned `V14` permission migration), Phase 5A (`Dashboard`).
- **Acceptance Criteria:** Non-permitted callers omit/redact cost fields across JSON and CSV responses; permitted callers retain valuation figures cleanly; approved role grants seeded in planned `V14`.
- **Status:** **`DEC-10` Approved & Implemented (Batch 4C)**; **`DEC-02` Initial Policy Approved for `SUPER_ADMIN` Only (Batch 4D — Non-Admin Role Grants Open; DB Seeding Pending Batch 4E `V14`)**

#### `DEC-04` — Initial `catalog.manage` Restriction (`SUPER_ADMIN` Only vs `INVENTORY_MANAGER`)
- **Current Situation & Evidence:** Batch 4D approved the initial safety policy restricting `catalog.manage` to `SUPER_ADMIN` only while keeping `INVENTORY_MANAGER` on `catalog.read`. Actual DB `role_permissions` seeding awaits Batch 4E (planned `V14`).
- **Status:** **Approved Policy (Batch 4D — `SUPER_ADMIN` Only Initially; DB Seeding Pending Batch 4E `V14`)**

#### `DEC-11` — `INVENTORY_MANAGER` `warehouse.all` Scope Policy
- **Current Situation & Evidence:** Track A defaults `INVENTORY_MANAGER` to explicit `user_warehouse_scopes` rather than `warehouse.all`.
- **Why Not Resolved Yet:** Unclear whether operational deployments want every Inventory Manager to see all warehouses organization-wide or per-region/site assignments.
- **Information / Dependencies Needed:** Organizational policy confirmation (`warehouse.all` vs explicit `user_warehouse_scopes`).
- **Possible Approaches:** Keep `warehouse.all` excluded in planned `V14` and assign explicit warehouse IDs per user; optionally grant `warehouse.all` to designated regional/global admins later.
- **Risks of Premature Implementation:** Granting `warehouse.all` by default removes multi-warehouse data isolation (`M1 Guide §10`).
- **Required Phase / Milestone:** Phase 1 `V14` approval / Phase 4.
- **Acceptance Criteria:** Policy confirmed; scope behavior verified via `/api/warehouses` and `/api/inventory`.
- **Status:** **Open** *(Safe default in Track A)*.

#### `DEC-12` — `audit.read` Policy, Event Categories & Row-Level Scoping
- **Current Situation & Evidence:** `audit.read` is proposed for `SUPER_ADMIN` (and potentially restricted views for `INVENTORY_MANAGER` / `MANAGEMENT_VIEWER`) in `role-permission-matrix-proposal.md` §5.7, but excluded from planned `V14` until `audit_logs` (`V15`) lands.
- **Why Not Resolved Yet:** No `audit_logs` table exists yet (`GATE-03`) and strict event-category filtering (`AUTH_SECURITY` & `USER_RBAC_ADMIN` hidden from non-admins; warehouse/project scoping enforced) must be agreed before exposing `GET /api/audit-events`.
- **Information / Dependencies Needed:** Confirmation of allowed roles and category/scope visibility rules.
- **Possible Approaches:** Partition `audit_logs.category` (`AUTH`, `USER_ADMIN`, `RBAC_ADMIN`, `CATALOG`, `INVENTORY`, `WAREHOUSE_TRANSFER`, `PROJECT`) + enforce backend SQL filters by caller permissions & scopes.
- **Risks of Premature Implementation:** Exposing auth IPs, failed login metadata, user/role admin events, or cross-warehouse logs to non-admin roles.
- **Required Phase / Milestone:** Phase 5A (`GET /api/audit-events` + Audit UI).
- **Acceptance Criteria:** Category isolation, row-scope filtering, and secret/cost redaction verified in `test_audit_api.py`.
- **Status:** **Deferred** *(Depends on `GATE-03` + policy confirmation)*.

---

### 8.3 Cross-Module Integration Gates (Member 2 & Member 3)

#### `DEC-03` & `GATE-05` — Member 2 Contracts, `inventory.receive`/`inventory.issue` & Migration Reconciliation
- **Current Situation & Evidence:** Member 2 (Suppliers, Procurement/GRN, Customers, Sales) is not yet merged onto `feature/core-inventory` (`backend/src/main/resources/db/migration/` contains zero `*supplier*` migrations today), though Flyway coordination has agreed M2 owns `V12__supplier_management.sql` (`Flyway checksum: -742688077`, `SHA-256: 6EFDFB2D43003156FD56F4E309D8914C1A375588E3A88EFF7E1987EBB0BC4B09`) ahead of M1 `V13__core_identity_rbac.sql`. Both `inventory.receive` and `inventory.issue` remain `TBD (M2)` across all 7 roles including `SUPER_ADMIN`.
- **Why Not Resolved Yet:** M2's branch/downstream schema and whether GRN/Sales call shared Java `InventoryStockService` internally (after PO/SO checks) vs expose direct M1 HTTP receive/issue endpoints are unconfirmed. Planned `V14__rbac_permissions_seed.sql` will register M2's exact supplier permission definitions/descriptions without assuming role grants across team boundaries.
- **Information / Dependencies Needed:** Member 2 branch integration (`V12__supplier_management.sql` + downstream `V18+` SQL scripts), PO/GRN/Sales permission names, and `CustomerDirectory` interface (`ProjectCustomers` seam).
- **Possible Approaches:** Keep `inventory.receive`/`inventory.issue` unseeded until M2 downstream lands; sequence M2 `V12__supplier_management.sql` before M1 `V13` and M2 downstream migrations at `V18+`; wire GRN -> `receiveStock` and Sales Dispatch -> `issueStock` (`movement_type = 'SALE'` feeding `V11.demand_forecasts`).
- **Risks of Premature Implementation:** Flyway version collisions (e.g., if `V12` were occupied twice) or premature role-grant assumptions across team boundaries, orphan `product_variants` vs supplier SKUs, or double stock deduction/inflation.
- **Required Phase / Milestone:** Phase 5B (M2 Integration; `V12` + `V13` + `V14` combined fresh + upgrade verification runs post-integration).
- **Acceptance Criteria:** No Flyway version/checksum conflicts on clean + upgrade DBs; end-to-end PO/GRN -> inventory -> M3 project -> Sales `'SALE'` -> forecast test passes.
- **Status:** **Blocked** *(Externally blocked on Member 2 branch/contracts)*.

#### `DEC-05` — M1 `inventory.read` vs M3 `warehouse.read` (`PROCUREMENT_MANAGER` / `SALES_EXECUTIVE`)
- **Current Situation & Evidence:** Track A gives `PROCUREMENT_MANAGER` and `SALES_EXECUTIVE` M1 `catalog.read` and `inventory.read`, deferring M3 `warehouse.read`.
- **Why Not Resolved Yet:** M3's `warehouse.read` gates `/api/forecasts`, `/api/insights`, `/api/transfers`, `/api/warehouses`, and `inventoryValue` (`DEC-10`), whereas M1 `inventory.read` (`/api/inventory/*`) is not built until Phase 3.
- **Information / Dependencies Needed:** Confirm whether Procurement/Sales need M3 warehouse/transfer screens or only M1 Phase 3 stock availability endpoints, plus `DEC-10` closure.
- **Possible Approaches:** Keep them on M1 `catalog.read` + `inventory.read` once Phases 2–3 land; only add `warehouse.read` after `DEC-10` if M3 forecasts/warehouses are needed.
- **Risks of Premature Implementation:** Premature `warehouse.read` leaks warehouse cost totals (`DEC-10`) and exposes M3 transfer workflows outside M2 scope.
- **Required Phase / Milestone:** Phase 3 / Phase 4.
- **Acceptance Criteria:** Procurement and Sales access required stock availability without exposing costs or M3 warehouse mutations.
- **Status:** **Deferred** *(Depends on Phase 3 M1 endpoints + `DEC-10`)*.

#### `DEC-06` — Decoupling `warehouse.create` & `project.create` from `warehouse.all` / `project.all`
- **Previous Gap & Superseding Decision:** Earlier M3 code coupled `POST /api/warehouses` and `POST /api/projects` to `warehouse.all` / `project.all`. Phase 4 Batch 4D approved splitting `warehouse.create` and `project.create` from global access.
- **Implemented Behavior (Batch 4D):** `WarehouseSecurity`, `WarehouseScope.requireCreation()`, `WorkspaceAccess`, `WarehouseService.create()` (`assignCreatorScope` inserting `user_warehouse_scopes` in the same transaction so refreshed local JWTs gain access to the created warehouse), and `ProjectController.create()` (requiring `project.create`, defaulting `manager_subject = actor` when omitted, and blocking foreign reassignment unless `project.all` is held). Both `warehouse.create` and `project.create` await forward migration seeding in Batch 4E (planned `V14`).
- **Status:** **Approved & Implemented in Code (Batch 4D — DB Permission/Role Seeding Pending Batch 4E)**

#### `DEC-07` — Ownership of `dispatch.manage`, `transfer.create`, `transfer.approve` & `recommendations.approve`
- **Previous Question & Approved Policy (Batch 4D):** Resolved operational ownership: `transfer.create` -> `WAREHOUSE_MANAGER`; `transfer.approve` -> `WAREHOUSE_MANAGER` (approved only after Batch 4D maker-checker verification); `dispatch.manage` -> `WAREHOUSE_MANAGER`; `recommendations.approve` -> `PROJECT_MANAGER` (with `SUPER_ADMIN` retaining approved operational/admin grants per Track A and zero role grants seeded in DB until Batch 4E).
- **Status:** **Approved Policy (Batch 4D — DB Role Seeding Pending Batch 4E)**

#### `DEC-08` — `MANAGEMENT_VIEWER` Scope Boundaries (`*.all` vs Explicit Scopes & `audit.read`)
- **Current Situation & Evidence:** `role-permission-matrix-proposal.md` §5.6 denies `warehouse.all` and `project.all` to `MANAGEMENT_VIEWER` by default and defers `audit.read` and `warehouse.read` (`DEC-10`).
- **Why Not Resolved Yet:** Unconfirmed whether executives get organization-wide read scopes by role or explicit site/project assignments, and whether summary audit views (`DEC-12`) are included.
- **Information / Dependencies Needed:** Confirmation of executive read scope policy + `DEC-10` / `DEC-12`.
- **Possible Approaches:** Retain strict read-only permissions with explicit scopes unless a formal organization-wide executive viewer policy (`warehouse.all`/`project.all` strictly combined with read-only perms) is approved.
- **Risks of Premature Implementation:** Automatically adding `*.all` leaks organization-wide operational and valuation data without explicit scope consent.
- **Required Phase / Milestone:** Phase 4 / Phase 5A.
- **Acceptance Criteria:** Viewer role strictly verified as read-only (`403` on all writes) with approved scope & cost rules.
- **Status:** **Open** *(Safe read-only/explicit-scope default active)*.

#### `DEC-09` — Transfer Maker-Checker (`approver != creator`) & `transfer.approve`
- **Previous Risk & Approved Implementation (Batch 4D):** Implemented in [`TransferService.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/TransferService.java) under `lockTransfer` (`FOR UPDATE`): blocks the original creator (`stock_transfers.created_by`) with HTTP `403` `ProblemDetail` on both `APPROVE` and `REJECT` for every user including `SUPER_ADMIN` and `warehouse.all`, omits `APPROVE`/`REJECT` from `Detail.actions` for the creator, and preserves creator `CANCEL`. *(Nuance documented in `phase-4-batch-4d-decision-review.md` §3.1: another `transfer.create` holder can still submit a draft, so `SUBMIT` actor can differ from `created_by`; creator-only prohibition matches approved Batch 4D policy without silently expanding it.)*
- **Verification & Remaining Gate:** Verified across `TransferMakerCheckerTest` (`1/1`), `Phase4M3MySqlIntegrationTest` (`5/5` on `soledify_auth_test:3307`), dual-actor `test_transfer_api.py` / `test_reservation_api.py` / `test_cross_module_api.py`, and Playwright `transfers.spec.ts`. `transfer.approve` (`WAREHOUSE_MANAGER` per `DEC-07`) awaits Batch 4E planned `V14` DB seeding (`0` rows in `V13.role_permissions` today).
- **Status:** **Approved & Implemented in Code (Batch 4D — `role_permissions` DB Seeding Pending Batch 4E `V14`)**

#### `GATE-07` — Additive Catalogue Lifecycle Columns (`active` / `brand` Persistence)
- **Current Situation & Evidence:** Existing `V1`–`V11` + `V13` schema (`categories`, `products`, `product_variants`) contains no `active` column. Phase 2 delivers complete categories, products, variants, UoM rules, profiles, search/filtering, delete reference-integrity guards, and cost gating against the base catalogue tables, while persistent `/deactivate` / `/activate` endpoints and `?active=false` queries return `501 Not Implemented` and the UI omits unsupported active/inactive filters and toggles ([catalogue-implementation.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/catalogue-implementation.md) §7).
- **Why Not Resolved Yet:** `V16__catalog_lifecycle.sql` is planning-only and not yet created until integrated `V12` (`V12__supplier_management.sql`) + `V13` (`V13__core_identity_rbac.sql`) + planned `V14` (`role_permissions`) + `V15` (`audit_logs`) slots are approved, and `V1`–`V13` must not be modified retroactively.
- **Information / Dependencies Needed:** Approval of additive SQL script in `catalogue-implementation.md` §7 at the reserved `V16__catalog_lifecycle.sql` slot.
- **Possible Approaches:** Apply additive `ALTER TABLE` statements (`DEFAULT TRUE` preserving `R__sample_*`) and enable persistent soft-deactivation toggles + downstream Phase 3–5 filters blocking inactive SKUs from new assignments while keeping historical reads intact.
- **Risks of Premature Implementation:** Creating `V16` unilaterally before `V12`–`V15` integration risks version ordering drift.
- **Required Phase / Milestone:** Phase 2 Schema Cutover (after `GATE-01` `V14` & `GATE-03` `V15`).
- **Acceptance Criteria:** Migration applied cleanly on fresh and upgrade paths; deactivate/activate toggles persist and block new assignments while preserving historical reads.
- **Status:** **Blocked** *(Planned at `V16`; waiting on `V12`–`V15` cutover approval)*.

#### `GATE-08` — Inventory Idempotency & Movement Ledger Extension Migration
- **Current Situation & Evidence:** Existing `V3.warehouse_stock_movements` has no `request_key`, `source_type`, `source_id`, `reason_code`, `before_physical`, or `after_physical` columns, and no `stock_operation_requests` table exists yet. Phase 3 delivers `InventoryStockService` (`receiveStock`, `issueStock`, `adjustStock`, `reserveStock`, `consumeReservedStock`, `reserveForTransfer`, `dispatchTransfer`, `receiveTransfer`), `/api/inventory/**`, and `/inventory` UI against `V1`–`V13` ([inventory-core-implementation.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/inventory-core-implementation.md) §7).
- **Why Not Resolved Yet:** `V17__inventory_service_ledger.sql` is planning-only and not yet created while coordinated `V12`–`V16` sequence cutover awaits integration and approval.
- **Information / Dependencies Needed:** Approval of additive DDL in `inventory-core-implementation.md` §7 at the reserved `V17__inventory_service_ledger.sql` slot.
- **Possible Approaches:** Apply `stock_operation_requests` and nullable `warehouse_stock_movements` extensions, then add durable `request_key` replay / `409` payload-mismatch checks to `InventoryStockService`.
- **Risks of Premature Implementation:** Creating `V17` prematurely risks migration version conflicts before `GATE-01` (`V14`), `GATE-03` (`V15`), `GATE-07` (`V16`), and M2 `V12` are integrated.
- **Required Phase / Milestone:** Phase 3 Schema Cutover / Pre-Phase 4.
- **Acceptance Criteria:** Migration applies cleanly on fresh and upgrade DBs without breaking `V11.demand_forecasts` or M3 `R__sample_*`; replay with identical `request_key` returns original result and mismatched payload returns `409 Conflict`.
- **Status:** **Blocked** *(Planned at `V17`; waiting on `V12`–`V16` cutover approval)*.

#### `GATE-06` — Full Integrated M3 Regression Suite Execution (`R__sample_*` + `V12` + `V13` + `V14`)
- **Current Situation & Evidence:** Historical Phase 1–4D isolated verification ran against `soledify_auth_test` & `soledify_auth_upgrade_test:3307` using the pre-coordination migration layout and does **not** prove `V12 -> V13 -> V14` post-integration behavior. Main `soledify` database and full `R__sample_*` integrated runs await coordinated M2 `V12` integration and `V14` approval.
- **Why Not Resolved Yet:** Main `soledify` database remains strictly protected against unapproved/unintegrated migrations (`V12` M2 is on M2's branch; `V13` is moved and awaiting M2 `V12` integration; `V14` is planned only).
- **Information / Dependencies Needed:** Integration of M2 `V12__supplier_management.sql` (`Flyway checksum: -742688077`), approval and authoring of `V14` (`GATE-01`), then applying `V12` + `V13` + `V14` cleanly against both a fresh DB and an upgrade DB with `R__sample_*`.
- **Possible Approaches:** Execute fresh + upgrade Flyway checks and `scripts/test_local_stack.sh` (all M1 + M3 unit, Python API, and Playwright specs) immediately after M2 `V12` integration and `V14` approval (never rewriting existing Flyway histories).
- **Risks of Premature Implementation:** Treating historical isolated M1-`V12` test runs as proof of `V13`, or running destructive/dev tests against `soledify` before `V12` + `V13` + `V14` coordination completes.
- **Required Phase / Milestone:** Post-M2 `V12` Integration + Batch 4E (`V14` Cutover Gate) and Phase 6.
- **Acceptance Criteria:** Clean fresh and upgrade Flyway validation on `V1`–`V14` + zero regressions across all M3 Python API suites, M3 Playwright specs, and M1 auth/RBAC suites on the integrated stack.
- **Status:** **Blocked** *(Waiting on M2 `V12` integration + `V14` cutover approval)*.

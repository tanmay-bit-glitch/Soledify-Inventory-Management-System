# Member 1 — Phase 2 Product & Material Catalogue Implementation

**Branch:** `feature/core-inventory`  
**Status:** Phase 2 Schema-Compatible Runtime & UI Implemented; Additive Lifecycle Column Migration (`active` / `brand`) Planned as `V16` (Not Created)  
*(Historical verification note: verified before M1/M2 `V12 -> V13` renumbering against the then-current isolated schema; combined migration verification awaits integrated M2 `V12` + M1 `V13`.)*

---

## 1. Pre-Implementation Schema & Compatibility Audit

Inspecting `V1`, `V2`, `V6`, `V10`, `R__sample_*`, and existing Member 3 Java services established:
1. **Existing Catalogue Schema:** `categories (id, name UNIQUE)`, `products (id, category_id, name, description)`, `product_variants (id, product_id, sku UNIQUE, size_system NULL, shoe_size NULL, colour NULL, inventory_unit NOT NULL DEFAULT 'each', UNIQUE(product_id, size_system, shoe_size, colour))`, `bom_material_profiles (variant_id PK, specifications, compatibility_group)`, and `product_technical_profiles (variant_id PK, family, manufacturer, specifications JSON, unit_price, currency)`.
2. **Existing M3 Dependencies:** `BomController`, `DispatchService`, `InsightsService`, `ProductRecommendations`, `ReadinessService`, `ReservationService`, `LocalTransferInventory`, `LocalWarehouseInventory`, and `TransferService` join `product_variants.id`, `v.sku`, `v.inventory_unit`, `p.name`, `p.description`, `c.name`, `bom_material_profiles`, and `product_technical_profiles`.
3. **Zero Migration Decision:** Under the coordinated Flyway sequence (`V12` M2 `V12__supplier_management.sql`, `V13` M1 `V13__core_identity_rbac.sql`), creating planned migrations `V14`–`V17` is deferred until integrated verification, and modifying `V1`–`V13` is prohibited. All core Phase 2 catalogue capabilities were built against existing `V1`–`V11` tables; persistent `active` soft-deactivation columns (`categories`, `products`, `product_variants`) are planned in `V16` (Section 7, not created).

---

## 2. Implemented Capabilities & Package Layout

### Backend (`com.soledify.catalog` + Security Integration)
- [UnitRules.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/catalog/UnitRules.java): Pure-Java controlled unit-of-measure registry supporting `each`, `piece`, `set`, `box` (`maxScale = 0`, discrete) and `m`, `kg` (`maxScale = 3`, continuous), aligned with existing `V2` / M3 `"each"` and `"m"` rules without adding an extra `units_of_measure` table.
- [CatalogModels.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/catalog/CatalogModels.java): Validated DTOs (`Page<T>`, `CategorySummary`, `ProductSummary`, `ProductDetail`, `VariantSummary`, `VariantDetail`, `BomMaterialProfileView`, `TechnicalProfileView`, and input records).
- [CatalogValidation.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/catalog/CatalogValidation.java): `@RestControllerAdvice` formatting `MethodArgumentNotValidException`, `ConstraintViolationException`, and malformed payloads as RFC 9457 `ProblemDetail` (`400 Bad Request` + `"errors"` map).
- [CatalogRepository.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/catalog/CatalogRepository.java): Parameterized `JdbcClient` queries preserving `product_variants.id`, supporting multi-field SKU/product/category search, sorting, pagination, and cross-table operational reference checks (`warehouse_inventory_positions`, `project_bom`, `product_recommendation_reviews`, `material_supplier_lead_times`, legacy `inventory`).
- [CatalogService.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/catalog/CatalogService.java): Transactional rules, duplicate-name & duplicate-SKU rejection (`409`), safe `product_variants.id` updates, UoM lock checks when variants are operationally referenced (`409`), delete protection when referenced (`409`), `inventory.cost.read` backend cost redaction (`unitPrice`/`currency` nulled and `costRedacted=true` for callers without `inventory.cost.read`), honest `501 Not Implemented` on persistent `deactivate`/`activate` endpoints and `active=false` queries pending the additive `active` migration, and sanitized audit publishing.
- [CatalogController.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/catalog/CatalogController.java): `/api/catalog/**` REST endpoints with server-side RBAC enforcement.
- [WarehouseSecurity.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/WarehouseSecurity.java) & [WorkspaceAccess.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/WorkspaceAccess.java): Added `/api/catalog` (`GET` -> `catalog.read` | `catalog.manage`, writes -> `catalog.manage`) and `/api/workspace` booleans `catalog` and `canManageCatalog` while preserving all existing M3 fields and rules.

### Frontend (`frontend/src/catalog/*` + App Navigation)
- [frontend/src/catalog/api.ts](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/catalog/api.ts): Catalogue types and base path (`/api/catalog`).
- [CatalogPage.tsx](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/catalog/CatalogPage.tsx): Tabbed directory (`/catalog`) with Products search/category/sort/pagination, Variants & SKUs search/unit/family explorer, Categories create/rename/delete management, and permission-gated action controls (omitting inactive filters and activation/deactivation toggles until persistent `active` columns exist).
- [ProductDetailPage.tsx](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/catalog/ProductDetailPage.tsx): Product detail view (`/catalog/products/:id`) displaying specification editing, nested variants (`Variant ID #...` clearly displayed alongside operational reference locks), variant creation/editing (preserving `product_variants.id`), `V10` technical profile editing with server-side cost redaction notice, and safe deletion for unreferenced records.
- [main.tsx](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/main.tsx), [warehouse/api.ts](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/warehouse/api.ts), and [styles.css](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/styles.css): Permission-gated `Catalogue` sidebar link (`catalog.read` | `catalog.manage`), routing, and mobile `390px` styles without altering existing Auth, Warehouse, Transfer, Insights, Project, or Admin flows.

---

## 3. Delivered API Endpoints (`/api/catalog/**`)

| Endpoint | Required Authority | Purpose & Key Status Codes |
| :--- | :--- | :--- |
| `GET /api/catalog/units` | `catalog.read` \| `catalog.manage` | `200`: Controlled UoM list (`UnitRules`). |
| `GET /api/catalog/categories` | `catalog.read` \| `catalog.manage` | `200`: Paginated categories (`?search=&page=&size=`) with `productCount`; `501` if `?active=false`. |
| `GET /api/catalog/categories/{id}` | `catalog.read` \| `catalog.manage` | `200` / `404`. |
| `POST /api/catalog/categories` | `catalog.manage` | `201` + `Location` / `400` / `409` duplicate name. |
| `PUT /api/catalog/categories/{id}` | `catalog.manage` | `200` / `400` / `404` / `409` duplicate name. |
| `DELETE /api/catalog/categories/{id}` | `catalog.manage` | `204` if unreferenced / `404` / `409` if referenced by products. |
| `GET /api/catalog/products` | `catalog.read` \| `catalog.manage` | `200`: Paginated products searchable by name/description/category/SKU; filters `categoryId`; sorts `name`, `name_desc`, `category`, `newest`; `501` if `?active=false`. |
| `GET /api/catalog/products/{id}` | `catalog.read` \| `catalog.manage` | `200`: Product detail + all variants (redacting `unitPrice`/`currency` unless `inventory.cost.read`) / `404`. |
| `POST /api/catalog/products` | `catalog.manage` | `201` / `400` unknown category or blank name / `409` duplicate name in category. |
| `PUT /api/catalog/products/{id}` | `catalog.manage` | `200` / `400` / `404` / `409`. |
| `DELETE /api/catalog/products/{id}` | `catalog.manage` | `204` if no variants / `409` if variants exist. |
| `GET /api/catalog/variants` | `catalog.read` \| `catalog.manage` | `200`: Flat paginated SKU explorer (`?search=&categoryId=&unit=&family=`); `501` if `?active=false`. |
| `GET /api/catalog/variants/{variantId}` | `catalog.read` \| `catalog.manage` | `200` (with cost gating) / `404`. |
| `GET /api/catalog/products/{id}/variants` | `catalog.read` \| `catalog.manage` | `200` / `404`. |
| `POST /api/catalog/products/{id}/variants` | `catalog.manage` | `201`: Normalizes uppercase SKU, validates UoM & options / `400` / `404` / `409` duplicate SKU or option tuple. |
| `PUT /api/catalog/variants/{variantId}` | `catalog.manage` | `200`: Preserves `product_variants.id` / `409` on SKU conflict or unit change when operationally referenced. |
| `DELETE /api/catalog/variants/{variantId}` | `catalog.manage` | `204` only if zero operational references / `409` citing referencing tables. |
| `PUT /api/catalog/variants/{variantId}/bom-profile` | `catalog.manage` | `200`: Upserts `bom_material_profiles` (`V6`). |
| `PUT /api/catalog/variants/{variantId}/technical-profile` | `catalog.manage` | `200`: Upserts `product_technical_profiles` (`V10` `PV_MODULE`/`INVERTER`/`DC_CABLE` & price/currency constraints). |
| `POST /api/catalog/{categories\|products\|variants}/{id}/{deactivate\|activate}` | `catalog.manage` | `501 Not Implemented`: Honest boundary until additive `active` column migration is approved. |

---

## 4. Validation Rules & Security Controls

- **SKU Validation:** Required, trimmed & uppercased, `2`–`64` characters matching `[A-Za-z0-9][A-Za-z0-9._-]{1,63}` (rejects leading CSV formula prefixes `=`, `+`, `-`, `@` and whitespace), case-insensitively unique.
- **Category & Product Names:** Required, trimmed, case-insensitively unique (`categories.name` globally, `products.name` within `category_id`).
- **UoM Consistency:** `inventoryUnit` validated via `UnitRules.normalizeAndValidate`; changing unit on a variant referenced by `warehouse_inventory_positions`, `project_bom`, `product_recommendation_reviews`, `material_supplier_lead_times`, or legacy `inventory` returns `409 Conflict`.
- **RBAC & Cost Privacy:** Server-side checks require `catalog.read` or `catalog.manage` on `GET`, and `catalog.manage` on all mutations (`403` otherwise); `unitPrice` and `currency` are omitted (`null`, `costRedacted: true`) unless caller holds `inventory.cost.read`. Note: `catalog.read`, `catalog.manage`, and `inventory.cost.read` permission seeding is planned for coordinated `V14` (not created yet; `DEC-02`, `DEC-04`).
- **Audit Events Published:** `CATEGORY_CREATED`, `CATEGORY_UPDATED`, `CATEGORY_DELETED`, `PRODUCT_CREATED`, `PRODUCT_UPDATED`, `PRODUCT_DELETED`, `VARIANT_CREATED`, `VARIANT_UPDATED`, `VARIANT_DELETED`, `BOM_PROFILE_UPDATED`, `TECHNICAL_PROFILE_UPDATED` via `AuditEventPublisher`.

---

## 5. Tests Executed & Exact Results

| Suite / Check | Environment | Result | Notes |
| :--- | :--- | :--- | :--- |
| Backend JUnit (`mvn -o test package`) | Offline unit suite | **29 passed, 0 failed, 0 skipped** | [CatalogTest.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/test/java/com/soledify/catalog/CatalogTest.java) (`5`), `AuthAndRbacTest` (`8`), `WarehouseSecurityMultiIssuerTest` (`2`), M3 (`BomCsvTest`, `CompatibilityRulesTest`, `ForecastRulesTest`, `ReadinessMathTest`, `WarehouseRulesTest` = `14`). |
| Frontend checks (`typecheck`, `lint`, `vite build`) | Local Node toolchain | **Passed (exit code 0)** | Clean TypeScript, ESLint, and Vite production bundle (`433.00 kB`). |
| [test_catalog_api.py](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/scripts/test_catalog_api.py) | Isolated `soledify_auth_test` (`127.0.0.1:3307`) | **2/2 suites OK** | Covers `401`/`403`/`400`/`409`/`501`, CRUD, SKU search, `?active=false` (`501`), `V10` profile & `inventory.cost.read` redaction, operational `warehouse_inventory_positions` FK protection, `product_variants.id` preservation & M3 SQL join verification. |
| [test_auth_rbac_api.py](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/scripts/test_auth_rbac_api.py) | Isolated `soledify_auth_test` (`127.0.0.1:3307`) | **3/3 suites OK (`3.430s`)** | Re-verified Phase 1 auth/RBAC & concurrent `SUPER_ADMIN` protections alongside catalogue runtime. |
| Playwright [catalog.spec.ts](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/tests/catalog.spec.ts) | Isolated Vite (`15196`) + API (`18096`) + `soledify_auth_test` | **2 passed (`7.3s`)** | Covers role nav hiding, read-only vs manager permissions, category/product/variant CRUD, variant ID preservation on edit, SKU search, `390px` viewport, and cleanup. |

*Note on combined M1+M2+M3 regression:* Combined fresh-install and upgrade migration verification across M2 `V12__supplier_management.sql` (`checksum: -742688077`) + M1 `V13__core_identity_rbac.sql` + planned `V14+` remains pending integration (`GATE-06`); prior isolated DB runs used the pre-coordination M1-as-`V12` sequence and are not proof of the coordinated `V12 -> V13` order.

---

## 6. M2 & M3 Compatibility Considerations

- Zero changes made to `V1`–`V11`, `V13__core_identity_rbac.sql` SQL contents, M3 controllers/services, or M3 SQL tables (`bom_material_profiles`, `product_technical_profiles`, `project_bom`, `warehouse_inventory_positions`).
- `ProductRecommendations` (`M3`) retains its existing contract while new M1 `/api/catalog/**` APIs enforce `DEC-02` cost redaction upfront.
- M2 procurement/sales modules can safely bind PO, GRN, quotation, and sales order lines directly to `product_variants.id`.

---

## 7. Proposed Additive Migration (`V16` Planned Only — Not Created / Not Applied)

Because existing `categories`, `products`, and `product_variants` tables (`V1`/`V2`) have no `active` columns, persistent soft-deactivation (allowing inactive materials/SKUs to remain queryable historically while blocked from new assignments) requires the planned `V16` migration (following coordinated `V12` M2, `V13` M1 core identity, `V14` Track A RBAC seeds, and `V15` audit logs):

```sql
-- Proposed only (planned V16; do not create or apply until integrated V12-V15 tests pass):
ALTER TABLE categories
    ADD COLUMN active BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6));

ALTER TABLE products
    ADD COLUMN brand VARCHAR(120) NULL,
    ADD COLUMN active BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    ADD COLUMN updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6));

ALTER TABLE product_variants
    ADD COLUMN active BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    ADD COLUMN updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6));
```

All `DEFAULT` values preserve existing `R__sample_*` inserts cleanly. Once approved and applied, the existing `501` lifecycle endpoints in [CatalogController.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/catalog/CatalogController.java) can toggle `active = TRUE/FALSE` directly.

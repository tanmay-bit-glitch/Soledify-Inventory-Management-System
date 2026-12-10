# Member 1 — Phase 2 Product & Material Catalogue Implementation

**Branch:** `feature/core-inventory`
**Status:** Complete & Verified (including Additive `V16__catalog_lifecycle.sql` Soft-Deactivation Lifecycle, Product `brand`, Active-SKU Downstream Guards across M2/M3, and Catalogue UI Toggles/Filters)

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
| `GET /api/catalog/categories` | `catalog.read` \| `catalog.manage` | `200`: Paginated categories (`?search=&active=&page=&size=`) with `productCount` and `active` state (`true`/`false`). |
| `GET /api/catalog/categories/{id}` | `catalog.read` \| `catalog.manage` | `200` / `404`. |
| `POST /api/catalog/categories` | `catalog.manage` | `201` + `Location` / `400` / `409` duplicate name. |
| `PUT /api/catalog/categories/{id}` | `catalog.manage` | `200` / `400` / `404` / `409` duplicate name. |
| `DELETE /api/catalog/categories/{id}` | `catalog.manage` | `204` if unreferenced / `404` / `409` if referenced by products. |
| `POST /api/catalog/categories/{id}/{deactivate\|activate}` | `catalog.manage` | `200`: Deactivating cascades to child products & variants (`CATEGORY_DEACTIVATED`); activating enables category (`CATEGORY_ACTIVATED`). |
| `GET /api/catalog/products` | `catalog.read` \| `catalog.manage` | `200`: Paginated products searchable by name/`brand`/description/category/SKU; filters `categoryId`, `active`; sorts `name`, `name_desc`, `category`, `newest`. |
| `GET /api/catalog/products/{id}` | `catalog.read` \| `catalog.manage` | `200`: Product detail (including `brand` & `active`) + all variants (redacting `unitPrice`/`currency` unless `inventory.cost.read`) / `404`. |
| `POST /api/catalog/products` | `catalog.manage` | `201` / `400` unknown category or blank name / `409` duplicate name or deactivated parent category. |
| `PUT /api/catalog/products/{id}` | `catalog.manage` | `200` / `400` / `404` / `409` duplicate or deactivated target category. |
| `DELETE /api/catalog/products/{id}` | `catalog.manage` | `204` if no variants / `409` if variants exist. |
| `POST /api/catalog/products/{id}/{deactivate\|activate}` | `catalog.manage` | `200` / `409` if activating under an inactive category; deactivating cascades to child variants (`PRODUCT_DEACTIVATED`). |
| `GET /api/catalog/variants` | `catalog.read` \| `catalog.manage` | `200`: Flat paginated SKU explorer (`?search=&categoryId=&unit=&family=&active=`). |
| `GET /api/catalog/variants/{variantId}` | `catalog.read` \| `catalog.manage` | `200` (with cost gating) / `404`. |
| `GET /api/catalog/products/{id}/variants` | `catalog.read` \| `catalog.manage` | `200` / `404`. |
| `POST /api/catalog/products/{id}/variants` | `catalog.manage` | `201`: Normalizes uppercase SKU, validates UoM & options / `400` / `404` / `409` duplicate SKU, option tuple, or deactivated parent product. |
| `PUT /api/catalog/variants/{variantId}` | `catalog.manage` | `200`: Preserves `product_variants.id` / `409` on SKU conflict or unit change when operationally referenced. |
| `DELETE /api/catalog/variants/{variantId}` | `catalog.manage` | `204` only if zero operational references / `409` citing referencing tables. |
| `PUT /api/catalog/variants/{variantId}/bom-profile` | `catalog.manage` | `200`: Upserts `bom_material_profiles` (`V6`). |
| `PUT /api/catalog/variants/{variantId}/technical-profile` | `catalog.manage` | `200`: Upserts `product_technical_profiles` (`V10` `PV_MODULE`/`INVERTER`/`DC_CABLE` & price/currency constraints). |
| `POST /api/catalog/variants/{variantId}/{deactivate\|activate}` | `catalog.manage` | `200`: Soft-deactivates/reactivates variant preserving `id` & historical references; `409` if activating when parent product or category is inactive. |

---

## 4. Validation Rules & Security Controls

- **SKU Validation:** Required, trimmed & uppercased, `2`–`64` characters matching `[A-Za-z0-9][A-Za-z0-9._-]{1,63}` (rejects leading CSV formula prefixes `=`, `+`, `-`, `@` and whitespace), case-insensitively unique.
- **Category & Product Names:** Required, trimmed, case-insensitively unique (`categories.name` globally, `products.name` within `category_id`).
- **UoM Consistency:** `inventoryUnit` validated via `UnitRules.normalizeAndValidate`; changing unit on a variant referenced by `warehouse_inventory_positions`, `project_bom`, `product_recommendation_reviews`, `material_supplier_lead_times`, or legacy `inventory` returns `409 Conflict`.
- **RBAC & Cost Privacy:** Server-side checks require `catalog.read` or `catalog.manage` on `GET`, and `catalog.manage` on all mutations (`403` otherwise); `unitPrice` and `currency` are omitted (`null`, `costRedacted: true`) unless caller holds `inventory.cost.read`. Note: `catalog.read`, `catalog.manage`, and `inventory.cost.read` permission seeding is planned for coordinated `V14` (not created yet; `DEC-02`, `DEC-04`).
- **Audit Events Published:** `CATEGORY_CREATED`, `CATEGORY_UPDATED`, `CATEGORY_DELETED`, `CATEGORY_ACTIVATED`, `CATEGORY_DEACTIVATED`, `PRODUCT_CREATED`, `PRODUCT_UPDATED`, `PRODUCT_DELETED`, `PRODUCT_ACTIVATED`, `PRODUCT_DEACTIVATED`, `VARIANT_CREATED`, `VARIANT_UPDATED`, `VARIANT_DELETED`, `VARIANT_ACTIVATED`, `VARIANT_DEACTIVATED`, `BOM_PROFILE_UPDATED`, `TECHNICAL_PROFILE_UPDATED` via `AuditEventPublisher`.
- **Downstream Active-SKU Enforcement (V16 M2/M3 Compatibility):**
  - M3 [BomController.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/project/BomController.java) (`/materials` + `insert`) and [ProductRecommendations.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/project/ProductRecommendations.java) (`matches`), plus M2 [PurchaseOrderService.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/purchase/PurchaseOrderService.java), [QuotationService.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/sales/QuotationService.java), and [SalesOrderService.java](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/sales/SalesOrderService.java) hide deactivated variants from new-selection selectors and reject deactivated SKUs (`409 Conflict`) on new BOM/PO/Quotation/SalesOrder writes, while keeping historical positions, stock movements, and existing order/BOM fulfillments intact.

---

## 5. Tests Executed & Exact Results

| Suite / Check | Environment | Result | Notes |
| :--- | :--- | :--- | :--- |
| Offline Backend JUnit (`mvn -o test`) | Local unit suite (`ByteBuddy` agent) | **75 run, 59 passed, 16 skipped (`0` failures)** | Includes `CatalogTest` (`5/5` covering `V16` cascade, `409` inactive-parent reactivation/creation blocks, filters, cost gating, RBAC). `16` skipped are `SOLEDIFY_MYSQL_IT=true` integration tests. |
| Real MySQL Integration (`run_mysql_it.py`) | Isolated `soledify_auth_test` (`127.0.0.1:3307`) | **16/16 passed (`0` failures)** | `InventoryMySqlIntegrationTest` (`4/4`), `Phase4M3MySqlIntegrationTest` (`5/5`), `Batch2CrossModuleMySqlIntegrationTest` (`7/7`). |
| Frontend checks (`typecheck`, `eslint`, `vite build`) | Local Node toolchain | **Passed (exit code 0)** | Clean TypeScript, ESLint, and Vite production bundle (`dist/assets/index-CHC-lSQy.js 585.15 kB`). |
| [test_catalog_api.py](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/scripts/test_catalog_api.py) | Isolated `soledify_auth_test` (`127.0.0.1:3307`) | **2/2 passed (`2.143s`)** | Verifies `401`/`403`/`400`/`409`, `brand`, `POST /deactivate` & `/activate`, `?active=false`, cascade parent-inactive `409`, historical `warehouse_inventory_positions` preservation, and `409` rejection across M2 PO/Quotation/SalesOrder & M3 BOM. |
| All `15` Python API suites (`verify_batch2_e2e.py`) | Fresh & Upgrade (`V1`–`V21`) on `3307` | **46 total, 45 passed, 1 skipped (`Failed suites: []`)** | Fresh & upgrade `V1`–`V21` (`27` entries each); single skip is `SOLEDIFY_TEST_DB_SOCKET` Windows skip in `test_cross_module_api.py`. |
| Playwright E2E (`run_playwright_batch2.py`) | Chrome + isolated `soledify_auth_test` (`3307`) | **23/23 passed (`44.3s`)** | Includes [catalog.spec.ts](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/tests/catalog.spec.ts) (`2/2` covering status filtering, UI `Deactivate`/`Activate`, variant ID preservation, `390px` viewport, and cleanup). |

---

## 6. M2 & M3 Compatibility Considerations

- Zero changes made to `V1`–`V11`, `V13__core_identity_rbac.sql` SQL contents, M3 controllers/services, or M3 SQL tables (`bom_material_profiles`, `product_technical_profiles`, `project_bom`, `warehouse_inventory_positions`).
- `ProductRecommendations` (`M3`) retains its existing contract while new M1 `/api/catalog/**` APIs enforce `DEC-02` cost redaction upfront.
- M2 procurement/sales modules can safely bind PO, GRN, quotation, and sales order lines directly to `product_variants.id`.

---

## 7. Applied Additive Migration ([V16__catalog_lifecycle.sql](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/resources/db/migration/V16__catalog_lifecycle.sql) — Implemented & Verified)

**Flyway Checksum:** `1692610362`
**SHA-256:** `94F8304E355E40DF8F289412BD19E1D9DBFEE4CFF8C03D038612439E9482AEED`

Added soft-deactivation (`active BOOLEAN NOT NULL DEFAULT TRUE` + timestamps + indexes on `categories`, `products`, `product_variants`) and nullable `products.brand VARCHAR(120)` cleanly after `V15__persistent_audit_logs.sql`. All `DEFAULT TRUE` values preserve `R__sample_*` inserts and pre-existing historical rows without modifying `V1`–`V15` or `V18`–`V21`.

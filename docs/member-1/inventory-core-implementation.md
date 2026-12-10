# Member 1 — Phase 3 Core Inventory & Shared Transactional Stock Service

Status: Core Phase 3 implementation (`com.soledify.inventory` + `/api/inventory/**` + `/inventory` read-only UI) complete against existing `V1`–`V11` stock tables (`warehouse_inventory_positions` / `warehouse_stock_movements`). Planned additive idempotency/ledger DDL (`V17`) remains an uncreated proposal (`§7` / `GATE-08`). *(Historical isolated MySQL verification ran prior to M1/M2 `V12 -> V13` renumbering; combined fresh/upgrade verification awaits integrated M2 `V12` + M1 `V13`.)*

---

## 1. Pre-Implementation Schema & Compatibility Audit

Inspected existing database migrations and M3 integration points before implementation:

- **`V3__warehouse_inventory_projection.sql`:**
  - `warehouse_inventory_positions`: holds `(warehouse_id, location_id, variant_id)` unique key, `DECIMAL(16,3)` quantities (`physical`, `unavailable`, `reserved`, `incoming`, `outgoing`, `reorder_level`), `DECIMAL(16,2)` `unit_cost`, and `CHECK (physical >= 0 AND unavailable >= 0 AND reserved >= 0 AND physical >= unavailable + reserved)`.
  - `warehouse_stock_movements`: append-only stock movement table with `(position_id, movement_type, quantity_delta, reference, actor, occurred_at)` (`quantity_delta DECIMAL(16,3) NOT NULL CHECK (quantity_delta <> 0)`). Contains **no** `request_key`, `source_type`, `source_id`, `reason_code`, `before_physical`, or `after_physical` columns in `V3`.
- **`V11__demand_forecasts.sql`:** Queries `warehouse_stock_movements` expecting negative `quantity_delta` and `movement_type IN ('DISPATCH', 'PROJECT_DISPATCH', 'SALE')`.
- **M3 Adapters Preserved Untouched (Deferred to Phase 4):**
  - `LocalWarehouseInventory`, `LocalTransferInventory`, `ProjectReservationInventory`, `TransferService`, `ReservationService`, `DispatchService`, and `WarehouseScope` remain unmodified in Phase 3.
  - M3 fault-injection rollback pattern (`scripts/test_cross_module_api.py`) relies on Spring JDBC outer-transaction rollback on failure, which Phase 3 preserves by joining callers' active transactions via default `Propagation.REQUIRED`.

---

## 2. Implemented Capabilities & Package Layout

### Backend (`com.soledify.inventory` + Security/Workspace Integration)
- [`InventoryModels.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/inventory/InventoryModels.java) — `MovementType` enum (`RECEIPT`, `GRN_DAMAGED`, `DISPATCH`, `PROJECT_DISPATCH`, `SALE`, `TRANSFER_OUT`, `TRANSFER_IN`, `TRANSFER_DAMAGED`, `ADJUSTMENT_IN`, `ADJUSTMENT_OUT`, `REVERSAL`), DTOs (`Page`, `PermittedWarehouse`, `InventoryPositionView`, `VariantAvailabilitySummary`, `InventorySummaryView`, `StockMovementView`, `StockMutationResult`), and service commands (`ReceiptCommand`, `IssueCommand`, `AdjustCommand`, `ReserveCommand`, `ConsumeReservedCommand`, `TransferReserveCommand`, `TransferDispatchCommand`, `TransferReceiveCommand`).
- [`InventoryStockService.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/inventory/InventoryStockService.java) — Public cross-module transactional inventory interface (`receiveStock`, `issueStock`, `adjustStock`, `reserveStock`, `consumeReservedStock`, `reserveForTransfer`, `dispatchTransfer`, `receiveTransfer`).
- [`InventoryRepository.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/inventory/InventoryRepository.java) — `JdbcClient` queries with `ORDER BY id FOR UPDATE` warehouse locks, `FOR UPDATE` position locks, conditional balance updates, and scope-filtered reads.
- [`InventoryService.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/inventory/InventoryService.java) — Business validation, `UnitRules` quantity scale enforcement, `'BIN'` location validation, `AuditEventPublisher` emission, `Scope` filtering (`warehouse.all` / `warehouse_ids`), and server-side cost redaction.
- [`InventoryController.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/inventory/InventoryController.java) — Read-only `/api/inventory/**` REST API strictly enforcing `inventory.read`.
- [`InventoryValidation.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/inventory/InventoryValidation.java) — `@RestControllerAdvice` producing RFC-7807 `ProblemDetail` responses with `"errors"` details.
- Updated [`WarehouseSecurity.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/WarehouseSecurity.java) and [`WorkspaceAccess.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/WorkspaceAccess.java) — Allowed `GET /api/inventory` & `GET /api/inventory/**` with `hasAuthority("inventory.read")`, added `"inventory.read"` to `/api/workspace`, and exposed `boolean inventory` in workspace summary.

### Frontend (`frontend/src/inventory/*` + App Navigation)
- [`frontend/src/inventory/api.ts`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/inventory/api.ts) — Typed API client for `/api/inventory/*`.
- [`frontend/src/inventory/InventoryPage.tsx`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/inventory/InventoryPage.tsx) — Read-only Core Inventory & Movement Ledger view: KPI summary strip, `"Restricted"` placeholder when `costRedacted === true`, tabs for `Stock positions` and `Movement ledger`, search / warehouse / low-stock / movement-type / date filters, and **no** mutation forms (`Adjust`, `Receive`, `Issue`).
- Updated [`frontend/src/warehouse/api.ts`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/warehouse/api.ts) (`inventory?: boolean`) and [`frontend/src/main.tsx`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/main.tsx) (`Inventory` nav item gated on `inventory.read` and `/inventory` route).

---

## 3. Shared Transactional Contract, Locking & Consistency Rules

- **Transaction Participation:** All mutating methods on `InventoryStockService` are `@Transactional` (default `Propagation.REQUIRED`). Calling inside an existing M2/M3 service transaction shares the same JDBC connection so any downstream exception rolls back both domain writes and inventory position/movement updates atomically.
- **Row-Locking & Deadlock Prevention:**
  - `InventoryRepository.lockWarehousesOrdered(List<Long>)` locks involved warehouse rows in ascending ID order (`SELECT id, active FROM warehouses WHERE id IN (:ids) ORDER BY id FOR UPDATE`) prior to acquiring position locks (`SELECT ... FROM warehouse_inventory_positions ... FOR UPDATE`).
  - Conditional `UPDATE warehouse_inventory_positions` statements validate non-negative/available balances atomically and throw `409 Conflict` on contention/insufficient stock.
- **Domain Invariants Enforced by `InventoryService`:**
  - Warehouse must exist and be `active = true`.
  - Target/source locations must exist, belong to the specified `warehouseId`, and have `kind = 'BIN'`.
  - Variant must exist in `product_variants`; quantities must pass `UnitRules.isValidQuantity(unit, qty)` (`DECIMAL(16,3)` max, whole units only for discrete unit codes, scaled decimals allowed for continuous units).
  - Positive movement deltas required for receipts/returns and negative deltas for outbound `SALE`/`DISPATCH` (compatible with `V11.demand_forecasts`).
- **Audit Events:** Every committed mutation emits an `INVENTORY` category `SecurityAuditEvent` (`STOCK_RECEIVED`, `STOCK_ISSUED`, `STOCK_ADJUSTED`, `STOCK_RESERVED`, `TRANSFER_RESERVED`, `TRANSFER_DISPATCHED`, `TRANSFER_RECEIVED`) through `AuditEventPublisher`.

---

## 4. Delivered Read-Only REST Endpoints (`/api/inventory/**`)

All endpoints require authentication plus `inventory.read` authority (`403 Forbidden` otherwise), enforce `Scope` (`warehouse.all` or JWT `warehouse_ids` claim; `403` when requesting an out-of-scope `warehouseId` / `locationId`), and redact `unitCost`, `inventoryValue`, and `totalInventoryValue` (`null` with `costRedacted: true`) unless `inventory.cost.read` is present:

- `GET /api/inventory/warehouses` — Permitted warehouses inside caller scope.
- `GET /api/inventory/summary?warehouseId=...` — Scoped position/stock/low-stock KPIs and gated valuation total.
- `GET /api/inventory/positions` — Paginated stock positions (`warehouseId`, `locationId`, `variantId`, `categoryId`, `search`, `lowStockOnly`, `page`, `size`).
- `GET /api/inventory/positions/warehouses/{warehouseId}` — Warehouse-scoped paginated positions.
- `GET /api/inventory/positions/locations/{locationId}` — Bin/location-scoped paginated positions.
- `GET /api/inventory/positions/low-stock` — Paginated positions with `physical - unavailable - reserved <= reorder_level` (when `reorder_level > 0`).
- `GET /api/inventory/positions/variants/{variantId}` — Cross-warehouse availability totals + scoped breakdown for a variant (`404` if variant missing).
- `GET /api/inventory/movements` — Paginated movement ledger (`warehouseId`, `locationId`, `variantId`, `movementType`, `search`, `fromDate`, `toDate`, `page`, `size`).

### Intentionally Withheld Mutation Endpoints
- **`POST /api/inventory/adjustments` (`DEC-01`):** `InventoryStockService.adjustStock` exists as a service primitive only; no REST route or UI action is exposed until adjustment approval policy/thresholds are decided.
- **`POST /api/inventory/receive` & `POST /api/inventory/issue` (`DEC-03`):** Reserved for M2 Procurement/GRN and Sales Dispatch contracts (`Phase 5B`).

---

## 5. Tests Executed & Exact Verified Results

All integration suites ran exclusively against isolated MySQL 8.4 `soledify_auth_test` (`127.0.0.1:3307`), with temporary test fixtures cleaned up after each run. Production/dev `soledify` (port `3306`) was never modified.

- **Offline Backend Unit Tests (`mvn -o -f backend/pom.xml test`):**
  - `Tests run: 36, Failures: 0, Errors: 0, Skipped: 3` (including `InventoryServiceTest` `4/4`, `CatalogTest` `5/5`, `AuthAndRbacTest` `8/8`, and all M3 unit suites; the `3` skipped tests are `InventoryMySqlIntegrationTest` which require `SOLEDIFY_MYSQL_IT=true`).
- **Real MySQL 8.4 Transactional/Concurrency/Rollback Integration (`SOLEDIFY_MYSQL_IT=true`, `run_phase3_e2e.py` `[1/5]`):**
  - `com.soledify.inventory.InventoryMySqlIntegrationTest`: `Tests run: 3, Failures: 0, Errors: 0, Skipped: 0`:
    - `receiptReserveIssueMovementAndDecimalPrecisionWorkEndToEnd`
    - `callerTransactionRollbackAndMovementFailureRollbackLeaveConsistentBalances`
    - `concurrentIssuesCannotOverspendSameStockPosition`
- **Python API Integration Suites (`run_phase3_e2e.py` `[3/5]` against isolated Spring Boot `http://127.0.0.1:18098`):**
  - `scripts/test_inventory_api.py`: `2 passed` (`test_01_permissions_scope_and_cost_redaction`, `test_02_variant_availability_location_low_stock_and_movement_filters`).
  - `scripts/test_catalog_api.py`: `2 passed`.
  - `scripts/test_auth_rbac_api.py`: `3 passed`.
- **Frontend Static Checks & Build (`npm run typecheck`, `npm run lint`, `npm run build`):**
  - Exit code `0` (`dist/assets/index-NncMhyhB.js 440.34 kB`).
- **Playwright E2E (`run_phase3_e2e.py` `[5/5]` & `run_auth_spec_only.py`):**
  - `frontend/tests/inventory.spec.ts`: `2 passed` (strict `inventory.read` sidebar isolation, `"Restricted"` cost label, absence of mutation buttons, search + movement ledger tab at `390x844` mobile viewport, and `inventory.cost.read` valuation visibility).
  - `frontend/tests/catalog.spec.ts`: `2 passed`.
  - `frontend/tests/auth.spec.ts`: `3 passed` (`7.9s`).

---

## 6. M2 & M3 Integration Seams (Completed in Phase 4 & Integration Batch 2)

- **Phase 4 (M3 Cutover):** Refactored M3's `LocalTransferInventory` and `ProjectReservationInventory` to delegate stock mutations to `InventoryStockService`, while executing M3 security alignment (`DEC-06`, `DEC-07`, `DEC-09`, `DEC-10`) and full `R__sample_*` regression suites.
- **Integration Batch 2 (M2 Cutover):** Replaced all direct `warehouse_inventory_positions` and `warehouse_stock_movements` SQL mutations in `GrnService.post()` and `SalesOrderService` (`confirm`/`ship`/`cancel`) with `InventoryStockService.receiveStock`, `reserveStock`, and `consumeReservedStock(SALE)` (zero direct stock SQL remains outside `InventoryRepository`), added `WarehouseScope` & `DEC-10` gating across M2, and preserved existing position `unit_cost` rules.

---

## 7. Known Limitation — Durable DB Idempotency & Ledger Extension Proposal (`V17` Evaluated & Deferred)

Under the coordinated Flyway sequence (`V12` M2 supplier baseline, `V13` M1 core identity, `V14` Track A RBAC seeds, `V15` persistent audit logs, `V16` reserved catalogue lifecycle, `V18`–`V21` M2 schema), planned `V17` covers durable stock idempotency and ledger metadata (**evaluated in Batch 2 and intentionally deferred without creating the file**). **`V3.warehouse_stock_movements` has no unique `request_key` column or `stock_operation_requests` table today.** Existing caller row locks + transactional status guards (`DRAFT -> POSTED` in GRN, `DRAFT -> CONFIRMED` in Sales Orders, `project_material_requests`, `stock_transfer_receipts`) remain intact without adding risky mid-sprint DDL; durable replay / `409 Conflict` payload-mismatch persistence can still be added additively at reserved slot `V17`.

### Proposed Additive Migration (`V17` / `GATE-08` — Planned Only, Not Created)

```sql
CREATE TABLE stock_operation_requests (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    request_key VARCHAR(120) NOT NULL,
    operation_type VARCHAR(40) NOT NULL,
    payload_sha256 CHAR(64) NOT NULL,
    response_position_id BIGINT NULL,
    response_payload JSON NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uq_stock_operation_request_key (request_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

ALTER TABLE warehouse_stock_movements
    ADD COLUMN source_type VARCHAR(40) NULL AFTER reference,
    ADD COLUMN source_id BIGINT NULL AFTER source_type,
    ADD COLUMN reason_code VARCHAR(60) NULL AFTER source_id,
    ADD COLUMN before_physical DECIMAL(16,3) NULL AFTER quantity_delta,
    ADD COLUMN after_physical DECIMAL(16,3) NULL AFTER before_physical,
    ADD COLUMN request_key VARCHAR(120) NULL AFTER actor,
    ADD INDEX idx_wsm_source (source_type, source_id),
    ADD UNIQUE KEY uq_wsm_request_movement (request_key, position_id, movement_type);
```

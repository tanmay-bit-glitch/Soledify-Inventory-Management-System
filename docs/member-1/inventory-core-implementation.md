# Member 1 — Phase 3 Core Inventory & Shared Transactional Stock Service

Status: **Complete & Verified (including `V17__inventory_service_ledger.sql` Durable Operation Idempotency, Ledger `before/after_physical` & `sourceType`/`sourceId`, GRN Idempotency Wiring, M2/M3 Authoritative Stock Integration, and Updated UI)**. Only unapproved policy-gated endpoints (`POST /api/inventory/adjustments` under `DEC-01`; standalone HTTP receive/issue under `DEC-03`) remain withheld; see [M1_REMAINING_BLOCKERS_AND_HANDOFF.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/M1_REMAINING_BLOCKERS_AND_HANDOFF.md).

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
- **Batch 2 + Final M1 Completion (`V17`):**
  - Replaced all direct `warehouse_inventory_positions` and `warehouse_stock_movements` SQL mutations in M2 (`GrnService.post()`, `SalesOrderService` `confirm`/`ship`/`cancel`) and M3 (`LocalTransferInventory`, `ProjectReservationInventory`) with M1 `InventoryStockService` calls inside shared ACID transactions.
  - Added [V17__inventory_service_ledger.sql](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/resources/db/migration/V17__inventory_service_ledger.sql) (`stock_operation_requests` table + `source_type`, `source_id`, `reason_code`, `before_physical`, `after_physical`, `request_key` on `warehouse_stock_movements`), wired deterministic `GRN:<id>:LINE:<lineId>` keys in `GrnService.post()`, updated `InventoryPage.tsx` to display `Before -> After` balances and `sourceType`/`sourceId`, and serialized concurrent retries on the same warehouse/key cleanly in `InventoryService` (`warehouses FOR UPDATE` before `stock_operation_requests`) to eliminate InnoDB `INSERT IGNORE` S-lock deadlocks.

---

## 7. Durable DB Idempotency & Ledger Implementation (`V17__inventory_service_ledger.sql` — Verified)

**Flyway Checksum:** `-1895604572`
**SHA-256:** `6D5AA67449AE16D8215923323C2BB13C208027AE66A0820F68B5777D7B477DA0`

- **Lock & Replay Contract:** Every mutating `InventoryStockService` method accepting an optional `idempotencyKey` (`<= 128` chars) acquires the target `warehouses` row lock (`ORDER BY id FOR UPDATE`) **before** reading/reserving `(operation_scope, request_key)` in `stock_operation_requests`.
  - **Exact Replay:** Matching canonical `payload_sha256` with `completed_at IS NOT NULL` returns the saved JSON snapshot immediately without altering stock balances or inserting duplicate movements/audit logs — even if physical stock dropped or the warehouse was later deactivated.
  - **Conflicting Retry (`409 Conflict`):** Different payload under the same `(operation_scope, request_key)` throws `409 Conflict`.
  - **Failure / Rollback Atomicity:** Because `INSERT IGNORE INTO stock_operation_requests` executes inside the caller's `@Transactional` Spring JDBC connection, any failure (`409` insufficient stock or movement write fault) rolls back the reserved key alongside stock updates so retries succeed cleanly.

### Core M1 Schema & Stock-Movement Flow Diagrams (`M1 Guide §14 F`)

```mermaid
erDiagram
    warehouses ||--o{ warehouse_inventory_positions : holds
    warehouse_locations ||--o{ warehouse_inventory_positions : locates
    product_variants ||--o{ warehouse_inventory_positions : tracks
    warehouse_inventory_positions ||--o{ warehouse_stock_movements : logs
    warehouse_inventory_positions ||--o{ stock_operation_requests : snapshots
    categories ||--o{ products : groups
    products ||--o{ product_variants : defines

    warehouse_inventory_positions {
        bigint id PK
        bigint warehouse_id FK
        bigint location_id FK
        bigint variant_id FK
        decimal physical
        decimal unavailable
        decimal reserved
        decimal incoming
        decimal outgoing
    }
    warehouse_stock_movements {
        bigint id PK
        bigint position_id FK
        varchar movement_type
        varchar source_type
        varchar source_id
        decimal quantity_delta
        decimal before_physical
        decimal after_physical
        varchar request_key
    }
    stock_operation_requests {
        varchar operation_scope PK
        varchar request_key PK
        char payload_sha256
        bigint response_position_id
        longtext response_payload
        timestamp completed_at
    }
```

```mermaid
flowchart TD
    Caller["M2 / M3 Workflow Call (@Transactional)"] --> LockWH["1. Lock warehouses ORDER BY id FOR UPDATE"]
    LockWH --> HasKey{"idempotencyKey present?"}
    HasKey -- No --> BizCheck["Validate active site, BIN, UnitRules"]
    HasKey -- Yes --> LockKey["2. SELECT ... FOR UPDATE on stock_operation_requests"]
    LockKey -- Found --> MatchHash{"SHA-256 matches?"}
    MatchHash -- No --> Conflict["409 Conflict: payload mismatch"]
    MatchHash -- Yes --> Replay["Return saved JSON snapshot (no double update)"]
    LockKey -- Missing --> ReserveKey["3. INSERT IGNORE INTO stock_operation_requests"]
    ReserveKey --> BizCheck
    BizCheck --> Apply["4. Lock position FOR UPDATE, apply balance + insert movement + update ledger"]
    Apply -- Exception --> Rollback["TX Rollback (stock, movement & request key freed)"]
    Apply -- Success --> SaveSnap["5. UPDATE stock_operation_requests (response_payload, completed_at)"]
    SaveSnap --> Commit["Commit & Publish SecurityAuditEvent"]
```

### Latest Verified Inventory Test Evidence (2026-12-10)

- **Offline Backend Unit Tests (`mvn -o test`):** `75` run, `59` passed, `16` skipped (`0` failures), including `InventoryServiceTest` `8/8` (replay, decimal canonical match, `409` payload mismatch, lock ordering, inactive compensating paths).
- **Real MySQL 8.4 Integration (`soledify_auth_test:3307`, `SOLEDIFY_MYSQL_IT=true`):** `16/16` passed (`InventoryMySqlIntegrationTest` `4/4` proving V17 replay, `before_physical`/`after_physical`, `409` mismatch, Spring `@Transactional` + outer-TX rollback freeing keys, and 3-thread concurrent duplicate-key serialization; `Phase4M3MySqlIntegrationTest` `5/5`; `Batch2CrossModuleMySqlIntegrationTest` `7/7`).
- **Fresh & Upgrade Flyway (`V1`–`V21`) + `15` Python API Suites + `15` Playwright E2E Specs:** Fresh & Upgrade Flyway `27/27` (`V17` applied cleanly on both), Python API `45` passed / `1` Windows socket skip (`test_inventory_api.py` `2/2`, `test_batch2_integration_api.py` `3/3`), Playwright `23/23` (`inventory.spec.ts` `2/2`), frontend `typecheck`/`lint`/`vite build` exit `0`.

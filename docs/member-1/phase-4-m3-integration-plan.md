# Phase 4 — Member 3 Integration Contract Audit & Implementation Plan

Status: **Batches 4A, 4B, 4C & 4D Complete; M1 Core Identity Migration Coordinated at `V13`; Batch 4E Remains Pending** — `DEC-09` (transfer maker-checker), `DEC-06` (`warehouse.create` / `project.create` separation), `DEC-07` policy ownership, and `DEC-10` (warehouse cost redaction) are approved and implemented in application code (`V1`–`V11` untouched; M1 core identity/RBAC renamed byte-for-byte from `V12__core_identity_rbac.sql` to `V13__core_identity_rbac.sql` (`SHA-256: 7D297B8A90A5EEB558186DC9B75456F48291C2BCA6899961A9A9D7BC2AA46D97`) to preserve M2's `V12__supplier_management.sql` baseline `checksum: -742688077`, `SHA-256: 6EFDFB2D43003156FD56F4E309D8914C1A375588E3A88EFF7E1987EBB0BC4B09`). Planned migrations `V14`–`V17` remain planning entries only (`0` manual `role_permissions` grants); combined fresh/upgrade verification awaits migration integration in Batch 4E. See [phase-4-batch-4d-decision-review.md](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/docs/member-1/phase-4-batch-4d-decision-review.md).

---

## 1. Executive Scope & Ownership Boundaries

- **Member 1 Owns:** Authoritative `warehouse_inventory_positions` balances, `warehouse_stock_movements` ledger entries, row-locking invariants, UoM rules, `InventoryStockService`, M1 RBAC/auth (`V13__core_identity_rbac.sql` + planned `V14`–`V17`), and `/api/inventory/**`.
- **Member 3 Retains:** Transfer lifecycle (`TransferService`, `TransferController`), project reservations (`ReservationService`, `ReservationController`, `ReservationExpiry`), allocations & dispatches (`DispatchService`, `DispatchController`), warehouses/bins (`WarehouseService`, `WarehouseController`), BOM/readiness/recommendations/insights (`BomController`, `ReadinessService`, `ProductRecommendations`, `InsightsService`), and existing M3 public REST APIs & DTO contracts.
- **Boundary Rules Preserved:**
  - Preserve `V1`–`V11`, M2's `V12__supplier_management.sql` (`checksum: -742688077`), and M1's `V13__core_identity_rbac.sql` contents untouched; do not create planned `V14`–`V17` migrations without explicit approval, and never rewrite existing Flyway histories.
  - Keep M2 contracts (`DEC-03`) and M1 HTTP adjustment policies (`DEC-01`) deferred until explicitly approved.

---

## 2. Current Architecture & Call Flow

Currently, M3 mutates `warehouse_inventory_positions` and `warehouse_stock_movements` directly inside two adapter repositories while reading them directly across three read/planning repositories:

```mermaid
flowchart TB
    subgraph M3_Controllers["M3 REST & Scheduler Entrypoints"]
        TC["TransferController (@Transactional in Service)"]
        WC["WarehouseController"]
        RC["ReservationController (@Transactional)"]
        DC["DispatchController (@Transactional)"]
        RE["ReservationExpiry (TransactionTemplate)"]
        PC["Bom / Readiness / Recommendations / Insights"]
    end

    subgraph M3_Services["M3 Domain Services"]
        TS["TransferService"]
        WS["WarehouseService"]
        RS["ReservationService"]
        DS["DispatchService"]
        IS["InsightsService"]
    end

    subgraph M3_Adapters["M3 Direct Stock Adapters (To Cut Over)"]
        LTI["LocalTransferInventory (Writes DB directly)"]
        PRI["ProjectReservationInventory (Writes DB directly)"]
        LWI["LocalWarehouseInventory (Reads stock & unit_cost)"]
        PS["ProjectStock (Reads stock availability)"]
    end

    subgraph M1_Core["M1 Shared Inventory Core (Phase 3 Delivered)"]
        ISS["InventoryStockService / InventoryService"]
        IR["InventoryRepository"]
    end

    DB[("MySQL V3 Tables: warehouse_inventory_positions, warehouse_stock_movements")]

    TC --> TS --> LTI --> DB
    WC --> WS --> LWI --> DB
    WC --> LWI
    RC --> RS --> PRI --> DB
    DC --> DS --> RS
    RE --> RS
    PC --> PS --> DB
    PC --> IS --> PRI
    IS --> DB

    ISS --> IR --> DB
```

**Target Phase 4 Cutover State:** `LocalTransferInventory`, `ProjectReservationInventory` (mutation paths), and `LocalWarehouseInventory` (delegating stock/cost projections cleanly) route stock mutations and shared ledger writes through `InventoryStockService` inside the caller's existing JDBC transaction, eliminating all M3 direct `INSERT`/`UPDATE` statements against `warehouse_inventory_positions` and `warehouse_stock_movements`.

---

## 3. Comprehensive Inventory Mutation & Projection Reader Audit

### 3.1 Direct Mutation & Lock Adapter #1 — `LocalTransferInventory` (`TransferInventory`)

Caller: [`TransferService`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/TransferService.java) (methods `create`, `transition`, `receive`, all annotated `@Transactional`).

1. **`checkAvailable(long sourceId, long positionId, BigDecimal quantity)`** (`TransferService.create` & `transition(SUBMIT)`):
   - **Current Behavior & Tx Boundary:** Inside `TransferService`'s `@Transactional`, runs `SELECT stock.physical - stock.unavailable - stock.reserved, variant.inventory_unit ... WHERE stock.warehouse_id = :sourceId AND stock.id = :id FOR UPDATE`.
   - **Existing Invariants & Validation:** Position must belong to `sourceId` (`400 Bad Request`); `"each"` requires zero fractional scale (`400 Bad Request`); `quantity <= available` (`409 Conflict`). Also `TransferService` locks `lockActiveWarehouses(sourceId, destinationId)` beforehand.
   - **Proposed Shared-Service Mapping:** Keep read-and-lock validation inside M1 (`InventoryStockService.validateAvailableForTransfer(long warehouseId, long positionId, BigDecimal quantity)` — new helper method on `InventoryStockService`, `Propagation.REQUIRED`) so M3 retains pre-flight DRAFT/SUBMIT checks without holding direct `warehouse_inventory_positions` SQL.
   - **Caller Tx Preservation:** Required (`Propagation.REQUIRED` preserves `FOR UPDATE` row lock through `create`/`transition`).
   - **Movements & Audit:** None (pre-flight check only; no balance mutation).
   - **Failure / Rollback:** Throws `400` or `409`, rolling back transfer draft insert or `SUBMIT` state change.
   - **Idempotency:** Not required (`DRAFT`/`SUBMIT` state check prevents duplicate `SUBMIT` transitions via `Action.allowedFrom`).
   - **Risks:** `InventoryService` validates all discrete units via `UnitRules.isValidQuantity`, whereas M3 only checked `"each"`; verify M3 test SKUs use valid whole quantities for discrete UoMs (safe: `R__sample_*` uses `"pcs"` / `"each"` with integer quantities).

2. **`reserve(long positionId, BigDecimal quantity)`** (`TransferService.transition(APPROVE)`):
   - **Current Behavior & Tx Boundary:** Inside `TransferService.transition` (`@Transactional`, after `lockActiveWarehouses`), runs `UPDATE warehouse_inventory_positions SET reserved = reserved + :qty, outgoing = outgoing + :qty WHERE id = :id AND physical - unavailable - reserved >= :qty`.
   - **Existing Invariants & Validation:** Transfer must be `PENDING_APPROVAL`; both warehouses must be active; `available >= qty` (`409 Conflict`).
   - **Proposed Shared-Service Mapping:** `InventoryStockService.reserveForTransfer(new TransferReserveCommand(positionId, quantity, scope.actor()))`.
   - **Caller Tx Preservation:** Required so `stock_transfers.status = 'APPROVED'`, `stock_transfer_events`, and `warehouse_inventory_positions.reserved/outgoing` commit/roll back atomically.
   - **Movements & Audit:** No stock movement row (balance hold only); `InventoryService` publishes `INVENTORY` / `TRANSFER_STOCK_RESERVED` audit event.
   - **Failure / Rollback:** Throws `409`, rolling back transfer status update.
   - **Idempotency:** Transition-state guarded (`allowedFrom(PENDING_APPROVAL)`); concurrent approvals serialize on `SELECT id FROM stock_transfers WHERE id = :id FOR UPDATE` + warehouse/position locks.
   - **Risks:** `DEC-09` (maker-checker `approver != creator` currently unenforced in `TransferService`).

3. **`release(long positionId, BigDecimal quantity)`** (`TransferService.transition(CANCEL)` when `status == APPROVED`):
   - **Current Behavior & Tx Boundary:** Inside `TransferService.transition` (`@Transactional`, after `lockWarehouses` — **does NOT require active warehouses**), runs `UPDATE ... SET reserved = reserved - :qty, outgoing = outgoing - :qty WHERE id = :id AND reserved >= :qty AND outgoing >= :quantity`.
   - **Existing Invariants & Validation:** Only allowed when cancelling an `APPROVED` transfer; allows releasing holds even if a warehouse was deactivated after approval.
   - **Proposed Shared-Service Mapping:** `InventoryStockService.reserveForTransfer(new TransferReserveCommand(positionId, quantity.negate(), scope.actor()))` — **requires Phase 4 adjustment in `InventoryService` (`§4.1`)** so negative `delta` does not reject inactive warehouses!
   - **Caller Tx Preservation:** Required.
   - **Movements & Audit:** None in `warehouse_stock_movements`; publishes `TRANSFER_STOCK_RESERVED` audit event with negative `delta`.
   - **Failure / Rollback:** Rolls back transfer cancellation and event insert.
   - **Idempotency:** Guarded by `Action.allowedFrom(APPROVED)` under transfer lock.
   - **Risk Found During Audit:** Current `InventoryService.reserveForTransfer` enforces `active = true` even when `delta < 0`, which would block cancelling an `APPROVED` transfer after warehouse deactivation.

4. **`dispatch(long positionId, long destinationId, long destinationBinId, BigDecimal quantity, String reference, String actor)`** (`TransferService.transition(DISPATCH)`):
   - **Current Behavior & Tx Boundary:** Inside `TransferService.transition` (`@Transactional`, after `lockActiveWarehouses`), deducts source `physical`, `reserved`, `outgoing`; upserts destination bin `(warehouse_id, location_id, variant_id)` copying `source.unit_cost` and adding `incoming`; inserts `TRANSFER_OUT` movement with `-quantity`, `reference = "TR-" + id`, `actor = scope.actor()`.
   - **Existing Invariants & Validation:** `APPROVED` status, both warehouses active, `reserved >= qty`, `outgoing >= qty`, `physical - qty >= unavailable + reserved` (preserving `V3` `CHECK`).
   - **Proposed Shared-Service Mapping:** `InventoryStockService.dispatchTransfer(new TransferDispatchCommand(positionId, destinationId, destinationBinId, quantity, "TR-" + id, scope.actor()))`.
   - **Caller Tx Preservation:** Required across `dispatch`, `stock_transfers.status = 'DISPATCHED'`, `dispatch_reference`, and `stock_transfer_events`.
   - **Movements & Audit:** Produces `TRANSFER_OUT` (`-quantity`, `"TR-" + id`) movement row + `STOCK_TRANSFER_DISPATCHED` audit event.
   - **Failure / Rollback:** Rolls back source deduction, destination `incoming` upsert, movement, and transfer status.
   - **Idempotency:** Guarded by `lockTransfer` + `allowedFrom(APPROVED)`.
   - **Risks:** Destination bin must already exist as `kind = 'BIN'` (already enforced by `TransferService.create`).

5. **`receive(long positionId, long destinationId, long destinationBinId, ReceiptLine line, String reference, String actor)`** (`TransferService.receive`):
   - **Current Behavior & Tx Boundary:** Inside `TransferService.receive` (`@Transactional`, after `lockWarehouses` — **does NOT require active warehouses**!), resolves destination position by `(destinationId, destinationBinId, source.variant_id)`, subtracts `line.total()` from `incoming`, adds `line.received() + line.damaged()` to `physical` and `line.damaged()` to `unavailable`, inserts `TRANSFER_IN` (`+received` if `> 0`) and `TRANSFER_DAMAGED` (`+damaged` if `> 0`) with `reference = "TR-" + id + "/R-" + receiptId`.
   - **Existing Invariants & Validation:** Partial receipts allowed; `"each"` discrete unit checks; destination `incoming >= line.total()`.
   - **Proposed Shared-Service Mapping:** `InventoryStockService.receiveTransfer(new TransferReceiveCommand(item.sourcePositionId(), transfer.destinationId(), transfer.destinationBinId(), line.received(), line.damaged(), line.missing(), "TR-" + id + "/R-" + receiptId, scope.actor()))` — **requires Phase 4 adjustment in `InventoryService` (`§4.1`)** so `receiveTransfer` allows receiving in-transit stock even if source/destination warehouse was deactivated while in transit (`lockWarehouses` parity).
   - **Caller Tx Preservation:** Required across `stock_transfer_receipts`, `stock_transfer_receipt_items`, `stock_transfer_items`, `stock_transfers`, and `receiveTransfer`.
   - **Movements & Audit:** Produces `TRANSFER_IN` and/or `TRANSFER_DAMAGED` movement rows (`quantity_delta > 0`, skipped when `0`) + `STOCK_TRANSFER_RECEIVED` audit event.
   - **Failure / Rollback:** Any failure rolls back receipt tables and stock updates so retrying with the same `Idempotency-Key` succeeds cleanly.
   - **Idempotency:** Already enforced at workflow layer by `TransferService.receive` (`stock_transfer_receipts (transfer_id, request_key)` + SHA-256 `fingerprint`, checked before mutations). Current schema supports M3 receipt idempotency cleanly without `V16+`.
   - **Risks:** `InventoryService.receiveTransfer` currently checks `lockAndValidateActiveWarehouses` instead of permitting inactive warehouses on in-transit receipt.

---

### 3.2 Direct Mutation Adapter #2 — `ProjectReservationInventory`

Callers: [`ReservationService`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/project/ReservationService.java) (invoked under `@Transactional` in [`ReservationController`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/project/ReservationController.java), `@Transactional` in [`DispatchController`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/project/DispatchController.java), and `TransactionTemplate` in [`ReservationExpiry`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/project/ReservationExpiry.java)).

6. **`adjust(long positionId, BigDecimal delta)`** (`ReservationService.create`, `change`, `close` via `release`/`cancelProject`/`expire`):
   - **Current Behavior & Tx Boundary:** Inside `ReservationController`/`ReservationExpiry`/`ProjectController` transaction (after `lockWarehouses(..., mustBeActive)`), runs `UPDATE warehouse_inventory_positions SET reserved = reserved + :delta WHERE id = :position AND reserved + :delta BETWEEN 0 AND physical - unavailable`. Note `ReservationService` passes `mustBeActive = true` for `create` and `change` (`delta > 0`), and `mustBeActive = false` for `change` (`delta < 0`), `release`, `cancelProject`, and `expire`.
   - **Existing Invariants & Validation:** Available balance check on positive delta; non-negative `reserved >= 0` on negative delta; `project` row lock on `expire`; active/unallocated checks in `ReservationService`.
   - **Proposed Shared-Service Mapping:** `InventoryStockService.reserveStock(new ReserveCommand(positionId, delta, actor))` — **requires Phase 4 adjustment in `InventoryService` (`§4.1`)** so negative `delta` (release/cancel/expiry) permits inactive warehouses (`mustBeActive = delta.signum() > 0`). Zero-delta calls continue returning early cleanly.
   - **Caller Tx Preservation:** Required (note `ReservationService` & `DispatchService` rely on controller/scheduler `@Transactional` — keep explicit `@Transactional` or join caller tx).
   - **Movements & Audit:** None in `warehouse_stock_movements`; publishes `STOCK_RESERVED` (`delta > 0`) or `STOCK_RESERVATION_RELEASED` (`delta < 0`) audit event.
   - **Failure / Rollback:** `409 Conflict` rolls back `stock_reservations`, `project_bom.reserved_quantity`, `material_allocations`, `project_reservation_events`, and `project_reservation_requests`.
   - **Idempotency:** `ReservationService` already persists HTTP `Idempotency-Key` in `project_reservation_requests` (`actor`, `signature`, `reservation_id`); background `ReservationExpiry` guards idempotency via row lock + `status == ACTIVE && expires_at <= now`.
   - **Risk Found During Audit:** Blocking `delta < 0` on an inactive warehouse would cause `ReservationExpiry` sweeps to repeatedly fail (`LOG.warn`) and prevent `ProjectController` project cancellation when a depot is deactivated.

7. **`dispatch(long positionId, BigDecimal quantity, String reference, String actor)`** (`ReservationService.consume` -> `DispatchService.dispatch` -> `shipLine`):
   - **Current Behavior & Tx Boundary:** Inside `DispatchController.dispatch` `@Transactional` (after `inventory.lockWarehouses(List.of(site), true)`), deducts `physical -= qty` and `reserved -= qty` (`WHERE reserved >= qty AND physical - unavailable >= qty`), then inserts `'PROJECT_DISPATCH'` negative movement (`-qty`, `reference = "PD-" + dispatchId`, `actor`).
   - **Existing Invariants & Validation:** Site active, allocation open, reservation active & unexpired, whole units for `"each"`, single warehouse per dispatch.
   - **Proposed Shared-Service Mapping:** `InventoryStockService.consumeReservedStock(new ConsumeReservedCommand(reservation.positionId(), quantity, MovementType.PROJECT_DISPATCH, "PD-" + dispatchId, actor))`.
   - **Caller Tx Preservation:** **CRITICAL:** Must join `DispatchController.dispatch`'s outer transaction (`Propagation.REQUIRED`). Tested explicitly by `test_cross_module_api.py::test_second_dispatch_write_failure_rolls_back_and_same_key_retries` (`BEFORE INSERT ON material_dispatch_items` fault trigger rolls back line #1's `consumeReservedStock` physical/reserved/movement + all dispatch rows).
   - **Movements & Audit:** Inserts `'PROJECT_DISPATCH'` negative movement (`V11.demand_forecasts` compatible!) + publishes `STOCK_RESERVED_CONSUMED` audit event.
   - **Failure / Rollback:** Any trigger/SQL/constraint exception in `shipLine #2` or `remember` rolls back `consumeReservedStock` in `shipLine #1` completely.
   - **Idempotency:** Handled upstream by `DispatchService` (`project_material_requests` table storing `(project_id, request_key, actor, operation, fingerprint, result_id)`).
   - **Risks:** Lock ordering & `V14 audit_logs` rollback consistency (see `§5`).

8. **Read/Scope Helpers in `ProjectReservationInventory` (`visibleWarehouseIds`, `positions`, `warehouseFor`, `lockWarehouses`):**
   - Lookups are read-only projections + warehouse lock (`SELECT active FROM warehouses WHERE id IN (:ids) ORDER BY id FOR UPDATE`) used by `ReservationController`, `DispatchController`, `ReservationService`, `DispatchService`, and `InsightsService`.
   - **Plan:** Keep `ProjectReservationInventory` read/lock helpers delegating balance/site queries cleanly (or backed by M1 read projection) without changing `ReservationController`/`DispatchController` HTTP contracts (`List<Position>`, permission checks `warehouse.read` / `warehouse.manage` preserved until M3 security alignment).

---

### 3.3 Projection Readers (`LocalWarehouseInventory`, `ProjectStock`, `InsightsService`)

1. **[`LocalWarehouseInventory`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/LocalWarehouseInventory.java) (`WarehouseInventory`):**
   - Reads `warehouse_inventory_positions` and `warehouse_stock_movements` for `WarehouseController` (`/api/warehouses/overview`, `/{id}/inventory`, `/{id}/inventory/categories`, `/{id}/inventory/export`, `/{id}/movements`).
   - **Coordinated `DEC-10` Finding:** Currently computes `s.physical * s.unit_cost AS inventory_value` unconditionally for all callers with `warehouse.read` or `warehouse.manage` (and renders it in [`Overview.tsx`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/warehouse/Overview.tsx#L19)). Per `DEC-10`, valuation fields must be redacted unless `inventory.cost.read` is held — **deferred to coordinated Batch 4C (`DEC-10`)** alongside `Overview.tsx` & M3 API test updates.
   - **Integration Approach:** Keep `WarehouseModels.StockSummary`, `StockPosition`, `Movement` signatures intact; delegate underlying reads/pagination/cost-redaction flags to shared M1 read helpers in `com.soledify.inventory` (or thin adapter mapping `InventoryPositionView` -> `WarehouseModels.StockPosition` & `StockMovementView` -> `WarehouseModels.Movement`) while keeping CSV streaming (`export`). Note subtle semantics: `LocalWarehouseInventory.summary` currently groups by `(warehouse_id, variant_id)` with `SUM(available) <= SUM(reorder_level)` — preserve exact KPI semantics so `test_warehouse_api.py` passes cleanly!
2. **[`ProjectStock`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/ProjectStock.java):**
   - Read-only cross-warehouse SKU availability (`sites`, `availability`, `pendingTransfers`) used by `BomController`, `ReadinessController`, and `ProductRecommendations`. Notice `ProjectStock.scope` enforces `warehouse.read` or `warehouse.manage` (`WarehouseScope.from`). Preserve exact DTOs and scope rules; optionally delegate `availability` queries to shared M1 read repository if desired, zero mutation risk.
3. **[`InsightsService`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/project/InsightsService.java):**
   - Analytical planning queries joining `warehouse_inventory_positions`, `project_material_coverage`, `demand_forecasts`, and `material_supplier_lead_times`. Keep analytical SQL joins intact (zero writes to inventory tables); use shared warehouse visibility rules cleanly.

---

## 4. Required Enhancements to M1 `InventoryService` & Method Mapping

Before switching M3 adapters onto `InventoryStockService`, **two small M1 service refinements** are required to guarantee zero M3 behavioral regressions and zero lock-order deadlocks:

1. **Relax `active = true` Check on Releases & In-Transit Receipts (M3 Parity):**
   - Add an optional/explicit policy parameter or internal helper in `InventoryService` / command records (or preserve command defaults with `requireActiveWarehouse` flag on `ReserveCommand`/`TransferReserveCommand`/`TransferReceiveCommand`, OR infer safely):
     - `ReserveCommand`: when `delta.signum() < 0` (releasing/cancelling/expiring a reservation), lock warehouse row `FOR UPDATE` (`lockWarehouses(List.of(warehouseId), false)`) without failing if `active == false`. Keep `active = true` strict for `delta.signum() > 0`.
     - `TransferReserveCommand`: when `delta.signum() < 0` (`TransferService.transition(CANCEL)` of `APPROVED`), lock warehouse without requiring `active == true`. Keep `active = true` strict when `delta.signum() > 0` (`APPROVE`).
     - `TransferReceiveCommand`: lock source & destination warehouses `FOR UPDATE` without blocking receipt of already-in-transit goods if a warehouse was deactivated after dispatch (matching `TransferService.receive`).
2. **Fix Lock Ordering Across All `InventoryService` Position-ID Methods (`warehouses -> positions`):**
   - Currently `InventoryService.reserveStock`, `consumeReservedStock`, `reserveForTransfer`, `dispatchTransfer`, and `receiveTransfer` acquire `lockPositionById` (`warehouse_inventory_positions FOR UPDATE`) *before* `lockWarehouses` (`warehouses FOR UPDATE`), whereas `receiveStock`, `issueStock`, and all M3 services lock `warehouses` *first*.
   - **Required Change:** Query non-locking `(id, warehouse_id)` from `warehouse_inventory_positions` first, call `lockWarehouses(...)` (`ORDER BY id FOR UPDATE`), and *then* lock the `warehouse_inventory_positions` row(s) `FOR UPDATE`. This makes table lock acquisition strictly `warehouses (ORDER BY id) -> warehouse_inventory_positions` everywhere in the application, eliminating cross-endpoint deadlock risks (`SQLState 40001 / error 1213`).
3. **Add `validateAvailableForTransfer` Method on `InventoryStockService`:**
   - Signature: `void validateAvailableForTransfer(long sourceWarehouseId, long positionId, BigDecimal quantity)` (locks `warehouses` -> `warehouse_inventory_positions ... FOR UPDATE`, checks `position.warehouseId() == sourceWarehouseId`, `UnitRules`, and `available >= quantity` with M3-compatible HTTP error codes `400`/`409`).

### Exact Adapter -> Shared Service Mapping Table

| M3 Adapter Call | M3 Workflow Trigger | Exact `InventoryStockService` Call |
| --- | --- | --- |
| `TransferInventory.checkAvailable(src, pos, qty)` | `TransferService.create` (DRAFT), `transition(SUBMIT)` | `stockService.validateAvailableForTransfer(src, pos, qty)` |
| `TransferInventory.reserve(pos, qty)` | `TransferService.transition(APPROVE)` | `stockService.reserveForTransfer(new TransferReserveCommand(pos, qty, actor))` |
| `TransferInventory.release(pos, qty)` | `TransferService.transition(CANCEL)` (`APPROVED`) | `stockService.reserveForTransfer(new TransferReserveCommand(pos, qty.negate(), actor))` |
| `TransferInventory.dispatch(pos, dst, bin, qty, ref, actor)` | `TransferService.transition(DISPATCH)` | `stockService.dispatchTransfer(new TransferDispatchCommand(pos, dst, bin, qty, ref, actor))` |
| `TransferInventory.receive(pos, dst, bin, line, ref, actor)` | `TransferService.receive(...)` | `stockService.receiveTransfer(new TransferReceiveCommand(pos, dst, bin, line.received(), line.damaged(), line.missing(), ref, actor))` |
| `ProjectReservationInventory.adjust(pos, delta)` | `ReservationService.create`, `change`, `close` | `stockService.reserveStock(new ReserveCommand(pos, delta, actor))` |
| `ProjectReservationInventory.dispatch(pos, qty, ref, actor)` | `ReservationService.consume(...)` <- `DispatchService.dispatch` | `stockService.consumeReservedStock(new ConsumeReservedCommand(pos, qty, MovementType.PROJECT_DISPATCH, ref, actor))` |

---

## 5. Transaction, Rollback & Audit Consistency Strategy

1. **Single Local Resource Transaction (`Propagation.REQUIRED`):**
   - Both M3 services (`TransferService` `@Transactional`, `ReservationController`/`DispatchController` `@Transactional`, `ReservationExpiry` `TransactionTemplate`) and M1's `InventoryService` (`@Transactional`, default `Propagation.REQUIRED`) run on the same `DataSourceTransactionManager`.
   - Recommend explicitly adding `@Transactional` to `ReservationService` and `DispatchService` public/package mutation entrypoints too (`REQUIRED`) so programmatic callers never run without an active transaction.
2. **Fault-Injection & Partial-Write Rollback Preservation:**
   - During `DispatchService.dispatch`, `shipLine` #1 commits in-memory JDBC work via `consumeReservedStock`, and `shipLine` #2 throws when the MySQL `BEFORE INSERT ON material_dispatch_items` trigger fires (`test_cross_module_api.py`).
   - Because `InventoryService.consumeReservedStock` joins the controller/service transaction (no `REQUIRES_NEW` anywhere), Spring rolls back the entire transaction cleanly: `material_dispatches`, `material_dispatch_items`, `material_allocations`, `stock_reservations`, `project_bom`, `warehouse_inventory_positions`, `warehouse_stock_movements`, and `project_material_requests` remain untouched. Retrying with the same `Idempotency-Key` succeeds without double-decrement.
3. **Audit Event Rollback Safety (`AuditEventPublisher`):**
   - Currently `SpringSecurityAuditPublisher` logs structured events immediately (planned `V15` `audit_logs` is not yet created). Once `GATE-03` (`audit_logs`) lands, persisting `audit_logs` on the same JDBC transaction guarantees rolled-back stock mutations never leave orphan `audit_logs` rows; for SLF4J log emission or future async sinks, ensure log emission either participates in rollback-aware handling or documents pre-`V15` immediate log behavior.

---

## 6. Permission, Scope & Coordinated M3 Security Alignment

Phase 4 contains **two distinct categories of work** so pure inventory integration is never blocked unnecessarily on policy debates, while coordinated M3 security fixes are tracked explicitly:

1. **Category A — Pure Adapter Cutover (Zero API/Permission Behavior Change — Completed in Batches 4A–4B):**
   - Swapping `LocalTransferInventory`, `ProjectReservationInventory`, and `LocalWarehouseInventory` internals onto `InventoryStockService` / shared M1 read helpers preserves all existing M3 authorities (`warehouse.read`, `warehouse.manage`, `transfer.*`, `project.*`, `reservation.*`, `dispatch.manage`), `WarehouseScope`, `ProjectController.Access`, and all M3 REST JSON payloads.
2. **Category B — Coordinated M3 Security & Migration Changes (`DEC-10`, `DEC-09`, `DEC-06`, `DEC-07` Code/Policy Completed in Batches 4C–4D; Migration Seeding Pending Batch 4E `V14`):**
   - **`DEC-10` (`inventoryValue` Redaction in M3 Warehouse Module — Implemented Batch 4C):** Gated `StockSummary.inventoryValue`, `StockPosition.inventoryValue`, and CSV export valuation in `LocalWarehouseInventory` / `WarehouseController` / `InventoryCsv` on `inventory.cost.read`, updated `Overview.tsx` to display restricted notices cleanly, and updated M3 tests (`test_warehouse_api.py`, `warehouses.spec.ts`).
   - **`DEC-09` (Transfer Maker-Checker Enforcement — Approved & Implemented Batch 4D):** Implemented creator-only `actor != createdBy` enforcement (`403 Forbidden`, applies universally incl. `SUPER_ADMIN` and `warehouse.all`) on `APPROVE` and `REJECT` inside `TransferService.transition` (`FOR UPDATE`), suppressed `APPROVE`/`REJECT` in `Detail.actions` (retaining `CANCEL`), and updated dual-actor tests (`test_transfer_api.py`, `test_reservation_api.py`, `test_cross_module_api.py`, `transfers.spec.ts`). Creator-vs-submitter nuance remains a documented follow-up policy question (§9 #3).
   - **`DEC-06` (`warehouse.create` / `project.create` Decoupling — Approved & Implemented Batch 4D + Form Alignment):** Split warehouse/project creation rights from `warehouse.all` / `project.all` in `WarehouseSecurity`, `WarehouseScope`, `WorkspaceAccess`, `WarehouseService`, and `ProjectController`, with transactional `user_warehouse_scopes` + `/api/auth/refresh` (`WarehouseForm.tsx`), creator `manager_subject` defaulting (`ProjectController.create`), and optional manager fields on create in `Projects.tsx` (preserving required edit behavior), plus updated tests (`WarehouseRulesTest`, `test_warehouse_api.py`, `test_project_api.py`).
   - **`DEC-07` (`dispatch.manage`, `transfer.create`, `transfer.approve`, `recommendations.approve` — Policy Approved Batch 4D):** Approved `transfer.create`, `transfer.approve`, and `dispatch.manage` -> `WAREHOUSE_MANAGER`, and `recommendations.approve` -> `PROJECT_MANAGER` (pending `V14` DB seed).
   - **Coordinated Migration Sequence (`GATE-01`, `GATE-03`, `GATE-06`, `GATE-07`, `GATE-08`):** `V12` = M2 `V12__supplier_management.sql` (`checksum: -742688077`); `V13` = M1 `V13__core_identity_rbac.sql` (the **only** new versioned migration currently present on `feature/core-inventory`); planned/uncreated: `V14` (permission definitions & approved `role_permissions`), `V15` (`audit_logs`), `V16` (catalogue lifecycle), `V17` (inventory ledger). Combined M2 `V12` + M1 `V13` fresh/upgrade verification has **not** run yet on this branch (`V12` supplier migration and `V14`–`V17` are not integrated or tested here).

---

## 7. Ordered Implementation Batches & Acceptance Criteria

Execute strictly in order cleanly across isolated `soledify_auth_test` / disposable MySQL `dev` stacks before touching `soledify`:

- **Batch 4A — M1 Service Prep (`com.soledify.inventory`) — COMPLETED:**
  - Updated [`InventoryRepository.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/inventory/InventoryRepository.java) (`findPositionKey` non-locking lookup), [`InventoryStockService.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/inventory/InventoryStockService.java) (`validateAvailableForTransfer`), and [`InventoryService.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/inventory/InventoryService.java) so every position-ID method locks `warehouses (ORDER BY id FOR UPDATE)` **before** `warehouse_inventory_positions FOR UPDATE`.
  - Added narrowly scoped inactive-warehouse compensating exceptions ONLY for negative `reserveStock` deltas (release/cancel/expiry), negative `reserveForTransfer` deltas (cancel of `APPROVED` transfer), and `receiveTransfer` (receiving already-dispatched in-transit stock); active-warehouse enforcement remains strict on all positive reservations, `consumeReservedStock`, transfer `APPROVE`/`DISPATCH`, `receiveStock`, `issueStock`, `adjustStock`, and `validateAvailableForTransfer`.
  - **Verified:** [`InventoryServiceTest.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/test/java/com/soledify/inventory/InventoryServiceTest.java) (`7/7`), [`InventoryMySqlIntegrationTest.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/test/java/com/soledify/inventory/InventoryMySqlIntegrationTest.java) (`3/3`).

- **Batch 4B — M3 Mutation Adapter Cutover (`LocalTransferInventory` & `ProjectReservationInventory`) — COMPLETED:**
  - Removed all direct `INSERT`/`UPDATE` SQL against `warehouse_inventory_positions` and `warehouse_stock_movements` from [`LocalTransferInventory.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/LocalTransferInventory.java) (`JdbcClient` removed) and [`ProjectReservationInventory.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/ProjectReservationInventory.java).
  - Updated [`TransferInventory.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/TransferInventory.java), [`TransferService.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/TransferService.java), and [`ReservationService.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/project/ReservationService.java) so every stock/reservation mutation delegates to `InventoryStockService` (`Propagation.REQUIRED`) with explicit authenticated `actor` forwarding (`"system"` for `ReservationExpiry.sweep()`).
  - Kept `LocalWarehouseInventory`, `ProjectStock`, and `InsightsService` read projections unchanged pending Batch 4C / `DEC-10`.
  - **Verified:** Offline JUnit (`38/38` unit tests passed across M1 & M3 suites, `6` conditional `SOLEDIFY_MYSQL_IT` tests run separately), real MySQL 8.4 `Phase4M3MySqlIntegrationTest` (`3/3`) & `InventoryMySqlIntegrationTest` (`3/3`) against `soledify_auth_test:3307`, plus all `10` M3 Python API suites (`test_warehouse_api` `6/6`, `test_transfer_api` `4/4`, `test_project_api` `1/1`, `test_bom_api` `2/2`, `test_reservation_api` `4/4`, `test_dispatch_api` `4/4`, `test_readiness_api` `2/2`, `test_recommendation_api` `2/2`, `test_insights_api` `3/3`, `test_cross_module_api` `1 passed` + `1` skipped for Unix socket `SOLEDIFY_TEST_DB_SOCKET` whose fault-rollback/retry path is covered in `Phase4M3MySqlIntegrationTest`) and `3` M1 API suites (`test_inventory_api` `2/2`, `test_catalog_api` `2/2`, `test_auth_rbac_api` `3/3`) against isolated `soledify_auth_upgrade_test:3307`.
  - **Idempotency Limitation Confirmed:** M3 HTTP idempotency (`stock_transfer_receipts`, `project_reservation_requests`, `project_material_requests`) continues to govern transfer receipts and project reservation/allocation/dispatch retries; `warehouse_stock_movements` (`V3`) has no `request_key` column, and `InventoryStockService` itself does not persist standalone idempotency records (`GATE-08` remains deferred).

- **Batch 4C — M3 Cost Redaction (`DEC-10` Approved) — COMPLETED:**
  - **Policy & Scope:** Callers lacking `inventory.cost.read` (including `warehouse.read` and `warehouse.manage` holders) cannot receive `unitCost`, `inventoryValue`, or `totalInventoryValue` across warehouse APIs or exports, while retaining all quantities, availability, warehouse metadata, and movements.
  - **Backend Enforcement:** [`WarehouseScope.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/WarehouseScope.java) (`canViewCost`), [`WarehouseModels.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/WarehouseModels.java) (`@JsonInclude(JsonInclude.Include.NON_NULL)` omitting `inventoryValue` from unauthorized `StockPosition` and `StockSummary` JSON), [`LocalWarehouseInventory.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/LocalWarehouseInventory.java) (SQL skips `unit_cost` valuation and returns `null` when redacted), [`WarehouseController.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/WarehouseController.java), and [`InventoryCsv.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/InventoryCsv.java) (omits the CSV `Inventory value` column unless `inventory.cost.read` is held).
  - **Frontend Update:** [`frontend/src/warehouse/api.ts`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/warehouse/api.ts) and [`frontend/src/warehouse/Overview.tsx`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/warehouse/Overview.tsx) render `'Restricted'` (`'Requires inventory.cost.read'`) when `inventoryValue` is redacted. No role was automatically granted `inventory.cost.read`; `DEC-02` role assignment remains separate and deferred.
  - **Note on Remaining Projection Readers:** `LocalWarehouseInventory` continues to serve M3 `WarehouseInventory` DTOs (`StockPosition`, `StockSummary`, `Movement`) cleanly with server-side cost redaction applied; `ProjectStock` and `InsightsService` do not expose inventory valuation fields.
  - **Final Cost-Exposure Audit Verified (Zero Additional Exposure Found):** Inspected `InsightsController` (`/api/forecasts`, `/api/insights`), `InsightsService`, `WarehouseController`, `LocalWarehouseInventory`, `InventoryCsv`, `TransferController` (`/api/transfers/*/document`), `BomController` (`/bom/export`), `ProjectStock`, and `ProductRecommendations` (`product_technical_profiles.unit_price` engineering reference prices, separate from `warehouse_inventory_positions.unit_cost` inventory valuation). Confirmed no aggregate, nested DTO, or CSV/text export bypasses `inventory.cost.read` redaction while permitted scope & valuation visibility remain intact; no extra code changes required.
  - **Verified:** Offline JUnit (`42/42` unit tests including `WarehouseCostRedactionTest` `3/3` and `WarehouseRulesTest` `6/6`, `6` conditional MySQL ITs run separately), real-MySQL `InventoryMySqlIntegrationTest` (`3/3`) & `Phase4M3MySqlIntegrationTest` (`3/3`) on `soledify_auth_test:3307`, all `13` M3+M1 Python API suites on `soledify_auth_upgrade_test:3307` (`test_warehouse_api.py` `6/6`), `npm run typecheck`/`lint`/`build` (exit `0`), and Playwright (`warehouses.spec.ts` `3/3`, `transfers.spec.ts` `1/1`, `reservations.spec.ts` `1/1`, `dispatches.spec.ts` `1/1` = `6 passed`).

- **Batch 4D — Coordinated M3 Security Alignment (`DEC-09`, `DEC-06`, `DEC-07`) — COMPLETED:**
  - **Maker-Checker (`DEC-09`):** Implemented universal `actor != createdBy` (`403` `ProblemDetail`) in [`TransferService.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/TransferService.java) for both `APPROVE` and `REJECT` under `lockTransfer` (`FOR UPDATE`), suppressed `APPROVE`/`REJECT` in `Detail.actions` for the creator while preserving `CANCEL`, documented the `SUBMIT` actor vs `created_by` distinction, and updated dual-actor tests (`TransferMakerCheckerTest`, `Phase4M3MySqlIntegrationTest`, `test_transfer_api.py`, `test_reservation_api.py`, `test_cross_module_api.py`, `transfers.spec.ts`).
  - **Creation/Scope Separation (`DEC-06`):** Enforced `warehouse.create` & `project.create` (not `*.all`) across [`WarehouseSecurity.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/WarehouseSecurity.java), [`WarehouseScope.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/WarehouseScope.java), [`WarehouseService.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/WarehouseService.java) (in-transaction `user_warehouse_scopes` insert for creator + local `/api/auth/refresh` & frontend refresh via [`WarehouseForm.tsx`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/warehouse/WarehouseForm.tsx)), [`WorkspaceAccess.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/warehouse/WorkspaceAccess.java), [`ProjectController.java`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/backend/src/main/java/com/soledify/project/ProjectController.java) (default `manager_subject = creator` when omitted; `403` if assigning another manager without `project.all`), and [`Projects.tsx`](file:///c:/Users/Admin/SOLEDIFY%20EDI%20PROJECT/Soledify-Inventory-Management-System/frontend/src/projects/Projects.tsx) (manager fields optional when creating, preserved required when editing).
  - **Policy Readiness & Pending Seeding (`DEC-07`):** Approved policy ownership (`transfer.create`, `transfer.approve`, `dispatch.manage` -> `WAREHOUSE_MANAGER`; `recommendations.approve` -> `PROJECT_MANAGER`) and initial `SUPER_ADMIN`-only policies recorded; `V13__core_identity_rbac.sql` keeps `role_permissions` at `0` rows until Batch 4E (`V14` planned).
  - **Verified (Pre-Renumbering Historical Isolated DB + Combined-Order Note):** Offline JUnit `52` tests (`44/44` unit tests passed including `TransferMakerCheckerTest` `1/1` & `WarehouseRulesTest` `7/7`, `8` conditional MySQL ITs skipped offline); real-MySQL `8/8` (`InventoryMySqlIntegrationTest` `3/3`, `Phase4M3MySqlIntegrationTest` `5/5` on historical pre-coordination `soledify_auth_test:3307`); all `13` Python API suites (`37` passed, `1` skipped `test_second_dispatch_write_failure_rolls_back_and_same_key_retries` on Windows without `SOLEDIFY_TEST_DB_SOCKET`); frontend `typecheck`/`lint`/`build` (exit `0`); and Playwright (`17` passed across all 13 specs on historical `soledify_auth_upgrade_test:3307`, `2` credential tests in `auth.spec.ts` skipped). *Existing isolated DB runs holding old M1 `V12` history are not proof of the coordinated `V12 (M2) -> V13 (M1)` sequence; combined fresh-install & upgrade tests run after migration integration.*

- **Batch 4E — Phase 4 Migration Cutover & Full Integrated Regression:**
  - Integrate M2 `V12__supplier_management.sql` (`checksum: -742688077`) + M1 `V13__core_identity_rbac.sql`, then create & verify planned forward migrations (`V14` Track A RBAC + M2 exact supplier permission definitions keeping role grants separate, `V15` audit logs, `V16` catalogue lifecycle, `V17` inventory ledger) on combined fresh-install & upgrade (`check_upgrade.py`) databases without rewriting prior Flyway histories.
  - **Acceptance:** Full `scripts/test_local_stack.sh` passes with zero regressions across all M1, M2, and M3 suites.

---

## 8. Required Test & Regression Coverage Matrix

| Layer | Suites Verified in Phase 4 | Purpose |
| --- | --- | --- |
| **M1 & M3 Unit** | `AuthAndRbacTest`, `CatalogTest`, `InventoryServiceTest`, `BomCsvTest`, `CompatibilityRulesTest`, `ForecastRulesTest`, `ReadinessMathTest`, `WarehouseRulesTest`, `WarehouseSecurityMultiIssuerTest` | Unit rules, UoM scale, lock-order & inactive-warehouse delta checks, RBAC/scope rules (`DEC-06` updated) |
| **Real MySQL 8.4 IT** | `InventoryMySqlIntegrationTest` | Concurrent issue/reserve contention, lock-order deadlock safety, rollback atomicity |
| **M1 Python API** | `test_auth_rbac_api.py`, `test_catalog_api.py`, `test_inventory_api.py` | Auth/RBAC, Catalogue, Inventory read/scope/cost redaction |
| **M3 Python API (`R__sample_*`)** | `test_warehouse_api.py`, `test_transfer_api.py`, `test_project_api.py`, `test_bom_api.py`, `test_reservation_api.py`, `test_dispatch_api.py`, `test_readiness_api.py`, `test_recommendation_api.py`, `test_insights_api.py`, `test_cross_module_api.py` | Full warehouse/transfer/project/dispatch flows, trigger rollback & `Idempotency-Key` retry, maker-checker `403` (`DEC-09`), cost redaction (`DEC-10`) |
| **DB Upgrade Check** | `scripts/check_upgrade.py` | Upgrade migration parity from earlier baseline (`V8` -> latest) |
| **Playwright E2E** | All `10` M3 specs + `auth.spec.ts`, `catalog.spec.ts`, `inventory.spec.ts` | End-to-end UI workflows, dual-actor transfers, restricted valuation display, mobile layouts |
| **Full Stack Script** | `scripts/test_local_stack.sh` | Automated clean-stack verification of package, migrations, all API suites, and Playwright |

---

## 9. Risks, Open Decisions & Follow-Ups Before Batch 4E

1. **Agreed Migration Slot Sequencing (`V12`–`V17`, `GATE-01`, `GATE-03`, `GATE-07`, `GATE-08`):** `V12` = M2 `V12__supplier_management.sql` (`checksum: -742688077`, `SHA-256: 6EFDFB2D43003156FD56F4E309D8914C1A375588E3A88EFF7E1987EBB0BC4B09`); `V13` = M1 `V13__core_identity_rbac.sql` (`SHA-256: 7D297B8A90A5EEB558186DC9B75456F48291C2BCA6899961A9A9D7BC2AA46D97`, FK deps on `V2.warehouses` & `V5.projects`, **only `V13` exists on this branch today**); planned/uncreated: `V14` (Track A RBAC + M2 exact supplier permission definitions, keeping role grants separate), `V15` (`audit_logs`), `V16` (catalogue lifecycle), `V17` (inventory ledger). M2 `V12` and `V14`–`V17` have **not** been integrated or tested on `feature/core-inventory`; combined fresh & upgrade verification runs after integration in Batch 4E.
2. **`DEC-10` Closed (Approved & Implemented in Batch 4C):** Server-side `inventory.cost.read` enforcement is complete across M1 (`/api/inventory/**`, `/api/catalog/**`) and M3 (`/api/warehouses/overview`, `/api/warehouses/{id}/inventory`, `/api/warehouses/{id}/inventory/export`, `Overview.tsx`). Initial `DEC-02` policy keeps `inventory.cost.read` `SUPER_ADMIN` only initially; non-admin `DEC-02` eligibility and `V14` role-grant seeding remain open/pending Batch 4E.
3. **`DEC-09` Closed (Approved & Implemented in Batch 4D — Creator-vs-Submitter Nuance Deferred):** Universal creator-only maker-checker (`actor != createdBy` -> `403`, `CANCEL` retained, no `SUPER_ADMIN`/`warehouse.all` bypass) is implemented on both `APPROVE` and `REJECT` in `TransferService`. **Follow-up policy question (deferred):** another `transfer.create` user can currently submit User A's draft without being blocked by creator-only checks from approving/rejecting it; blocking distinct submitters remains an optional future policy enhancement if team rules later require dual control on submitters too.
4. **`DEC-06` & `DEC-07` Closed in Policy/Code (`V14` DB Seeding Pending Batch 4E):** `warehouse.create` & `project.create` separation (`user_warehouse_scopes` + `/api/auth/refresh`, `manager_subject = creator`, `Projects.tsx` optional manager inputs on create) and `DEC-07` role ownership (`transfer.create`/`transfer.approve`/`dispatch.manage` -> `WAREHOUSE_MANAGER`; `recommendations.approve` -> `PROJECT_MANAGER`) are approved and recorded; `V14` DB seeding and remaining open decisions (`DEC-01`, `DEC-02` non-admin, `DEC-03`, `DEC-05`, `DEC-08`, `DEC-11`, `DEC-12`) stay tracked for Batch 4E / Phase 5+.
5. **Pre-Implementation Cross-Module Reservation Expiry Actor Note *(Implemented cleanly in Batch 4B)*:** `ReservationExpiry.sweep()` invokes `ReservationService.expire(..., "system")` -> `InventoryStockService.reserveStock` (`actor = "system"`), while HTTP endpoints forward authenticated `auth.getName()`.

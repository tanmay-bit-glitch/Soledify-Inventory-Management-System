# Phase 5 · Project stock reservations

Open **Stock reservations** from a project's overview or a BOM item. Choose a material and a warehouse bin, then enter a quantity up to the smaller of the unreserved requirement and the available stock at that bin. Repeat for other bins or warehouses to cover more of the requirement. One active reservation is allowed per BOM item and bin. Open it to change its quantity or expiry. The reservations list shows the original owner and the history identifies each actor.

Warehouse availability is eligible physical stock minus reservations. Eligible physical stock excludes the warehouse position's unavailable quantity. Project shortages are required quantity minus reserved and dispatched quantities. Creating a reservation does not move physical stock. Release, expiry and project cancellation return reserved stock to availability and restore the unreserved BOM requirement. Warehouses with active project reservations must have them released before deactivation.

## API and access

The paths below start with /api/projects/{projectId}/reservations. Project scope and warehouse scope both apply. Creating and editing require reservation.create. Releasing requires reservation.release. Project cancellation uses the existing project management permission and releases all its reservations in the same transaction.

| Method and path | Purpose |
| --- | --- |
| GET / | List visible reservations, optionally filtered by status or BOM item |
| GET /options | Read reservation capabilities and the default expiry |
| GET /positions?bomItemId={id} | Search accessible bins with available stock for the BOM SKU |
| POST / | Create a reservation |
| GET /{id} | Read a reservation |
| PUT /{id} | Change quantity or expiry using the last-read version |
| POST /{id}/release | Release using the last-read version |
| GET /{id}/history | Page through changes to quantity, expiry and status |

Write requests require a UUID in the Idempotency-Key header. Reusing a key for the same operation returns the existing reservation without changing stock again. The same key with different input returns a conflict. For a matching retry, the response reflects the reservation's current state.

## Configuration and integration

RESERVATION_DEFAULT_EXPIRY is an ISO-8601 duration and defaults to PT24H. RESERVATION_EXPIRY_CHECK_MS defaults to 5000 ms. The expiry worker releases up to 100 due reservations per sweep. A due reservation remains held until its release transaction completes. Increasing or renewing an already expired reservation is rejected.

ProjectReservationInventory reads and updates the same local stock projection used by transfers. Project writes lock the project and affected warehouse rows before a conditional stock update. The stock balance, BOM balance, reservation, audit event and idempotency record commit together. Member 1's shared inventory implementation will need to preserve that atomicity.

Flyway V7 adds stock_reservations, project_reservation_events and project_reservation_requests. Closed reservations retain their original BOM line ID for history, including when the BOM line is later removed.

```mermaid
erDiagram
    projects ||--o{ stock_reservations : holds
    warehouse_inventory_positions ||--o{ stock_reservations : supplies
    stock_reservations ||--o{ project_reservation_events : records
    stock_reservations ||--o{ project_reservation_requests : deduplicates
```

[Phase 6](dispatch-phase-6.md) adds allocation and dispatch, which consumes the corresponding reservation.

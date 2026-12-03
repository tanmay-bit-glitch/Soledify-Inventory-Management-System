# Phase 6 · Project allocation and dispatch

Open **Material allocations** from a project or its reservations. Allocate some or all of a reservation to prepare stock for shipment. One allocation can be open per reservation. An allocation earmarks the stock already held by that reservation. Cancelling an allocation removes its unshipped commitment and leaves the reservation available for another allocation.

Select open allocations from one warehouse and choose **Dispatch selected**. Enter a shipment reference and the quantities actually shipped. Each successful shipment records the destination from the project, the source warehouse and bins, the SKUs, the quantities, the actor, and the dispatch time. Partial shipments leave the rest of the allocation open. The project overview counts pending allocations within the viewer's project and warehouse scopes.

Each shipment reduces physical and reserved stock by the same amount. It moves the quantity from reserved to dispatched on the BOM, records a warehouse movement and a reservation event, and closes a fully consumed reservation. These writes commit together. An expired, released, or cancelled reservation closes its unshipped allocation while preserving any dispatch already recorded.

## API

All paths start with /api/projects/{projectId}. Project and warehouse scopes apply to reads. Changes require dispatch.manage and a UUID Idempotency-Key. A repeated request with the same key and payload returns the existing record.

| Method and path | Purpose |
| --- | --- |
| GET /allocations | List allocations with optional status filter and pagination |
| GET /allocations/options | Read dispatch permissions and whether the project is open |
| POST /allocations | Allocate a quantity from a reservation at its last-read version |
| POST /allocations/{id}/cancel | Cancel the remaining quantity on an allocation |
| GET /dispatches | List dispatch summaries |
| GET /dispatches/{id} | Read dispatch details and shipped items |
| POST /dispatches | Record a single-warehouse shipment of up to 50 allocation lines |

Flyway V8 adds material_allocations, material_dispatches, material_dispatch_items, and project_material_requests. Local stock remains on the warehouse projection from earlier phases. A future shared inventory adapter must make the physical and reserved stock adjustment atomic with dispatch recording.

```mermaid
erDiagram
  stock_reservations ||--o{ material_allocations : allocates
  projects ||--o{ material_dispatches : receives
  material_dispatches ||--|{ material_dispatch_items : includes
  material_allocations ||--o{ material_dispatch_items : fulfills
```

Phase 7 adds project material readiness reporting.

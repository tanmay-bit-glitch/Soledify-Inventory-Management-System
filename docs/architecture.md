# Member 3 architecture

The React workspace calls Spring REST endpoints under `/api`. Controllers authorize JWT permissions and record scope before business operations. JDBC services persist stock, project records and operation history in MySQL. Flyway maintains the schema. Development migrations seed visibly fictional data.

## Warehouse and transfer data

```mermaid
erDiagram
    categories ||--o{ products : groups
    products ||--o{ product_variants : defines
    product_variants ||--o| inventory : legacy_balance
    warehouses ||--o{ warehouse_locations : contains
    warehouse_locations |o--o{ warehouse_locations : parent_of
    warehouses ||--o{ warehouse_activity : logs
    warehouse_locations ||--o{ warehouse_inventory_positions : holds
    product_variants ||--o{ warehouse_inventory_positions : identifies
    warehouse_inventory_positions ||--o{ warehouse_stock_movements : records
    warehouses ||--o{ stock_transfers : sends
    warehouse_locations ||--o{ stock_transfers : receiving_bin_for
    stock_transfers ||--o{ stock_transfer_items : contains
    warehouse_inventory_positions ||--o{ stock_transfer_items : supplies
    stock_transfers ||--o{ stock_transfer_events : records
    stock_transfers ||--o{ stock_transfer_receipts : receives
    stock_transfer_receipts ||--o{ stock_transfer_receipt_items : contains
    stock_transfer_items ||--o{ stock_transfer_receipt_items : accounted_for_by
```

A warehouse location may have a parent zone or rack. Composite warehouse and location IDs restrict parent, inventory and transfer destination relationships to the same warehouse. One inventory position represents a variant in a warehouse bin. Availability is physical stock less unavailable and reserved stock. Incoming and outgoing quantities are tracked separately.

## Project material data

```mermaid
erDiagram
    direction LR
    projects ||--o{ project_activity : logs
    projects ||--o{ project_bom : requires
    projects ||--o{ project_bom_revisions : records
    warehouses |o--o{ project_bom : preferred_source_for
    product_variants ||--o{ project_bom : specifies
    product_variants ||--o| bom_material_profiles : describes
    projects ||--o{ stock_reservations : holds
    warehouses ||--o{ stock_reservations : supplies
    warehouse_inventory_positions ||--o{ stock_reservations : reserves
    stock_reservations ||--o{ project_reservation_events : records
    projects ||--o{ project_reservation_requests : scopes
    stock_reservations ||--o{ project_reservation_requests : replays
    projects ||--o{ material_allocations : prepares
    stock_reservations ||--o{ material_allocations : backs
    projects ||--o{ project_material_requests : scopes
    projects ||--o{ material_dispatches : receives
    warehouses ||--o{ material_dispatches : ships
    material_dispatches ||--o{ material_dispatch_items : contains
    material_allocations ||--o{ material_dispatch_items : fulfills
    product_variants ||--o| product_technical_profiles : specifies
    projects ||--o{ product_recommendation_reviews : records
    product_variants ||--o{ product_recommendation_reviews : source_sku_for
    product_variants ||--o{ product_recommendation_reviews : candidate_sku_for
    warehouses ||--o{ material_supplier_lead_times : plans
    product_variants ||--o{ material_supplier_lead_times : plans_for
```

The relationship lines show foreign keys. Reservations and recommendation reviews carry the BOM line ID. Revisions store before and after snapshots. These records keep their history after an authorized BOM removal. Projects store customer references and manager subjects for the customer and identity integrations. The coverage and demand queries use SQL views.

## Stock transfer workflow

```mermaid
flowchart LR
    draft[Draft] --> pending[Pending approval]
    pending --> approved[Approved]
    pending --> rejected[Rejected]
    approved --> dispatched[Dispatched]
    dispatched --> transit[In transit]
    transit -->|Partial receipt| transit
    transit -->|All units accounted for| received[Received]
    received --> completed[Completed]
    draft --> cancelled[Cancelled]
    pending --> cancelled
    approved --> cancelled
```

Approval reserves source stock. Dispatch deducts it and records expected inbound stock at the receiving bin. Receipt moves good stock into availability, records damaged stock as unavailable, and accounts for missing units without adding physical stock. Cancellation of an approved transfer releases the source hold. Stock changes, receipt records and movement or audit history commit together. See the [transfer integration details](warehouse-phase-2.md#persistence-and-integration).

## Project material workflow

```mermaid
flowchart TD
    project[Project and due dates] --> bom[BOM requirements]
    bom --> availability[Check visible warehouse stock]
    availability -->|Stock available| reserve[Reserve from a warehouse bin]
    availability -->|Stock at another warehouse| transfer[Request transfer to preferred warehouse]
    transfer -->|Good stock received| availability
    availability -->|Shortage| supply[Review supply options or export shortages]
    supply --> matching[Compare technically compatible SKUs]
    matching --> review[Engineering decision]
    review -->|Approved candidate| edit[Authorized BOM edit when appropriate]
    edit --> bom
    reserve --> allocation[Allocate reserved units]
    reserve -->|Release or expiry| availability
    allocation -->|Cancel remaining allocation| reserve
    allocation --> dispatch[Dispatch all or part of an allocation]
    bom --> readiness[Readiness and shortages]
    reserve --> readiness
    dispatch --> readiness
    readiness --> insights[Project risk and restock suggestions]
    dispatch --> ledger[Warehouse movement history]
    ledger --> insights
```

Reservation holds warehouse availability, allocation assigns units within that hold, and dispatch consumes the reservation and physical stock. Dispatch writes the shipment, movement ledger and reservation event and updates the allocation and BOM quantities in one transaction. At report time, outstanding quantity is required less dispatched. Readiness coverage then subtracts unexpired active reservations to calculate shortage. Warehouse forecasts use eligible outbound movement history and scoped project requirements. See the [handoff for integration owners and acceptance checks](member-3-handoff.md#shared-service-handoff).

## Migration map

| Flyway version | Schema changes |
| --- | --- |
| V1 | Catalog categories, products, variants and the initial inventory table |
| V2–V3 | Warehouses, location hierarchy, warehouse activity, inventory positions and stock movement ledger |
| V4 | Transfer records, items, events, receipts and receipt items |
| V5–V6 | Projects and activity, BOM lines and revisions, and BOM material profiles |
| V7–V8 | Reservations, allocation, dispatch, their history and write retry tracking |
| V9 | BOM readiness weights and the `project_material_coverage` view |
| V10 | Technical product profiles and recommendation review records |
| V11 | Supplier lead-time records, the `demand_forecasts` view and a movement history index |

The [versioned migrations](../backend/src/main/resources/db/migration/) define the full schema. The [development seed scripts](../backend/src/main/resources/db/dev/) are enabled by the `dev` profile.

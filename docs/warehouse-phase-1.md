# Member 3 · Warehouse Management

## Implementation sequence

1. Keep the established React/Vite, Tailwind, Spring Boot, JDBC, Flyway, and MySQL stack. Add warehouse models and migrations alongside the existing catalogue.
2. Establish the warehouse permissions and the inventory read interface. Provide a development adapter and clearly marked solar fixtures while the shared services are being built.
3. Add the warehouse directory, warehouse details, create and edit forms, hierarchical storage locations, inventory and movement tables, and filtered CSV exports.
4. Verify the module against MySQL, including authorization, object-level access, persistence, validation, and the main browser flows. Document the contracts for teammates.

## Shared contracts

| Owner | Contract used by Warehouse Management |
| --- | --- |
| Member 1 · Identity | JWT issuer, audience, subject, permissions, and warehouse scope. See the claim contract below. Manager assignments store the stable user subject and a display name snapshot. Once available, the user directory supplies a manager picker and validates the subject. |
| Member 1 · Catalogue and inventory | The `WarehouseInventory` interface returns paged inventory positions, movements, and scoped summary metrics. The development implementation reads the starter catalogue for metadata and Member 3 fixture tables for balances and movements. Replace that implementation with Member 1's read service when deployed together. Member 1 owns stock changes. |
| Member 1 · Audit and dashboard | Phase 1 records warehouse and location changes in the same transaction as the mutation. Publish these activity records to the shared audit service once its contract is available. The dashboard may read the scoped warehouse summary endpoint. |
| Member 2 · Procurement | Confirmed inbound quantities can come from shared purchase-order line receipts or the inventory projection once the contract is available. Procurement records stay with Member 2. |
| Member 3 · Transfers | Phase 2 supplies pending-transfer counts and transfer-driven stock projections. A null pending-transfer count means the source is unavailable. |

The JWT subjects in `sub` identify actors. The expected `permissions` array contains `warehouse.read` or `warehouse.manage`. The `warehouse_ids` array contains numeric warehouse IDs. `warehouse.all` grants access across warehouses and, with `warehouse.manage`, allows creation. The production configuration requires an issuer and validates the audience and token lifetime. The local signing key and token script are for the development profile.

## Data and calculation rules

- Warehouse utilization is recorded used capacity divided by configured capacity in the same unit. A warehouse can use pallet positions, square metres, or cubic metres. The overview averages the utilization percentages of active warehouses with configured capacity and shows the number of measured sites.
- Each stock position represents one SKU in one bin. Eligible stock is physical stock less unavailable stock. Available stock is eligible stock less reserved stock. Expected inbound and outbound quantities are displayed separately.
- The overview counts distinct SKUs for reserved, available, incoming and outgoing stock. The critical-shortage count is per warehouse and SKU, with quantities and reorder levels summed across bins for that SKU. Values use one configured currency for the development projection.
- Deactivated warehouses remain visible to authorized users with their balances and history. Creating a location requires an active warehouse. Changes to existing warehouse records use a version to prevent overwriting concurrent edits.
- Codes are unique per warehouse for locations and global for warehouses. Parent relationships are restricted to zone → rack → bin.

```mermaid
erDiagram
    warehouses ||--o{ warehouse_locations : contains
    warehouse_locations o|--o{ warehouse_locations : parent
    warehouse_locations ||--o{ warehouse_inventory_positions : holds
    product_variants ||--o{ warehouse_inventory_positions : identifies
    warehouse_inventory_positions ||--o{ warehouse_stock_movements : records
    warehouses ||--o{ warehouse_activity : audits
```

```mermaid
flowchart LR
    A[Create warehouse] --> B[Configure capacity and manager]
    B --> C[Create zone, rack and bin]
    C --> D[View stock positions and movement history]
    D --> E[Export filtered inventory]
    D --> F[Deactivate warehouse]
    F --> G[View retained records]
```

## Phase 1 API

All warehouse routes require a bearer token. Read operations accept `warehouse.read` or `warehouse.manage`. Writes require `warehouse.manage`. Access is also checked against the warehouse scope. Out-of-scope warehouse IDs return 404. The API returns paged results with `items`, `total`, `page` and `size`. Page numbers start at zero and the maximum page size is 100.

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/warehouses/overview` | Scoped site counts, utilization and stock summary |
| GET | `/api/warehouses` | Warehouse directory, with search, status filter and pagination |
| POST | `/api/warehouses` | Create a warehouse. Requires global scope. |
| GET | `/api/warehouses/{id}` | Site details, manager and capacity |
| PUT | `/api/warehouses/{id}` | Update a warehouse using its current version |
| POST | `/api/warehouses/{id}/deactivate` | Deactivate a site. Repeated calls leave the same state. |
| GET/POST | `/api/warehouses/{id}/locations` | Read the site's storage hierarchy or create a zone, rack, or bin |
| GET | `/api/warehouses/{id}/inventory` | Inventory positions, filterable by search, category, bin and reorder threshold |
| GET | `/api/warehouses/{id}/inventory/categories` | Categories represented in a site's stock |
| GET | `/api/warehouses/{id}/inventory/export` | Download all positions that match the current inventory filters |
| GET | `/api/warehouses/{id}/movements` | Search and page through stock movements |
| GET | `/api/warehouses/{id}/activity` | Page through warehouse and location changes with actor and timestamp |

Invalid input returns 400, missing or invalid credentials return 401, insufficient permission returns 403, and uniqueness or version conflicts return 409. Validation details are returned as problem documents.

## Environment

`DB_PORT`, `DB_USER` and `DB_PASSWORD` configure the JDBC connection. The Compose database also reads `MYSQL_ROOT_PASSWORD`. `WAREHOUSE_CURRENCY` controls the stock value display and CSV headers. Set `JWT_ISSUER` and `JWT_AUDIENCE` to the values agreed with Member 1 in shared deployments. The browser's token input is a temporary integration point. The shared sign-in flow can supply a short-lived bearer token when available.

The local inventory projection has no public stock write endpoint. Member 1's replacement must preserve warehouse scope, separate physical and expected quantities, and supply the shared ledger for movements. Phase 2 uses the transfer workflow to reserve stock, dispatch it, and receive it into the destination under transactional controls.

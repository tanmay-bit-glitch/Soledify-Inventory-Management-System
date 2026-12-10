# Member 3 API guide

The default local API origin is `http://127.0.0.1:8080`. Open [Swagger UI](http://127.0.0.1:8080/swagger-ui.html) for request and response schemas, or load the [generated OpenAPI document](http://127.0.0.1:8080/v3/api-docs) into an API client. Both endpoints are served by the running backend. The Swagger **Authorize** dialog accepts the bearer token value.

## Access and scopes

Send `Authorization: Bearer <token>` to application API routes. The health endpoint at `/api/health` and the generated documentation are public. The shared issuer must provide a matching audience, subject and case-sensitive `permissions` strings. Read `/api/workspace` to discover the workspaces available to the current token.

| Area | Access model |
| --- | --- |
| Warehouses and transfers | Reads require `warehouse.read` or `warehouse.manage`, with `warehouse.all` or numeric `warehouse_ids`. Transfers require scope for both warehouses. Warehouse maintenance needs `warehouse.manage`, and warehouse creation also needs `warehouse.all`. Transfer changes use the applicable `transfer.create`, `transfer.approve`, `transfer.dispatch` or `transfer.receive` permission. |
| Projects and BOM | Reads require `project.read` or `project.manage`. Project visibility comes from `project.all`, numeric `project_ids`, or a matching manager subject. Creation needs `project.manage` and `project.all`. BOM writes also need `bom.manage`. |
| Reservations, allocations and dispatch | Project and warehouse scopes apply. Reservation writes use `reservation.create` for creation or adjustment, and `reservation.release` for release. Allocation and dispatch writes use `dispatch.manage`. |
| Recommendations | Project access with `recommendations.read` or `recommendations.approve` is required for comparison and history. Requesting review also needs `project.manage`. Decisions need `recommendations.approve`. |
| Readiness and insights | Readiness uses project scope. Visible stock and transfer details further respect warehouse scope. Forecasts need warehouse access. The project risk panel and forecast inputs from projects also respect project access. |

With the [development stack](../README.md#run-locally) running, try these reads from the project root.

```sh
soledify_token=$(python3 scripts/warehouse_token.py)
curl -fsS -H "Authorization: Bearer $soledify_token" \
  http://127.0.0.1:8080/api/workspace
curl -fsS -H "Authorization: Bearer $soledify_token" \
  'http://127.0.0.1:8080/api/projects?search=DEMO-ROOF'
```

## Routes by workflow

| Workflow | Resource paths and methods | Details |
| --- | --- | --- |
| Warehouse nodes and stock | `GET, POST /api/warehouses`, `GET /api/warehouses/overview`, `GET, PUT /api/warehouses/{id}`, `POST /api/warehouses/{id}/deactivate`, `GET, POST /api/warehouses/{id}/locations`, `GET /api/warehouses/{id}/inventory`, `GET /api/warehouses/{id}/inventory/categories`, `GET /api/warehouses/{id}/inventory/export`, `GET /api/warehouses/{id}/movements`, `GET /api/warehouses/{id}/activity` | [Warehouse API](warehouse-phase-1.md) |
| Cross-warehouse transfers | `GET, POST /api/transfers`, `GET /api/transfers/capabilities`, `GET /api/transfers/{id}`, `POST /api/transfers/{id}/{operation}`, `POST /api/transfers/{id}/receive`, `GET /api/transfers/{id}/document` | [Transfer API](warehouse-phase-2.md#api) |
| Projects | `GET, POST /api/projects`, `GET /api/projects/overview`, `GET /api/projects/customers`, `GET, PUT /api/projects/{id}`, `GET /api/projects/{id}/activity` | [Project API](project-phase-3.md#api-and-access) |
| BOM | `GET, POST /api/projects/{projectId}/bom`, `GET, PUT, DELETE /api/projects/{projectId}/bom/{lineId}`, `GET` on `/options`, `/materials`, `/revisions`, `/{lineId}/stock` and `/export` under the BOM, `POST` on `/import` | [BOM API](bom-phase-4.md#api-and-access) |
| Reservations | `GET, POST /api/projects/{projectId}/reservations`, `GET, PUT` on `/{id}`, `GET` on `/options`, `/positions` and `/{id}/history` under reservations, `POST` on `/{id}/release` | [Reservation API](reservation-phase-5.md#api-and-access) |
| Allocation and shipment | `GET, POST /api/projects/{projectId}/allocations`, `GET /api/projects/{projectId}/allocations/options`, `POST /api/projects/{projectId}/allocations/{id}/cancel`, `GET, POST /api/projects/{projectId}/dispatches`, `GET /api/projects/{projectId}/dispatches/{id}` | [Dispatch API](dispatch-phase-6.md#api) |
| Readiness | `GET /api/projects/{projectId}/readiness`, `GET /api/projects/{projectId}/shortages`, `GET /api/projects/{projectId}/readiness/{lineId}/supply` | [Readiness API](readiness-phase-7.md) |
| Recommendations | `GET /api/projects/{projectId}/bom/{lineId}/recommendations`, `GET, POST` on `/reviews` under recommendations, `POST` on `/reviews/{reviewId}/decision` | [Recommendation API](recommendations-phase-8.md#engineering-review) |
| Forecasts and risk | `GET /api/forecasts`, `GET /api/insights` | [Forecast and insights API](insights-phase-9.md#api-and-storage) |
| Auth, Users, Roles & Audit (M1) | `POST /api/auth/{login,refresh,logout,change-password}`, `GET /api/auth/me`, `GET /api/workspace`, `/api/users/**`, `/api/roles/**`, `GET /api/permissions`, `GET /api/audit-events`, `GET /api/dashboard/summary` | [Auth & RBAC Design](member-1/authentication-rbac-design.md) |
| Catalogue & Core Inventory (M1) | `/api/catalog/{units,categories,products,variants}/**`, `GET /api/inventory/{warehouses,summary,positions,movements}/**` | [Catalogue](member-1/catalogue-implementation.md), [Inventory Core](member-1/inventory-core-implementation.md) |
| Procurement & GRN (M2) | `/api/suppliers/**`, `/api/purchase-orders/**`, `/api/grns/**` | Scope & maker-checker + M1 `InventoryStockService.receiveStock` |
| Commercial, Analytics & Portals (M2) | `/api/customers/**`, `/api/quotations/**`, `/api/sales-orders/**`, `/api/analytics/**`, `/api/performance/**`, `/api/reports/stock-aging`, `/api/portal/{supplier,customer}/**` | Warehouse scope, `DEC-10` cost redaction, `InventoryStockService` (`SALE`) & partner claim isolation |

Transfer actions in `{operation}` are `submit`, `approve`, `reject`, `dispatch`, `in-transit`, `complete` and `cancel`. Use `/receive` for receipt outcomes. Use `text/csv` for BOM import. The BOM and inventory exports return CSV, and the transfer document returns plain text.

## Write retries and concurrency

- Supply a UUID in `Idempotency-Key` when receiving a transfer, creating, changing or releasing a reservation, creating or cancelling an allocation, or creating a dispatch. Preserve the key and payload when retrying an unconfirmed submission. Reusing a key with a different request returns `409 Conflict`.
- Use the latest `version` from the record for optimistic writes that require one, including project and BOM edits and reservation changes and releases. BOM deletion takes `version` as a query parameter. On a stale version, reload the record before deciding whether to apply the edit again.
- List routes that accept paging use zero-based `page` and a `size` parameter. Use each operation’s documented filters.
- API errors use Problem Details. `400` generally indicates invalid input, `401` missing or invalid authentication, `403` insufficient permission, `404` a missing or out-of-scope record, and `409` a state or concurrency conflict.

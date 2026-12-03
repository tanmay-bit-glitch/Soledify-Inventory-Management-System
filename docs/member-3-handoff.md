# Phase 11 · Member 3 handoff

This guide covers the Soledify warehouse and solar project features on `feature/warehouse-projects-ai`. Use the [local setup](../README.md#run-locally) for the first run and the [API guide](api.md) and [architecture diagrams](architecture.md) for integration.

## Demo walkthrough

Use a fresh development database and a manager token from `scripts/warehouse_token.py`. The warehouses, customers, products and project in this walkthrough are fictional.

1. Open **Warehouses**, select **Pune Solar Depot**, and check **Inventory** for `DEMO-PV550` in `BIN-01`. A fresh seed has 180 physical, 5 unavailable, 60 reserved and 115 available units.
2. Open **Projects** and select **Pune rooftop installation** (`DEMO-ROOF`). Its **Bill of materials** calls for 240 units of `DEMO-PV550`. Open the line’s stock view to compare stock at the visible warehouses.
3. To include a warehouse transfer, use the line’s **Request stock transfer** action. Select `BIN-01` at **Nagpur Field Supply** as the source and `BIN-01` at **Pune Solar Depot** as the destination. Draft a transfer for 8 units, then submit, approve and dispatch it. Mark it in transit, receive all 8 units as good stock, and complete the transfer. Pune now has 123 available units before any project reservations.
4. From the BOM line or **Stock reservations**, reserve 6 units from Pune `BIN-01`. In **Material allocations**, allocate 4 units from that reservation, then dispatch 2 units with a shipment reference. **Dispatches** shows the shipment and **Warehouses** shows the matching stock movement.
5. Reopen **Bill of materials** and **Material readiness**. This line has 4 reserved, 2 dispatched, 238 outstanding and a 234-unit shortage. The remaining allocation still has 2 units available to dispatch. Select **Shortages only** in the BOM to export the shortage CSV. Open **View supply** on the readiness line to inspect sourcing.
6. Open **Recommendations** for the same line and inspect the `DEMO-PV550-ALT` comparison. Request and record an engineering decision. The approval remains in the review history. Applying an approved change requires a separate authorized BOM edit.
7. Open **Insights** to review the project shortage and the demand estimate for a warehouse SKU. Estimates derived from sparse history carry a corresponding confidence label.

Generate a token with `--read-only` to review the workspace with write actions disabled. Use `--warehouse-id ID`, `--project-id ID`, or `--projects-only` to check the scope variations described in the [API guide](api.md#access-and-scopes).

## Environment settings

Copy [`.env.example`](../.env.example) to `.env` at the project root. The local API instructions assume it starts from `backend/`. The frontend dev server proxies `/api` to `http://127.0.0.1:8080`.

| Variable | Local default or example | Purpose |
| --- | --- | --- |
| `DB_PORT` | `3307` | Port for the MySQL connection and local Compose port mapping |
| `DB_USER`, `DB_PASSWORD` | `soledify`, development password in the template | MySQL application account, including Flyway migration access |
| `MYSQL_ROOT_PASSWORD` | Development password in the template | Root account for the local MySQL container |
| `SPRING_PROFILES_ACTIVE` | Set to `dev` for the demo | Enables fictional seed migrations and the development signing key |
| `WAREHOUSE_DEV_SIGNING_KEY` | Generate locally, at least 32 bytes | Signs and validates short-lived demo tokens in the development profile |
| `JWT_ISSUER`, `JWT_AUDIENCE` | Blank issuer, `soledify-warehouse` audience | Shared identity service issuer and expected audience. Use the agreed values for a shared environment. |
| `WAREHOUSE_CURRENCY` | `INR` | Currency used for warehouse values |
| `RESERVATION_DEFAULT_EXPIRY`, `RESERVATION_EXPIRY_CHECK_MS` | `PT24H`, `5000` | Reservation lifetime and expiry job interval in milliseconds |
| `SOLEDIFY_READINESS_WARNING_DAYS`, `SOLEDIFY_READINESS_ZONE` | `7`, `Asia/Kolkata` | Delay warning window and date boundary for planning |
| `SOLEDIFY_PLANNING_DEFAULT_LEAD_DAYS` | `14` | Fallback replenishment lead time when a warehouse SKU has no configured value |
| `SOLEDIFY_API_ORIGIN` | `http://127.0.0.1:8080` | Optional shell variable for Vite and integration tests when the API runs on a custom port |

Use the default Spring profile, a separate database, deployment credentials, and the agreed issuer and audience for shared environments. Set network bindings and routing for the deployment platform. The checked-in Compose file starts only local MySQL. The production frontend build expects the API to be available at `/api` on the same origin.

## Implementation record

| Phase | Delivered | Notes |
| --- | --- | --- |
| 1 | Warehouse directory, zones, racks, bins, balances, movement history and CSV | [Warehouse management](warehouse-phase-1.md) |
| 2 | Approval, dispatch, in-transit tracking, partial receipt and transfer history | [Stock transfers](warehouse-phase-2.md) |
| 3 | Solar project records, customer reference, manager and activity | [Projects](project-phase-3.md) |
| 4 | BOM edits, CSV, revision history and stock sourcing | [Bill of materials](bom-phase-4.md) |
| 5 | Scoped stock reservations, adjustment, release and expiry | [Reservations](reservation-phase-5.md) |
| 6 | Allocation, partial shipments and project dispatch records | [Allocation and dispatch](dispatch-phase-6.md) |
| 7 | Weighted readiness, shortage reports, delay risk and supply options | [Readiness](readiness-phase-7.md) |
| 8 | Specification matching, candidate ranking and engineering decisions | [Recommendations](recommendations-phase-8.md) |
| 9 | Demand estimates, replenishment suggestions and project risk | [Forecasts and insights](insights-phase-9.md) |
| 10 | Cross-module tests, rollback and V8 migration upgrade | [Integration testing](integration-phase-10.md) |
| 11 | Setup, API reference, data diagrams and integration handoff | [API guide](api.md), [architecture](architecture.md) |

## Shared-service handoff

| Owner | Contract to confirm | Acceptance check |
| --- | --- | --- |
| Member 1 · Identity | Issuer, audience, case-sensitive permissions, warehouse and project IDs, manager subject | Verify global, assigned, read-only and denied access with tokens from the shared issuer. |
| Member 1 · Catalog and inventory | Stable variant, unit, warehouse and bin IDs, stock transaction semantics, and verified technical profiles | Run transfer, reservation and dispatch against shared stock and reconcile balances and movement history. Compare catalog-backed recommendations using approved specifications. |
| Member 1 · Dashboard and audit | Dashboard quantity definitions, actor and event IDs, shared audit delivery | Reconcile summaries to committed stock and verify replay yields one audit event per operation. |
| Member 2 · Customers, suppliers, purchases and sales | Customer records and IDs, vendor lead times, purchase order status and delivery dates, and sales or outbound demand data | Link a live customer, verify lead time and purchase order coverage against a real order, and reconcile outbound demand inputs. |

The demo uses local catalog and stock projections, fictional customer choices, and a configurable lead-time fallback. The shortage CSV supports procurement handoff while purchase order integration is pending. Forecasting uses an eight-week rules-based estimate from recorded activity with no external model dependency. Live integration evidence is pending for the contracts above.

## Verification

The Phase 11 check passed 14 backend unit tests, 30 API integration tests, and 11 browser tests on MySQL 8.4.13. Both builds, frontend type checking and lint also passed. A separate run on a fresh database reproduced the demo quantities and engineering approval through the API.

The local regression suite covers warehouse and project scopes, stock arithmetic, receipt retries, CSV validation, cancellations and expiry, partial dispatch, compatibility checks and forecasts. Its cross-module cases follow stock from transfer to project shipment, upgrade a populated V8 schema to V11, and inject a mid-dispatch failure to verify rollback and safe retry. See the [isolated stack instructions](integration-phase-10.md#run-the-full-check) to reproduce the checks.

For workspace changes, work on `feature/warehouse-projects-ai`. Flyway applies versioned migrations in order, so add a new migration for schema changes to an already migrated database.

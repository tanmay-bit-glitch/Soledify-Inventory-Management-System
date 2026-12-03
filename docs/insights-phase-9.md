# Phase 9 · Forecasting and insights

Open **Insights** to review forecasts by SKU and warehouse, suggested replenishment, and project material risks. The dashboard is read-only. It uses deterministic planning rules over recorded data.

## Demand and replenishment

- Demand counts outbound dispatch, project dispatch, and sales movements. Internal transfers, receipts and other stock movements are excluded.
- Each estimate uses eight complete seven-day periods ending yesterday in UTC. The mean scales the observed total to the requested horizon. The low and high values scale the smallest and largest weekly volumes. That range describes historical variation. It has no statistical coverage guarantee.
- Fewer than two active weeks yields an unavailable estimate. Two through five active weeks gives limited evidence. Six or more gives moderate evidence. Active weeks count periods with any recorded demand.
- The restocking calculation uses the larger of historical demand during lead time and visible project shortages due during lead time. It adds the combined reorder level for the warehouse's bins and subtracts confirmed available stock. This avoids counting the same demand in both inputs. Whole-unit materials round the result up.
- Only project shortages assigned to a preferred warehouse contribute to that warehouse's restock calculation. Items with a project shortage can appear even before a bin contains the SKU.
- Supplier planning records are keyed by warehouse and SKU. The default lead time is 14 days when no supplier record exists. Set SOLEDIFY_PLANNING_DEFAULT_LEAD_DAYS to change that assumption.
- Incoming quantities are shown separately and do not reduce the suggested restock. Suggestions require human review before any purchasing or inventory changes.

## Project risk

The project panel highlights open projects with outstanding shortages, identifies critical lines, and flags likely delays using the Phase 7 readiness warning window. Visible pending transfers are potential supply until receipt and reservation. Open **Inspect materials** to see the individual shortages, supply and Phase 8 catalog recommendations. Supplier delivery dates remain unavailable pending the shared procurement API.

## API and storage

| Method and path | Purpose |
| --- | --- |
| GET /api/forecasts | Page through scoped warehouse forecasts and replenishment inputs. Supports warehouseId, search, horizonDays, page and size. |
| GET /api/insights | Read scope-aware dashboard capabilities, warehouses, and project risks. Supports atRiskOnly, page and size. |

Forecasts require warehouse access. Project demand additionally requires project access. Forecast results use the intersection of the viewer's warehouse scope and visible project requirements. The project panel requires project access. It counts pending transfers only when the viewer can see both warehouses. Flyway V11 adds the demand_forecasts view, supplier lead-time planning records and a movement-history index. The development profile seeds fictional movements and a lead time for the demo alternate PV module.

Phase 10 adds cross-module integration testing.

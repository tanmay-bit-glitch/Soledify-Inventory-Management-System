# Phase 7 · Project material readiness

Open **Material readiness** from a project's overview. The report shows overall readiness, material coverage, critical shortages and lines at risk. Use **View supply** on a material to review confirmed warehouse stock, forecast incoming stock, pending transfers and catalog alternatives. Supply follows warehouse permissions. A project reader can still see the project's coverage and shortages.

## Readiness calculation

- Outstanding quantity is required quantity minus dispatched quantity.
- Valid reserved quantity includes active reservations that have not reached their expiry.
- A line's shortage is the outstanding quantity minus valid reservations, with a minimum of zero.
- For an outstanding line, readiness is the lesser of 100% and reserved quantity divided by outstanding quantity. A fully dispatched line counts as 100%.
- Project readiness averages the line percentages by weight. A line's weight defaults to 1 and can be edited in the BOM. The calculation never adds quantities measured in different units.
- A project is Ready only when it has a BOM and every outstanding line is covered. An uncovered project with some coverage is Partially Ready. An empty BOM or a BOM with zero coverage is Not Ready. A shortage with a delay warning takes precedence as At Risk.
- An open project raises a delay warning when a shortage is due today or overdue, when the project deadline is within the warning window, or when a critical shortage falls within that window. Set SOLEDIFY_READINESS_WARNING_DAYS to change the default of 7 days. SOLEDIFY_READINESS_ZONE defaults to Asia/Kolkata.

The **Material Ready** project status can be selected once coverage is verified. BOM changes and reservation reductions, releases, or expiry move the status back to Material Procurement when a gap returns. The project activity records that transition. The live report excludes expired reservations even before the expiry worker clears their ledger entries.

The project directory counts ready projects and projects with shortages among open projects. Its average uses open projects with at least one BOM line.

## Supply and API

| Route | Purpose |
| --- | --- |
| GET /api/projects/{id}/readiness | Project summary and paginated material coverage |
| GET /api/projects/{id}/shortages | Paginated material shortages |
| GET /api/projects/{id}/readiness/{lineId}/supply | Visible warehouse availability, forecasts, pending transfers and catalog alternatives |

The readiness and shortages endpoints support filtering critical materials. Confirmed stock and forecast incoming stock appear in separate columns. Transfers show outstanding quantities and can overlap with the incoming forecast. When a BOM item has a preferred warehouse, its pending transfers are filtered to that destination. Supply figures and catalog alternatives are planning information. Readiness uses only dispatches and valid project reservations. Procurement delivery dates need Member 2's shared purchasing API and appear as unavailable until connected.

Flyway V9 adds BOM readiness weights, a coverage view and a lookup index for reservations. Existing BOM items retain equal weighting by default. Phase 8 expands specification-based product recommendations.

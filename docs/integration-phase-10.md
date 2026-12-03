# Phase 10 · Cross-module integration testing

The regression runner uses two disposable MySQL databases, loopback-only services, and fresh test credentials. It builds both apps, runs unit tests and frontend checks, upgrades a V8 fixture to the current schema with the default profile, then runs API and browser tests with the development profile. It stops the test services on exit and prints the temporary directory that holds logs and data.

## Run the full check

Install the usual project prerequisites and browser dependencies, plus an unpacked MySQL 8.4 server distribution and a MySQL-compatible client. From the project root, run:

```sh
MYSQL_BASE_DIR=/path/to/unpacked/mysql bash scripts/test_local_stack.sh
```

The default ports are 33381 for MySQL, 18091 for the API, and 15191 for the frontend. Override them with SOLEDIFY_TEST_DB_PORT, SOLEDIFY_TEST_API_PORT, and SOLEDIFY_TEST_WEB_PORT. Set MYSQL_CLIENT to mariadb if using that CLI. Set SOLEDIFY_MAVEN to a Maven executable if it is outside your PATH. An installed Chromium-family browser can be selected using PLAYWRIGHT_EXECUTABLE_PATH.

For an existing disposable development stack, the API suites can run with `python3 -m unittest discover -s scripts -p 'test_*_api.py' -v`. The injected database fault is enabled by the local stack runner, which supplies its private database socket.

## What the cross-module tests verify

| Scenario | Verification |
| --- | --- |
| Moving warehouse stock into a project | A transfer creates the destination balance. Partial receipt keeps incoming and damaged stock out of availability. A project reserves eligible stock, allocates and dispatches it in two batches, then verifies BOM, readiness, forecasts and warehouse movement history. |
| Dispatch write failure | A disposable MySQL trigger rejects the second shipment item after the first has been written. Shipment details, allocations, reservations, BOM totals, stock and movements roll back. The same request key succeeds after the fault is removed and replays without a duplicate shipment. |
| Existing database upgrade | V8 stock, allocation and dispatch records survive the upgrade. The new coverage and demand views read the historical data. The default profile skips demo data and rejects a development token. |
| Read-only browser navigation | A viewer follows a project risk into readiness and compares an alternative without receiving BOM edit or engineering review controls. |

Existing module suites cover warehouse CRUD, stock arithmetic, concurrent reservations and transfer approvals, duplicate and damaged receipts, CSV validation and rollback, project and warehouse scope, partial dispatch, expiry, readiness, compatibility checks, approval decisions and sparse forecast history.

## Shared integration boundaries

| Integration area | Evidence in this workspace | Pending external verification |
| --- | --- | --- |
| Identity and permissions | Scoped JWT claims, denials and development-token isolation | Verify Member 1's issuer, audience and permission mapping against the shared identity service. |
| Catalog and inventory | Catalog, stock position, transfer, reservation and dispatch behavior on the local data projection | Verify Member 1's catalog and transactional stock APIs. |
| Audit and dashboard | Local operation history and dashboard quantities reconcile with committed stock and project records | Verify Member 1's shared audit event delivery and summary contracts. |
| Customers, suppliers, purchasing and sales | Development customer choices, default lead times, outbound ledger inputs and explicit unavailable delivery dates | Verify Member 2's live customer, supplier, purchase-order and sales endpoints and mappings. |
| Forecasting | Deterministic estimates, sparse-history behavior and scoped risk reporting | External model failure testing applies if an external model service is connected. |

The [Phase 11 handoff](member-3-handoff.md) contains the demo walkthrough and acceptance checks for shared services.

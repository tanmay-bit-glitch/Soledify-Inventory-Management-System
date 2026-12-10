# Phase 10 · Cross-module integration testing

The regression runner uses disposable MySQL databases, loopback-only services, and fresh test credentials. It builds both apps, checks the frontend, upgrades populated V8 and V16 databases, and runs the Java, Python, Node, and browser suites. It stops the test services on exit and prints the temporary directory that holds logs and data.

## Run the full check

Install the project prerequisites, frontend dependencies with `npm ci` in `frontend`, and Playwright Chromium with `npx playwright install chromium`. Use an unpacked MySQL 8.4 server distribution and a MySQL-compatible client. Run the stack from the project root.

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
| Existing database upgrade | V8 stock, allocation and dispatch records survive the upgrade. The V16 upgrade preserves published Flyway checksums and existing inventory, purchasing, sales, employee, and project records. |
| Read-only browser navigation | A viewer follows a project risk into readiness and compares an alternative without receiving BOM edit or engineering review controls. |

Existing module suites cover warehouse CRUD, stock arithmetic, concurrent reservations and transfer approvals, duplicate and damaged receipts, CSV validation and rollback, project and warehouse scope, partial dispatch, expiry, readiness, compatibility checks, approval decisions and sparse forecast history.

## Shared workflows

Goods receipt notes, sales fulfilment, transfers and project dispatch use the same stock service. Corrections use scoped proposals and peer approval. Project readiness reads expected purchase-order deliveries within the same warehouse scope as stock. The browser suite also checks sign-in, read-only access, stock adjustments, commercial screens, and mobile layout.

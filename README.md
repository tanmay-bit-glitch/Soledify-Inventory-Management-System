# Soledify Systems · Warehouse Management

The Member 3 workspace covers solar warehouse management and cross-warehouse stock transfers. It includes site and capacity records, zones/racks/bins, inventory reporting, and the transfer workflow from draft through receipt. The stack is React, Vite and Tailwind with Spring Boot, JDBC, Flyway and MySQL. The frontend uses TypeScript.

## Run locally

Install Java 21, Maven 3.6.3 or later, Node.js 22.13 or later, Python 3, and Docker with Compose. The examples below use a Bash-compatible shell and start from the project root unless shown otherwise.

1. Copy the development settings. Generate a local signing key and put it in `.env` as `WAREHOUSE_DEV_SIGNING_KEY`. Leave `JWT_ISSUER` empty for the local token script.

   ```sh
   cp .env.example .env
   openssl rand -hex 32
   ```

2. Start MySQL. The Compose service binds to localhost on port 3307. Keep the same local DB passwords across restarts. You can also use an existing MySQL 8.4 installation with a `soledify` database and a user that can run Flyway migrations. Set `DB_PORT`, `DB_USER` and `DB_PASSWORD` accordingly.

   ```sh
   docker compose up -d --wait db
   ```

3. Start the API in a second terminal. The `dev` profile installs fictional sample warehouses and solar material stock. Use a separate database for non-development environments.

   ```sh
   cd backend
   SPRING_PROFILES_ACTIVE=dev mvn spring-boot:run
   ```

4. Start the frontend in a third terminal.

   ```sh
   cd frontend
   npm ci
   npm run dev
   ```

5. In a terminal at the project root, create a one-hour development access token and paste it into the [warehouse access page](http://127.0.0.1:5173). To test permission-denied states, use `--read-only` or restrict the token with `--warehouse-id ID`.

   ```sh
   python3 scripts/warehouse_token.py
   ```

## Verify

Run the backend unit tests and the frontend checks from their respective directories.

```sh
cd backend
mvn package
```

```sh
cd frontend
npm run typecheck
npm run lint
npm run build
```

With the local dev API and frontend running, run the API integration suite and the browser suite against a disposable database. The tests create and update test records.

```sh
python3 scripts/test_warehouse_api.py
python3 scripts/test_transfer_api.py
python3 scripts/test_project_api.py
python3 scripts/test_bom_api.py
python3 scripts/test_reservation_api.py
python3 scripts/test_dispatch_api.py
python3 scripts/test_readiness_api.py
python3 scripts/test_recommendation_api.py
python3 scripts/test_insights_api.py
export WAREHOUSE_E2E_MANAGER_TOKEN="$(python3 scripts/warehouse_token.py)"
export WAREHOUSE_E2E_READER_TOKEN="$(python3 scripts/warehouse_token.py --read-only)"
export SOLEDIFY_E2E_PROJECT_TOKEN="$(python3 scripts/warehouse_token.py --projects-only)"
cd frontend
npx playwright install chromium
npm run test:e2e
```

## API and integration

Use the [OpenAPI document](http://127.0.0.1:8080/v3/api-docs) or [Swagger UI](http://127.0.0.1:8080/swagger-ui.html). Swagger's authorization dialog accepts the same bearer token.

See the [Phase 1 implementation and integration notes](docs/warehouse-phase-1.md) for the REST endpoint list, authentication claims, warehouse calculations, schema, and dependencies on shared services.

See the [Phase 2 transfer workflow](docs/warehouse-phase-2.md) for permissions, stock rules, receipt retry behavior, and integration details.

## Phase 3 · Projects

Open **Projects** to create solar project records, assign a manager, link a customer, and track capacity, dates, status and activity. The [Phase 3 integration notes](docs/project-phase-3.md) cover API routes, permissions, and the customer directory.

## Phase 4 · Bills of materials

Open **Bill of materials** from a project. The [Phase 4 BOM notes](docs/bom-phase-4.md) cover CSV import and export, stock views, revisions, and the API.

## Phase 5 · Stock reservations

Open **Stock reservations** from a project or BOM item. The [Phase 5 reservation notes](docs/reservation-phase-5.md) cover scope, expiry, inventory updates and the API.

## Phase 6 · Material allocation and dispatch

Open **Material allocations** to prepare stock and record shipments. Open **Dispatches** for the history and shipped items. The [Phase 6 allocation and dispatch notes](docs/dispatch-phase-6.md) cover the workflow, inventory updates and the API.

## Phase 7 · Material readiness

Open **Material readiness** from a project to review weighted coverage, shortages, delay risks, and supply options. The [Phase 7 notes](docs/readiness-phase-7.md) document the calculations and API.

## Phase 8 · Product recommendations

Open **Recommendations** from a BOM or readiness line. The [Phase 8 matching and review notes](docs/recommendations-phase-8.md) cover technical checks, stock and price ranking, and engineering approval.

## Phase 9 · Forecasting and insights

Open **Insights** to review demand forecasts, restock suggestions, and project material risk. The [Phase 9 notes](docs/insights-phase-9.md) explain inputs, uncertainty, scopes, and the APIs.

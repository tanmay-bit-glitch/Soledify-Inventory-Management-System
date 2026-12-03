# Soledify Systems · Warehouse and Solar Project Operations

The Member 3 workspace manages solar stock from warehouse receipt through project dispatch. It covers warehouse locations, stock transfers, projects, bills of materials, reservations, allocation, readiness, engineering review for alternatives, and demand forecasting. The frontend uses React, TypeScript, Vite and Tailwind. The API uses Spring Boot, JDBC, Flyway and MySQL.

## Run locally

Install Java 21, Maven 3.6.3 or later, Node.js 22.13 or later, Python 3, OpenSSL, and Docker with Compose. Start each block from the project root unless shown otherwise.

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

5. In a terminal at the project root, create a one-hour development access token and paste it into the [workspace access page](http://127.0.0.1:5173). Generate a fresh token if it expires.

   ```sh
   python3 scripts/warehouse_token.py
   ```

Open the workspace through Vite at the URL above. Opening `frontend/index.html` as a local file bypasses the build and API proxy and can display a blank page.

## Handoff

| Guide | Contents |
| --- | --- |
| [Member 3 handoff](docs/member-3-handoff.md) | Demo walkthrough, environment settings, verification and shared-service dependencies |
| [Architecture](docs/architecture.md) | Database relationships, transfer and project material flows, and transaction boundaries |
| [API guide](docs/api.md) | Route index, access scopes, retry behavior and request examples |
| [Integration testing](docs/integration-phase-10.md) | Isolated stack runner, database upgrade and rollback scenarios |

Browse the running API using [Swagger UI](http://127.0.0.1:8080/swagger-ui.html) or the [generated OpenAPI document](http://127.0.0.1:8080/v3/api-docs).

## Verify

Run the [isolated stack check](docs/integration-phase-10.md#run-the-full-check) to test both apps on disposable MySQL databases, including the migration upgrade and injected dispatch failure.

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
python3 -m unittest discover -s scripts -p 'test_*_api.py' -v
export WAREHOUSE_E2E_MANAGER_TOKEN="$(python3 scripts/warehouse_token.py)"
export WAREHOUSE_E2E_READER_TOKEN="$(python3 scripts/warehouse_token.py --read-only)"
export SOLEDIFY_E2E_PROJECT_TOKEN="$(python3 scripts/warehouse_token.py --projects-only)"
cd frontend
npx playwright install chromium
npm run test:e2e
```

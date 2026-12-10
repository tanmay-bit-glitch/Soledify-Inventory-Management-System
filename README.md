# Soledify Inventory Management System

Soledify Systems integrates **Core Identity, RBAC, Product Catalogue, Authoritative Stock Service, Audit Trail, and Unified Dashboard (Member 1)**, **Procurement, GRN, Commercial Sales, Analytics, and Partner Portals (Member 2)**, and **Warehouse & Solar Project Operations (Member 3)** inside one Spring Boot 3.5 / Java 21 / JdbcClient / Flyway / MySQL 8.4 + React 19 / TypeScript / Vite modular monolith.

## Run locally

Install Java 21, Maven 3.6.3 or later, Node.js 22.13 or later, Python 3, OpenSSL, and Docker with Compose. Start each block from the project root unless shown otherwise.

1. Copy the development settings and configure local JWT signing keys in `.env`:
   - `WAREHOUSE_DEV_SIGNING_KEY` (>= 32 bytes) for development token login in `dev` profile.
   - `AUTH_JWT_SIGNING_KEY` (>= 32 bytes) for local DB-backed login (`/api/auth/login` and `/api/auth/refresh`).
   - Optionally set `SOLEDIFY_BOOTSTRAP_ADMIN_USERNAME`, `SOLEDIFY_BOOTSTRAP_ADMIN_EMAIL`, and `SOLEDIFY_BOOTSTRAP_ADMIN_PASSWORD` for first-run `SUPER_ADMIN` bootstrapping (never commit secrets).

   ```sh
   cp .env.example .env
   openssl rand -hex 32
   ```

2. Start MySQL. The Compose service binds to localhost on port 3307. Set `DB_PORT`, `DB_USER`, and `DB_PASSWORD` in `.env` accordingly.

   ```sh
   docker compose up -d --wait db
   ```

3. Start the API in a second terminal. The `dev` profile applies migrations (`V1`–`V15`, `V18`–`V21`) and development seed fixtures (`R__sample_*`), and accepts both local `/api/auth/login` credentials and `WAREHOUSE_DEV_SIGNING_KEY` tokens. Use an isolated database for non-development tests.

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

5. Sign in at `http://127.0.0.1:5173` using local DB credentials or, in `dev` profile, generate a one-hour development token and paste it into **Access token** -> **Open workspace**:

   ```sh
   python3 scripts/warehouse_token.py
   ```

Open the workspace through Vite at `http://127.0.0.1:5173`. Opening `frontend/index.html` directly bypasses the API proxy.

## Documentation & Handoff

| Guide | Contents |
| --- | --- |
| [Master development roadmap](docs/member-1/member-1-master-development-roadmap.md) | M1 architecture, integration status, open policy/migration gates, and QA checklist |
| [Integration compatibility audit](docs/member-1/integration-compatibility-audit.md) | M1–M2–M3 migration sequence (`V1`–`V21`), Batch 1/2 integration, and closure verification |
| [Member 3 handoff](docs/member-3-handoff.md) | Warehouse and solar project demo walkthrough, environment settings, and shared services |
| [Architecture](docs/architecture.md) | Database relationships, transfer and project material flows, and transaction boundaries |
| [API guide](docs/api.md) | Route index across M1, M2, and M3, access scopes, retry behavior, and Problem Details |
| [Integration testing](docs/integration-phase-10.md) | Isolated stack runner, database upgrade, and rollback scenarios |

Browse the live API specification using [Swagger UI](http://127.0.0.1:8080/swagger-ui.html) or [OpenAPI JSON](http://127.0.0.1:8080/v3/api-docs).

## Verify

Check backend compilation and unit tests, plus frontend typecheck, lint, and production bundle:

```sh
cd backend
mvn -o test
```

```sh
cd frontend
npm run typecheck
npm run lint
npm run build
```

For isolated cross-module API and Playwright runs against test databases (`soledify_auth_test` / `soledify_auth_upgrade_test` or disposable MySQL via `scripts/test_local_stack.sh`), see [docs/member-1/integration-compatibility-audit.md](docs/member-1/integration-compatibility-audit.md) and [docs/integration-phase-10.md](docs/integration-phase-10.md#run-the-full-check). Note: do not run destructive integration scripts against the main `soledify` database.

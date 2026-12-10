# Soledify Inventory Management System

Soledify manages solar equipment from purchase and warehouse receipt through to a customer shipment or a solar installation project. Purchasing, sales, transfers, and project dispatch use the same stock balances and movement ledger. Teams can see what is physically on hand, what is already committed, and what is available to use.

[Dashboard and charts](#dashboard-and-charts) · [Download the operations PDF](#download-the-operations-pdf) · [Features](#features) · [Run locally](#run-locally) · [Demo walkthrough](#demo-walkthrough) · [Architecture](#architecture) · [Roles and access](#roles-and-access) · [Testing](#testing)

## Dashboard and charts

After signing in, open **Dashboard** from the **Operations** group. On a phone, the menu button opens the grouped navigation. The dashboard shows the warehouses and projects your account can access. Its operations summary brings together stock, procurement, sales, project allocations, and catalogue figures.

![Soledify dashboard with grouped navigation, warehouse metrics, stock comparison bars, and an on-hand allocation pie chart](docs/screenshots/operations-dashboard.webp)

Use **Stock by status** to compare physical, available, reserved, incoming, and outgoing units. Use **On-hand stock allocation** to see how physical stock is divided. In the sample above, the 1,723 units on hand consist of 1,262.5 available, 450.5 reserved, and 10 unavailable. Incoming and outgoing quantities appear in the bar chart.

| Open this screen | What the chart tells you |
| --- | --- |
| **Sales & Inventory** | Compare daily sales order value, inspect exact amounts under **Daily figures**, or see the share of orders in each status. Use the period and warehouse filters to narrow the view. |
| **Slow/Dead Stock** | See what share of stock positions have healthy turnover, are slow-moving, or are classified as dead stock. |
| **Projects** → select a project → **Material readiness** | See how many material lines are fully dispatched and how many still need a dispatch. |
| **Performance** | Compare the five highest supplier or employee scores on the corresponding performance tab. |

![Daily sales order value in rupees by order date, with an expandable Daily figures table](docs/screenshots/sales-trend.webp)

## Download the operations PDF

1. Open **Dashboard**. The **Updated** timestamp identifies the snapshot on screen. Select **Refresh** if you need the latest figures.
2. Select **Download summary PDF**. The browser saves `soledify-operations-YYYY-MM-DD.pdf` using the displayed snapshot.
3. The report includes the summary, stock charts when warehouse data is available, and up to eight recent stock movements with dates, SKUs, signed quantities, and references. It uses the same access permissions as the dashboard, including inventory valuation permissions.

<details>
<summary>Preview the first page of the sample PDF</summary>

![First page of the operations PDF with its timestamp, stock charts, and departmental summaries](docs/screenshots/operations-pdf.webp)

</details>

## Features

| Area | What it covers |
| --- | --- |
| Catalogue and inventory | Product categories, variants, SKUs, units of measure, technical specifications, stock balances, movement history, and peer-approved stock corrections |
| Purchasing | Supplier records, purchase orders, separate approval, partial deliveries, and Goods Receipt Notes (GRNs) |
| Warehouse operations | Warehouses, zones, racks, bins, cross-warehouse transfers, and receiving inspections |
| Solar projects | Bills of materials (BOMs), shortages, reservations, allocations, dispatches, material readiness, and engineering review of substitute SKUs |
| Sales | Customer records, quotations, sales orders, stock reservation, partial shipments, and delivery tracking |
| Planning and reporting | Dashboard, stock ageing, sales and inventory analytics, supplier and employee performance, demand forecasts, and report exports |
| Partner portals | Suppliers can acknowledge orders and provide promised dates. Customers can respond to quotations and send order inquiries. |
| Administration | Sign-in, roles, permissions, warehouse and project access, and audit history |

## How stock moves

```mermaid
flowchart TD
    PO["Purchase order and approval"] --> GRN["Goods receipt and inspection"]
    GRN --> Stock["Stock position in a warehouse bin"]
    Stock --> Transfer["Transfer to another warehouse"]
    Stock --> Project["Project reservation, allocation and dispatch"]
    Stock --> Sale["Sales order confirmation and shipment"]
    Transfer --> Ledger["Stock movement ledger"]
    GRN --> Ledger
    Project --> Ledger
    Sale --> Ledger
```

A **stock position** tracks one SKU in one warehouse bin. **Physical** is what is on hand, **reserved** is what has already been committed, and **unavailable** includes stock that cannot be used, such as damaged items. **Available = physical − reserved − unavailable**. Expected incoming stock is tracked separately.

- **Purchasing.** A buyer submits a purchase order for a different authorized operator to approve. Posting a GRN adds good units to available stock, puts accepted damaged units in unavailable stock, and excludes rejected units from physical stock. A purchase order can be received in batches.
- **Transfers.** Approval reserves units at the source. Dispatch deducts them from the source and records incoming stock at the destination. The receiving warehouse records good, damaged, and missing units.
- **Projects.** A BOM lists required SKUs, quantities, and due dates. A reservation holds warehouse availability, an allocation prepares some or all of that reservation for shipment, and dispatch consumes the reservation and reduces physical stock. Readiness measures how much of the remaining requirement is covered by active reservations. Expected purchase deliveries appear as planning information. A supplier's promised date takes precedence when available.
- **Sales.** An accepted quotation can be converted to a sales order, or staff can create one directly. Confirming the order reserves stock. Shipping deducts physical stock and reduces the reservation. Orders support partial shipments and delivery tracking.
- **Planning.** Forecasts use up to eight weeks of outbound stock history. Restock suggestions also use visible project shortages, lead times, and reorder levels. Technical recommendations compare specifications and support an engineering decision before a BOM line is changed.

## Run locally

### Prerequisites

- Java 21 and Maven 3.6.3 or later.
- Node.js 22.13 or later and npm.
- MySQL 8.4. Docker with the Compose plugin can start the database defined in this repository.
- OpenSSL to generate keys. Python 3 is needed for the development token script and integration tests.

### 1. Configure the environment

Clone the repository if you do not have a checkout yet.

```sh
git clone https://github.com/tanmay-bit-glitch/Soledify-Inventory-Management-System.git
cd Soledify-Inventory-Management-System
```

From the project root, create a local configuration file if you do not already have one.

```sh
test -f .env || cp .env.example .env
openssl rand -hex 32
openssl rand -hex 32
```

Put the generated values in `AUTH_JWT_SIGNING_KEY` and `WAREHOUSE_DEV_SIGNING_KEY`. Use a distinct value for each key. Set the database credentials and fill in all three `SOLEDIFY_BOOTSTRAP_ADMIN_*` account fields for the first sign-in. The bootstrap password must be at least 12 characters. Bootstrap runs when no administrator exists. Keep local passwords and signing keys in the ignored `.env` file. [Environment template](.env.example)

| Variable | Purpose |
| --- | --- |
| `DB_PORT`, `DB_USER`, `DB_PASSWORD` | Application connection to the `soledify` database. The default local port is `3307`. |
| `MYSQL_ROOT_PASSWORD` | Root password used when Compose initializes the database. |
| `AUTH_JWT_SIGNING_KEY` | Signs tokens for database-backed accounts. |
| `WAREHOUSE_DEV_SIGNING_KEY` | Signs development access tokens accepted by the `dev` profile. |
| `SOLEDIFY_BOOTSTRAP_ADMIN_USERNAME`, `SOLEDIFY_BOOTSTRAP_ADMIN_EMAIL`, `SOLEDIFY_BOOTSTRAP_ADMIN_PASSWORD` | Credentials for the first local administrator. |
| `WAREHOUSE_CURRENCY`, `SOLEDIFY_READINESS_ZONE` | Currency and planning time zone. The defaults are `INR` and `Asia/Kolkata`. |

### 2. Start the database

```sh
docker compose up -d --wait db
```

Compose binds MySQL to `127.0.0.1:3307` and stores its data in the `mysql-data` volume. If you already run MySQL 8.4, create the `soledify` database, grant the application user schema and data access, and match the connection settings in `.env`.

### 3. Start the API

Start the API from the project root in a second terminal.

```sh
cd backend
SPRING_PROFILES_ACTIVE=dev mvn spring-boot:run
```

Flyway applies the schema migrations. The `dev` profile also loads fictional solar project, warehouse, supplier, and customer records.

### 4. Start the frontend

Start the frontend from the project root in a third terminal.

```sh
cd frontend
npm ci
npm run dev
```

Open the workspace and sign in with your bootstrap administrator account. Follow the password update prompt on first sign-in. Vite forwards `/api` requests to the local backend. [Soledify workspace](http://127.0.0.1:5173/) · [API health](http://127.0.0.1:8080/api/health) · [Swagger UI](http://127.0.0.1:8080/swagger-ui.html)

For the development-token workflow, run this from the project root and paste the output into **Development access token** on the sign-in page.

```sh
python3 scripts/warehouse_token.py
```

## Demo walkthrough

This walkthrough uses the fictional `DEMO-PV550` solar panel, **Pune Solar Depot** (`DEMO-PNQ`), and receiving bin `BIN-01`. The seeded project is **Pune rooftop installation** (`DEMO-ROOF`), and the seeded customer is **Example Solar Cooperative** (`DEMO-C01`).

1. **Order 10 panels.** In **Purchase Orders**, create a draft for **SunPeak Solar Supply Pvt Ltd** and **Pune Solar Depot**. Add 10 × `DEMO-PV550` at ₹8,950 each and enter an expected delivery date. Submit the draft.
2. **Approve the order.** Sign in as a different user with purchase-order approval permission and access to Pune. A **Procurement Manager** assigned to Pune qualifies. The creator cannot approve their own order.
3. **Receive all 10.** In **Goods Receipts** → **Record GRN**, select the approved PO, Pune, and `BIN-01`. Enter 10 good, 0 damaged, and 0 rejected. Post the receipt. The PO becomes **Received**, and the ledger gains a `RECEIPT +10` entry.
4. **Dispatch 6 to the project.** Open **Pune rooftop installation** → **Stock reservations**. Reserve 6 from the `DEMO-PV550` BOM line and Pune `BIN-01`. In **Material allocations**, allocate the 6 reserved panels, select the allocation, then dispatch 6. Check **Dispatches** and the `PROJECT_DISPATCH −6` ledger entry.
5. **Ship 4 to the customer.** In **Sales Orders**, create an order for **Example Solar Cooperative** from Pune. Add 4 × `DEMO-PV550`, for example at ₹10,500 each. Confirm the order and ship all 4. Check the **Shipped** status and the `SALE −4` ledger entry.

Filter **Inventory** → **Movement ledger** by Pune and `DEMO-PV550`. On a fresh sample database, the bin starts at 180 physical and 115 available, reaches 190 physical and 125 available after receipt, and finishes at 180 physical and 115 available after the two shipments.

## Architecture

Soledify is a modular monolith. The **React 19 and TypeScript** frontend uses Vite and Tailwind CSS. It calls the **Java 21 and Spring Boot 3.5** REST API. The backend uses **Spring Security** for authentication and authorization, **JdbcClient** to query **MySQL 8.4**, and **Flyway** to manage the schema.

Purchasing, transfers, project dispatch, and sales call the shared `InventoryStockService`. A project dispatch, its stock update, and its movement entry commit together in one database transaction. Warehouse and stock-row locks help prevent competing requests from spending the same units. Supported write endpoints use idempotency keys so a retry can return the original result without repeating the stock change. [Architecture and data relationships](docs/architecture.md) · [API and retry behavior](docs/api.md)

```text
backend/                    Spring Boot API, business logic, migrations, and Java tests
frontend/src/               React screens for operations, reports, portals, and admin
frontend/tests/             Playwright browser tests
scripts/                    Development tokens, API tests, and the isolated stack runner
docs/                       Architecture, API reference, and workflow guides
compose.yaml                Local MySQL service
```

## Roles and access

Permissions control **what a user can do**. Warehouse and project assignments control **which records they can access**. The backend checks both. Inventory cost and audit-log access have separate permissions.

| Seeded role | Typical access |
| --- | --- |
| Super Admin | User and role administration, all scopes, and stock correction approval |
| Inventory Manager | Catalogue and stock reads, plus requests for stock corrections |
| Warehouse Manager | Warehouse and bin operations and transfer workflows in assigned warehouses |
| Project Manager | Project planning, BOMs, stock reservations, and engineering reviews in assigned scopes |
| Procurement Manager | Supplier, purchase-order, and goods-receipt workflows |
| Sales Executive | Customer, quotation, and sales-order workflows |
| Management / Viewer | Read-only operations views within assigned scopes |

A stock correction requires approval from a second operator with review permission. Administrators can assign additional permissions through custom roles. [Role and permission migrations](backend/src/main/resources/db/migration/)

## Database upgrades

Flyway migrations `V1`–`V16` are the original published sequence. `V17`–`V24` add identity and roles, audit logging, catalogue lifecycle, the inventory ledger, employee links, stock adjustments, and a reconciliation of open sales and transfer quantities. The upgrade retains existing sales reservations and removes their share from the outgoing transfer counter.

A database created from the older experimental `feature/core-inventory` sequence has conflicting Flyway versions. For an experimental database with records to retain, export and reconcile the data against the integrated schema before moving it. Use a fresh database for disposable experimental data. [Migration verification](docs/integration-phase-10.md#what-the-cross-module-tests-verify)

## Testing

From the project root, run the backend suite and frontend checks.

```sh
(cd backend && mvn test)
(cd frontend && npm ci && npm run typecheck && npm run lint && npm run build)
```

For the full integration suite, install Playwright Chromium and use an unpacked MySQL 8.4 server distribution with a MySQL-compatible client.

```sh
(cd frontend && npx playwright install chromium)
MYSQL_BASE_DIR=/path/to/mysql-8.4 bash scripts/test_local_stack.sh
```

The full runner creates disposable databases, tests populated schema upgrades, and runs the Java, Python API, Node API, and browser suites. It also checks cross-module stock balances, approval rules, dispatch rollback, and safe retry. [Full test setup and options](docs/integration-phase-10.md#run-the-full-check)

## More documentation

- Warehouse setup, transfers, and project material flow. [Architecture](docs/architecture.md)
- Endpoints, authorization, and write retry behavior. [API guide](docs/api.md)
- A warehouse-to-project transfer demo and sample records. [Project handoff](docs/member-3-handoff.md)
- Design and integration history. [Core development roadmap](docs/member-1/member-1-master-development-roadmap.md) · [Integration audit](docs/member-1/integration-compatibility-audit.md)

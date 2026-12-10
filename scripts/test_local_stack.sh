#!/usr/bin/env bash
set -euo pipefail
umask 077

workspace=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
: "${MYSQL_BASE_DIR:?Set MYSQL_BASE_DIR to an unpacked MySQL 8.4 distribution.}"
mysql_server="$MYSQL_BASE_DIR/bin/mysqld"
if [[ ! -x "$mysql_server" ]]; then
  printf 'MySQL server was not found at %s\n' "$mysql_server" >&2
  exit 1
fi

run_dir=$(mktemp -d "${TMPDIR:-/tmp}/soledify-integration.XXXXXXXX")
printf 'Integration logs and disposable data directory: %s\n' "$run_dir"
export DB_PORT=${SOLEDIFY_TEST_DB_PORT:-33381}
export SERVER_PORT=${SOLEDIFY_TEST_API_PORT:-18091}
web_port=${SOLEDIFY_TEST_WEB_PORT:-15191}
export DB_USER=soledify_test
export DB_PASSWORD=$(openssl rand -hex 24)
export WAREHOUSE_DEV_SIGNING_KEY=$(openssl rand -hex 32)
export AUTH_JWT_SIGNING_KEY=$(openssl rand -hex 32)
unset SOLEDIFY_BOOTSTRAP_ADMIN_USERNAME SOLEDIFY_BOOTSTRAP_ADMIN_EMAIL SOLEDIFY_BOOTSTRAP_ADMIN_PASSWORD
export JWT_ISSUER= JWT_AUDIENCE=soledify-warehouse
export WAREHOUSE_CURRENCY=INR SOLEDIFY_READINESS_ZONE=Asia/Kolkata
export RESERVATION_EXPIRY_CHECK_MS=250 SOLEDIFY_READINESS_WARNING_DAYS=7 SOLEDIFY_PLANNING_DEFAULT_LEAD_DAYS=14
export PYTHONDONTWRITEBYTECODE=1
export SOLEDIFY_API_ORIGIN="http://127.0.0.1:$SERVER_PORT"
export WAREHOUSE_API_ORIGIN="$SOLEDIFY_API_ORIGIN"
export WAREHOUSE_WEB_ORIGIN="http://127.0.0.1:$web_port"
export SOLEDIFY_TEST_DB_SOCKET="$run_dir/mysql.sock"
export SOLEDIFY_TEST_MYSQL_CLIENT=${MYSQL_CLIENT:-mysql}
export SOLEDIFY_MYSQL_CLI="$SOLEDIFY_TEST_MYSQL_CLIENT"
export SOLEDIFY_TEST_AUTH_DB_NAME=soledify_api_test
export SOLEDIFY_TEST_AUTH_DB_PORT="$DB_PORT" SOLEDIFY_TEST_AUTH_DB_USER="$DB_USER" SOLEDIFY_TEST_AUTH_DB_PASSWORD="$DB_PASSWORD"
export AUTH_ALLOWED_ORIGINS="http://127.0.0.1:5173,http://localhost:5173,$WAREHOUSE_WEB_ORIGIN"
export SPRING_CONFIG_IMPORT=optional:file:/nonexistent-soledify-integration.env

cleanup() {
  local result=$?
  for pid in ${web_pid:-} ${api_pid:-} ${db_pid:-}; do kill "$pid" 2>/dev/null || true; done
  for pid in ${web_pid:-} ${api_pid:-} ${db_pid:-}; do wait "$pid" 2>/dev/null || true; done
  if ((result)); then
    for log in "$run_dir"/*.log; do
      if [[ -f "$log" ]]; then tail -n 20 "$log"; fi
    done
  fi
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

wait_for() {
  local pid=$1
  shift
  for attempt in {1..40}; do
    if ! kill -0 "$pid" 2>/dev/null; then return 1; fi
    if "$@" 2>/dev/null; then return 0; fi
    sleep 1
  done
  return 1
}

python3 - "$DB_PORT" "$SERVER_PORT" "$web_port" <<'PY'
import socket
import sys
ports = [int(arg) for arg in sys.argv[1:]]
if len(set(ports)) != len(ports):
    raise SystemExit("Select three distinct local test ports.")
for port in ports:
    with socket.socket() as probe:
        probe.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        try:
            probe.bind(("127.0.0.1", port))
        except OSError as error:
            raise SystemExit(f"Local test port {port} is unavailable: {error}") from error
PY

cd "$workspace/backend"
"${SOLEDIFY_MAVEN:-mvn}" -B -DskipTests clean package
cd "$workspace/frontend"
npm run typecheck
npm run lint
npm run build

"$mysql_server" --no-defaults --basedir="$MYSQL_BASE_DIR" --datadir="$run_dir/data" --initialize-insecure >"$run_dir/mysql-init.log" 2>&1
"$mysql_server" --no-defaults --basedir="$MYSQL_BASE_DIR" --datadir="$run_dir/data" --socket="$SOLEDIFY_TEST_DB_SOCKET" \
  --pid-file="$run_dir/mysql.pid" --bind-address=127.0.0.1 --port="$DB_PORT" --mysqlx=OFF >"$run_dir/mysql.log" 2>&1 &
db_pid=$!
admin=("$SOLEDIFY_TEST_MYSQL_CLIENT" --no-defaults --protocol=socket --socket="$SOLEDIFY_TEST_DB_SOCKET" -u root -N)
wait_for "$db_pid" "${admin[@]}" -e 'SELECT VERSION()'
"${admin[@]}" <<SQL
CREATE DATABASE soledify_api_test;
CREATE DATABASE soledify_auth_test;
CREATE DATABASE soledify_browser;
CREATE DATABASE soledify_upgrade;
CREATE DATABASE soledify_published_upgrade;
CREATE USER '$DB_USER'@'127.0.0.1' IDENTIFIED BY '$DB_PASSWORD';
GRANT ALL ON soledify_api_test.* TO '$DB_USER'@'127.0.0.1';
GRANT ALL ON soledify_auth_test.* TO '$DB_USER'@'127.0.0.1';
GRANT ALL ON soledify_browser.* TO '$DB_USER'@'127.0.0.1';
GRANT ALL ON soledify_published_upgrade.* TO '$DB_USER'@'127.0.0.1';
GRANT ALL ON soledify_upgrade.* TO '$DB_USER'@'127.0.0.1';
SQL

start_api() {
  local database=$1 profile=$2 target=$3 stage=$4
  (
    cd "$run_dir"
    exec env SPRING_CONFIG_IMPORT=optional:file:/nonexistent-soledify-integration.env SPRING_PROFILES_ACTIVE="$profile" \
      SPRING_FLYWAY_TARGET="$target" SPRING_DATASOURCE_URL="jdbc:mysql://127.0.0.1:$DB_PORT/$database" \
      java -jar "$workspace/backend/target/soledify-api-0.1.0-SNAPSHOT.jar"
  ) >"$run_dir/$stage.log" 2>&1 &
  api_pid=$!
  wait_for "$api_pid" curl -fsS --max-time 2 "$SOLEDIFY_API_ORIGIN/api/health"
  printf '\n'
}

stop_api() {
  kill "$api_pid"
  wait "$api_pid" || true
  unset api_pid
}

start_api soledify_upgrade default 8 migration-v8
"${admin[@]}" soledify_upgrade < "$workspace/scripts/integration_upgrade_fixture.sql"
stop_api
start_api soledify_upgrade default latest migration-latest
cd "$workspace"
python3 scripts/check_upgrade.py
stop_api
start_api soledify_published_upgrade default 16 migration-published
"${admin[@]}" soledify_published_upgrade < "$workspace/scripts/integration_upgrade_fixture.sql"
"${admin[@]}" soledify_published_upgrade < "$workspace/scripts/integration_published_upgrade_fixture.sql"
published_snapshot() {
  "${admin[@]}" soledify_published_upgrade <<'SQL'
SELECT version, description, checksum FROM flyway_schema_history WHERE CAST(version AS UNSIGNED) <= 16 ORDER BY installed_rank;
SELECT id, physical, unavailable, reserved FROM warehouse_inventory_positions;
SELECT po.id, po.status, i.quantity, i.received_quantity FROM purchase_orders po JOIN purchase_order_items i ON i.purchase_order_id=po.id;
SELECT id, code, company_name FROM customers;
SELECT so.id, so.order_number, so.status, i.quantity FROM sales_orders so JOIN sales_order_items i ON i.sales_order_id=so.id;
SELECT id, subject FROM employees;
SELECT sales_order_item_id, position_id, quantity, shipped_quantity FROM sales_order_allocations;
SELECT transfer_id, source_position_id, quantity FROM stock_transfer_items;
SELECT id, code FROM projects;
SQL
}
published_snapshot > "$run_dir/published-before.txt"
test "$("${admin[@]}" soledify_published_upgrade -e 'SELECT outgoing FROM warehouse_inventory_positions WHERE id=1')" = "4.000"
stop_api
start_api soledify_published_upgrade default latest migration-published-upgrade
published_snapshot > "$run_dir/published-after.txt"
diff -u "$run_dir/published-before.txt" "$run_dir/published-after.txt"
test "$("${admin[@]}" soledify_published_upgrade -e 'SELECT outgoing FROM warehouse_inventory_positions WHERE id=1')" = "2.000"
printf 'Published migrations, inventory, procurement, sales, and project fixtures preserved.\n'
stop_api

(
  cd "$workspace/backend"
  SPRING_PROFILES_ACTIVE=dev SPRING_DATASOURCE_URL="jdbc:mysql://127.0.0.1:$DB_PORT/soledify_auth_test" \
    SOLEDIFY_MYSQL_IT=true "${SOLEDIFY_MAVEN:-mvn}" -B test
)
start_api soledify_api_test dev latest development
python3 -m unittest discover -s scripts -p 'test_*_api.py' -v
node --test scripts/test_member2_api.mjs
stop_api

export SOLEDIFY_BOOTSTRAP_ADMIN_USERNAME=soledify_browser_admin
export SOLEDIFY_BOOTSTRAP_ADMIN_EMAIL=soledify_browser_admin@example.org
export SOLEDIFY_BOOTSTRAP_ADMIN_PASSWORD=$(openssl rand -hex 20)
export SOLEDIFY_E2E_AUTH_USER="$SOLEDIFY_BOOTSTRAP_ADMIN_USERNAME" SOLEDIFY_E2E_AUTH_PASSWORD="$SOLEDIFY_BOOTSTRAP_ADMIN_PASSWORD"
start_api soledify_browser dev latest browser
export SOLEDIFY_E2E_INV_SKU=DEMO-INV10
pune=$("${admin[@]}" soledify_browser -e "SELECT id FROM warehouses WHERE code = 'DEMO-PNQ'")
mint_token() {
  PYTHONPATH="$workspace/scripts" python3 - "$@" <<'PYTHON'
import sys
from warehouse_token import settings, token

settings = settings()
subject, warehouse, *permissions = sys.argv[1:]
ids = [int(warehouse)] if warehouse else []
print(token(settings["WAREHOUSE_DEV_SIGNING_KEY"], subject=subject,
            audience=settings["JWT_AUDIENCE"], permissions=permissions, warehouse_ids=ids))
PYTHON
}
export SOLEDIFY_E2E_OUTSIDER_TOKEN=$(mint_token browser-warehouse-reader '' warehouse.read warehouse.all)
export SOLEDIFY_E2E_INV_READ_TOKEN=$(mint_token browser-inventory-reader "$pune" inventory.read)
export SOLEDIFY_E2E_INV_COST_TOKEN=$(mint_token browser-inventory-cost "$pune" inventory.read inventory.cost.read)
export SOLEDIFY_E2E_CATALOG_READ_TOKEN=$(mint_token browser-catalog-reader '' catalog.read)
export SOLEDIFY_E2E_CATALOG_MANAGE_TOKEN=$(mint_token browser-catalog-manager '' catalog.read catalog.manage)
export WAREHOUSE_E2E_COST_READER_TOKEN=$(mint_token browser-warehouse-cost '' warehouse.read warehouse.all inventory.cost.read)
export SOLEDIFY_E2E_ADJUST_MAKER_TOKEN=$(mint_token browser-adjust-maker "$pune" inventory.read inventory.adjust)
export SOLEDIFY_E2E_ADJUST_CHECKER_TOKEN=$(mint_token browser-adjust-checker "$pune" inventory.read inventory.adjust.approve)

export WAREHOUSE_E2E_MANAGER_TOKEN=$(python3 scripts/warehouse_token.py)
export WAREHOUSE_E2E_APPROVER_TOKEN=$(python3 scripts/warehouse_token.py --subject dev-warehouse-approver)
export WAREHOUSE_E2E_READER_TOKEN=$(python3 scripts/warehouse_token.py --read-only)
export SOLEDIFY_E2E_PROJECT_TOKEN=$(python3 scripts/warehouse_token.py --projects-only)
cd frontend
node node_modules/vite/bin/vite.js --port "$web_port" --strictPort >"$run_dir/frontend.log" 2>&1 &
web_pid=$!
wait_for "$web_pid" curl -fsS --max-time 2 -o /dev/null "$WAREHOUSE_WEB_ORIGIN/"
npm run test:e2e -- --workers=2 --output="$run_dir/playwright-results"

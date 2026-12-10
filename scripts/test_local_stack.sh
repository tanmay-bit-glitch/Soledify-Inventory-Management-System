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
export JWT_ISSUER= JWT_AUDIENCE=soledify-warehouse
export WAREHOUSE_CURRENCY=INR SOLEDIFY_READINESS_ZONE=Asia/Kolkata
export RESERVATION_EXPIRY_CHECK_MS=250 SOLEDIFY_READINESS_WARNING_DAYS=7 SOLEDIFY_PLANNING_DEFAULT_LEAD_DAYS=14
export PYTHONDONTWRITEBYTECODE=1
export SOLEDIFY_API_ORIGIN="http://127.0.0.1:$SERVER_PORT"
export WAREHOUSE_API_ORIGIN="$SOLEDIFY_API_ORIGIN"
export WAREHOUSE_WEB_ORIGIN="http://127.0.0.1:$web_port"
export SOLEDIFY_TEST_DB_SOCKET="$run_dir/mysql.sock"
export SOLEDIFY_TEST_MYSQL_CLIENT=${MYSQL_CLIENT:-mysql}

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
"${SOLEDIFY_MAVEN:-mvn}" -B package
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
CREATE DATABASE soledify;
CREATE DATABASE soledify_upgrade;
CREATE USER '$DB_USER'@'127.0.0.1' IDENTIFIED BY '$DB_PASSWORD';
GRANT ALL ON soledify.* TO '$DB_USER'@'127.0.0.1';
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
start_api soledify dev latest development
python3 -m unittest discover -s scripts -p 'test_*_api.py' -v

export WAREHOUSE_E2E_MANAGER_TOKEN=$(python3 scripts/warehouse_token.py)
export WAREHOUSE_E2E_APPROVER_TOKEN=$(python3 scripts/warehouse_token.py --subject dev-warehouse-approver)
export WAREHOUSE_E2E_READER_TOKEN=$(python3 scripts/warehouse_token.py --read-only)
export SOLEDIFY_E2E_PROJECT_TOKEN=$(python3 scripts/warehouse_token.py --projects-only)
cd frontend
node node_modules/vite/bin/vite.js --port "$web_port" --strictPort >"$run_dir/frontend.log" 2>&1 &
web_pid=$!
wait_for "$web_pid" curl -fsS --max-time 2 -o /dev/null "$WAREHOUSE_WEB_ORIGIN/"
npm run test:e2e

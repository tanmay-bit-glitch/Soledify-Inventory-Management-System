"""Verify that the disposable V8 fixture survived the latest Flyway migration."""
import os
from pathlib import Path
import subprocess

from test_warehouse_api import call, signed


def query(sql):
    return subprocess.check_output(
        [os.environ["SOLEDIFY_TEST_MYSQL_CLIENT"], "--no-defaults", "--protocol=socket",
         "--socket=" + os.environ["SOLEDIFY_TEST_DB_SOCKET"], "-u", "root", "-N", "soledify_upgrade", "-e", sql],
        text=True,
    ).strip()


def main():
    migrations = query("SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank").splitlines()
    directory = Path(__file__).resolve().parents[1] / "backend/src/main/resources/db/migration"
    expected = sorted((int(path.name.split("__")[0][1:]) for path in directory.glob("V*__*.sql")))
    assert migrations == list(map(str, expected)), migrations
    assert query("SELECT COUNT(*) FROM projects WHERE code LIKE 'DEMO-%'") == "0"
    assert query("SELECT physical,unavailable,reserved FROM warehouse_inventory_positions") == "20.000\t2.000\t4.000"
    assert query("SELECT status,quantity-dispatched_quantity FROM material_allocations") == "ALLOCATED\t3.000"
    assert query("SELECT readiness_weight,valid_reserved,shortage FROM project_material_coverage") == "1.000\t4.000\t4.000"
    assert query("SELECT observed_demand,active_weeks FROM demand_forecasts") == "2.000\t1"
    assert query("SELECT quantity FROM material_dispatch_items") == "2.000"
    status, error, _ = call("GET", "/api/workspace", signed(["warehouse.read","warehouse.all"]))
    assert status == 401, (status, error)
    print(f"V8 to V{expected[-1]} upgrade preserved the fixture. The default profile rejected the development token.")


if __name__ == "__main__":
    main()

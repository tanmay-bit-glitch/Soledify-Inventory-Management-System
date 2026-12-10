"""HTTP API tests for Member 1 Phase 3 read-only Core Inventory endpoints against soledify_auth_test."""

import json
import os
import subprocess
import unittest
import urllib.error
import urllib.request
import uuid

from test_warehouse_api import CONFIG, ORIGIN, call
from warehouse_token import token as mint_dev_token

MYSQL_EXE = os.getenv("SOLEDIFY_MYSQL_CLI", r"C:\Program Files\MySQL\MySQL Server 26.10\bin\mysql.exe")
DB_PORT = os.getenv("SOLEDIFY_TEST_AUTH_DB_PORT", "3307")
DB_NAME = os.getenv("SOLEDIFY_TEST_AUTH_DB_NAME", "soledify_auth_test")
DB_USER = os.getenv("SOLEDIFY_TEST_AUTH_DB_USER", CONFIG.get("DB_USER", "soledify"))
DB_PASS = os.getenv("SOLEDIFY_TEST_AUTH_DB_PASSWORD", CONFIG.get("DB_PASSWORD", ""))


def mysql_exec(sql):
    if DB_PORT == "3306" or DB_NAME == "soledify":
        raise RuntimeError("Refusing to run test SQL against port 3306 or main soledify database.")
    env = os.environ.copy()
    env["MYSQL_PWD"] = DB_PASS
    result = subprocess.run(
        [MYSQL_EXE, "-h", "127.0.0.1", "-P", str(DB_PORT), "-u", DB_USER, "-D", DB_NAME, "-N", "-e", sql],
        env=env, capture_output=True, text=True, check=True)
    return result.stdout.strip()


def http_call(method, path, body=None, bearer=None):
    hdrs = {}
    if bearer:
        hdrs["Authorization"] = f"Bearer {bearer}"
    if body is not None:
        hdrs["Content-Type"] = "application/json"
    req = urllib.request.Request(
        ORIGIN + path,
        method=method,
        headers=hdrs,
        data=json.dumps(body).encode() if body is not None else None,
    )
    try:
        resp = urllib.request.urlopen(req, timeout=10)
    except urllib.error.HTTPError as err:
        resp = err
    with resp:
        raw = resp.read().decode()
        ct = resp.headers.get_content_type()
        parsed = json.loads(raw) if "json" in ct and raw else raw
        return resp.status, parsed


def dev_token(permissions, warehouse_ids=(), subject="inv-tester"):
    return mint_dev_token(
        CONFIG["WAREHOUSE_DEV_SIGNING_KEY"],
        subject=subject,
        audience=CONFIG.get("JWT_AUDIENCE", "soledify-warehouse"),
        permissions=permissions,
        warehouse_ids=warehouse_ids,
    )


class InventoryApiTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tag = uuid.uuid4().hex[:8].upper()
        cls.wh_ids = []
        cls.cat_ids = []
        cls.prod_ids = []
        cls.var_ids = []

        # Create 2 warehouses + bins + catalogue product/variants + stock positions + movements
        for suffix in ("A", "B"):
            wh_code = f"INVAPI-{suffix}-{cls.tag}"
            mysql_exec(
                f"INSERT INTO warehouses (code, name, address, city, region, postal_code, country) "
                f"VALUES ('{wh_code}', 'Inventory API {suffix}', 'Plot {suffix}', 'Pune', 'MH', '411001', 'India');"
            )
            wid = int(mysql_exec(f"SELECT id FROM warehouses WHERE code='{wh_code}';"))
            cls.wh_ids.append(wid)
            mysql_exec(f"INSERT INTO warehouse_locations (warehouse_id, code, name, kind) VALUES ({wid}, 'ZONE-I', 'Zone', 'ZONE');")
            zid = int(mysql_exec(f"SELECT id FROM warehouse_locations WHERE warehouse_id={wid} AND code='ZONE-I';"))
            mysql_exec(f"INSERT INTO warehouse_locations (warehouse_id, parent_id, code, name, kind) VALUES ({wid}, {zid}, 'RACK-I', 'Rack', 'RACK');")
            rid = int(mysql_exec(f"SELECT id FROM warehouse_locations WHERE warehouse_id={wid} AND code='RACK-I';"))
            mysql_exec(f"INSERT INTO warehouse_locations (warehouse_id, parent_id, code, name, kind) VALUES ({wid}, {rid}, 'BIN-I', 'Bin', 'BIN');")

        cls.wh_a, cls.wh_b = cls.wh_ids
        cls.bin_a = int(mysql_exec(f"SELECT id FROM warehouse_locations WHERE warehouse_id={cls.wh_a} AND code='BIN-I';"))
        cls.bin_b = int(mysql_exec(f"SELECT id FROM warehouse_locations WHERE warehouse_id={cls.wh_b} AND code='BIN-I';"))

        mysql_exec(f"INSERT INTO categories (name) VALUES ('INVAPI Cat {cls.tag}');")
        cid = int(mysql_exec(f"SELECT id FROM categories WHERE name='INVAPI Cat {cls.tag}';"))
        cls.cat_ids.append(cid)
        mysql_exec(f"INSERT INTO products (category_id, name, description) VALUES ({cid}, 'INVAPI Panel {cls.tag}', 'API fixture');")
        pid = int(mysql_exec(f"SELECT id FROM products WHERE category_id={cid} AND name='INVAPI Panel {cls.tag}';"))
        cls.prod_ids.append(pid)

        mysql_exec(f"INSERT INTO product_variants (product_id, sku, inventory_unit) VALUES ({pid}, 'INVAPI-SKU-{cls.tag}', 'each');")
        cls.var_id = int(mysql_exec(f"SELECT id FROM product_variants WHERE sku='INVAPI-SKU-{cls.tag}';"))
        cls.var_ids.append(cls.var_id)

        mysql_exec(
            f"INSERT INTO warehouse_inventory_positions (warehouse_id, location_id, variant_id, physical, unavailable, reserved, reorder_level, unit_cost) "
            f"VALUES ({cls.wh_a}, {cls.bin_a}, {cls.var_id}, 30.000, 2.000, 8.000, 25.000, 5000.00), "
            f"({cls.wh_b}, {cls.bin_b}, {cls.var_id}, 15.000, 0.000, 5.000, 2.000, 5000.00);"
        )
        pos_a = int(mysql_exec(f"SELECT id FROM warehouse_inventory_positions WHERE warehouse_id={cls.wh_a} AND variant_id={cls.var_id};"))
        pos_b = int(mysql_exec(f"SELECT id FROM warehouse_inventory_positions WHERE warehouse_id={cls.wh_b} AND variant_id={cls.var_id};"))
        mysql_exec(
            f"INSERT INTO warehouse_stock_movements (position_id, movement_type, quantity_delta, reference, actor) VALUES "
            f"({pos_a}, 'RECEIPT', 30.000, 'GRN-A-{cls.tag}', 'usr-seed'), "
            f"({pos_b}, 'SALE', -5.000, 'SO-B-{cls.tag}', 'usr-seed');"
        )

        cls.warehouse_read_only = dev_token(["warehouse.read"], warehouse_ids=[cls.wh_a])
        cls.inv_scoped = dev_token(["inventory.read"], warehouse_ids=[cls.wh_a])
        cls.inv_scoped_cost = dev_token(["inventory.read", "inventory.cost.read"], warehouse_ids=[cls.wh_a])
        cls.inv_global_cost = dev_token(["inventory.read", "warehouse.all", "inventory.cost.read"])

    @classmethod
    def tearDownClass(cls):
        if cls.wh_ids:
            whs = ",".join(str(i) for i in cls.wh_ids)
            mysql_exec(
                f"DELETE FROM stock_adjustment_requests WHERE position_id IN "
                f"(SELECT id FROM warehouse_inventory_positions WHERE warehouse_id IN ({whs}));"
                f"DELETE FROM warehouse_stock_movements WHERE position_id IN "
                f"(SELECT id FROM warehouse_inventory_positions WHERE warehouse_id IN ({whs}));"
                f"DELETE FROM warehouse_inventory_positions WHERE warehouse_id IN ({whs});"
                f"DELETE FROM warehouse_locations WHERE warehouse_id IN ({whs}) AND kind = 'BIN';"
                f"DELETE FROM warehouse_locations WHERE warehouse_id IN ({whs}) AND kind = 'RACK';"
                f"DELETE FROM warehouse_locations WHERE warehouse_id IN ({whs}) AND kind = 'ZONE';"
                f"DELETE FROM warehouses WHERE id IN ({whs});"
            )
        if cls.var_ids:
            mysql_exec(f"DELETE FROM product_variants WHERE id IN ({','.join(map(str, cls.var_ids))});")
        if cls.prod_ids:
            mysql_exec(f"DELETE FROM products WHERE id IN ({','.join(map(str, cls.prod_ids))});")
        if cls.cat_ids:
            mysql_exec(f"DELETE FROM categories WHERE id IN ({','.join(map(str, cls.cat_ids))});")

    def test_01_permissions_scope_and_cost_redaction(self):
        self.assertEqual(http_call("GET", "/api/inventory/positions")[0], 401)
        # warehouse.read does NOT grant /api/inventory access (DEC-05 / DEC-10)
        self.assertEqual(http_call("GET", "/api/inventory/positions", bearer=self.warehouse_read_only)[0], 403)
        self.assertEqual(http_call("GET", "/api/inventory/movements", bearer=self.warehouse_read_only)[0], 403)

        # Out-of-scope warehouse & location fail cleanly with 404
        self.assertEqual(
            http_call("GET", f"/api/inventory/positions/warehouses/{self.wh_b}", bearer=self.inv_scoped)[0], 404
        )
        self.assertEqual(
            http_call("GET", f"/api/inventory/positions/locations/{self.bin_b}", bearer=self.inv_scoped)[0], 404
        )

        # Scoped inventory.read without inventory.cost.read redacts unitCost, inventoryValue & summary totalInventoryValue
        st_sum, sum_redacted = http_call("GET", "/api/inventory/summary", bearer=self.inv_scoped)
        self.assertEqual(st_sum, 200)
        self.assertTrue(sum_redacted["costRedacted"])
        self.assertIsNone(sum_redacted["totalInventoryValue"])
        self.assertEqual(sum_redacted["positionCount"], 1)
        self.assertEqual(sum_redacted["totalAvailable"], 20.0)

        st_pos, pos_redacted = http_call(
            "GET", f"/api/inventory/positions?search=INVAPI-SKU-{self.tag}", bearer=self.inv_scoped
        )
        self.assertEqual(st_pos, 200)
        self.assertEqual(pos_redacted["total"], 1)
        item = pos_redacted["items"][0]
        self.assertEqual(item["available"], 20.0)
        self.assertTrue(item["belowReorder"])
        self.assertTrue(item["costRedacted"])
        self.assertIsNone(item["unitCost"])
        self.assertIsNone(item["inventoryValue"])

        # With inventory.cost.read -> valuation fields serialized
        st_cost, sum_cost = http_call("GET", "/api/inventory/summary", bearer=self.inv_scoped_cost)
        self.assertEqual(st_cost, 200)
        self.assertFalse(sum_cost["costRedacted"])
        self.assertEqual(sum_cost["totalInventoryValue"], 150000.0)

    def test_02_variant_availability_location_low_stock_and_movement_filters(self):
        # Global + cost token sees both warehouse positions for variantId
        st_v, v_avail = http_call(
            "GET", f"/api/inventory/positions/variants/{self.var_id}", bearer=self.inv_global_cost
        )
        self.assertEqual(st_v, 200)
        self.assertEqual(v_avail["totalPhysical"], 45.0)
        self.assertEqual(v_avail["totalReserved"], 13.0)
        self.assertEqual(v_avail["totalUnavailable"], 2.0)
        self.assertEqual(v_avail["totalAvailable"], 30.0)
        self.assertEqual(len(v_avail["positions"]), 2)

        # Low-stock & location filters
        st_ls, ls = http_call(
            "GET", f"/api/inventory/positions/low-stock?warehouseId={self.wh_a}", bearer=self.inv_scoped
        )
        self.assertEqual(st_ls, 200)
        self.assertEqual(ls["total"], 1)

        st_loc, loc = http_call(
            "GET", f"/api/inventory/positions/locations/{self.bin_a}", bearer=self.inv_scoped
        )
        self.assertEqual(st_loc, 200)
        self.assertEqual(loc["total"], 1)

        # Movements filtering by movementType=SALE, search, & invalid filter -> 400
        self.assertEqual(
            http_call("GET", "/api/inventory/movements?movementType=NOT_REAL", bearer=self.inv_global_cost)[0], 400
        )
        st_m, m_sale = http_call(
            "GET", f"/api/inventory/movements?movementType=SALE&search={self.tag}", bearer=self.inv_global_cost
        )
        self.assertEqual(st_m, 200)
        self.assertEqual(m_sale["total"], 1)
        self.assertEqual(m_sale["items"][0]["quantityDelta"], -5.0)

        # No unapproved adjust/receive/issue mutation endpoints exposed
        self.assertIn(
            http_call("POST", "/api/inventory/adjust", {"variantId": self.var_id}, bearer=self.inv_global_cost)[0],
            (403, 404, 405),
        )

    def test_03_adjustment_requires_scoped_peer_and_applies_once(self):
        route = "/api/inventory/adjustments"
        id_a = call("GET", f"/api/inventory/positions/warehouses/{self.wh_a}", self.inv_scoped)[1]["items"][0]["id"]
        maker_perms = ["inventory.read", "inventory.adjust", "inventory.adjust.approve"]
        maker = dev_token(maker_perms, [self.wh_a], "adjustment-maker")
        checker = dev_token(["inventory.adjust.approve"], [self.wh_a], "adjustment-checker")
        outside = dev_token(["inventory.adjust.approve"], [self.wh_b], "adjustment-outside")
        proposal = dict(positionId=id_a, quantityDelta=-2, reason="CYCLE_COUNT", reference=f"Count {self.tag}")
        headers = {"Idempotency-Key": str(uuid.uuid4())}

        self.assertEqual(call("POST", route, self.inv_scoped, proposal, headers)[0], 403)
        status, created, _ = call("POST", route, maker, proposal, headers)
        self.assertEqual(status, 201, created)
        self.assertEqual(created["status"], "PENDING")
        self.assertEqual(call("POST", route, maker, proposal, headers)[1]["id"], created["id"])
        self.assertEqual(call("POST", route, maker, {**proposal, "quantityDelta": -3}, headers)[0], 409)
        self.assertEqual(call("POST", route, maker, proposal)[0], 400)
        self.assertEqual(call("GET", route, outside)[1], [])
        self.assertEqual(call("GET", "/api/inventory/summary", self.inv_scoped)[1]["totalPhysical"], 30)

        approve = f"{route}/{created['id']}/approve"
        self.assertEqual(call("POST", approve, maker)[0], 403)
        self.assertEqual(call("POST", approve, outside)[0], 404)
        status, approved, _ = call("POST", approve, checker)
        self.assertEqual((status, approved["status"]), (200, "APPROVED"), approved)
        self.assertEqual(call("POST", approve, checker)[0], 200)
        self.assertEqual(call("POST", f"{route}/{created['id']}/reject", checker)[0], 409)
        self.assertEqual(call("GET", "/api/inventory/summary", self.inv_scoped)[1]["totalPhysical"], 28)
        ledger = call("GET", "/api/inventory/movements?movementType=ADJUSTMENT_OUT", self.inv_scoped)[1]
        self.assertEqual(ledger["total"], 1)
        self.assertEqual(ledger["items"][0]["quantityDelta"], -2)

        headers = {"Idempotency-Key": str(uuid.uuid4())}
        status, excessive, _ = call("POST", route, maker, {**proposal, "quantityDelta": -25}, headers)
        self.assertEqual(status, 201, excessive)
        self.assertEqual(call("POST", f"{route}/{excessive['id']}/approve", checker)[0], 409)
        self.assertEqual(call("POST", f"{route}/{excessive['id']}/reject", checker)[1]["status"], "REJECTED")
        self.assertEqual(call("GET", "/api/inventory/summary", self.inv_scoped)[1]["totalPhysical"], 28)


if __name__ == "__main__":
    unittest.main(verbosity=2)

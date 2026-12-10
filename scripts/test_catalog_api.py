"""Integration tests for Member 1 Phase 2 Product & Material Catalogue against isolated MySQL 8.4 (soledify_auth_test)."""

import json
import os
import subprocess
import unittest
import urllib.error
import urllib.request
import uuid

from test_warehouse_api import CONFIG, ORIGIN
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


def dev_token(permissions, subject="cat-tester"):
    return mint_dev_token(
        CONFIG["WAREHOUSE_DEV_SIGNING_KEY"],
        subject=subject,
        audience=CONFIG.get("JWT_AUDIENCE", "soledify-warehouse"),
        permissions=permissions,
    )


class CatalogApiTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tag = uuid.uuid4().hex[:8].upper()
        cls.cat_ids = []
        cls.prod_ids = []
        cls.var_ids = []
        cls.wh_ids = []
        cls.reader = dev_token(["catalog.read"], subject="cat-reader")
        cls.manager = dev_token(["catalog.read", "catalog.manage"], subject="cat-manager")
        cls.cost_reader = dev_token(["catalog.read", "inventory.cost.read"], subject="cat-cost")
        cls.outsider = dev_token(["warehouse.read"], subject="cat-outsider")

    @classmethod
    def tearDownClass(cls):
        if cls.wh_ids:
            whs = ",".join(str(i) for i in cls.wh_ids)
            mysql_exec(
                f"DELETE FROM warehouse_inventory_positions WHERE warehouse_id IN ({whs});"
                f"DELETE FROM warehouse_locations WHERE warehouse_id IN ({whs}) AND kind = 'BIN';"
                f"DELETE FROM warehouse_locations WHERE warehouse_id IN ({whs}) AND kind = 'RACK';"
                f"DELETE FROM warehouse_locations WHERE warehouse_id IN ({whs}) AND kind = 'ZONE';"
                f"DELETE FROM warehouses WHERE id IN ({whs});"
            )
        if cls.var_ids:
            vids = ",".join(str(i) for i in cls.var_ids)
            mysql_exec(
                f"DELETE FROM bom_material_profiles WHERE variant_id IN ({vids});"
                f"DELETE FROM product_technical_profiles WHERE variant_id IN ({vids});"
                f"DELETE FROM product_variants WHERE id IN ({vids});"
            )
        if cls.prod_ids:
            pids = ",".join(str(i) for i in cls.prod_ids)
            mysql_exec(f"DELETE FROM products WHERE id IN ({pids});")
        if cls.cat_ids:
            cids = ",".join(str(i) for i in cls.cat_ids)
            mysql_exec(f"DELETE FROM categories WHERE id IN ({cids});")

    def test_01_auth_permissions_and_crud_lifecycle(self):
        # Auth & permission boundaries
        self.assertEqual(http_call("GET", "/api/catalog/products")[0], 401)
        self.assertEqual(http_call("GET", "/api/catalog/products", bearer=self.outsider)[0], 403)
        self.assertEqual(
            http_call("POST", "/api/catalog/categories", {"name": f"Denied {self.tag}"}, bearer=self.reader)[0],
            403,
        )

        # Units endpoint
        u_status, units = http_call("GET", "/api/catalog/units", bearer=self.reader)
        self.assertEqual(u_status, 200)
        self.assertIn("each", [u["code"] for u in units])
        self.assertIn("m", [u["code"] for u in units])

        # Category create, duplicate conflict, rename, read
        st_c1, cat1 = http_call("POST", "/api/catalog/categories", {"name": f"Cat {self.tag}"}, bearer=self.manager)
        self.assertEqual(st_c1, 201, cat1)
        self.cat_ids.append(cat1["id"])
        self.assertEqual(
            http_call("POST", "/api/catalog/categories", {"name": f"cat {self.tag.lower()}"}, bearer=self.manager)[0],
            409,
        )
        st_c_up, cat_up = http_call(
            "PUT", f"/api/catalog/categories/{cat1['id']}", {"name": f"Solar Array {self.tag}"}, bearer=self.manager
        )
        self.assertEqual(st_c_up, 200, cat_up)
        self.assertEqual(cat_up["name"], f"Solar Array {self.tag}")

        # Product create with optional brand, invalid category -> 400, duplicate -> 409, category delete blocked -> 409
        self.assertEqual(
            http_call("POST", "/api/catalog/products", {"categoryId": 9999999, "name": "Bad"}, bearer=self.manager)[0],
            400,
        )
        st_p1, prod1 = http_call(
            "POST", "/api/catalog/products",
            {
                "categoryId": cat1["id"],
                "name": f"Module 550W {self.tag}",
                "brand": "Longi Solar",
                "description": "Mono half-cut",
            },
            bearer=self.manager,
        )
        self.assertEqual(st_p1, 201, prod1)
        self.assertEqual(prod1["brand"], "Longi Solar")
        self.assertTrue(prod1["lifecycleToggleSupported"])
        self.prod_ids.append(prod1["id"])
        self.assertEqual(
            http_call(
                "POST", "/api/catalog/products",
                {"categoryId": cat1["id"], "name": f"Module 550W {self.tag}"},
                bearer=self.manager,
            )[0],
            409,
        )
        self.assertEqual(http_call("DELETE", f"/api/catalog/categories/{cat1['id']}", bearer=self.manager)[0], 409)

        # Variant creation preserving ID, SKU normalization, duplicate SKU -> 409, bad unit -> 400
        self.assertEqual(
            http_call(
                "POST", f"/api/catalog/products/{prod1['id']}/variants",
                {"sku": f"CAT-{self.tag}-1", "inventoryUnit": "litres"},
                bearer=self.manager,
            )[0],
            400,
        )
        st_v1, var1 = http_call(
            "POST", f"/api/catalog/products/{prod1['id']}/variants",
            {"sku": f"cat-{self.tag}-1", "inventoryUnit": "each"},
            bearer=self.manager,
        )
        self.assertEqual(st_v1, 201, var1)
        self.assertEqual(var1["sku"], f"CAT-{self.tag}-1")
        self.var_ids.append(var1["id"])
        self.assertEqual(
            http_call(
                "POST", f"/api/catalog/products/{prod1['id']}/variants",
                {"sku": f"CAT-{self.tag}-1", "inventoryUnit": "each"},
                bearer=self.manager,
            )[0],
            409,
        )
        # Product delete blocked while variant exists -> 409
        self.assertEqual(http_call("DELETE", f"/api/catalog/products/{prod1['id']}", bearer=self.manager)[0], 409)

        # Search by SKU finds product & variant; V16 soft lifecycle activate/deactivate & ?active=false filters work
        st_ps, p_search = http_call(
            "GET", f"/api/catalog/products?search={self.tag}-1&categoryId={cat1['id']}", bearer=self.reader
        )
        self.assertEqual(st_ps, 200)
        self.assertEqual(p_search["total"], 1)

        st_deact_p, prod_off = http_call(
            "POST", f"/api/catalog/products/{prod1['id']}/deactivate", bearer=self.manager
        )
        self.assertEqual(st_deact_p, 200, prod_off)
        self.assertFalse(prod_off["active"])
        self.assertFalse(prod_off["variants"][0]["active"])

        st_inactive_p, inact_prods = http_call(
            "GET", f"/api/catalog/products?search={self.tag}&active=false", bearer=self.reader
        )
        self.assertEqual(st_inactive_p, 200)
        self.assertEqual(inact_prods["total"], 1)

        st_inactive_v, inact_vars = http_call(
            "GET", f"/api/catalog/variants?search={self.tag}&active=false", bearer=self.reader
        )
        self.assertEqual(st_inactive_v, 200)
        self.assertEqual(inact_vars["total"], 1)

        # Deactivating parent category blocks reactivating child product (409) until category is activated again
        st_deact_c, cat_off = http_call(
            "POST", f"/api/catalog/categories/{cat1['id']}/deactivate", bearer=self.manager
        )
        self.assertEqual(st_deact_c, 200, cat_off)
        self.assertFalse(cat_off["active"])
        self.assertEqual(
            http_call("GET", f"/api/catalog/categories?search={self.tag}&active=false", bearer=self.reader)[1]["total"],
            1,
        )
        self.assertEqual(
            http_call("POST", f"/api/catalog/products/{prod1['id']}/activate", bearer=self.manager)[0],
            409,
        )
        self.assertEqual(
            http_call("POST", f"/api/catalog/categories/{cat1['id']}/activate", bearer=self.manager)[0],
            200,
        )
        self.assertEqual(
            http_call("POST", f"/api/catalog/products/{prod1['id']}/activate", bearer=self.manager)[0],
            200,
        )
        st_act_v, var_on = http_call(
            "POST", f"/api/catalog/variants/{var1['id']}/activate", bearer=self.manager
        )
        self.assertEqual(st_act_v, 200, var_on)
        self.assertTrue(var_on["active"])

    def test_02_profiles_cost_redaction_and_operational_reference_protection(self):
        _, cat = http_call("POST", "/api/catalog/categories", {"name": f"RefCat {self.tag}"}, bearer=self.manager)
        self.cat_ids.append(cat["id"])
        _, prod = http_call(
            "POST", "/api/catalog/products",
            {"categoryId": cat["id"], "name": f"Inverter 10kW {self.tag}", "description": "Three-phase"},
            bearer=self.manager,
        )
        self.prod_ids.append(prod["id"])
        _, var = http_call(
            "POST", f"/api/catalog/products/{prod['id']}/variants",
            {"sku": f"INV-{self.tag}", "inventoryUnit": "each"},
            bearer=self.manager,
        )
        self.var_ids.append(var["id"])
        vid = var["id"]

        # Technical profile + BOM profile + cost redaction check
        st_tp, var_tp = http_call(
            "PUT", f"/api/catalog/variants/{vid}/technical-profile",
            {
                "family": "INVERTER",
                "manufacturer": "Sungrow",
                "specifications": {"ratedPowerW": 10000, "acPhases": 3},
                "unitPrice": 64500.00,
                "currency": "INR",
            },
            bearer=self.manager,
        )
        self.assertEqual(st_tp, 200, var_tp)
        self.assertIsNone(var_tp["technicalProfile"]["unitPrice"])
        self.assertTrue(var_tp["technicalProfile"]["costRedacted"])

        st_cost, var_cost = http_call("GET", f"/api/catalog/variants/{vid}", bearer=self.cost_reader)
        self.assertEqual(st_cost, 200)
        self.assertEqual(var_cost["technicalProfile"]["unitPrice"], 64500.0)
        self.assertFalse(var_cost["technicalProfile"]["costRedacted"])

        # Wire variant into an isolated warehouse_inventory_positions record (simulating M3 / inventory linkage)
        wh_code = f"CATWH-{self.tag}"
        mysql_exec(
            f"INSERT INTO warehouses (code, name, address, city, region, postal_code, country) "
            f"VALUES ('{wh_code}', 'Catalog Ref Depot', 'Plot 1', 'Pune', 'MH', '411001', 'India');"
        )
        wh_id = int(mysql_exec(f"SELECT id FROM warehouses WHERE code='{wh_code}';"))
        self.wh_ids.append(wh_id)
        mysql_exec(
            f"INSERT INTO warehouse_locations (warehouse_id, code, name, kind) VALUES ({wh_id}, 'ZONE-CAT', 'Zone', 'ZONE');"
        )
        zone_id = int(mysql_exec(f"SELECT id FROM warehouse_locations WHERE warehouse_id={wh_id} AND code='ZONE-CAT';"))
        mysql_exec(
            f"INSERT INTO warehouse_locations (warehouse_id, parent_id, code, name, kind) VALUES ({wh_id}, {zone_id}, 'RACK-CAT', 'Rack', 'RACK');"
        )
        rack_id = int(mysql_exec(f"SELECT id FROM warehouse_locations WHERE warehouse_id={wh_id} AND code='RACK-CAT';"))
        mysql_exec(
            f"INSERT INTO warehouse_locations (warehouse_id, parent_id, code, name, kind) VALUES ({wh_id}, {rack_id}, 'BIN-CAT', 'Bin', 'BIN');"
        )
        loc_id = int(mysql_exec(f"SELECT id FROM warehouse_locations WHERE warehouse_id={wh_id} AND code='BIN-CAT';"))
        mysql_exec(
            f"INSERT INTO warehouse_inventory_positions (warehouse_id, location_id, variant_id, physical, unavailable, reserved, unit_cost) "
            f"VALUES ({wh_id}, {loc_id}, {vid}, 10.000, 0.000, 0.000, 64500.00);"
        )

        # Referenced variant cannot be deleted (409) and cannot change unit (409)
        self.assertEqual(http_call("DELETE", f"/api/catalog/variants/{vid}", bearer=self.manager)[0], 409)
        self.assertEqual(
            http_call(
                "PUT", f"/api/catalog/variants/{vid}",
                {"sku": f"INV-{self.tag}", "inventoryUnit": "m"},
                bearer=self.manager,
            )[0],
            409,
        )

        # Updating SKU/colour while preserving unit succeeds AND preserves product_variants.id
        st_edit, edited = http_call(
            "PUT", f"/api/catalog/variants/{vid}",
            {"sku": f"INV-{self.tag}-REV2", "inventoryUnit": "each", "colour": "Silver"},
            bearer=self.manager,
        )
        self.assertEqual(st_edit, 200, edited)
        self.assertEqual(edited["id"], vid)
        self.assertTrue(edited["referencedByOperations"])
        self.assertIn("warehouse_inventory_positions", edited["referenceSources"])
        # Verify M3 join via product_variants.id still resolves updated SKU seamlessly
        resolved_sku = mysql_exec(
            f"SELECT v.sku FROM warehouse_inventory_positions wip JOIN product_variants v ON v.id = wip.variant_id WHERE wip.warehouse_id = {wh_id};"
        )
        self.assertEqual(resolved_sku, f"INV-{self.tag}-REV2")

        # Deactivating referenced variant preserves historical balance & SKU resolution
        st_voff, v_off = http_call("POST", f"/api/catalog/variants/{vid}/deactivate", bearer=self.manager)
        self.assertEqual(st_voff, 200, v_off)
        self.assertFalse(v_off["active"])
        resolved_after_off = mysql_exec(
            f"SELECT v.sku FROM warehouse_inventory_positions wip JOIN product_variants v ON v.id = wip.variant_id WHERE wip.warehouse_id = {wh_id};"
        )
        self.assertEqual(resolved_after_off, f"INV-{self.tag}-REV2")

        # Verify deactivated SKU is hidden from new M2/M3 selectors and rejected (409) on new BOM / PO / Quotation / Sales Order
        cross_tok = dev_token(
            [
                "catalog.read", "catalog.manage", "warehouse.read", "warehouse.all",
                "purchase_order.read", "purchase_order.manage",
                "quotation.read", "quotation.manage",
                "sales_order.read", "sales_order.manage",
                "project.read", "project.manage", "project.all", "bom.manage",
            ],
            subject="cat-cross-checker",
        )
        self.assertEqual(http_call("GET", f"/api/purchase-orders/variants?search=INV-{self.tag}", bearer=cross_tok)[1], [])
        self.assertEqual(http_call("GET", f"/api/quotations/variants?search=INV-{self.tag}", bearer=cross_tok)[1], [])
        sup_id = mysql_exec("SELECT id FROM suppliers WHERE status='ACTIVE' LIMIT 1;")
        cust_id = mysql_exec("SELECT id FROM customers WHERE status='ACTIVE' LIMIT 1;")
        proj_id = mysql_exec("SELECT id FROM projects LIMIT 1;")
        if sup_id:
            self.assertEqual(
                http_call(
                    "POST", "/api/purchase-orders",
                    {"supplierId": int(sup_id), "warehouseId": wh_id, "items": [{"variantId": vid, "quantity": 1, "unitPrice": 100.0}]},
                    bearer=cross_tok,
                )[0],
                409,
            )
        if cust_id:
            self.assertEqual(
                http_call(
                    "POST", "/api/quotations",
                    {
                        "customerId": int(cust_id),
                        "warehouseId": wh_id,
                        "validUntil": "2027-01-15",
                        "items": [{"variantId": vid, "quantity": 1, "unitPrice": 100.0, "discountPercent": 0, "taxPercent": 0}],
                    },
                    bearer=cross_tok,
                )[0],
                409,
            )
            self.assertEqual(
                http_call(
                    "POST", "/api/sales-orders",
                    {"customerId": int(cust_id), "warehouseId": wh_id, "orderDate": "2026-12-10", "items": [{"variantId": vid, "quantity": 1, "unitPrice": 100.0, "discountPercent": 0, "taxPercent": 0}]},
                    bearer=cross_tok,
                )[0],
                409,
            )
        if proj_id:
            self.assertEqual(
                http_call("GET", f"/api/projects/{proj_id}/bom/materials?search=INV-{self.tag}", bearer=cross_tok)[1]["total"],
                0,
            )
            self.assertEqual(
                http_call(
                    "POST", f"/api/projects/{proj_id}/bom",
                    {"variantId": vid, "required": 1, "requiredBy": "2026-12-31", "critical": False},
                    bearer=cross_tok,
                )[0],
                409,
            )


if __name__ == "__main__":
    unittest.main(verbosity=2)

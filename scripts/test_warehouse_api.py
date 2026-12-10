"""Run against a local Soledify dev stack with the sample warehouse migration applied."""

import csv
import io
import json
import os
import unittest
import urllib.error
import urllib.request
import uuid

from warehouse_token import settings, token

CONFIG = settings()
ORIGIN = os.getenv("WAREHOUSE_API_ORIGIN", "http://127.0.0.1:8080")
BASE = "/api/warehouses"


def signed(permissions, ids=(), expires_in=3600, audience=None):
    return token(CONFIG["WAREHOUSE_DEV_SIGNING_KEY"], subject="warehouse-integration-test",
                 audience=audience or CONFIG.get("JWT_AUDIENCE", "soledify-warehouse"),
                 permissions=permissions, warehouse_ids=ids, expires_in=expires_in)


def call(method, path, bearer=None, body=None, headers=None):
    headers = dict(headers or {})
    if bearer:
        headers["Authorization"] = f"Bearer {bearer}"
    if body is not None:
        headers["Content-Type"] = "application/json"
    request = urllib.request.Request(ORIGIN + path, method=method, headers=headers,
                                     data=json.dumps(body).encode() if body is not None else None)
    try:
        response = urllib.request.urlopen(request, timeout=10)
    except urllib.error.HTTPError as error:
        response = error
    with response:
        text = response.read().decode()
        content = response.headers.get_content_type()
        return response.status, json.loads(text) if "json" in content and text else text, response.headers


class WarehouseApi(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.manager = signed(["warehouse.manage", "warehouse.create", "warehouse.all"])
        cls.reader = signed(["warehouse.read", "warehouse.all"])
        code, result, _ = call("GET", BASE + "?search=DEMO-PNQ", cls.reader)
        if code != 200 or not result["items"]:
            raise RuntimeError(f"The sample Pune warehouse could not be loaded: HTTP {code}, {result!r}")
        cls.pune = result["items"][0]["id"]
        cls.nagpur = call("GET", BASE + "?search=DEMO-NGP", cls.reader)[1]["items"][0]["id"]

    def create_payload(self):
        return {
            "code": "TEST-" + uuid.uuid4().hex[:10], "name": "Integration test solar depot",
            "address": "Test Logistics Park", "city": "Pune", "region": "Maharashtra",
            "postalCode": "411010", "country": "India", "contactEmail": "test@example.org",
            "managerSubject": "test-manager", "managerName": "Test Manager",
            "capacityUnit": "PALLET_POSITIONS", "capacity": 100, "usedCapacity": 40,
        }

    def test_authorization_and_scope(self):
        self.assertEqual(call("GET", BASE)[0], 401)
        self.assertEqual(call("GET", BASE, signed(["warehouse.read"], expires_in=-120))[0], 401)
        self.assertEqual(call("GET", BASE, signed(["warehouse.read"], audience="some-other-service"))[0], 401)
        self.assertEqual(call("POST", BASE, self.reader, self.create_payload())[0], 403)
        scoped = signed(["warehouse.read", "warehouse.manage"], [self.pune])
        code, result, _ = call("GET", BASE, scoped)
        self.assertEqual(code, 200)
        self.assertEqual([item["id"] for item in result["items"]], [self.pune])
        self.assertEqual(call("GET", BASE + "/overview", scoped)[1]["totalWarehouses"], 1)
        self.assertEqual(call("GET", f"{BASE}/{self.nagpur}/inventory", scoped)[0], 404)
        self.assertEqual(call("POST", BASE, scoped, self.create_payload())[0], 403)
        # warehouse.all + warehouse.manage without warehouse.create -> 403
        no_create = signed(["warehouse.read", "warehouse.manage", "warehouse.all"])
        self.assertEqual(call("POST", BASE, no_create, self.create_payload())[0], 403)
        self.assertFalse(call("GET", BASE + "/overview", no_create)[1]["canCreate"])
        # warehouse.create without warehouse.all -> 201 and canCreate=True
        scoped_creator = signed(["warehouse.read", "warehouse.create"])
        self.assertTrue(call("GET", BASE + "/overview", scoped_creator)[1]["canCreate"])
        self.assertEqual(call("POST", BASE, scoped_creator, self.create_payload())[0], 201)
        empty = signed(["warehouse.read"])
        self.assertEqual(call("GET", BASE, empty)[1]["total"], 0)

    def test_create_update_and_deactivate_are_traceable(self):
        data = self.create_payload()
        status, depot, headers = call("POST", BASE, self.manager, data)
        self.assertEqual(status, 201, depot)
        location = headers["Location"]
        self.assertEqual(call("GET", location, self.reader)[1]["utilizationPercent"], 40)
        data["name"] = "Updated integration test depot"
        data["version"] = depot["version"]
        status, edited, _ = call("PUT", location, self.manager, data)
        self.assertEqual(status, 200, edited)
        self.assertEqual(edited["name"], data["name"])
        self.assertEqual(call("PUT", location, self.manager, data)[0], 409)
        for _ in range(2):
            self.assertFalse(call("POST", location + "/deactivate", self.manager)[1]["active"])
        activity = call("GET", location + "/activity", self.reader)[1]["items"]
        self.assertEqual([item["action"] for item in activity],
                         ["WAREHOUSE_DEACTIVATED", "WAREHOUSE_UPDATED", "WAREHOUSE_CREATED"])
        self.assertEqual({item["actor"] for item in activity}, {"warehouse-integration-test"})

    def test_invalid_and_duplicate_data(self):
        data = self.create_payload()
        self.assertEqual(call("POST", BASE, self.manager, {**data, "usedCapacity": 101})[0], 400)
        code, problem, _ = call("POST", BASE, self.manager, {**data, "contactEmail": "invalid"})
        self.assertEqual(code, 400)
        self.assertIn("contactEmail", problem["errors"])
        self.assertEqual(call("POST", BASE, self.manager, data)[0], 201)
        self.assertEqual(call("POST", BASE, self.manager, data)[0], 409)
        self.assertEqual(call("GET", BASE + "?size=101", self.reader)[0], 400)

    def test_location_hierarchy_and_inactive_rule(self):
        depot = call("POST", BASE, self.manager, self.create_payload())[1]
        site = f"{BASE}/{depot['id']}"
        locations = site + "/locations"

        def add(kind, code, parent=None):
            return call("POST", locations, self.manager,
                        {"code": code, "name": code, "kind": kind, "parentId": parent})

        zone = add("ZONE", "A")[1]
        self.assertEqual(add("BIN", "A-01", zone["id"])[0], 400)
        other_zone = call("GET", f"{BASE}/{self.pune}/locations", self.reader)[1][0]
        self.assertEqual(add("RACK", "R-01", other_zone["id"])[0], 400)
        rack = add("RACK", "R-01", zone["id"])[1]
        self.assertEqual(add("BIN", "B-01", rack["id"])[0], 201)
        self.assertEqual(len(call("GET", locations, self.reader)[1]), 3)
        self.assertEqual(add("BIN", "B-01", rack["id"])[0], 409)
        call("POST", site + "/deactivate", self.manager)
        self.assertEqual(add("ZONE", "B")[0], 409)

    def test_stock_summary_filters_paging_and_export(self):
        path = f"{BASE}/{self.pune}/inventory"
        status, inventory, _ = call("GET", path + "?search=DEMO-PV550", self.reader)
        self.assertEqual(status, 200, inventory)
        stock = inventory["items"][0]
        self.assertEqual(stock["available"], stock["physical"] - stock["unavailable"] - stock["reserved"])
        self.assertNotIn("inventoryValue", stock)
        self.assertNotIn("unitCost", stock)
        self.assertNotIn("totalInventoryValue", stock)

        # Even warehouse.manage without inventory.cost.read must not receive cost fields
        mgr_status, mgr_inv, _ = call("GET", path + "?search=DEMO-PV550", self.manager)
        self.assertEqual(mgr_status, 200)
        self.assertNotIn("inventoryValue", mgr_inv["items"][0])

        self.assertIn("Solar modules", call("GET", path + "/categories", self.reader)[1])
        self.assertEqual(call("GET", path + "?shortageOnly=true", self.reader)[1]["total"], 1)
        status, content, headers = call("GET", path + "/export?search=DEMO-PV550", self.reader)
        self.assertEqual(status, 200, content)
        self.assertIn("DEMO-PNQ-inventory.csv", headers["Content-Disposition"])
        self.assertNotIn("Inventory value", content)
        rows = list(csv.DictReader(io.StringIO(content)))
        self.assertEqual([row["SKU"] for row in rows], ["DEMO-PV550"])
        self.assertEqual(call("GET", path + "?size=1&page=1", self.reader)[1]["page"], 1)
        movements = call("GET", f"{BASE}/{self.pune}/movements?search=DEMO-DSP-", self.reader)[1]["items"]
        self.assertTrue(all(row["quantity"] < 0 for row in movements))
        self.assertEqual(len(movements), 4)
        scope = signed(["warehouse.read"], [self.pune])
        overview = call("GET", BASE + "/overview", scope)[1]
        self.assertEqual(overview["stock"]["materialSkus"], 4)
        self.assertEqual(overview["stock"]["criticalShortages"], 1)
        self.assertNotIn("inventoryValue", overview["stock"])
        self.assertNotIn("totalInventoryValue", overview)
        self.assertNotIn("unitCost", overview)

        # Callers WITH inventory.cost.read retain cost fields in overview, inventory positions, and CSV export
        cost_scope = signed(["warehouse.read", "inventory.cost.read"], [self.pune])
        cost_overview = call("GET", BASE + "/overview", cost_scope)[1]
        self.assertIn("inventoryValue", cost_overview["stock"])
        self.assertGreater(cost_overview["stock"]["inventoryValue"], 0)
        _, all_pune_inv, _ = call("GET", path + "?size=100", cost_scope)
        summed_pune = round(sum(item["inventoryValue"] for item in all_pune_inv["items"]), 2)
        self.assertAlmostEqual(cost_overview["stock"]["inventoryValue"], summed_pune, places=2)
        _, cost_csv, _ = call("GET", path + "/export?search=DEMO-PV550", cost_scope)
        self.assertIn("Inventory value (INR)", cost_csv)
        cost_rows = list(csv.DictReader(io.StringIO(cost_csv)))
        self.assertGreater(float(cost_rows[0]["Inventory value (INR)"]), 0)

        # Authorized cost access stays strictly within warehouse scope
        self.assertEqual(call("GET", f"{BASE}/{self.nagpur}/inventory", cost_scope)[0], 404)

    def test_openapi_documents_the_protected_routes(self):
        status, document, _ = call("GET", "/v3/api-docs")
        self.assertEqual(status, 200, document)
        self.assertIn(BASE + "/{id}/inventory/export", document["paths"])
        self.assertIn({"warehouseBearer": []}, document["paths"]["/api/workspace"]["get"]["security"])
        self.assertEqual(document["components"]["securitySchemes"]["warehouseBearer"]["scheme"], "bearer")


if __name__ == "__main__":
    unittest.main(verbosity=2)

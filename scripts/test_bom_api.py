"""Check Phase 4 against the disposable development API."""
import csv
import io
import json
import unittest
import urllib.error
import urllib.request
import uuid

from test_project_api import access
from test_warehouse_api import ORIGIN, call


class BomApi(unittest.TestCase):
    def setUp(self):
        self.manager = access("project.all", "project.manage", "project.create", "bom.manage", "warehouse.read", "warehouse.all")
        self.reader = access("project.all", "project.read")
        status, project, _ = call("POST", "/api/projects", self.manager, dict(
            code="BOM-" + uuid.uuid4().hex[:10], name="Solar BOM test", site="Example site",
            managerName="Test Manager", managerSubject="bom-test", capacity=125, capacityUnit="KW",
            startDate="2027-01-01", deadline="2027-01-31", status="PLANNING"))
        self.assertEqual(status, 201, project)
        self.path = f"/api/projects/{project['id']}/bom"

    def variant(self, sku):
        status, result, _ = call("GET", self.path + "/materials?search=" + sku, self.manager)
        self.assertEqual(status, 200, result)
        return next(item["variantId"] for item in result["items"] if item["sku"] == sku)

    def import_csv(self, contents):
        request = urllib.request.Request(ORIGIN + self.path + "/import", data=contents.encode(), method="POST",
                                         headers={"Content-Type": "text/csv", "Authorization": "Bearer " + self.manager})
        try:
            response = urllib.request.urlopen(request, timeout=10)
        except urllib.error.HTTPError as error:
            response = error
        with response:
            return response.status, json.load(response)

    def test_revision_scope_stock_and_export(self):
        status, options, _ = call("GET", self.path + "/options", self.manager)
        self.assertEqual(status, 200, options)
        site = next(site["id"] for site in options["warehouses"] if site["code"] == "DEMO-PNQ")
        data = dict(variantId=self.variant("DEMO-PV550"), required=240, preferredWarehouseId=site,
                    requiredBy="2027-01-22", critical=True, remarks="=example")
        self.assertEqual(call("POST", self.path, self.reader, data)[0], 403)
        self.assertEqual(call("POST", self.path, access("project.all", "project.manage"), data)[0], 403)
        self.assertEqual(call("GET", self.path, access("project.read"))[0], 404)
        self.assertEqual(call("POST", self.path, self.manager, {**data, "required": 1.5})[0], 400)
        status, line, headers = call("POST", self.path, self.manager, data)
        self.assertEqual(status, 201, line)
        path = headers["Location"]
        self.assertEqual(call("GET", self.path + "?shortages=true", self.reader)[1]["total"], 1)
        self.assertEqual(line["shortage"], 240)
        self.assertEqual(line["reservedQuantity"], 0)
        self.assertEqual(line["dispatchedQuantity"], 0)
        self.assertEqual(call("POST", self.path, self.manager, data)[0], 409)
        stock = call("GET", path + "/stock", self.manager)[1]
        self.assertGreater(sum(site["available"] for site in stock["warehouses"]), 0)
        self.assertEqual([item["sku"] for item in stock["alternatives"]], ["DEMO-PV550-ALT"])
        self.assertEqual(call("GET", path + "/stock", self.reader)[1]["warehouses"], [])

        update = {**data, "required": 250, "version": line["version"]}
        self.assertEqual(call("PUT", path, self.manager, update)[0], 200)
        self.assertEqual(call("PUT", path, self.manager, update)[0], 409)
        status, export, _ = call("GET", self.path + "/export?shortages=true", self.manager)
        self.assertEqual(status, 200)
        self.assertEqual(list(csv.DictReader(io.StringIO(export)))[0]["remarks"], "'=example")
        self.assertEqual(call("DELETE", path + "?version=0", self.manager)[0], 409)
        self.assertEqual(call("DELETE", path + "?version=1", self.manager)[0], 204)
        revisions = call("GET", self.path + "/revisions", self.reader)[1]["items"]
        self.assertEqual([row["action"] for row in revisions], ["REMOVE", "UPDATE", "ADD"])
        self.assertEqual(revisions[0]["before"]["requiredQuantity"], 250)

    def test_csv_import_is_atomic_and_parses_quoted_fields(self):
        header = "\ufeffsku,required,warehouse_code,required_by,critical,remarks\r\n"
        valid = 'DEMO-CAB6,12.5,DEMO-PNQ,2027-01-20,true,"First, ""quoted""\r\nsecond"\r\n'
        status, problem = self.import_csv(header + valid + "MISSING,1,,2027-01-20,false,Invalid\r\n")
        self.assertEqual(status, 400, problem)
        self.assertIn("CSV row 3", problem["detail"])
        self.assertEqual(call("GET", self.path, self.manager)[1]["total"], 0)
        self.assertEqual(call("GET", self.path + "/revisions", self.manager)[1]["total"], 0)
        status, result = self.import_csv(header + valid)
        self.assertEqual(status, 200, result)
        self.assertEqual(result["added"], 1)
        line = call("GET", self.path, self.manager)[1]["items"][0]
        self.assertEqual(line["remarks"], 'First, "quoted"\r\nsecond')
        self.assertEqual(line["requiredQuantity"], 12.5)


if __name__ == "__main__":
    unittest.main(verbosity=2)

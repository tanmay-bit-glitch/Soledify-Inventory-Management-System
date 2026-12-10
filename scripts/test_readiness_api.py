"""Check readiness, scoped supply, and the Material Ready status gate against MySQL."""
from datetime import datetime, timedelta, timezone
import time
import unittest
from zoneinfo import ZoneInfo

import test_reservation_api
from test_member2_api import m2_token
from test_project_api import access
from test_warehouse_api import call, signed


class ReadinessApi(unittest.TestCase):
    def setUp(self):
        self.fixture = test_reservation_api.ReservationApi()
        self.fixture.setUp()
        self.manager = access(*test_reservation_api.PERMISSIONS,"dispatch.manage")
        self.project, self.reservations, self.bom, self.item = self.fixture.project(required=10)
        self.report = self.project + "/readiness"

    def body(self, line, **updates):
        return {**{key:line[key] for key in ("variantId","preferredWarehouseId","requiredBy","critical","remarks","version")},
                "required":line["requiredQuantity"], **updates}

    def update_status(self, new_status):
        doc = call("GET", self.project, self.manager)[1]
        return call("PUT", self.project, self.manager, {**doc,"status":new_status})

    def test_weighted_coverage_fulfillment_filters_and_status_gate(self):
        self.assertEqual(self.update_status("MATERIAL_READY")[0],400)
        panel_position = self.fixture.positions(self.reservations,self.item)[0]
        _, held = self.fixture.reserve(self.reservations,self.item,panel_position["id"],5)
        panel = call("GET",self.bom,self.manager)[1]
        today = datetime.now(ZoneInfo("Asia/Kolkata")).date()
        status, response, _ = call("PUT",self.bom,self.manager,self.body(panel,readinessWeight=3,critical=True,
                                                              requiredBy=today.isoformat()))
        self.assertEqual(status,200,response)
        # Fractional units must contribute only their line's ratio, independently of module counts.
        catalog = call("GET",self.project+"/bom/materials?search=DEMO-CAB6",self.manager)[1]["items"][0]
        status, cable, _ = call("POST",self.project+"/bom",self.manager,
                               dict(variantId=catalog["variantId"],required=100,requiredBy=(today+timedelta(days=60)).isoformat()))
        self.assertEqual(status,201,cable)
        cable_position = self.fixture.positions(self.reservations,cable["id"])[0]
        _, cable_hold = self.fixture.reserve(self.reservations,cable["id"],cable_position["id"],100)
        status, picked, _ = self.fixture.write("POST",self.project+"/allocations",dict(
            reservationId=cable_hold["id"],reservationVersion=cable_hold["version"],quantity=100),actor=self.manager)
        self.assertEqual(status,201,picked)
        status, shipped, _ = self.fixture.write("POST",self.project+"/dispatches",dict(reference="Readiness example",
            items=[dict(allocationId=picked["id"],quantity=100)]),actor=self.manager)
        self.assertEqual(status,201,shipped)

        status, report, _ = call("GET",self.report,self.manager)
        self.assertEqual(status,200,report)
        self.assertEqual(report["summary"]["status"],"AT_RISK")
        self.assertEqual(report["summary"]["percent"],62.5)
        self.assertEqual(report["summary"]["fulfilledLines"],1)
        self.assertEqual(report["summary"]["criticalShortages"],1)
        self.assertEqual(call("GET",self.project+"/shortages?criticalOnly=true",self.manager)[1]["total"],1)
        self.assertEqual(call("GET",self.report+"?shortages=true&criticalOnly=true",self.manager)[1]["materials"]["total"],1)
        self.assertEqual(call("GET",self.report,access("project.read"))[0],404)

        reservation = self.reservations + "/" + str(held["id"])
        status, resized, _ = self.fixture.write("PUT",reservation,dict(quantity=10,version=held["version"]))
        self.assertEqual(status,200,resized)
        self.assertEqual(call("GET",self.report,self.manager)[1]["summary"]["status"],"READY")
        self.assertEqual(self.update_status("MATERIAL_READY")[0],200)
        self.assertEqual(self.fixture.write("POST",reservation+"/release",dict(version=resized["version"]))[0],200)
        self.assertEqual(call("GET",self.project,self.manager)[1]["status"],"MATERIAL_PROCUREMENT")

    def test_supply_forecast_and_expiry_stay_separate(self):
        first, other = self.fixture.positions(self.reservations,self.item)[:2]
        destination_bins = call("GET",f"/api/warehouses/{first['warehouseId']}/locations",self.manager)[1]
        site_bin = next(location["id"] for location in destination_bins if location["kind"]=="BIN")
        status, transfer, _ = call("POST","/api/transfers",self.manager,dict(sourceId=other["warehouseId"],
            destinationId=first["warehouseId"],destinationBinId=site_bin,reason="Readiness forecast",
            items=[dict(positionId=other["id"],quantity=2)]))
        self.assertEqual(status,201,transfer)
        transfer_id = transfer["transfer"]["id"]
        self.assertEqual(call("POST",f"/api/transfers/{transfer_id}/submit",self.manager)[0],200)
        endpoint = self.report + f"/{self.item}/supply"
        status, supply, _ = call("GET",endpoint,self.manager)
        self.assertEqual(status,200,supply)
        self.assertTrue(any(warehouse["incoming"] > 0 for warehouse in supply["warehouses"]))
        self.assertIn(transfer_id,[item["id"] for item in supply["pendingTransfers"]])
        self.assertEqual([item["sku"] for item in supply["alternatives"]],["DEMO-PV550-ALT"])
        self.assertTrue(supply["procurementConnected"])
        scoped = access("project.all","project.read")
        self.assertEqual(call("GET",endpoint,scoped)[1]["pendingTransfers"],[])
        self.assertEqual(call("GET",endpoint,scoped)[1]["warehouses"],[])
        self.assertEqual(call("GET",endpoint,scoped)[1]["deliveries"],[])
        self.assertEqual(call("GET",self.report,self.manager)[1]["summary"]["percent"],0)
        expires = datetime.now(timezone.utc)+timedelta(seconds=2)
        reservation, _ = self.fixture.reserve(self.reservations,self.item,first["id"],10,expires.isoformat())
        self.assertEqual(call("GET",self.report,self.manager)[1]["summary"]["status"],"READY")
        self.assertEqual(self.update_status("MATERIAL_READY")[0],200)
        while datetime.now(timezone.utc) <= expires:
            time.sleep(0.05)
        self.assertEqual(call("GET",self.report,self.manager)[1]["summary"]["percent"],0)
        for _ in range(40):
            if call("GET",reservation,self.manager)[1]["status"] == "EXPIRED":
                break
            time.sleep(0.1)
        self.assertEqual(call("GET",self.project,self.manager)[1]["status"],"MATERIAL_PROCUREMENT")
        self.assertEqual(call("POST",f"/api/transfers/{transfer_id}/cancel",self.manager)[0],200)

    def test_supply_shows_approved_delivery_without_treating_it_as_stock(self):
        item = call("GET", self.bom, self.manager)[1]
        site = self.fixture.positions(self.reservations, self.item)[0]["warehouseId"]
        permissions = ["warehouse.read", "warehouse.all", "supplier.read", "purchase_order.read",
                       "purchase_order.manage", "purchase_order.approve"]
        buyer = m2_token(permissions, subject="readiness-buyer")
        approver = m2_token(permissions, subject="readiness-approver")
        supplier = next(row for row in call("GET", "/api/suppliers", buyer)[1] if row["status"] == "ACTIVE")
        delivery_date = (datetime.now(ZoneInfo("Asia/Kolkata")).date() + timedelta(days=5)).isoformat()
        status, order, _ = call("POST", "/api/purchase-orders", buyer, dict(
            supplierId=supplier["id"], warehouseId=site, expectedDeliveryDate=delivery_date,
            items=[dict(variantId=item["variantId"], quantity=6, unitPrice=100)]))
        self.assertEqual(status, 201, order)
        path = f"/api/purchase-orders/{order['id']}"
        endpoint = self.report + f"/{self.item}/supply"
        self.assertNotIn(order["id"], [row["orderId"] for row in call("GET", endpoint, self.manager)[1]["deliveries"]])
        self.assertEqual(call("POST", path + "/submit", buyer)[0], 200)
        self.assertEqual(call("POST", path + "/approve", approver)[0], 200)
        delivery = next(row for row in call("GET", endpoint, self.manager)[1]["deliveries"] if row["orderId"] == order["id"])
        self.assertEqual((delivery["deliveryDate"], delivery["outstanding"]), (delivery_date, 6))
        scoped = signed(["project.all", "project.read", "warehouse.read"], [9999999])
        self.assertEqual(call("GET", endpoint, scoped)[1]["deliveries"], [])
        self.assertEqual(call("GET", self.report, self.manager)[1]["summary"]["percent"], 0)


if __name__ == "__main__":
    unittest.main(verbosity=2)

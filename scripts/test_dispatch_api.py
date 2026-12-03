"""Validate Phase 6 against MySQL, including stock, scopes and concurrent dispatches."""
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
import time
import unittest
from uuid import uuid4

from test_project_api import access
from test_reservation_api import PERMISSIONS
import test_reservation_api
from test_warehouse_api import call


class DispatchApi(unittest.TestCase):
    def setUp(self):
        self.fixture = test_reservation_api.ReservationApi()
        self.fixture.setUp()
        self.manager = access(*PERMISSIONS, "dispatch.manage")
        self.project, self.reservations, self.bom, self.item = self.fixture.project()
        self.source, self.other = self.fixture.positions(self.reservations,self.item)[:2]
        self.allocations = self.project + "/allocations"
        self.dispatches = self.project + "/dispatches"

    def allocate(self, position, reserved, allocated, expires=None):
        reservation, row = self.fixture.reserve(self.reservations,self.item,position["id"],reserved,expires)
        status, allocation, _ = self.fixture.write("POST",self.allocations,
            dict(reservationId=row["id"],reservationVersion=row["version"],quantity=allocated),actor=self.manager)
        self.assertEqual(status,201,allocation)
        return reservation,row,allocation

    def dispatch(self, items, reference="Sample project shipment", key=None):
        return self.fixture.write("POST",self.dispatches,dict(reference=reference,items=items),key,actor=self.manager)

    def stock(self, position):
        state = call("GET",f"/api/warehouses/{position['warehouseId']}/inventory?search=DEMO-PV550",self.manager)[1]
        return next(item for item in state["items"] if item["id"] == position["id"])

    def test_partial_and_final_dispatch_update_stock_and_retry_once(self):
        project_reader = access("project.read", "warehouse.read", "warehouse.all", ids=[int(self.project.rsplit("/",1)[1])])
        original = self.stock(self.source)
        reservation, initial, allocation = self.allocate(self.source,5,5)
        self.assertEqual(self.stock(self.source)["physical"],original["physical"])
        self.assertEqual(self.stock(self.source)["reserved"],original["reserved"]+5)
        self.assertEqual(call("GET","/api/projects/overview",project_reader)[1]["pendingAllocations"],1)
        reduced = dict(version=initial["version"],quantity=4)
        self.assertEqual(self.fixture.write("PUT",reservation,reduced)[0],409)

        key = uuid4()
        partial = [dict(allocationId=allocation["id"],quantity=2)]
        with ThreadPoolExecutor(max_workers=2) as pool:
            responses = list(pool.map(lambda _: self.dispatch(partial,key=key),range(2)))
        self.assertTrue(all(status == 201 for status,_,_ in responses),responses)
        self.assertEqual(responses[0][1]["dispatch"]["id"],responses[1][1]["dispatch"]["id"])
        self.assertEqual(self.dispatch(partial,reference="Changed",key=key)[0],409)
        line = call("GET",self.bom,self.manager)[1]
        self.assertEqual((line["reservedQuantity"],line["dispatchedQuantity"],line["shortage"]),(3,2,235))
        self.assertEqual(self.stock(self.source)["physical"],original["physical"]-2)
        self.assertEqual(self.stock(self.source)["available"],original["available"]-5)
        self.assertEqual(call("GET",reservation,self.manager)[1]["quantity"],3)
        self.assertEqual(self.dispatch([dict(allocationId=allocation["id"],quantity=4)])[0],409)
        status, result, headers = self.dispatch([dict(allocationId=allocation["id"],quantity=3)])
        self.assertEqual(status,201,result)
        self.assertEqual(result["dispatch"]["destination"],"Example site")
        self.assertEqual(call("GET",headers["Location"],self.manager)[1]["items"][0]["quantity"],3)
        self.assertEqual(call("GET",headers["Location"],access("project.all","project.read"))[0],404)
        self.assertEqual(call("GET",reservation,self.manager)[1]["status"],"CONSUMED")
        self.assertEqual(call("GET",self.allocations,self.manager)[1]["items"][0]["status"],"DISPATCHED")
        self.assertEqual(call("GET",self.bom,self.manager)[1]["dispatchedQuantity"],5)
        self.assertEqual(self.stock(self.source)["physical"],original["physical"]-5)
        self.assertEqual(self.stock(self.source)["reserved"],original["reserved"])
        self.assertEqual(call("GET","/api/projects/overview",project_reader)[1]["pendingAllocations"],0)
        movement = call("GET",f"/api/warehouses/{self.source['warehouseId']}/movements",self.manager)[1]["items"]
        self.assertTrue(any(entry["type"] == "PROJECT_DISPATCH" and entry["reference"] == f"PD-{result['dispatch']['id']}"
                            and entry["quantity"] == -3 for entry in movement))

    def test_scope_cancellation_and_expiry(self):
        reservation, initial, allocation = self.allocate(self.source,4,3)
        payload = dict(reservationId=initial["id"],reservationVersion=initial["version"],quantity=3)
        self.assertEqual(self.fixture.write("POST",self.allocations,payload)[0],403)
        self.assertEqual(self.fixture.write("POST",self.allocations,payload,actor=self.manager)[0],409)
        endpoint = f"{self.allocations}/{allocation['id']}/cancel"
        key = str(uuid4())
        self.assertEqual(call("POST",endpoint,self.manager,headers={"Idempotency-Key":key})[0],200)
        self.assertEqual(call("POST",endpoint,self.manager,headers={"Idempotency-Key":key})[0],200)
        self.assertEqual(call("GET",reservation,self.manager)[1]["quantity"],4)
        self.assertEqual(self.fixture.write("POST",reservation+"/release",dict(version=initial["version"]))[0],200)
        expires = (datetime.now(timezone.utc)+timedelta(seconds=2)).isoformat()
        expiring, _, allocated = self.allocate(self.other,2,1,expires)
        for _ in range(60):
            if call("GET",expiring,self.manager)[1]["status"] == "EXPIRED":
                break
            time.sleep(0.1)
        rows = call("GET",self.allocations+"?status=CANCELLED",self.manager)[1]["items"]
        self.assertEqual(next(item for item in rows if item["id"] == allocated["id"])["cancellationReason"],"Reservation expired")
        self.assertEqual(self.dispatch([dict(allocationId=allocated["id"],quantity=1)])[0],409)
        self.assertEqual(call("GET",self.bom,self.manager)[1]["dispatchedQuantity"],0)

    def test_batch_uses_one_warehouse_and_rolls_back_on_invalid_line(self):
        first, _, a = self.allocate(self.source,5,4)
        other, _, b = self.allocate(self.other,4,4)
        lines = [dict(allocationId=a["id"],quantity=2),dict(allocationId=b["id"],quantity=2)]
        self.assertEqual(self.dispatch(lines)[0],400)
        self.assertEqual(self.dispatch([lines[0],lines[0]])[0],400)
        self.assertEqual(self.dispatch([lines[0],{**lines[1],"quantity":9}])[0],409)
        self.assertEqual(call("GET",first,self.manager)[1]["quantity"],5)
        self.assertEqual(call("GET",other,self.manager)[1]["quantity"],4)
        self.assertEqual(call("GET",self.dispatches,self.manager)[1]["total"],0)
        self.assertEqual(call("GET",self.bom,self.manager)[1]["dispatchedQuantity"],0)

        cable = call("GET",self.project+"/bom/materials?search=DEMO-CAB6",self.manager)[1]["items"][0]
        status, item, _ = call("POST",self.project+"/bom",self.manager,
                               dict(variantId=cable["variantId"],required=20,requiredBy="2027-01-22"))
        self.assertEqual(status,201,item)
        cable_bin = next(row for row in self.fixture.positions(self.reservations,item["id"])
                         if row["warehouseId"] == self.source["warehouseId"])
        _, cable_reservation = self.fixture.reserve(self.reservations,item["id"],cable_bin["id"],5)
        status, cable_allocation, _ = self.fixture.write("POST",self.allocations,dict(
            reservationId=cable_reservation["id"],reservationVersion=cable_reservation["version"],quantity=5),actor=self.manager)
        self.assertEqual(status,201,cable_allocation)
        status, shipment, _ = self.dispatch([lines[0],dict(allocationId=cable_allocation["id"],quantity=2.5)])
        self.assertEqual(status,201,shipment)
        self.assertEqual({item["sku"]:item["quantity"] for item in shipment["items"]},{"DEMO-PV550":2,"DEMO-CAB6":2.5})

    def test_distinct_dispatch_requests_compete_and_cancellation_preserves_shipment(self):
        reservation, _, allocation = self.allocate(self.source,4,4)
        lines = [dict(allocationId=allocation["id"],quantity=3)]
        with ThreadPoolExecutor(max_workers=2) as pool:
            responses = list(pool.map(lambda i: self.dispatch(lines,reference=f"Shipment {i}"),range(2)))
        self.assertEqual(sorted(status for status,_,_ in responses),[201,409],responses)
        project = call("GET",self.project,self.manager)[1]
        self.assertEqual(call("PUT",self.project,self.manager,{**project,"status":"CANCELLED"})[0],200)
        self.assertEqual(call("GET",reservation,self.manager)[1]["status"],"CANCELLED")
        self.assertEqual(call("GET",self.allocations,self.manager)[1]["items"][0]["status"],"CANCELLED")
        line = call("GET",self.bom,self.manager)[1]
        self.assertEqual((line["reservedQuantity"],line["dispatchedQuantity"]),(0,3))
        self.assertEqual(call("GET",self.dispatches,self.manager)[1]["total"],1)


if __name__ == "__main__":
    unittest.main(verbosity=2)

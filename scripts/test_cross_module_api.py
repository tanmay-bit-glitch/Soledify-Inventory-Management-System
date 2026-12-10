"""Cross-module supply reconciliation and dispatch rollback on a disposable stack."""
from datetime import datetime, timedelta
import os
import subprocess
import unittest
from uuid import uuid4
from zoneinfo import ZoneInfo

from test_project_api import access
from test_reservation_api import PERMISSIONS
from test_warehouse_api import call


class CrossModuleApi(unittest.TestCase):
    def setUp(self):
        self.manager = access(*PERMISSIONS,"warehouse.create","dispatch.manage","transfer.dispatch","transfer.receive")
        self.checker = access("warehouse.read","warehouse.all","transfer.approve",subject="cross-module-checker")
        self.pune = self.get("/api/warehouses?search=DEMO-PNQ")["items"][0]["id"]

    def check(self, method, path, expected=200, body=None, headers=None):
        status, value, response_headers = call(method,path,self.manager,body,headers)
        self.assertEqual(status,expected,(method,path,value))
        return value,response_headers

    def get(self, path):
        return self.check("GET",path)[0]

    def post(self, path, body=None, status=200, key=None):
        return self.check("POST",path,status,body,{"Idempotency-Key":str(key or uuid4())})[0]

    def project(self, warehouse, *materials):
        today = datetime.now(ZoneInfo("Asia/Kolkata")).date()
        project, headers = self.check("POST","/api/projects",201,dict(code="FLOW-"+uuid4().hex[:10],
              name="Cross-module solar project",site="Integration test site",managerSubject="flow-manager",managerName="Flow Manager",
              capacity=50,capacityUnit="KW",startDate=today.isoformat(),deadline=(today+timedelta(days=5)).isoformat(),status="PLANNING"))
        path = headers["Location"]
        lines = []
        for sku, quantity in materials:
            entry = next(row for row in self.get(path+"/bom/materials?search="+sku)["items"] if row["sku"]==sku)
            line, item_headers = self.check("POST",path+"/bom",201,dict(variantId=entry["variantId"],required=quantity,
                    preferredWarehouseId=warehouse,requiredBy=(today+timedelta(days=1)).isoformat(),critical=True))
            lines.append((line,item_headers["Location"]))
        return project,path,lines

    def stock(self, warehouse, sku):
        return next((row for row in self.get(f"/api/warehouses/{warehouse}/inventory?search={sku}")["items"]
                     if row["sku"]==sku),None)

    def reserve(self, project, bom, position, quantity):
        value, headers = self.check("POST",project+"/reservations",201,dict(bomItemId=bom["id"],
                positionId=position["id"],quantity=quantity),{"Idempotency-Key":str(uuid4())})
        return value,headers["Location"]

    def allocate(self, path, reservation, quantity):
        return self.post(path+"/allocations",dict(reservationId=reservation["id"],
                reservationVersion=reservation["version"],quantity=quantity),status=201)

    def test_partial_transfer_becomes_project_stock_and_dispatch(self):
        site = self.post("/api/warehouses",dict(code="FIELD-"+uuid4().hex[:10],name="Integration field warehouse",
                address="Site road",city="Pune",region="Maharashtra",postalCode="411011",country="India"),status=201)
        destination = site["id"]
        locations = f"/api/warehouses/{destination}/locations"
        zone = self.post(locations,dict(kind="ZONE",code="Z",name="Field zone"),status=201)
        rack = self.post(locations,dict(kind="RACK",parentId=zone["id"],code="R",name="Site rack"),status=201)
        bin_ = self.post(locations,dict(kind="BIN",parentId=rack["id"],code="B",name="Receiving bin"),status=201)
        sku = "DEMO-PV550"
        project,path,lines = self.project(destination,(sku,6))
        bom,bom_path = lines[0]
        readiness = path+"/readiness"
        self.assertIsNone(self.stock(destination,sku))
        self.assertEqual(self.get(readiness)["summary"]["percent"],0)
        self.assertEqual(self.get(readiness)["summary"]["status"],"AT_RISK")
        self.assertEqual(self.get(f"/api/forecasts?warehouseId={destination}&search={sku}")["rows"]["items"][0]["restock"]["quantity"],6)

        source = self.stock(self.pune,sku)
        transfer, headers = self.check("POST","/api/transfers",201,dict(sourceId=self.pune,destinationId=destination,
             destinationBinId=bin_["id"],reason="Project integration exercise",items=[dict(positionId=source["id"],quantity=8)]))
        transfer_path = headers["Location"]
        self.post(transfer_path+"/submit")
        self.assertEqual(call("POST",transfer_path+"/approve",self.checker)[0],200)
        self.post(transfer_path+"/dispatch",dict(detail="FLOW-SHIPPING"))
        traveling = self.post(transfer_path+"/in-transit")
        item_id = traveling["items"][0]["id"]
        transit = self.stock(destination,sku)
        self.assertEqual((transit["physical"],transit["incoming"],transit["available"]),(0,8,0))
        self.assertEqual(self.get(readiness)["summary"]["percent"],0)
        supply = self.get(readiness+f"/{bom['id']}/supply")
        self.assertIn(transfer["transfer"]["id"],[row["id"] for row in supply["pendingTransfers"]])

        partial = dict(items=[dict(itemId=item_id,received=3,damaged=1,missing=0)])
        receipt_key = uuid4()
        self.post(transfer_path+"/receive",partial,key=receipt_key)
        self.post(transfer_path+"/receive",partial,key=receipt_key)
        received = self.stock(destination,sku)
        self.assertEqual((received["physical"],received["unavailable"],received["incoming"],received["available"]),(4,1,4,3))
        held,reservation_path = self.reserve(path,bom,received,3)
        self.assertEqual(self.get(readiness)["summary"]["percent"],50)
        remaining = dict(items=[dict(itemId=item_id,received=4,damaged=0,missing=0)])
        self.post(transfer_path+"/receive",remaining)
        self.post(transfer_path+"/complete")
        updated = self.check("PUT",reservation_path,200,dict(quantity=6,version=held["version"]),
                             {"Idempotency-Key":str(uuid4())})[0]
        self.assertEqual(self.get(readiness)["summary"]["status"],"READY")
        self.check("PUT",path,200,{**project,"status":"MATERIAL_READY"})
        allocation = self.allocate(path,updated,6)
        first = self.post(path+"/dispatches",dict(reference="FLOW-FIRST",
            items=[dict(allocationId=allocation["id"],quantity=2)]),status=201)
        self.assertEqual(self.get(readiness)["summary"]["percent"],100)
        self.assertEqual(self.get(bom_path)["reservedQuantity"],4)
        final = self.post(path+"/dispatches",dict(reference="FLOW-FINAL",
            items=[dict(allocationId=allocation["id"],quantity=4)]),status=201)
        self.assertEqual(self.get(reservation_path)["status"],"CONSUMED")
        self.assertEqual(self.get(readiness)["summary"]["fulfilledLines"],1)
        self.assertEqual(self.get(path)["status"],"MATERIAL_READY")
        self.assertEqual(self.get(path+"/shortages")["total"],0)
        stock = self.stock(destination,sku)
        self.assertEqual((stock["physical"],stock["unavailable"],stock["reserved"],stock["incoming"],stock["available"]),(2,1,0,0,1))
        movements = self.get(f"/api/warehouses/{destination}/movements")["items"]
        shipped = {move["reference"]:move["quantity"] for move in movements if move["type"]=="PROJECT_DISPATCH"}
        self.assertEqual(shipped,{f"PD-{first['dispatch']['id']}":-2,f"PD-{final['dispatch']['id']}":-4})

    @unittest.skipUnless(os.getenv("SOLEDIFY_TEST_DB_SOCKET"),"requires isolated MySQL runner for write fault injection")
    def test_second_dispatch_write_failure_rolls_back_and_same_key_retries(self):
        _,path,lines = self.project(self.pune,("DEMO-PV550",4),("DEMO-CAB6",5))
        allocations = []
        snapshots = []
        for sku,(line,bom_path) in zip(("DEMO-PV550","DEMO-CAB6"),lines):
            stock = self.stock(self.pune,sku)
            reservation,reservation_path = self.reserve(path,line,stock,4)
            allocations.append(self.allocate(path,reservation,3))
            snapshots.append((sku,self.stock(self.pune,sku),bom_path,self.get(bom_path),reservation_path,self.get(reservation_path)))
        reference = "FAULT-"+uuid4().hex[:10]
        trigger = "test_dispatch_"+uuid4().hex[:10]
        fault = ("CREATE TRIGGER " + trigger + " BEFORE INSERT ON material_dispatch_items FOR EACH ROW "
                 "SET NEW.quantity = IF(NEW.sku='DEMO-CAB6' AND "
                 "(SELECT reference FROM material_dispatches WHERE id=NEW.dispatch_id)='" + reference + "',NULL,NEW.quantity)")
        client = [os.environ["SOLEDIFY_TEST_MYSQL_CLIENT"],"--no-defaults","--protocol=socket",
                  "--socket="+os.environ["SOLEDIFY_TEST_DB_SOCKET"],"-u","root",os.getenv("SOLEDIFY_TEST_AUTH_DB_NAME","soledify")]
        key = str(uuid4())
        body = dict(reference=reference,items=[dict(allocationId=item["id"],quantity=2) for item in allocations])
        movement_path = f"/api/warehouses/{self.pune}/movements?search=PROJECT_DISPATCH"
        before_movements = self.get(movement_path)["total"]
        subprocess.run([*client,"-e",fault],check=True)
        try:
            self.check("POST",path+"/dispatches",500,body,{"Idempotency-Key":key})
            self.assertEqual(self.get(path+"/dispatches")["total"],0)
            self.assertTrue(all(item["dispatchedQuantity"]==0 for item in self.get(path+"/allocations")["items"]))
            for sku,stock,bom_path,bom,reservation_path,reservation in snapshots:
                self.assertEqual(self.stock(self.pune,sku),stock)
                self.assertEqual(self.get(bom_path),bom)
                self.assertEqual(self.get(reservation_path),reservation)
            self.assertEqual(self.get(movement_path)["total"],before_movements)
        finally:
            subprocess.run([*client,"-e","DROP TRIGGER "+trigger],check=True)
        delivered = self.post(path+"/dispatches",body,status=201,key=key)
        replay = self.post(path+"/dispatches",body,status=201,key=key)
        self.assertEqual(delivered["dispatch"]["id"],replay["dispatch"]["id"])
        self.assertEqual(len(delivered["items"]),2)
        self.assertEqual(self.get(path+"/dispatches")["total"],1)
        self.assertEqual(self.get(movement_path)["total"],before_movements+2)


if __name__ == "__main__":
    unittest.main(verbosity=2)

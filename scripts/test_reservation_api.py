"""Exercise project reservations and transfer competition on a disposable MySQL stack."""
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
import time
import unittest
from uuid import uuid4

from test_project_api import access
from test_warehouse_api import call

PERMISSIONS = ("project.all", "project.manage", "project.create", "bom.manage", "reservation.create", "reservation.release",
               "warehouse.all", "warehouse.manage", "transfer.create", "transfer.approve")


class ReservationApi(unittest.TestCase):
    def setUp(self):
        self.manager = access(*PERMISSIONS)

    def project(self, required=240):
        self.project_data = dict(code="RES-" + uuid4().hex[:10], name="Solar reservation test", site="Example site",
                                 managerName="Test Manager", managerSubject="reservation-test", capacity=125, capacityUnit="KW",
                                 startDate="2027-01-01", deadline="2027-01-31", status="PLANNING")
        status, project, headers = call("POST", "/api/projects", self.manager, self.project_data)
        self.assertEqual(status, 201, project)
        project_path = headers["Location"]
        bom = project_path + "/bom"
        catalog = call("GET", bom + "/materials?search=DEMO-PV550", self.manager)[1]["items"]
        variant = next(item["variantId"] for item in catalog if item["sku"] == "DEMO-PV550")
        status, item, headers = call("POST", bom, self.manager, dict(variantId=variant, required=required, requiredBy="2027-01-22"))
        self.assertEqual(status, 201, item)
        return project_path, project_path + "/reservations", headers["Location"], item["id"]

    def positions(self, base, item):
        status, rows, _ = call("GET", f"{base}/positions?bomItemId={item}", self.manager)
        self.assertEqual(status, 200, rows)
        return rows

    def write(self, method, path, body, key=None, actor=None):
        return call(method, path, actor or self.manager, body, {"Idempotency-Key": str(key or uuid4())})

    def reserve(self, base, item, position, quantity, expires=None, key=None):
        body = dict(bomItemId=item, positionId=position, quantity=quantity, expiresAt=expires)
        status, record, headers = self.write("POST", base, body, key)
        self.assertEqual(status, 201, record)
        return headers["Location"], record

    def test_partial_multiwarehouse_edit_release_and_cancellation(self):
        project, base, bom, item = self.project()
        first, second = self.positions(base,item)[:2]
        self.assertNotEqual(first["warehouseId"], second["warehouseId"])
        key = uuid4()
        path, original = self.reserve(base,item,first["id"],3,key=key)
        self.assertEqual(self.reserve(base,item,first["id"],3,key=key)[1]["id"],original["id"])
        duplicate = dict(bomItemId=item,positionId=first["id"],quantity=4)
        self.assertEqual(self.write("POST",base,duplicate,key)[0],409)
        self.assertEqual(self.write("POST",base,duplicate)[0],409)
        self.assertEqual(self.write("POST",base,{**duplicate,"quantity":0.5})[0],400)
        self.assertEqual(self.write("POST",base,{**duplicate,"positionId":second["id"],"quantity":9999})[0],409)
        self.assertEqual(self.write("POST",base,duplicate,actor=access("project.all","project.read"))[0],403)
        self.assertEqual(call("GET",path,access("project.all","project.read"))[0],404)
        self.assertEqual(call("GET",path,access("warehouse.all","warehouse.read","project.read"))[0],404)
        self.assertEqual(call("POST",f"/api/warehouses/{first['warehouseId']}/deactivate",self.manager)[0],409)

        status, edited, _ = self.write("PUT",path,dict(quantity=5,version=original["version"]))
        self.assertEqual(status,200,edited)
        self.assertEqual(self.write("PUT",path,dict(quantity=6,version=original["version"]))[0],409)
        other, _ = self.reserve(base,item,second["id"],4)
        self.assertEqual(call("GET",bom,self.manager)[1]["reservedQuantity"],9)
        self.assertEqual(call("GET",bom,self.manager)[1]["shortage"],231)

        release = dict(version=edited["version"])
        release_key = uuid4()
        actor = access("project.all","project.read","reservation.release","warehouse.read","warehouse.all")
        self.assertEqual(self.write("POST",path+"/release",release,release_key,actor)[0],200)
        self.assertEqual(self.write("POST",path+"/release",release,release_key,actor)[0],200)
        self.assertEqual(call("GET",bom,self.manager)[1]["reservedQuantity"],4)
        self.assertEqual(call("PUT",project,self.manager,{**self.project_data,"status":"CANCELLED","version":0})[0],200)
        self.assertEqual(call("GET",other,self.manager)[1]["status"],"CANCELLED")
        self.assertEqual(call("GET",bom,self.manager)[1]["reservedQuantity"],0)
        history = call("GET",path+"/history",self.manager)[1]["items"]
        self.assertEqual([event["action"] for event in history],["RELEASED","UPDATE","CREATE"])
        self.assertEqual(self.write("POST",base,duplicate)[0],409)

    def test_expiry_restores_position_and_bom_quantities(self):
        _, base, bom, item = self.project()
        position = self.positions(base,item)[0]
        expiry = (datetime.now(timezone.utc)+timedelta(seconds=2)).isoformat()
        path, _ = self.reserve(base,item,position["id"],2,expiry)
        self.assertEqual(call("GET",bom,self.manager)[1]["reservedQuantity"],2)
        for _ in range(60):
            if call("GET",path,self.manager)[1]["status"] == "EXPIRED":
                break
            time.sleep(0.1)
        self.assertEqual(call("GET",path,self.manager)[1]["status"],"EXPIRED")
        self.assertEqual(call("GET",bom,self.manager)[1]["reservedQuantity"],0)
        stock = next(p for p in self.positions(base,item) if p["id"] == position["id"])
        self.assertEqual(stock["available"],position["available"])
        self.assertEqual(call("GET",path+"/history",self.manager)[1]["items"][0]["actor"],"system")

    def test_reservation_and_transfer_cannot_both_claim_same_stock(self):
        _, base, _, item = self.project()
        position = self.positions(base,item)[0]
        amount = int(position["available"])
        destination = self.positions(base,item)[1]["warehouseId"]
        bins = call("GET",f"/api/warehouses/{destination}/locations",self.manager)[1]
        destination_bin = next(location["id"] for location in bins if location["kind"] == "BIN")
        status, data, _ = call("POST","/api/transfers",self.manager,dict(
            sourceId=position["warehouseId"],destinationId=destination,destinationBinId=destination_bin,
            reason="Concurrency exercise",items=[dict(positionId=position["id"],quantity=amount)]))
        self.assertEqual(status,201,data)
        transfer_id = data["transfer"]["id"]
        self.assertEqual(call("POST",f"/api/transfers/{transfer_id}/submit",self.manager)[0],200)
        checker = access("warehouse.read", "warehouse.all", "transfer.approve", subject="reservation-transfer-checker")
        with ThreadPoolExecutor(max_workers=2) as pool:
            reserve = pool.submit(self.write,"POST",base,dict(bomItemId=item,positionId=position["id"],quantity=amount))
            approve = pool.submit(call,"POST",f"/api/transfers/{transfer_id}/approve",checker)
            a, b = reserve.result(), approve.result()
        self.assertIn((a[0],b[0]),[(201,409),(409,200)],(a,b))
        self.assertEqual(call("POST",f"/api/transfers/{transfer_id}/cancel",self.manager)[0],200)
        if a[0] == 201:
            self.assertEqual(self.write("POST",a[2]["Location"]+"/release",dict(version=a[1]["version"]))[0],200)

    def test_competing_projects_and_same_key_retries(self):
        _, base1, _, item1 = self.project()
        _, base2, _, item2 = self.project()
        position = self.positions(base1,item1)[0]
        body1 = dict(bomItemId=item1,positionId=position["id"],quantity=int(position["available"]))
        body2 = {**body1,"bomItemId":item2}
        key = uuid4()
        with ThreadPoolExecutor(max_workers=3) as pool:
            first = pool.submit(self.write,"POST",base1,body1,key)
            retry = pool.submit(self.write,"POST",base1,body1,key)
            other = pool.submit(self.write,"POST",base2,body2)
            a, repeat, b = first.result(), retry.result(), other.result()
        self.assertEqual(a[0],repeat[0])
        self.assertEqual(sorted([a[0],b[0]]),[201,409],(a,b))
        if a[0] == 201:
            self.assertEqual(a[1]["id"],repeat[1]["id"])
        winner = a if a[0] == 201 else b
        self.assertEqual(self.write("POST",winner[2]["Location"]+"/release",dict(version=winner[1]["version"]))[0],200)


if __name__ == "__main__":
    unittest.main(verbosity=2)

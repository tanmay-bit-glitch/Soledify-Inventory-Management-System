"""Check forecasts and project risk against MySQL with scoped demo data."""
from datetime import datetime, timedelta
from zoneinfo import ZoneInfo
import unittest
import uuid

from test_project_api import access
from test_warehouse_api import call
from warehouse_token import token
from test_warehouse_api import CONFIG


class InsightsApi(unittest.TestCase):
    def setUp(self):
        self.manager = access("project.manage","project.create","project.all","bom.manage","warehouse.read","warehouse.all","transfer.create")
        warehouses = call("GET","/api/warehouses?size=100",self.manager)[1]
        self.sites = {site["code"]:site["id"] for site in warehouses["items"]}

    def project(self, *lines):
        today = datetime.now(ZoneInfo("Asia/Kolkata")).date()
        status, project, _ = call("POST","/api/projects",self.manager,dict(code="FORE-" + uuid.uuid4().hex[:10],
            name="Forecast scope fixture", site="Example site", managerName="Test Manager", managerSubject="forecast-test",
            capacity=10,capacityUnit="KW",startDate=(today-timedelta(days=5)).isoformat(),
            deadline=(today+timedelta(days=30)).isoformat(),status="PLANNING"))
        self.assertEqual(status,201,project)
        bom = f"/api/projects/{project['id']}/bom"
        for sku, required, site in lines:
            choices = call("GET",bom+"?search="+sku,self.manager)
            self.assertEqual(choices[0],200,choices[1])
            catalog = call("GET",bom+"/materials?search="+sku,self.manager)[1]["items"]
            variant = next(entry["variantId"] for entry in catalog if entry["sku"]==sku)
            status, response, _ = call("POST",bom,self.manager,dict(variantId=variant,required=required,
                preferredWarehouseId=self.sites[site],requiredBy=today.isoformat(),critical=True))
            self.assertEqual(status,201,response)
        return project

    def forecast(self, search, warehouse="DEMO-NSK", token_value=None, horizon=28):
        status, result, _ = call("GET",f"/api/forecasts?search={search}&warehouseId={self.sites[warehouse]}&horizonDays={horizon}",
                                 token_value or self.manager)
        self.assertEqual(status,200,result)
        return result

    def test_forecast_horizon_history_uncertainty_and_lead_time(self):
        overview = self.forecast("DEMO-PV550-ALT")
        record = overview["rows"]["items"][0]
        self.assertEqual(overview["historyWeeks"],8)
        self.assertEqual(record["activeWeeks"],6)
        self.assertEqual(record["observedDemand"],21)
        self.assertEqual(record["forecast"],dict(demand=10.5,low=0,high=20,confidence="MODERATE"))
        self.assertEqual(record["leadDays"],21)
        self.assertTrue(record["supplierLeadKnown"])
        self.assertEqual(record["restock"]["historyDemand"],7.875)
        self.assertEqual(self.forecast("DEMO-PV550-ALT",horizon=56)["rows"]["items"][0]["forecast"]["demand"],21)
        sparse = self.forecast("DEMO-INV10")["rows"]["items"][0]
        self.assertFalse(sparse["supplierLeadKnown"])
        self.assertEqual(sparse["forecast"]["confidence"],"INSUFFICIENT_HISTORY")
        self.assertIsNone(sparse["forecast"]["demand"])
        stock = self.forecast("DEMO-CAB6","DEMO-PNQ")["rows"]["items"][0]
        self.assertGreater(stock["incoming"],0)
        self.assertEqual(call("GET","/api/forecasts?horizonDays=100",self.manager)[0],400)

    def test_restock_tracks_visible_project_demand_even_without_a_bin(self):
        project = self.project(("DEMO-PV550-ALT",35,"DEMO-NSK"),("DEMO-PV550-CONNECTOR-X",4,"DEMO-NSK"))
        scoped = access("project.read","warehouse.read","warehouse.all",ids=[project["id"]])
        result = self.forecast("DEMO-PV550-ALT",token_value=scoped)["rows"]["items"][0]
        self.assertEqual(result["available"],25)
        self.assertEqual(result["restock"]["projectDemand"],35)
        self.assertEqual(result["restock"]["quantity"],10)

        missing = self.forecast("DEMO-PV550-CONNECTOR-X",token_value=scoped)["rows"]["items"][0]
        self.assertEqual(missing["available"],0)
        self.assertEqual(missing["restock"]["quantity"],4)
        other = access("project.read","warehouse.read","warehouse.all",ids=[9999999])
        self.assertEqual(self.forecast("DEMO-PV550-ALT",token_value=other)["rows"]["items"][0]["restock"]["projectDemand"],0)
        warehouse_only = access("warehouse.read","warehouse.all")
        external = self.forecast("DEMO-PV550-ALT",token_value=warehouse_only)
        self.assertFalse(external["projectDemandVisible"])
        self.assertIsNone(external["rows"]["items"][0]["restock"]["projectDemand"])
        self.assertEqual(self.forecast("DEMO-PV550-CONNECTOR-X",token_value=warehouse_only)["rows"]["total"],0)

    def test_risk_and_pending_transfers_respect_both_scopes(self):
        project = self.project(("DEMO-PV550",15,"DEMO-PNQ"))
        positions = call("GET",f"/api/warehouses/{self.sites['DEMO-NGP']}/inventory?search=DEMO-PV550",self.manager)[1]["items"]
        panel = next(row for row in positions if row["sku"]=="DEMO-PV550")
        bins = call("GET",f"/api/warehouses/{self.sites['DEMO-PNQ']}/locations",self.manager)[1]
        bin_id = next(location["id"] for location in bins if location["kind"]=="BIN")
        status, transfer, _ = call("POST","/api/transfers",self.manager,dict(sourceId=self.sites["DEMO-NGP"],
            destinationId=self.sites["DEMO-PNQ"],destinationBinId=bin_id,reason="Risk scenario",
            items=[dict(positionId=panel["id"],quantity=3)]))
        self.assertEqual(status,201,transfer)
        transfer_id = transfer["transfer"]["id"]
        self.assertEqual(call("POST",f"/api/transfers/{transfer_id}/submit",self.manager)[0],200)

        reader = access("project.read","warehouse.all","warehouse.read",ids=[project["id"]])
        result = call("GET","/api/insights?atRiskOnly=true",reader)[1]
        self.assertEqual(result["risks"]["total"],1)
        row = result["risks"]["items"][0]
        self.assertEqual((row["criticalShortages"],row["delayRiskLines"],row["pendingTransfers"]),(1,1,1))
        self.assertTrue(result["procurementConnected"])
        project_only = access("project.read",ids=[project["id"]])
        scoped = call("GET","/api/insights",project_only)[1]
        self.assertFalse(scoped["canForecast"])
        self.assertIsNone(scoped["risks"]["items"][0]["pendingTransfers"])
        self.assertIsNone(scoped["risks"]["items"][0]["pendingPurchaseOrders"])
        self.assertEqual(call("GET","/api/forecasts",project_only)[0],403)
        limited = token(CONFIG["WAREHOUSE_DEV_SIGNING_KEY"],subject="forecast-reader",audience="soledify-warehouse",
            permissions=["project.read","warehouse.read"],project_ids=[project["id"]],warehouse_ids=[self.sites["DEMO-PNQ"]])
        self.assertEqual(call("GET","/api/insights",limited)[1]["risks"]["items"][0]["pendingTransfers"],0)
        self.assertEqual(call("GET",f"/api/forecasts?warehouseId={self.sites['DEMO-NGP']}",limited)[0],404)
        self.assertEqual(call("GET","/api/insights")[0],401)
        self.assertEqual(call("POST","/api/transfers/"+str(transfer_id)+"/cancel",self.manager)[0],200)


if __name__ == "__main__":
    unittest.main(verbosity=2)

"""Verify catalog constraints, scoped supply, and engineering decisions."""
import unittest
import uuid

from test_project_api import access
from test_warehouse_api import call


class RecommendationApi(unittest.TestCase):
    def setUp(self):
        self.manager = access("project.all","project.manage","project.create","bom.manage","recommendations.read","warehouse.read","warehouse.all")
        self.approver = access("project.all","project.read","recommendations.approve",subject="qualified-reviewer")
        status, project, _ = call("POST","/api/projects",self.manager,dict(code="REC-" + uuid.uuid4().hex[:10],
            name="Recommendation fixture", site="Example site", managerName="Test Manager", managerSubject="engineer",
            capacity=10, capacityUnit="KW", startDate="2027-01-01", deadline="2027-07-01", status="PLANNING"))
        self.assertEqual(status,201,project)
        self.bom = f"/api/projects/{project['id']}/bom"
        self.source = self.material("DEMO-PV550")
        self.alternative = self.material("DEMO-PV550-ALT")
        status, original, headers = call("POST",self.bom,self.manager,dict(variantId=self.source["variantId"],required=10,
                        requiredBy="2027-06-01"))
        self.assertEqual(status,201,original)
        self.line = headers["Location"]
        self.path = self.line + "/recommendations"

    def material(self, sku):
        response = call("GET",self.bom+"/materials?search="+sku,self.manager)
        self.assertEqual(response[0],200,response[1])
        return next(item for item in response[1]["items"] if item["sku"] == sku)

    def test_hard_matches_comparison_price_and_scoped_availability(self):
        status, result, _ = call("GET",self.path,self.manager)
        self.assertEqual(status,200,result)
        self.assertTrue(result["completeProfile"])
        self.assertEqual(result["requestedPrice"],8950)
        self.assertEqual([item["sku"] for item in result["candidates"]],["DEMO-PV550-ALT"])
        candidate = result["candidates"][0]
        self.assertEqual(candidate["compatibilityStatus"],"CATALOG_MATCH")
        self.assertTrue(candidate["approvalRequired"])
        self.assertIn("Manufacturer",candidate["differences"])
        self.assertIn("Warranty",candidate["differences"])
        self.assertEqual(candidate["available"],25)
        self.assertEqual(candidate["priceDifference"],-200)
        self.assertEqual(candidate["warehouses"][0]["code"],"DEMO-NSK")

        reader = access("project.all","project.read","recommendations.read")
        scoped = call("GET",self.path,reader)[1]
        self.assertEqual(scoped["candidates"][0]["warehouses"],[])
        self.assertFalse(scoped["warehouseScopeAvailable"])
        self.assertEqual(call("GET",self.path,access("project.all","project.read"))[0],403)
        self.assertEqual(call("GET",self.path,access("project.read","recommendations.read"))[0],404)

        inverter = self.material("DEMO-INV10")
        status, line, headers = call("POST",self.bom,self.manager,dict(variantId=inverter["variantId"],required=1,
                        requiredBy="2027-06-01"))
        self.assertEqual(status,201,line)
        profile = call("GET",headers["Location"]+"/recommendations",self.manager)[1]
        self.assertTrue(profile["completeProfile"])
        self.assertEqual(profile["candidates"],[])

    def test_engineering_review_is_traceable_and_preserves_the_bom(self):
        wrong = self.material("DEMO-PV550-CONNECTOR-X")
        self.assertEqual(call("POST",self.path+"/reviews",self.manager,dict(candidateVariantId=wrong["variantId"]))[0],400)
        body = dict(candidateVariantId=self.alternative["variantId"])
        status, review, _ = call("POST",self.path+"/reviews",self.manager,body)
        self.assertEqual(status,200,review)
        self.assertEqual(review["state"],"PENDING")
        self.assertEqual(call("POST",self.path+"/reviews",self.manager,body)[1]["id"],review["id"])
        endpoint = self.path+f"/reviews/{review['id']}/decision"
        decision = dict(outcome="APPROVE",note="Engineering review complete for the sample.")
        self.assertEqual(call("POST",endpoint,self.manager,decision)[0],403)
        self.assertEqual(call("POST",endpoint,self.approver,dict(outcome="APPROVE",note=" "))[0],400)
        status, approved, _ = call("POST",endpoint,self.approver,decision)
        self.assertEqual(status,200,approved)
        self.assertEqual(approved["state"],"APPROVED")
        self.assertEqual(approved["reviewedBy"],"qualified-reviewer")
        self.assertEqual(call("POST",endpoint,self.approver,decision)[1]["id"],approved["id"])
        self.assertEqual(call("POST",endpoint,self.approver,dict(outcome="REJECT",note="Changed"))[0],409)
        self.assertEqual(call("GET",self.path+"/reviews",self.manager)[1]["total"],1)
        line = call("GET",self.line,self.manager)[1]
        self.assertEqual(line["sku"],"DEMO-PV550")
        self.assertEqual(line["version"],0)


if __name__ == "__main__":
    unittest.main(verbosity=2)

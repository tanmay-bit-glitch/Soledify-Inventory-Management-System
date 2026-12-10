"""Phase 3 integration checks for a disposable development database."""
import unittest
import uuid

from test_warehouse_api import CONFIG, call
from warehouse_token import token


def access(*permissions, subject="project-test", ids=()):
    return token(CONFIG["WAREHOUSE_DEV_SIGNING_KEY"], subject=subject, audience="soledify-warehouse",
                 permissions=list(permissions), project_ids=ids)


class ProjectApi(unittest.TestCase):
    def test_scope_validation_and_revision(self):
        manager = access("project.all", "project.manage", "project.create")
        reader = access("project.all", "project.read")
        data = dict(code="TEST-" + uuid.uuid4().hex[:10], name="Solar trial", site="Example site",
                    managerName="Test Manager", managerSubject="Test-Manager", capacity=1.25, capacityUnit="MW",
                    customerRef="DEMO-C01", startDate="2027-01-01", deadline="2027-01-31", status="PLANNING")
        base = "/api/projects"
        self.assertEqual(call("GET", base)[0], 401)
        self.assertEqual(call("GET", base, access("warehouse.all", "warehouse.manage"))[0], 403)
        self.assertEqual(call("POST", base, reader, data)[0], 403)
        self.assertEqual(call("POST", base, manager, {**data, "deadline": "2026-12-01"})[0], 400)
        self.assertEqual(call("POST", base, manager, {**data, "customerRef": "wrong"})[0], 400)
        self.assertEqual(call("POST", base, manager, {**data, "capacity": 0})[0], 400)
        self.assertEqual(call("POST", base, manager, {**data, "status": "MATERIAL_READY"})[0], 400)
        status, created, headers = call("POST", base, manager, data)
        self.assertEqual(status, 201, created)
        path = headers["Location"]
        self.assertEqual(created["capacityUnit"], "MW")
        self.assertEqual(created["customerName"], "Example Solar Cooperative")
        self.assertEqual(call("POST", base, manager, data)[0], 409)
        own = access("project.manage", subject="Test-Manager")
        foreign = access("project.read", subject="test-manager")
        self.assertEqual(call("GET", path, foreign)[0], 404)
        self.assertEqual(call("GET", path + "/activity", foreign)[0], 404)
        self.assertEqual(call("GET", path, own)[0], 200)
        scoped = access("project.read", ids=[created["id"]])
        self.assertEqual(call("GET", base + "/overview", scoped)[1]["total"], 1)
        self.assertEqual(call("GET", base + "?search=" + data["code"], scoped)[1]["total"], 1)
        update = {**data, "version": created["version"], "status": "IN_PROGRESS"}
        self.assertEqual(call("PUT", path, own, {**update, "managerSubject": "someone-else"})[0], 403)
        self.assertEqual(call("PUT", path, own, update)[0], 200)
        self.assertEqual(call("PUT", path, own, update)[0], 409)
        self.assertEqual(call("GET", path + "/activity", reader)[1]["total"], 2)
        self.assertEqual(call("GET", base + "?status=PLANNING", scoped)[1]["total"], 0)

        # project.all + project.manage without project.create -> 403
        no_create = access("project.all", "project.manage")
        self.assertFalse(call("GET", base + "/overview", no_create)[1]["canCreate"])
        self.assertEqual(call("POST", base, no_create, data)[0], 403)

        # project.create without project.all defaults manager_subject to creator and grants manager visibility
        scoped_pm = access("project.read", "project.manage", "project.create", subject="scoped-pm")
        self.assertTrue(call("GET", base + "/overview", scoped_pm)[1]["canCreate"])
        scoped_payload = {
            "code": "SCOPED-" + uuid.uuid4().hex[:8],
            "name": "Scoped Creator Project",
            "site": "Pune Site",
            "capacity": 2.5,
            "capacityUnit": "KW",
            "startDate": "2027-01-01",
            "deadline": "2027-02-01",
            "status": "PLANNING",
        }
        # Cannot assign another manager without project.all
        self.assertEqual(call("POST", base, scoped_pm, {**scoped_payload, "managerSubject": "someone-else", "managerName": "Other"})[0], 403)
        sc_status, sc_created, sc_headers = call("POST", base, scoped_pm, scoped_payload)
        self.assertEqual(sc_status, 201, sc_created)
        self.assertEqual(sc_created["managerSubject"], "scoped-pm")
        self.assertEqual(call("GET", sc_headers["Location"], scoped_pm)[0], 200)
        self.assertEqual(call("GET", sc_headers["Location"], foreign)[0], 404)


if __name__ == "__main__":
    unittest.main(verbosity=2)

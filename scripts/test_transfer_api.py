"""Exercise the draft, reservation, dispatch and receipt workflow on a disposable dev stack."""

from concurrent.futures import ThreadPoolExecutor
import unittest
from uuid import uuid4

from test_warehouse_api import CONFIG, call, signed
from warehouse_token import token

BASE = "/api/transfers"
MANAGER = ["warehouse.read", "warehouse.manage", "warehouse.all", "transfer.create", "transfer.approve",
           "transfer.dispatch", "transfer.receive"]


class TransferApi(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.manager = signed(MANAGER)
        cls.checker = token(CONFIG["WAREHOUSE_DEV_SIGNING_KEY"], subject="warehouse-checker-test",
                            audience=CONFIG.get("JWT_AUDIENCE", "soledify-warehouse"), permissions=MANAGER)
        cls.read_only = signed(["warehouse.read", "warehouse.all"])
        cls.source = cls.warehouse("DEMO-PNQ")
        cls.destination = cls.warehouse("DEMO-NGP")
        cls.bin = next(location for location in call("GET", f"/api/warehouses/{cls.destination}/locations", cls.manager)[1]
                       if location["kind"] == "BIN")["id"]

    @classmethod
    def warehouse(cls, code):
        return call("GET", "/api/warehouses?search=" + code, cls.manager)[1]["items"][0]["id"]

    @classmethod
    def stock(cls, warehouse, sku="DEMO-PV550"):
        result = call("GET", f"/api/warehouses/{warehouse}/inventory?search={sku}", cls.manager)
        return result[1]["items"][0]

    def payload(self, quantity=10):
        return {"sourceId": self.source, "destinationId": self.destination, "destinationBinId": self.bin,
                "reason": "Development solar transfer", "items": [{"positionId": self.stock(self.source)["id"],
                                                                  "quantity": quantity}]}

    def draft(self, payload=None):
        code, result, headers = call("POST", BASE, self.manager, payload or self.payload())
        self.assertEqual(code, 201, result)
        self.assertEqual(result["transfer"]["status"], "DRAFT")
        return headers["Location"]

    def action(self, path, action, body=None, key=None, bearer=None):
        return call("POST", f"{path}/{action}", bearer or self.manager, body,
                    {"Idempotency-Key": str(key)} if key else None)

    def assert_action(self, path, action, status, body=None, bearer=None):
        code, response, _ = self.action(path, action, body, bearer=bearer)
        self.assertEqual(code, 200, response)
        self.assertEqual(response["transfer"]["status"], status)
        return response

    def test_01_lifecycle_partial_damaged_missing_and_retries(self):
        source = self.stock(self.source)
        destination = self.stock(self.destination)
        path = self.draft()
        self.assertEqual(self.action(path, "approve")[0], 409)
        self.assert_action(path, "submit", "PENDING_APPROVAL")
        # Creator detail omits APPROVE/REJECT while keeping CANCEL; checker sees APPROVE/REJECT
        creator_detail = call("GET", path, self.manager)[1]
        self.assertNotIn("APPROVE", creator_detail["actions"])
        self.assertNotIn("REJECT", creator_detail["actions"])
        self.assertIn("CANCEL", creator_detail["actions"])
        checker_detail = call("GET", path, self.checker)[1]
        self.assertIn("APPROVE", checker_detail["actions"])
        self.assertIn("REJECT", checker_detail["actions"])
        # Self-approval and self-rejection return 403 ProblemDetail even with warehouse.all + transfer.approve
        self_status, self_problem, _ = self.action(path, "approve")
        self.assertEqual(self_status, 403, self_problem)
        self.assertEqual(self_problem["status"], 403)
        self.assertEqual(self.action(path, "reject", {"detail": "Self reject"})[0], 403)
        self.assert_action(path, "approve", "APPROVED", bearer=self.checker)
        reserved = self.stock(self.source)
        self.assertEqual(reserved["physical"], source["physical"])
        self.assertEqual(reserved["reserved"], source["reserved"] + 10)
        self.assertEqual(reserved["available"], source["available"] - 10)
        self.assertEqual(call("POST", f"/api/warehouses/{self.source}/deactivate", self.manager)[0], 409)
        self.assert_action(path, "dispatch", "DISPATCHED", {"detail": "TEST-WAYBILL"})
        self.assertEqual(self.stock(self.source)["physical"], source["physical"] - 10)
        self.assertEqual(self.stock(self.source)["reserved"], source["reserved"])
        inbound = self.stock(self.destination)
        self.assertEqual(inbound["incoming"], destination["incoming"] + 10)
        self.assertEqual(inbound["physical"], destination["physical"])
        self.assertEqual(self.action(path, "cancel")[0], 409)
        item = self.assert_action(path, "in-transit", "IN_TRANSIT")["items"][0]["id"]

        first = {"items": [{"itemId": item, "received": 3, "damaged": 1, "missing": 1}]}
        request_key = uuid4()
        with ThreadPoolExecutor(max_workers=2) as pool:
            responses = list(pool.map(lambda _: self.action(path, "receive", first, request_key), range(2)))
        for code, partial, _ in responses:
            self.assertEqual(code, 200, partial)
            self.assertEqual(partial["transfer"]["status"], "IN_TRANSIT")
            self.assertEqual(partial["items"][0]["outstanding"], 5)
        self.assertEqual(self.stock(self.destination)["physical"], destination["physical"] + 4)
        self.assertEqual(self.stock(self.destination)["unavailable"], destination["unavailable"] + 1)
        self.assertEqual(len(call("GET", path, self.manager)[1]["receipts"]), 1)

        final = {"items": [{"itemId": item, "received": 5, "damaged": 0, "missing": 0}]}
        self.assertEqual(self.action(path, "receive", final, request_key)[0], 409)
        second_key = uuid4()
        code, received, _ = self.action(path, "receive", final, second_key)
        self.assertEqual(code, 200, received)
        self.assertEqual(received["transfer"]["status"], "RECEIVED")
        self.assert_action(path, "complete", "COMPLETED")
        self.assertEqual(self.action(path, "receive", final, second_key)[1]["transfer"]["status"], "COMPLETED")
        self.assertEqual(self.stock(self.destination)["physical"], destination["physical"] + 9)
        self.assertEqual(self.stock(self.destination)["incoming"], destination["incoming"])
        document = call("GET", path + "/document", self.read_only)
        self.assertEqual(document[0], 200, document[1])
        self.assertIn("TEST-WAYBILL", document[1])
        self.assertIn("DEMO-PV550", document[1])

    def test_02_competing_approvals_and_cancellation_release_stock(self):
        original = self.stock(self.source)
        amount = original["available"] - 1
        paths = [self.draft(self.payload(amount)) for _ in range(2)]
        for path in paths:
            self.assert_action(path, "submit", "PENDING_APPROVAL")
        with ThreadPoolExecutor(max_workers=2) as pool:
            results = list(pool.map(lambda path: self.action(path, "approve", bearer=self.checker), paths))
        self.assertEqual(sorted(result[0] for result in results), [200, 409], results)
        for path in paths:
            self.assert_action(path, "cancel", "CANCELLED")
        self.assertEqual(self.stock(self.source)["reserved"], original["reserved"])
        self.assertEqual(self.stock(self.source)["available"], original["available"])

    def test_03_invalid_routes_scope_rejection_and_dashboard(self):
        data = self.payload()
        self.assertEqual(call("POST", BASE, self.read_only, data)[0], 403)
        self.assertEqual(call("POST", BASE, self.manager, {**data, "destinationId": self.source})[0], 400)
        self.assertEqual(call("POST", BASE, self.manager, self.payload(0))[0], 400)
        self.assertEqual(call("POST", BASE, self.manager, self.payload(0.5))[0], 400)
        self.assertEqual(call("POST", BASE, self.manager, self.payload(999999))[0], 409)
        path = self.draft()
        scoped = signed(["warehouse.read", "transfer.create"], [self.source])
        self.assertEqual(call("GET", path, scoped)[0], 404)
        self.assertEqual(call("GET", BASE, scoped)[1]["total"], 0)
        self.assertEqual(call("GET", BASE + "?search=TR-" + path.rsplit("/", 1)[1], self.manager)[1]["total"], 1)
        before = call("GET", "/api/warehouses/overview", self.manager)[1]["stock"]["pendingTransfers"]
        self.assert_action(path, "submit", "PENDING_APPROVAL")
        overview = call("GET", "/api/warehouses/overview", self.manager)[1]
        self.assertEqual(overview["stock"]["pendingTransfers"], before + 1)
        self.assertEqual(self.action(path, "approve", bearer=self.read_only)[0], 403)
        self.assertEqual(self.action(path, "approve")[0], 403)
        self.assertEqual(self.action(path, "reject", {"detail": "Creator cannot reject"})[0], 403)
        self.assertEqual(self.action(path, "reject", bearer=self.checker)[0], 400)
        self.assert_action(path, "reject", "REJECTED", {"detail": "Request replaced"}, bearer=self.checker)
        self.assertEqual(call("GET", "/api/warehouses/overview", self.manager)[1]["stock"]["pendingTransfers"], before)

    def test_04_failed_multiline_approval_rolls_back_earlier_reservations(self):
        first, last = sorted([self.stock(self.source), self.stock(self.source, "DEMO-INV10")],
                             key=lambda item: item["id"])
        mixed = self.draft({**self.payload(), "items": [
            {"positionId": first["id"], "quantity": 1}, {"positionId": last["id"], "quantity": last["available"]},
        ]})
        blocking = self.draft({**self.payload(), "items": [{"positionId": last["id"], "quantity": 1}]})
        self.assert_action(mixed, "submit", "PENDING_APPROVAL")
        self.assert_action(blocking, "submit", "PENDING_APPROVAL")
        self.assert_action(blocking, "approve", "APPROVED", bearer=self.checker)
        self.assertEqual(self.action(mixed, "approve", bearer=self.checker)[0], 409)
        self.assertEqual(self.stock(self.source, first["sku"])["reserved"], first["reserved"])
        self.assertEqual(call("GET", mixed, self.manager)[1]["transfer"]["status"], "PENDING_APPROVAL")
        self.assert_action(mixed, "cancel", "CANCELLED")
        self.assert_action(blocking, "cancel", "CANCELLED")


if __name__ == "__main__":
    unittest.main(verbosity=2)

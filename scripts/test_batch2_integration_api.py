"""Batch 2 cross-module API verification: M1 inventory authority, WarehouseScope, DEC-10, V15 audit & dashboard."""

import json
import unittest
import uuid
from datetime import date, timedelta

from test_member2_api import ALL_M2, call_raw, m2_token
from test_warehouse_api import CONFIG, call
from warehouse_token import token


def scoped_token(permissions, warehouse_ids, subject, project_ids=()):
    return token(
        CONFIG["WAREHOUSE_DEV_SIGNING_KEY"],
        subject=subject,
        audience=CONFIG.get("JWT_AUDIENCE", "soledify-warehouse"),
        permissions=list(permissions),
        warehouse_ids=list(warehouse_ids),
        project_ids=list(project_ids),
    )


class Batch2IntegrationApi(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.admin_tok = m2_token(
            ALL_M2 + ["inventory.read", "roles.manage", "project.read", "project.all", "catalog.read"],
            subject="b2-admin-" + uuid.uuid4().hex[:6],
        )
        code, whs, _ = call("GET", "/api/grns/warehouses", cls.admin_tok)
        assert code == 200 and len(whs) >= 2, whs
        cls.wh1 = next(w for w in whs if w["code"] == "DEMO-NSK")
        cls.wh2 = next(w for w in whs if w["code"] == "DEMO-PNQ")
        cls.bin1 = cls.wh1["bins"][0]

        code, variants, _ = call("GET", "/api/purchase-orders/variants?search=DEMO-MNT-RACK", cls.admin_tok)
        assert code == 200 and len(variants) >= 1, variants
        cls.variant = next(v for v in variants if v["sku"] == "DEMO-MNT-RACK")

        code, suppliers, _ = call("GET", "/api/suppliers", cls.admin_tok)
        assert code == 200 and len(suppliers) >= 1, suppliers
        cls.supplier = next(s for s in suppliers if s["status"] == "ACTIVE")

        code, customers, _ = call("GET", "/api/customers?search=DEMO-C01", cls.admin_tok)
        assert code == 200 and len(customers) >= 1, customers
        cls.customer = customers[0]

    def test_grn_posts_through_m1_inventory_service_with_grn_damaged_and_preserves_cost(self):
        maker = scoped_token(
            ["purchase_order.manage", "purchase_order.read", "grn.manage", "grn.read", "inventory.read", "inventory.cost.read"],
            [self.wh1["id"]],
            "b2-grn-maker-" + uuid.uuid4().hex[:6],
        )
        checker = scoped_token(
            ["purchase_order.approve", "purchase_order.read"],
            [self.wh1["id"]],
            "b2-grn-checker-" + uuid.uuid4().hex[:6],
        )

        # Create, submit, approve PO
        s, po, _ = call("POST", "/api/purchase-orders", maker, {
            "supplierId": self.supplier["id"],
            "warehouseId": self.wh1["id"],
            "expectedDeliveryDate": (date.today() + timedelta(days=3)).isoformat(),
            "items": [{"variantId": self.variant["id"], "quantity": 5, "unitPrice": 1234.00}],
        })
        self.assertEqual(s, 201, po)
        self.assertEqual(call("POST", f"/api/purchase-orders/{po['id']}/submit", maker)[0], 200)
        self.assertEqual(call("POST", f"/api/purchase-orders/{po['id']}/approve", checker)[0], 200)

        res_before = call("GET", f"/api/inventory/positions?warehouseId={self.wh1['id']}&search=DEMO-MNT-RACK", maker)[1]["items"]
        before_pos = next((p for p in res_before if p["locationId"] == self.bin1["id"]), res_before[0] if res_before else None)
        before_cost = before_pos.get("unitCost") if before_pos else None
        before_phys = before_pos["physical"] if before_pos else 0
        before_unavail = before_pos["unavailable"] if before_pos else 0

        s, grn, _ = call("POST", "/api/grns", maker, {
            "purchaseOrderId": po["id"],
            "warehouseId": self.wh1["id"],
            "locationId": self.bin1["id"],
            "receivedDate": date.today().isoformat(),
            "postImmediately": True,
            "items": [{
                "poItemId": po["items"][0]["id"],
                "receivedQuantity": 2,
                "damagedQuantity": 1,
                "rejectedQuantity": 0,
                "remarks": "1 scratched rail",
            }],
        })
        self.assertEqual(s, 201, grn)
        self.assertEqual(grn["status"], "POSTED")

        # Duplicate post must fail cleanly with 409
        self.assertEqual(call("POST", f"/api/grns/{grn['id']}/post", maker)[0], 409)

        # Verify authoritative inventory movements: RECEIPT + GRN_DAMAGED (never RECEIPT_DAMAGED) and unitCost preserved
        res_after = call("GET", f"/api/inventory/positions?warehouseId={self.wh1['id']}&search=DEMO-MNT-RACK", maker)[1]["items"]
        after_pos = next(p for p in res_after if p["locationId"] == self.bin1["id"])
        self.assertEqual(after_pos["physical"], before_phys + 3)
        self.assertEqual(after_pos["unavailable"], before_unavail + 1)
        if before_cost is not None:
            self.assertEqual(after_pos["unitCost"], before_cost)

        moves = call("GET", f"/api/inventory/movements?warehouseId={self.wh1['id']}&positionId={after_pos['id']}&size=10", maker)[1]["items"]
        ref_moves = {m["movementType"]: m["quantityDelta"] for m in moves if m["reference"] == grn["grnNumber"]}
        self.assertEqual(ref_moves.get("RECEIPT"), 2)
        self.assertEqual(ref_moves.get("GRN_DAMAGED"), 1)
        self.assertNotIn("RECEIPT_DAMAGED", ref_moves)

    def test_sales_order_uses_reserved_not_outgoing_and_cancel_releases_cleanly(self):
        sales = scoped_token(
            ["sales_order.manage", "sales_order.read", "inventory.read", "warehouse.read"],
            [self.wh1["id"]],
            "b2-sales-" + uuid.uuid4().hex[:6],
        )
        pos_before = call("GET", f"/api/inventory/positions?warehouseId={self.wh1['id']}&search=DEMO-MNT-RACK", sales)[1]["items"][0]

        s, so, _ = call("POST", "/api/sales-orders", sales, {
            "customerId": self.customer["id"],
            "warehouseId": self.wh1["id"],
            "orderDate": date.today().isoformat(),
            "items": [{"variantId": self.variant["id"], "quantity": 2, "unitPrice": 1600.00}],
        })
        self.assertEqual(s, 201, so)
        self.assertEqual(call("POST", f"/api/sales-orders/{so['id']}/confirm", sales)[0], 200)

        pos_confirmed = call("GET", f"/api/inventory/positions?warehouseId={self.wh1['id']}&search=DEMO-MNT-RACK", sales)[1]["items"][0]
        self.assertEqual(pos_confirmed["reserved"], pos_before["reserved"] + 2)
        self.assertEqual(pos_confirmed["outgoing"], pos_before["outgoing"])

        # Ship 1, then verify SALE movement and outgoing unchanged
        s, partial, _ = call("POST", f"/api/sales-orders/{so['id']}/ship", sales, {
            "reference": "B2-SHP",
            "items": [{"salesOrderItemId": so["items"][0]["id"], "quantity": 1}],
        })
        self.assertEqual(s, 200, partial)
        self.assertEqual(partial["status"], "PARTIALLY_SHIPPED")
        pos_shipped = call("GET", f"/api/inventory/positions?warehouseId={self.wh1['id']}&search=DEMO-MNT-RACK", sales)[1]["items"][0]
        self.assertEqual(pos_shipped["physical"], pos_before["physical"] - 1)
        self.assertEqual(pos_shipped["reserved"], pos_before["reserved"] + 1)
        self.assertEqual(pos_shipped["outgoing"], pos_before["outgoing"])

        # Separate draft + confirm + cancel releases only that order's reservation
        s, so2, _ = call("POST", "/api/sales-orders", sales, {
            "customerId": self.customer["id"],
            "warehouseId": self.wh1["id"],
            "orderDate": date.today().isoformat(),
            "items": [{"variantId": self.variant["id"], "quantity": 1, "unitPrice": 1600.00}],
        })
        self.assertEqual(s, 201, so2)
        self.assertEqual(call("POST", f"/api/sales-orders/{so2['id']}/confirm", sales)[0], 200)
        self.assertEqual(call("POST", f"/api/sales-orders/{so2['id']}/cancel", sales)[0], 200)
        pos_after_cancel = call("GET", f"/api/inventory/positions?warehouseId={self.wh1['id']}&search=DEMO-MNT-RACK", sales)[1]["items"][0]
        self.assertEqual(pos_after_cancel["reserved"], pos_shipped["reserved"])

    def test_warehouse_scope_dec10_dashboard_and_v15_audit_api(self):
        wh1_scoped = scoped_token(
            ["analytics.read", "warehouse.read", "grn.read", "sales_order.read", "quotation.read"],
            [self.wh1["id"]],
            "b2-scoped-" + uuid.uuid4().hex[:6],
        )
        # Forbidden warehouse -> 404
        self.assertEqual(call("GET", f"/api/analytics/overview?warehouseId={self.wh2['id']}", wh1_scoped)[0], 404)
        self.assertEqual(call("GET", f"/api/reports/stock-aging?warehouseId={self.wh2['id']}", wh1_scoped)[0], 404)
        self.assertEqual(call("GET", f"/api/grns?warehouseId={self.wh2['id']}", wh1_scoped)[0], 404)
        self.assertEqual(call("GET", f"/api/sales-orders?warehouseId={self.wh2['id']}", wh1_scoped)[0], 404)

        # Dashboard redacted without inventory.cost.read
        s, dash_nc, _ = call("GET", "/api/dashboard/summary", wh1_scoped)
        self.assertEqual(s, 200, dash_nc)
        self.assertFalse(dash_nc["costVisible"])
        self.assertTrue(dash_nc["warehouse"]["costRedacted"])
        self.assertNotIn("totalInventoryValue", dash_nc["warehouse"])

        # Dashboard visible with inventory.cost.read
        s, dash_c, _ = call("GET", "/api/dashboard/summary", self.admin_tok)
        self.assertEqual(s, 200, dash_c)
        self.assertTrue(dash_c["costVisible"])
        self.assertIn("totalInventoryValue", dash_c["warehouse"])
        self.assertIsNotNone(dash_c["projects"])
        self.assertIsNotNone(dash_c["catalog"])

        # V15 Audit logs strictly protected
        self.assertEqual(call("GET", "/api/audit-events", wh1_scoped)[0], 403)
        s, audit_page, _ = call("GET", "/api/audit-events?size=20", self.admin_tok)
        self.assertEqual(s, 200, audit_page)
        self.assertGreaterEqual(audit_page["total"], 1)


if __name__ == "__main__":
    unittest.main(verbosity=2)

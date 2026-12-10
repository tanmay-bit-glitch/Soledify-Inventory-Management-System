"""Integration tests for all Member 2 modules against the running dev API & MySQL."""

import json
import os
import unittest
import urllib.error
import urllib.request
import uuid
from datetime import date, timedelta

from test_warehouse_api import CONFIG, ORIGIN, call
from warehouse_token import token


def m2_token(permissions, subject="member2-test", extra_claims=None):
    return token(
        CONFIG["WAREHOUSE_DEV_SIGNING_KEY"],
        subject=subject,
        audience=CONFIG.get("JWT_AUDIENCE", "soledify-warehouse"),
        permissions=list(permissions),
        warehouse_ids=(),
        project_ids=(),
        extra_claims=extra_claims,
    )


def call_raw(method, path, bearer=None, body=None):
    headers = {}
    if bearer:
        headers["Authorization"] = f"Bearer {bearer}"
    if body is not None:
        headers["Content-Type"] = "application/json"
    req = urllib.request.Request(
        ORIGIN + path,
        method=method,
        headers=headers,
        data=json.dumps(body).encode() if body is not None else None,
    )
    try:
        res = urllib.request.urlopen(req, timeout=15)
    except urllib.error.HTTPError as err:
        res = err
    with res:
        return res.status, res.read(), res.headers


ALL_M2 = [
    "warehouse.read", "warehouse.all", "inventory.cost.read",
    "supplier.read", "supplier.manage",
    "purchase_order.read", "purchase_order.manage", "purchase_order.approve",
    "grn.read", "grn.manage",
    "customer.read", "customer.manage",
    "quotation.read", "quotation.manage",
    "sales_order.read", "sales_order.manage",
    "analytics.read", "analytics.manage",
    "portal.supplier", "portal.customer",
]


class Member2Api(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.creator = m2_token(ALL_M2, subject="m2-creator-" + uuid.uuid4().hex[:6])
        cls.approver = m2_token(ALL_M2, subject="m2-approver-" + uuid.uuid4().hex[:6])
        cls.reader = m2_token([
            "warehouse.read", "warehouse.all", "inventory.cost.read",
            "supplier.read", "purchase_order.read", "grn.read",
            "customer.read", "quotation.read", "sales_order.read", "analytics.read"
        ], subject="m2-reader")
        cls.no_cost_reader = m2_token([
            "warehouse.read", "warehouse.all",
            "purchase_order.read", "grn.read",
            "quotation.read", "sales_order.read", "analytics.read"
        ], subject="m2-nocost-reader")

        code, suppliers, _ = call("GET", "/api/suppliers", cls.creator)
        assert code == 200 and len(suppliers) >= 1, suppliers
        cls.active_supplier = next(s for s in suppliers if s["status"] == "ACTIVE")

        code, variants, _ = call("GET", "/api/purchase-orders/variants?search=DEMO-MNT-RACK", cls.creator)
        assert code == 200 and len(variants) >= 1, variants
        cls.rack_variant = next(v for v in variants if v["sku"] == "DEMO-MNT-RACK")

        code, whs, _ = call("GET", "/api/grns/warehouses", cls.creator)
        assert code == 200 and len(whs) >= 1, whs
        cls.nashik = next(w for w in whs if w["code"] == "DEMO-NSK")
        cls.nashik_bin = cls.nashik["bins"][0]

    def test_workspace_session_exposes_member2_capabilities(self):
        code, session, _ = call("GET", "/api/workspace", self.creator)
        self.assertEqual(code, 200, session)
        for key in (
            "suppliers", "purchaseOrders", "grns", "customers",
            "quotations", "salesOrders", "analytics", "supplierPortal", "customerPortal"
        ):
            self.assertTrue(session[key], f"Expected {key} to be True")

    def test_purchase_order_grn_stock_posting_and_exports(self):
        today = date.today()
        po_payload = {
            "supplierId": self.active_supplier["id"],
            "warehouseId": self.nashik["id"],
            "expectedDeliveryDate": (today + timedelta(days=5)).isoformat(),
            "notes": "Integration PO test",
            "items": [{"variantId": self.rack_variant["id"], "quantity": 10, "unitPrice": 1500.00}],
        }
        status, po, _ = call("POST", "/api/purchase-orders", self.creator, po_payload)
        self.assertEqual(status, 201, po)
        self.assertEqual(po["status"], "DRAFT")
        self.assertEqual(po["totalAmount"], 15000.0)

        # Update draft
        po_payload["items"][0]["quantity"] = 12
        status, updated_po, _ = call("PUT", f"/api/purchase-orders/{po['id']}", self.creator, po_payload)
        self.assertEqual(status, 200, updated_po)
        self.assertEqual(updated_po["totalAmount"], 18000.0)

        # Submit
        status, submitted, _ = call("POST", f"/api/purchase-orders/{po['id']}/submit", self.creator)
        self.assertEqual(status, 200, submitted)
        self.assertEqual(submitted["status"], "SUBMITTED")

        # 4-eyes rule: creator cannot self-approve
        self.assertEqual(call("POST", f"/api/purchase-orders/{po['id']}/approve", self.creator)[0], 403)

        # Reader cannot approve
        self.assertEqual(call("POST", f"/api/purchase-orders/{po['id']}/approve", self.reader)[0], 403)

        # Peer approves
        status, approved, _ = call("POST", f"/api/purchase-orders/{po['id']}/approve", self.approver)
        self.assertEqual(status, 200, approved)
        self.assertEqual(approved["status"], "APPROVED")

        # PO PDF & Excel exports
        s_pdf, pdf_bytes, _ = call_raw("GET", f"/api/purchase-orders/{po['id']}/export/pdf", self.reader)
        self.assertEqual(s_pdf, 200)
        self.assertTrue(pdf_bytes.startswith(b"%PDF-"))
        s_xls, xls_bytes, _ = call_raw("GET", f"/api/purchase-orders/{po['id']}/export/excel", self.reader)
        self.assertEqual(s_xls, 200)
        self.assertTrue(xls_bytes.startswith(b"PK"))

        # Record partial GRN (5 good, 1 damaged, 1 rejected -> 6 accepted out of 12)
        po_item_id = approved["items"][0]["id"]
        grn_body = {
            "purchaseOrderId": po["id"],
            "warehouseId": self.nashik["id"],
            "locationId": self.nashik_bin["id"],
            "supplierInvoiceNo": "INV-M2-" + uuid.uuid4().hex[:6],
            "receivedDate": today.isoformat(),
            "notes": "Partial shipment 1",
            "postImmediately": True,
            "items": [{
                "poItemId": po_item_id,
                "receivedQuantity": 5,
                "damagedQuantity": 1,
                "rejectedQuantity": 1,
                "remarks": "1 scratched rail, 1 bent rejected",
            }],
        }
        status, grn1, _ = call("POST", "/api/grns", self.creator, grn_body)
        self.assertEqual(status, 201, grn1)
        self.assertEqual(grn1["status"], "POSTED")

        # PO should now be PARTIALLY_RECEIVED with 6 received, 6 remaining
        po_after1 = call("GET", f"/api/purchase-orders/{po['id']}", self.reader)[1]
        self.assertEqual(po_after1["status"], "PARTIALLY_RECEIVED")
        self.assertEqual(po_after1["items"][0]["receivedQuantity"], 6)
        self.assertEqual(po_after1["items"][0]["remainingQuantity"], 6)

        # Exceeding remaining open qty should return 409
        bad_grn = {**grn_body, "items": [{"poItemId": po_item_id, "receivedQuantity": 7, "damagedQuantity": 0, "rejectedQuantity": 0}]}
        self.assertEqual(call("POST", "/api/grns", self.creator, bad_grn)[0], 409)

        # Receive remaining 6 units as draft then post
        grn2_body = {
            **grn_body,
            "postImmediately": False,
            "items": [{"poItemId": po_item_id, "receivedQuantity": 6, "damagedQuantity": 0, "rejectedQuantity": 0}],
        }
        status, grn2_draft, _ = call("POST", "/api/grns", self.creator, grn2_body)
        self.assertEqual(status, 201, grn2_draft)
        self.assertEqual(grn2_draft["status"], "DRAFT")
        status, grn2_posted, _ = call("POST", f"/api/grns/{grn2_draft['id']}/post", self.creator)
        self.assertEqual(status, 200, grn2_posted)
        self.assertEqual(grn2_posted["status"], "POSTED")

        # PO should now be RECEIVED
        po_after2 = call("GET", f"/api/purchase-orders/{po['id']}", self.reader)[1]
        self.assertEqual(po_after2["status"], "RECEIVED")

        # GRN PDF & Excel export
        self.assertTrue(call_raw("GET", f"/api/grns/{grn1['id']}/export/pdf", self.reader)[1].startswith(b"%PDF-"))
        self.assertTrue(call_raw("GET", f"/api/grns/{grn1['id']}/export/excel", self.reader)[1].startswith(b"PK"))

    def test_customer_quotation_and_sales_order_lifecycle(self):
        uid = uuid.uuid4().hex[:6].upper()
        cust_payload = {
            "code": f"C-{uid}",
            "companyName": f"Solar Test Corp {uid}",
            "contactPerson": "Priya Nair",
            "email": f"buyer-{uid.lower()}@example.org",
            "phone": "+91 98200 11223",
            "address": "101 Energy Park",
            "city": "Pune",
            "region": "Maharashtra",
            "postalCode": "411001",
            "country": "India",
            "taxId": "27AABCT1234Z1Z5",
            "creditLimit": 1000000,
        }
        status, customer, _ = call("POST", "/api/customers", self.creator, cust_payload)
        self.assertEqual(status, 201, customer)
        # Duplicate code/email -> 409
        self.assertEqual(call("POST", "/api/customers", self.creator, cust_payload)[0], 409)
        # Update & deactivate/reactivate
        cust_payload["city"] = "Mumbai"
        self.assertEqual(call("PUT", f"/api/customers/{customer['id']}", self.creator, cust_payload)[0], 200)
        self.assertEqual(call("POST", f"/api/customers/{customer['id']}/deactivate", self.creator)[1]["status"], "INACTIVE")
        self.assertEqual(call("POST", f"/api/customers/{customer['id']}/reactivate", self.creator)[1]["status"], "ACTIVE")

        # Customer exports
        self.assertTrue(call_raw("GET", "/api/customers/export/pdf", self.reader)[1].startswith(b"%PDF-"))
        self.assertTrue(call_raw("GET", "/api/customers/export/excel", self.reader)[1].startswith(b"PK"))

        # Quotation lifecycle: Create -> Send -> Accept -> Convert to Sales Order
        quote_payload = {
            "customerId": customer["id"],
            "warehouseId": self.nashik["id"],
            "validUntil": (date.today() + timedelta(days=20)).isoformat(),
            "notes": "Commercial rooftop quote",
            "items": [{
                "variantId": self.rack_variant["id"],
                "quantity": 4,
                "unitPrice": 1600.00,
                "discountPercent": 10.0,
                "taxPercent": 18.0,
            }],
        }
        status, quote, _ = call("POST", "/api/quotations", self.creator, quote_payload)
        self.assertEqual(status, 201, quote)
        # 4 * 1600 = 6400; 10% disc = 640; net = 5760; 18% tax = 1036.80; total = 6796.80
        self.assertEqual(quote["totalAmount"], 6796.8)
        self.assertEqual(call("POST", f"/api/quotations/{quote['id']}/send", self.creator)[1]["status"], "SENT")
        self.assertEqual(call("POST", f"/api/quotations/{quote['id']}/accept", self.creator)[1]["status"], "ACCEPTED")
        self.assertTrue(call_raw("GET", f"/api/quotations/{quote['id']}/export/pdf", self.reader)[1].startswith(b"%PDF-"))
        self.assertTrue(call_raw("GET", f"/api/quotations/{quote['id']}/export/excel", self.reader)[1].startswith(b"PK"))

        status, so, _ = call("POST", f"/api/quotations/{quote['id']}/convert", self.creator, {
            "warehouseId": self.nashik["id"],
            "expectedDeliveryDate": (date.today() + timedelta(days=4)).isoformat(),
        })
        self.assertEqual(status, 201, so)
        self.assertEqual(so["status"], "DRAFT")
        self.assertEqual(so["totalAmount"], 6796.8)
        self.assertEqual(call("GET", f"/api/quotations/{quote['id']}", self.reader)[1]["status"], "CONVERTED")

        # Confirm SO (reserves stock)
        status, confirmed_so, _ = call("POST", f"/api/sales-orders/{so['id']}/confirm", self.creator)
        self.assertEqual(status, 200, confirmed_so)
        self.assertEqual(confirmed_so["status"], "CONFIRMED")
        so_item_id = confirmed_so["items"][0]["id"]

        # Partial ship 2 of 4
        status, part_so, _ = call("POST", f"/api/sales-orders/{so['id']}/ship", self.creator, {
            "reference": "AWB-PART-1",
            "items": [{"salesOrderItemId": so_item_id, "quantity": 2}],
        })
        self.assertEqual(status, 200, part_so)
        self.assertEqual(part_so["status"], "PARTIALLY_SHIPPED")

        # Ship remaining 2
        status, shipped_so, _ = call("POST", f"/api/sales-orders/{so['id']}/ship", self.creator, {
            "reference": "AWB-PART-2",
            "items": [{"salesOrderItemId": so_item_id, "quantity": 2}],
        })
        self.assertEqual(status, 200, shipped_so)
        self.assertEqual(shipped_so["status"], "SHIPPED")

        # Mark delivered
        status, delivered_so, _ = call("POST", f"/api/sales-orders/{so['id']}/deliver", self.creator)
        self.assertEqual(status, 200, delivered_so)
        self.assertEqual(delivered_so["status"], "DELIVERED")

        # Sales order PDF & Excel exports
        self.assertTrue(call_raw("GET", f"/api/sales-orders/{so['id']}/export/pdf", self.reader)[1].startswith(b"%PDF-"))
        self.assertTrue(call_raw("GET", f"/api/sales-orders/{so['id']}/export/excel", self.reader)[1].startswith(b"PK"))

        # Also test cancelling a confirmed order releases stock
        status, draft2, _ = call("POST", "/api/sales-orders", self.creator, {
            "customerId": customer["id"],
            "warehouseId": self.nashik["id"],
            "orderDate": date.today().isoformat(),
            "items": [{"variantId": self.rack_variant["id"], "quantity": 2, "unitPrice": 1600.00}],
        })
        self.assertEqual(status, 201, draft2)
        self.assertEqual(call("POST", f"/api/sales-orders/{draft2['id']}/confirm", self.creator)[0], 200)
        self.assertEqual(call("POST", f"/api/sales-orders/{draft2['id']}/cancel", self.creator)[1]["status"], "CANCELLED")

    def test_performance_analytics_and_stock_reports(self):
        # Supplier & Employee Performance
        s1, sup_perf, _ = call("GET", "/api/performance/suppliers", self.reader)
        self.assertEqual(s1, 200)
        self.assertGreaterEqual(len(sup_perf), 1)
        s2, emp_perf, _ = call("GET", "/api/performance/employees", self.reader)
        self.assertEqual(s2, 200)
        self.assertGreaterEqual(len(emp_perf), 1)

        # Create an employee target
        emp_sub = "emp-" + uuid.uuid4().hex[:6]
        status, created_emp, _ = call("POST", "/api/performance/employees", self.creator, {
            "subject": emp_sub,
            "fullName": "Test Rep",
            "email": f"{emp_sub}@example.org",
            "department": "Sales",
            "roleTitle": "Sales Engineer",
            "salesTarget": 750000,
        })
        self.assertEqual(status, 201, created_emp)

        # Analytics Overview
        status, analytics, _ = call("GET", "/api/analytics/overview?days=30", self.reader)
        self.assertEqual(status, 200, analytics)
        self.assertGreater(analytics["totalInventoryValue"], 0)
        self.assertGreater(analytics["totalSalesRevenue"], 0)

        # Slow / Dead Stock Report
        status, aging, _ = call("GET", "/api/reports/stock-aging?slowDays=30&deadDays=90", self.reader)
        self.assertEqual(status, 200, aging)
        self.assertGreater(aging["deadCount"], 0)
        self.assertGreater(aging["deadStockValue"], 0)

        # DEC-10: Reader without inventory.cost.read receives quantities without valuation fields
        s_nc, analytics_nc, _ = call("GET", "/api/analytics/overview?days=30", self.no_cost_reader)
        self.assertEqual(s_nc, 200, analytics_nc)
        self.assertNotIn("totalInventoryValue", analytics_nc)
        self.assertGreater(analytics_nc["totalSalesRevenue"], 0)

        s_ag_nc, aging_nc, _ = call("GET", "/api/reports/stock-aging?slowDays=30&deadDays=90", self.no_cost_reader)
        self.assertEqual(s_ag_nc, 200, aging_nc)
        self.assertNotIn("deadStockValue", aging_nc)
        self.assertNotIn("slowStockValue", aging_nc)
        self.assertNotIn("healthyStockValue", aging_nc)
        for item in aging_nc["items"]:
            self.assertNotIn("unitCost", item)
            self.assertNotIn("stockValue", item)

        # Exports for all 3 modules
        for path, prefix in (
            ("/api/performance/suppliers/export/pdf", b"%PDF-"),
            ("/api/performance/suppliers/export/excel", b"PK"),
            ("/api/performance/employees/export/pdf", b"%PDF-"),
            ("/api/performance/employees/export/excel", b"PK"),
            ("/api/analytics/export/pdf", b"%PDF-"),
            ("/api/analytics/export/excel", b"PK"),
            ("/api/reports/stock-aging/export/pdf", b"%PDF-"),
            ("/api/reports/stock-aging/export/excel", b"PK"),
        ):
            code, raw, _ = call_raw("GET", path, self.reader)
            self.assertEqual(code, 200, path)
            self.assertTrue(raw.startswith(prefix), path)

    def test_supplier_and_customer_portals_and_scoping(self):
        # Supplier portal scoped to active_supplier
        sup_portal_tok = m2_token(["portal.supplier"], subject="portal-sup",
                                  extra_claims={"supplier_id": self.active_supplier["id"]})
        status, dash, _ = call("GET", "/api/portal/supplier/dashboard", sup_portal_tok)
        self.assertEqual(status, 200, dash)
        self.assertTrue(dash["scoped"])
        self.assertEqual(dash["supplier"]["id"], self.active_supplier["id"])

        # Accessing another supplier id when scoped must be 403
        self.assertEqual(
            call("GET", f"/api/portal/supplier/dashboard?supplierId={self.active_supplier['id'] + 999}", sup_portal_tok)[0],
            403,
        )

        # Acknowledge an approved/submitted PO if present
        ack_candidates = [p for p in dash["purchaseOrders"] if p["status"] in ("SUBMITTED", "APPROVED", "PARTIALLY_RECEIVED")]
        if ack_candidates:
            po_id = ack_candidates[0]["id"]
            promised = (date.today() + timedelta(days=3)).isoformat()
            status, acked, _ = call(
                "POST",
                f"/api/portal/supplier/purchase-orders/{po_id}/acknowledge",
                sup_portal_tok,
                {"promisedDeliveryDate": promised, "note": "Confirmed via portal test"},
            )
            self.assertEqual(status, 200, acked)
            self.assertEqual(acked["supplierPromisedDate"], promised)
            self.assertTrue(
                call_raw("GET", f"/api/portal/supplier/purchase-orders/{po_id}/export/pdf", sup_portal_tok)[1].startswith(b"%PDF-")
            )

        # Customer portal: create a SENT quote for DEMO-C01 and accept it via scoped customer portal token
        customers = call("GET", "/api/customers?search=DEMO-C01", self.creator)[1]
        c01 = customers[0]
        cust_portal_tok = m2_token(["portal.customer"], subject="portal-cust", extra_claims={"customer_id": c01["id"]})
        self.assertEqual(
            call("GET", f"/api/portal/customer/dashboard?customerId={c01['id'] + 999}", cust_portal_tok)[0],
            403,
        )

        quote = call("POST", "/api/quotations", self.creator, {
            "customerId": c01["id"],
            "warehouseId": self.nashik["id"],
            "validUntil": (date.today() + timedelta(days=10)).isoformat(),
            "items": [{"variantId": self.rack_variant["id"], "quantity": 1, "unitPrice": 1500.00}],
        })[1]
        call("POST", f"/api/quotations/{quote['id']}/send", self.creator)

        status, accepted_q, _ = call(
            "POST",
            f"/api/portal/customer/quotations/{quote['id']}/respond",
            cust_portal_tok,
            {"accept": True, "note": "Approved in Customer Portal"},
        )
        self.assertEqual(status, 200, accepted_q)
        self.assertEqual(accepted_q["status"], "ACCEPTED")

        cdash = call("GET", "/api/portal/customer/dashboard", cust_portal_tok)[1]
        self.assertTrue(cdash["scoped"])
        if cdash["salesOrders"]:
            oid = cdash["salesOrders"][0]["id"]
            s_inq, inq, _ = call("POST", f"/api/portal/customer/sales-orders/{oid}/inquiry", cust_portal_tok, {
                "message": "Please share courier tracking number.",
            })
            self.assertEqual(s_inq, 200, inq)
            self.assertTrue(
                call_raw("GET", f"/api/portal/customer/sales-orders/{oid}/export/pdf", cust_portal_tok)[1].startswith(b"%PDF-")
            )


if __name__ == "__main__":
    unittest.main(verbosity=2)

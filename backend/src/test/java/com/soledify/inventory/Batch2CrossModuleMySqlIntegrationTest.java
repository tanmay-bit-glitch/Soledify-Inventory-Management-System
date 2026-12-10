package com.soledify.inventory;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.context.ActiveProfiles;

/**
 * Real MySQL 8.4 cross-module integration tests for Batch 2 against isolated soledify_auth_test (port 3307).
 * Covers GRN -> InventoryStockService, Sales Orders -> InventoryStockService, WarehouseScope,
 * DEC-10 cost redaction, V15 persistent audit_logs, and Unified Dashboard summary.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "soledify.security.development-key=batch2-mysql-integration-test-dev-signing-key-2026",
                "soledify.security.audience=soledify-warehouse"
        })
@ActiveProfiles("dev")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@EnabledIfEnvironmentVariable(named = "SOLEDIFY_MYSQL_IT", matches = "true")
class Batch2CrossModuleMySqlIntegrationTest {

    @LocalServerPort
    private int port;

    @Value("${soledify.security.development-key}")
    private String devSigningKey;

    @Value("${soledify.security.audience}")
    private String audience;

    @Autowired
    private JdbcClient db;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private InventoryStockService stockService;

    private final HttpClient http = HttpClient.newHttpClient();
    private String tag;
    private long wh1;
    private long bin1;
    private long wh2;
    private long bin2;
    private long categoryId;
    private long productId;
    private long variantId;
    private long secondaryVariantId;
    private long supplierId;
    private long customerId;
    private final List<Long> extraWarehouses = new CopyOnWriteArrayList<>();

    @BeforeAll
    void setUp() {
        String schema = db.sql("SELECT DATABASE()").query(String.class).single();
        Assumptions.assumeTrue("soledify_auth_test".equals(schema),
                "Refusing to run Batch 2 MySQL integration test against non-isolated schema: " + schema);

        tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        wh1 = insertWarehouse("B2A-" + tag, "Batch2 Wh A " + tag);
        bin1 = insertBin(wh1, "B2A-BIN");
        wh2 = insertWarehouse("B2B-" + tag, "Batch2 Wh B " + tag);
        bin2 = insertBin(wh2, "B2B-BIN");

        var catKey = new GeneratedKeyHolder();
        db.sql("INSERT INTO categories (name) VALUES (:n)").param("n", "B2 Cat " + tag).update(catKey, "id");
        categoryId = catKey.getKey().longValue();

        var prodKey = new GeneratedKeyHolder();
        db.sql("INSERT INTO products (category_id, name, description) VALUES (:c, :n, 'Batch 2 test material')")
                .param("c", categoryId).param("n", "B2 Solar Panel " + tag).update(prodKey, "id");
        productId = prodKey.getKey().longValue();

        variantId = insertVariant(productId, "B2-SKU-" + tag, "42");
        secondaryVariantId = insertVariant(productId, "B2-SKU2-" + tag, "43");

        var supKey = new GeneratedKeyHolder();
        db.sql("""
                INSERT INTO suppliers (company_name, contact_person, email, phone, address, status)
                VALUES (:co, 'Buyer Lead', :em, '+91 90000 11111', 'Pune Tech Park', 'ACTIVE')
                """)
                .param("co", "B2 Supplier " + tag)
                .param("em", "sup-" + tag.toLowerCase() + "@test.local")
                .update(supKey, "id");
        supplierId = supKey.getKey().longValue();

        var custKey = new GeneratedKeyHolder();
        db.sql("""
                INSERT INTO customers (code, company_name, contact_person, email, phone, address, city, region, postal_code, country, status)
                VALUES (:code, :co, 'Customer Lead', :em, '+91 90000 22222', 'Mumbai Solar Hub', 'Mumbai', 'MH', '400001', 'India', 'ACTIVE')
                """)
                .param("code", "B2C-" + tag)
                .param("co", "B2 Customer " + tag)
                .param("em", "cust-" + tag.toLowerCase() + "@test.local")
                .update(custKey, "id");
        customerId = custKey.getKey().longValue();
    }

    @AfterAll
    void tearDown() {
        if (tag == null) return;
        db.sql("""
                DELETE a FROM sales_order_allocations a
                JOIN sales_order_items soi ON soi.id = a.sales_order_item_id
                JOIN sales_orders so ON so.id = soi.sales_order_id
                WHERE so.customer_id = :custId
                """).param("custId", customerId).update();
        db.sql("""
                DELETE soi FROM sales_order_items soi
                JOIN sales_orders so ON so.id = soi.sales_order_id
                WHERE so.customer_id = :custId
                """).param("custId", customerId).update();
        db.sql("DELETE FROM sales_orders WHERE customer_id = :custId").param("custId", customerId).update();
        db.sql("""
                DELETE qi FROM quotation_items qi
                JOIN quotations q ON q.id = qi.quotation_id
                WHERE q.customer_id = :custId
                """).param("custId", customerId).update();
        db.sql("DELETE FROM quotations WHERE customer_id = :custId").param("custId", customerId).update();
        db.sql("""
                DELETE tri FROM stock_transfer_receipt_items tri
                JOIN stock_transfer_receipts tr ON tr.id = tri.receipt_id
                JOIN stock_transfers t ON t.id = tr.transfer_id
                WHERE t.source_id IN (:whs) OR t.destination_id IN (:whs)
                """).param("whs", trackedWarehouses()).update();
        db.sql("""
                DELETE tr FROM stock_transfer_receipts tr
                JOIN stock_transfers t ON t.id = tr.transfer_id
                WHERE t.source_id IN (:whs) OR t.destination_id IN (:whs)
                """).param("whs", trackedWarehouses()).update();
        db.sql("""
                DELETE te FROM stock_transfer_events te
                JOIN stock_transfers t ON t.id = te.transfer_id
                WHERE t.source_id IN (:whs) OR t.destination_id IN (:whs)
                """).param("whs", trackedWarehouses()).update();
        db.sql("""
                DELETE ti FROM stock_transfer_items ti
                JOIN stock_transfers t ON t.id = ti.transfer_id
                WHERE t.source_id IN (:whs) OR t.destination_id IN (:whs)
                """).param("whs", trackedWarehouses()).update();
        db.sql("DELETE FROM stock_transfers WHERE source_id IN (:whs) OR destination_id IN (:whs)")
                .param("whs", trackedWarehouses()).update();
        db.sql("""
                DELETE pre FROM project_reservation_events pre
                JOIN stock_reservations r ON r.id = pre.reservation_id
                WHERE r.warehouse_id IN (:whs)
                """).param("whs", trackedWarehouses()).update();
        db.sql("""
                DELETE prr FROM project_reservation_requests prr
                JOIN stock_reservations r ON r.id = prr.reservation_id
                WHERE r.warehouse_id IN (:whs)
                """).param("whs", trackedWarehouses()).update();
        db.sql("DELETE FROM stock_reservations WHERE warehouse_id IN (:whs)").param("whs", trackedWarehouses()).update();
        db.sql("""
                DELETE pbr FROM project_bom_revisions pbr
                JOIN projects p ON p.id = pbr.project_id
                WHERE p.code LIKE :pPat
                """).param("pPat", "B2P-" + tag + "%").update();
        db.sql("""
                DELETE pb FROM project_bom pb
                JOIN projects p ON p.id = pb.project_id
                WHERE p.code LIKE :pPat
                """).param("pPat", "B2P-" + tag + "%").update();
        db.sql("""
                DELETE pa FROM project_activity pa
                JOIN projects p ON p.id = pa.project_id
                WHERE p.code LIKE :pPat
                """).param("pPat", "B2P-" + tag + "%").update();
        db.sql("DELETE FROM projects WHERE code LIKE :pPat").param("pPat", "B2P-" + tag + "%").update();
        db.sql("""
                DELETE gi FROM goods_receipt_note_items gi
                JOIN goods_receipt_notes g ON g.id = gi.grn_id
                WHERE g.supplier_id = :supId
                """).param("supId", supplierId).update();
        db.sql("DELETE FROM goods_receipt_notes WHERE supplier_id = :supId").param("supId", supplierId).update();
        db.sql("""
                DELETE poi FROM purchase_order_items poi
                JOIN purchase_orders po ON po.id = poi.purchase_order_id
                WHERE po.supplier_id = :supId
                """).param("supId", supplierId).update();
        db.sql("DELETE FROM purchase_orders WHERE supplier_id = :supId").param("supId", supplierId).update();
        db.sql("DELETE FROM customers WHERE id = :id").param("id", customerId).update();
        db.sql("DELETE FROM suppliers WHERE id = :id").param("id", supplierId).update();
        db.sql("""
                DELETE m FROM warehouse_stock_movements m
                JOIN warehouse_inventory_positions p ON p.id = m.position_id
                WHERE p.warehouse_id IN (:whs)
                """).param("whs", trackedWarehouses()).update();
        db.sql("DELETE FROM warehouse_inventory_positions WHERE warehouse_id IN (:whs)")
                .param("whs", trackedWarehouses()).update();
        db.sql("DELETE FROM warehouse_activity WHERE warehouse_id IN (:whs)")
                .param("whs", trackedWarehouses()).update();
        db.sql("DELETE FROM stock_operation_requests WHERE actor LIKE :pat")
                .param("pat", "b2-%-" + tag).update();
        db.sql("DELETE FROM audit_logs WHERE warehouse_id IN (:whs) OR actor_subject LIKE :pat OR detail LIKE :dPat")
                .param("whs", trackedWarehouses()).param("pat", "b2-%-" + tag).param("dPat", "%" + tag + "%").update();
        db.sql("DELETE FROM product_variants WHERE product_id = :p").param("p", productId).update();
        db.sql("DELETE FROM products WHERE id = :p").param("p", productId).update();
        db.sql("DELETE FROM categories WHERE id = :c").param("c", categoryId).update();
        db.sql("DELETE FROM warehouse_locations WHERE warehouse_id IN (:whs) AND kind = 'BIN'").param("whs", trackedWarehouses()).update();
        db.sql("DELETE FROM warehouse_locations WHERE warehouse_id IN (:whs) AND kind = 'RACK'").param("whs", trackedWarehouses()).update();
        db.sql("DELETE FROM warehouse_locations WHERE warehouse_id IN (:whs) AND kind = 'ZONE'").param("whs", trackedWarehouses()).update();
        db.sql("DELETE FROM warehouses WHERE id IN (:whs)").param("whs", trackedWarehouses()).update();
    }

    @Test
    void grnPostsViaInventoryStockServicePreservesUnitCostAndRollsBackOnOverReceipt() throws Exception {
        String maker = token("b2-maker-" + tag, List.of(wh1),
                "purchase_order.manage", "purchase_order.read", "grn.manage", "grn.read", "warehouse.read");
        String checker = token("b2-checker-" + tag, List.of(wh1),
                "purchase_order.approve", "purchase_order.read");

        String poBody = """
                {"supplierId":%d,"warehouseId":%d,"items":[{"variantId":%d,"quantity":10,"unitPrice":250.00}]}
                """.formatted(supplierId, wh1, variantId);
        var poRes = call("POST", "/api/purchase-orders", maker, poBody);
        assertEquals(201, poRes.statusCode(), poRes.body());
        JsonNode po = json.readTree(poRes.body());
        long poId = po.get("id").asLong();
        long poItemId = po.get("items").get(0).get("id").asLong();

        assertEquals(200, call("POST", "/api/purchase-orders/" + poId + "/submit", maker, null).statusCode());
        assertEquals(200, call("POST", "/api/purchase-orders/" + poId + "/approve", checker, null).statusCode());

        // First GRN: 4 good + 2 damaged + 1 rejected -> new position unit_cost = 250.00, movements RECEIPT & GRN_DAMAGED
        String grn1Body = """
                {"purchaseOrderId":%d,"warehouseId":%d,"locationId":%d,"receivedDate":"%s","postImmediately":false,
                 "items":[{"poItemId":%d,"receivedQuantity":4,"damagedQuantity":2,"rejectedQuantity":1}]}
                """.formatted(poId, wh1, bin1, LocalDate.now(), poItemId);
        var grn1Res = call("POST", "/api/grns", maker, grn1Body);
        assertEquals(201, grn1Res.statusCode(), grn1Res.body());
        long grn1Id = json.readTree(grn1Res.body()).get("id").asLong();

        var post1Res = call("POST", "/api/grns/" + grn1Id + "/post", maker, null);
        assertEquals(200, post1Res.statusCode(), post1Res.body());
        assertEquals("POSTED", json.readTree(post1Res.body()).get("status").asText());

        // Duplicate post returns 409 Conflict
        assertEquals(409, call("POST", "/api/grns/" + grn1Id + "/post", maker, null).statusCode());

        var pos = db.sql("""
                SELECT id, physical, unavailable, reserved, outgoing, unit_cost
                FROM warehouse_inventory_positions
                WHERE warehouse_id = :w AND location_id = :l AND variant_id = :v
                """).param("w", wh1).param("l", bin1).param("v", variantId).query(PosState.class).single();
        assertEquals(0, new BigDecimal("6").compareTo(pos.physical()));
        assertEquals(0, new BigDecimal("2").compareTo(pos.unavailable()));
        assertEquals(0, new BigDecimal("250.00").compareTo(pos.unitCost()));

        List<String> moveTypes = db.sql("""
                SELECT movement_type FROM warehouse_stock_movements
                WHERE position_id = :p ORDER BY id ASC
                """).param("p", pos.id()).query(String.class).list();
        assertEquals(List.of("RECEIPT", "GRN_DAMAGED"), moveTypes);

        // Over-receipt fails and rolls back
        String badGrnBody = """
                {"purchaseOrderId":%d,"warehouseId":%d,"locationId":%d,"receivedDate":"%s","postImmediately":true,
                 "items":[{"poItemId":%d,"receivedQuantity":5,"damagedQuantity":0,"rejectedQuantity":0}]}
                """.formatted(poId, wh1, bin1, LocalDate.now(), poItemId);
        assertEquals(409, call("POST", "/api/grns", maker, badGrnBody).statusCode());

        // Second approved PO at unitPrice=400.00 must preserve existing position unit_cost=250.00
        String po2Body = """
                {"supplierId":%d,"warehouseId":%d,"items":[{"variantId":%d,"quantity":2,"unitPrice":400.00}]}
                """.formatted(supplierId, wh1, variantId);
        JsonNode po2 = json.readTree(call("POST", "/api/purchase-orders", maker, po2Body).body());
        long po2Id = po2.get("id").asLong();
        long po2ItemId = po2.get("items").get(0).get("id").asLong();
        assertEquals(200, call("POST", "/api/purchase-orders/" + po2Id + "/submit", maker, null).statusCode());
        assertEquals(200, call("POST", "/api/purchase-orders/" + po2Id + "/approve", checker, null).statusCode());

        String grn2Body = """
                {"purchaseOrderId":%d,"warehouseId":%d,"locationId":%d,"receivedDate":"%s","postImmediately":true,
                 "items":[{"poItemId":%d,"receivedQuantity":2,"damagedQuantity":0,"rejectedQuantity":0}]}
                """.formatted(po2Id, wh1, bin1, LocalDate.now(), po2ItemId);
        var grn2Res = call("POST", "/api/grns", maker, grn2Body);
        assertEquals(201, grn2Res.statusCode(), grn2Res.body());
        assertEquals("POSTED", json.readTree(grn2Res.body()).get("status").asText());

        var posAfter = db.sql("SELECT id, physical, unavailable, reserved, outgoing, unit_cost FROM warehouse_inventory_positions WHERE id = :id")
                .param("id", pos.id()).query(PosState.class).single();
        assertEquals(0, new BigDecimal("8").compareTo(posAfter.physical()));
        assertEquals(0, new BigDecimal("250.00").compareTo(posAfter.unitCost()),
                "Existing position unit_cost must remain preserved on new GRN receipts");
    }

    @Test
    void salesOrderUsesReservedAndSaleWithoutOutgoingConcurrencySafeAndIsolatedCancel() throws Exception {
        var receipt = stockService.receiveStock(new InventoryModels.ReceiptCommand(
                wh2, bin2, secondaryVariantId, new BigDecimal("6"), BigDecimal.ZERO,
                InventoryModels.MovementType.RECEIPT, new BigDecimal("500.00"), BigDecimal.ZERO,
                "SEED-" + tag, "b2-seed-" + tag));
        long posId = receipt.position().id();
        stockService.reserveStock(new InventoryModels.ReserveCommand(posId, new BigDecimal("1"), "m3-res-" + tag));

        String salesUser = token("b2-sales-" + tag, List.of(wh2),
                "sales_order.manage", "sales_order.read", "warehouse.read");

        String so1Body = """
                {"customerId":%d,"warehouseId":%d,"orderDate":"%s",
                 "items":[{"variantId":%d,"quantity":3,"unitPrice":700.00}]}
                """.formatted(customerId, wh2, LocalDate.now(), secondaryVariantId);
        var so1Res = call("POST", "/api/sales-orders", salesUser, so1Body);
        assertEquals(201, so1Res.statusCode(), so1Res.body());
        JsonNode so1 = json.readTree(so1Res.body());
        long so1Id = so1.get("id").asLong();
        long so1ItemId = so1.get("items").get(0).get("id").asLong();

        assertEquals(200, call("POST", "/api/sales-orders/" + so1Id + "/confirm", salesUser, null).statusCode());
        assertEquals(409, call("POST", "/api/sales-orders/" + so1Id + "/confirm", salesUser, null).statusCode());

        var afterConfirm = db.sql("SELECT id, physical, unavailable, reserved, outgoing, unit_cost FROM warehouse_inventory_positions WHERE id = :id")
                .param("id", posId).query(PosState.class).single();
        assertEquals(0, new BigDecimal("4").compareTo(afterConfirm.reserved()));
        assertEquals(0, BigDecimal.ZERO.compareTo(afterConfirm.outgoing()), "M2 sales confirm must never inflate outgoing");

        String shipBody = """
                {"reference":"AWB-1","items":[{"salesOrderItemId":%d,"quantity":2}]}
                """.formatted(so1ItemId);
        var shipRes = call("POST", "/api/sales-orders/" + so1Id + "/ship", salesUser, shipBody);
        assertEquals(200, shipRes.statusCode(), shipRes.body());
        assertEquals("PARTIALLY_SHIPPED", json.readTree(shipRes.body()).get("status").asText());

        var afterShip = db.sql("SELECT id, physical, unavailable, reserved, outgoing, unit_cost FROM warehouse_inventory_positions WHERE id = :id")
                .param("id", posId).query(PosState.class).single();
        assertEquals(0, new BigDecimal("4").compareTo(afterShip.physical()));
        assertEquals(0, new BigDecimal("2").compareTo(afterShip.reserved()));
        assertEquals(0, BigDecimal.ZERO.compareTo(afterShip.outgoing()));

        List<String> saleMoves = db.sql("""
                SELECT movement_type FROM warehouse_stock_movements
                WHERE position_id = :p AND movement_type = 'SALE' AND quantity_delta = -2
                """).param("p", posId).query(String.class).list();
        assertEquals(1, saleMoves.size());

        // Concurrent confirms competing for remaining 2 available units
        long raceA = createDraftSo(salesUser, wh2, secondaryVariantId, new BigDecimal("2"));
        long raceB = createDraftSo(salesUser, wh2, secondaryVariantId, new BigDecimal("2"));
        var pool = Executors.newFixedThreadPool(2);
        var startGate = new CountDownLatch(1);
        var statuses = new CopyOnWriteArrayList<Integer>();
        try {
            var f1 = pool.submit(() -> runConfirm(startGate, raceA, salesUser, statuses));
            var f2 = pool.submit(() -> runConfirm(startGate, raceB, salesUser, statuses));
            startGate.countDown();
            f1.get(15, TimeUnit.SECONDS);
            f2.get(15, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, statuses.stream().filter(s -> s == 200).count(), "Only one concurrent confirm wins: " + statuses);
        assertEquals(1, statuses.stream().filter(s -> s == 409).count(), "Contending confirm gets 409: " + statuses);

        long winningSo = call("GET", "/api/sales-orders/" + raceA, salesUser, null).body().contains("\"CONFIRMED\"") ? raceA : raceB;
        assertEquals(200, call("POST", "/api/sales-orders/" + winningSo + "/cancel", salesUser, null).statusCode());

        var afterCancel = db.sql("SELECT id, physical, unavailable, reserved, outgoing, unit_cost FROM warehouse_inventory_positions WHERE id = :id")
                .param("id", posId).query(PosState.class).single();
        assertEquals(0, new BigDecimal("2").compareTo(afterCancel.reserved()),
                "Cancelling one SO must preserve other active SO and M3 reservations");
        assertEquals(0, BigDecimal.ZERO.compareTo(afterCancel.outgoing()));
    }

    @Test
    void enforcesWarehouseScopeDec10CostRedactionV15AuditLogsAndDashboard() throws Exception {
        stockService.receiveStock(new InventoryModels.ReceiptCommand(
                wh1, bin1, secondaryVariantId, new BigDecimal("3"), BigDecimal.ZERO,
                InventoryModels.MovementType.RECEIPT, new BigDecimal("333.00"), BigDecimal.ZERO,
                "SCOPE-SEED-" + tag, "b2-scope-" + tag));

        String wh1NoCost = token("b2-wh1-nocost-" + tag, List.of(wh1),
                "analytics.read", "grn.read", "sales_order.read", "quotation.read", "warehouse.read");

        assertEquals(404, call("GET", "/api/analytics/overview?warehouseId=" + wh2, wh1NoCost, null).statusCode());
        assertEquals(404, call("GET", "/api/reports/stock-aging?warehouseId=" + wh2, wh1NoCost, null).statusCode());
        assertEquals(404, call("GET", "/api/grns?warehouseId=" + wh2, wh1NoCost, null).statusCode());
        assertEquals(404, call("GET", "/api/sales-orders?warehouseId=" + wh2, wh1NoCost, null).statusCode());

        var ovNoCost = json.readTree(call("GET", "/api/analytics/overview?days=30&warehouseId=" + wh1, wh1NoCost, null).body());
        assertFalse(ovNoCost.has("totalInventoryValue"));
        assertTrue(ovNoCost.get("totalPhysicalUnits").isNumber());

        var agingNoCost = json.readTree(call("GET", "/api/reports/stock-aging?warehouseId=" + wh1, wh1NoCost, null).body());
        assertFalse(agingNoCost.has("deadStockValue"));
        assertFalse(agingNoCost.has("slowStockValue"));
        assertFalse(agingNoCost.has("healthyStockValue"));

        var variantsNoCost = json.readTree(call("GET", "/api/quotations/variants?search=B2-SKU2-" + tag + "&warehouseId=" + wh1, wh1NoCost, null).body());
        assertEquals(0, variantsNoCost.get(0).get("suggestedPrice").asInt());

        String wh1WithCost = token("b2-wh1-cost-" + tag, List.of(wh1),
                "analytics.read", "warehouse.read", "inventory.cost.read", "roles.manage");

        var ovCost = json.readTree(call("GET", "/api/analytics/overview?days=30&warehouseId=" + wh1, wh1WithCost, null).body());
        assertTrue(ovCost.get("totalInventoryValue").isNumber());

        var dashNoCost = json.readTree(call("GET", "/api/dashboard/summary", wh1NoCost, null).body());
        assertTrue(dashNoCost.get("warehouse").get("costRedacted").asBoolean());
        assertFalse(dashNoCost.get("warehouse").has("totalInventoryValue"));

        var dashCost = json.readTree(call("GET", "/api/dashboard/summary", wh1WithCost, null).body());
        assertFalse(dashCost.get("warehouse").get("costRedacted").asBoolean());
        assertTrue(dashCost.get("warehouse").get("totalInventoryValue").isNumber());

        assertEquals(403, call("GET", "/api/audit-events", wh1NoCost, null).statusCode());
        var auditRes = call("GET", "/api/audit-events?category=INVENTORY&warehouseId=" + wh1, wh1WithCost, null);
        assertEquals(200, auditRes.statusCode(), auditRes.body());
        assertTrue(auditRes.body().contains("STOCK_RECEIVED"));
    }

    @Test
    void partialShipmentThenCancelReleasesOnlyUnshippedAndIsolatesM3ReservationsAndTransfers() throws Exception {
        long isoVariantId = insertVariant(productId, "B2-SKU-ISO-" + tag, "44");
        // Seed 12 units into wh1/bin1/isoVariantId (isolated from GRN unit_cost assertion on variantId)
        var baseReceipt = stockService.receiveStock(new InventoryModels.ReceiptCommand(
                wh1, bin1, isoVariantId, new BigDecimal("12"), BigDecimal.ZERO,
                InventoryModels.MovementType.RECEIPT, new BigDecimal("300.00"), BigDecimal.ZERO,
                "ISO-BASE-" + tag, "b2-iso-" + tag));
        long posId = baseReceipt.position().id();
        BigDecimal startPhys = baseReceipt.position().physical();
        BigDecimal startReserved = baseReceipt.position().reserved();
        BigDecimal startOutgoing = baseReceipt.position().outgoing();

        String m3Maker = token("b2-m3m-" + tag, List.of(wh1, wh2),
                "warehouse.read", "project.create", "project.manage", "project.read", "project.all",
                "bom.manage", "reservation.create", "reservation.release",
                "transfer.create", "transfer.dispatch", "transfer.receive");
        String m3Checker = token("b2-m3c-" + tag, List.of(wh1, wh2),
                "warehouse.read", "transfer.approve");
        String salesUser = token("b2-so-" + tag, List.of(wh1),
                "sales_order.manage", "sales_order.read");

        // 1. M3 Project + BOM + Reservation of 3 units on shared position
        String projRes = call("POST", "/api/projects", m3Maker, """
                {"code":"B2P-%s-1","name":"Isolation Project","site":"Pune","capacity":10,"capacityUnit":"KW",
                 "startDate":"%s","deadline":"%s","status":"PLANNING"}
                """.formatted(tag, LocalDate.now(), LocalDate.now().plusDays(10))).body();
        long projectId = json.readTree(projRes).get("id").asLong();
        String bomRes = call("POST", "/api/projects/" + projectId + "/bom", m3Maker, """
                {"variantId":%d,"required":3,"preferredWarehouseId":%d,"requiredBy":"%s","critical":true}
                """.formatted(isoVariantId, wh1, LocalDate.now().plusDays(5))).body();
        long bomId = json.readTree(bomRes).get("id").asLong();
        var m3ResHttp = callWithHeaders("POST", "/api/projects/" + projectId + "/reservations", m3Maker, """
                {"bomItemId":%d,"positionId":%d,"quantity":3}
                """.formatted(bomId, posId), "Idempotency-Key", UUID.randomUUID().toString());
        assertEquals(201, m3ResHttp.statusCode(), m3ResHttp.body());
        long m3ReservationId = json.readTree(m3ResHttp.body()).get("id").asLong();

        // 2. M3 Transfer reserving 2 units on same position (raises both reserved +2 and outgoing +2)
        var trHttp = call("POST", "/api/transfers", m3Maker, """
                {"sourceId":%d,"destinationId":%d,"destinationBinId":%d,"reason":"B2 isolation transfer",
                 "items":[{"positionId":%d,"quantity":2}]}
                """.formatted(wh1, wh2, bin2, posId));
        assertEquals(201, trHttp.statusCode(), trHttp.body());
        long trId = json.readTree(trHttp.body()).get("transfer").get("id").asLong();
        assertEquals(200, call("POST", "/api/transfers/" + trId + "/submit", m3Maker, null).statusCode());
        assertEquals(200, call("POST", "/api/transfers/" + trId + "/approve", m3Checker, null).statusCode());

        // 3. Sales Order confirming 5 units on same position (reserved +5 ONLY, outgoing unchanged +2)
        long soId = createDraftSo(salesUser, wh1, isoVariantId, new BigDecimal("5"));
        assertEquals(200, call("POST", "/api/sales-orders/" + soId + "/confirm", salesUser, null).statusCode());
        JsonNode soDetail = json.readTree(call("GET", "/api/sales-orders/" + soId, salesUser, null).body());
        long soItemId = soDetail.get("items").get(0).get("id").asLong();

        var afterAllHolds = db.sql("SELECT id, physical, unavailable, reserved, outgoing, unit_cost FROM warehouse_inventory_positions WHERE id = :id")
                .param("id", posId).query(PosState.class).single();
        assertEquals(0, startReserved.add(new BigDecimal("10")).compareTo(afterAllHolds.reserved()));
        assertEquals(0, startOutgoing.add(new BigDecimal("2")).compareTo(afterAllHolds.outgoing()));

        // 4. Partial SO shipment of 2 units (3 remain reserved for SO); invalid over-ship of 4 rolls back
        assertEquals(200, call("POST", "/api/sales-orders/" + soId + "/ship", salesUser, """
                {"reference":"ISO-SHP-1","items":[{"salesOrderItemId":%d,"quantity":2}]}
                """.formatted(soItemId)).statusCode());
        assertEquals(409, call("POST", "/api/sales-orders/" + soId + "/ship", salesUser, """
                {"reference":"ISO-SHP-OVER","items":[{"salesOrderItemId":%d,"quantity":4}]}
                """.formatted(soItemId)).statusCode());

        // 5. Cancel PARTIALLY_SHIPPED SO -> releases ONLY the 3 unshipped SO units! M3 res (3) & transfer (2) stay intact!
        var cancelRes = call("POST", "/api/sales-orders/" + soId + "/cancel", salesUser, null);
        assertEquals(200, cancelRes.statusCode(), cancelRes.body());
        assertEquals("CANCELLED", json.readTree(cancelRes.body()).get("status").asText());
        assertEquals(409, call("POST", "/api/sales-orders/" + soId + "/cancel", salesUser, null).statusCode());

        var afterSoCancel = db.sql("SELECT id, physical, unavailable, reserved, outgoing, unit_cost FROM warehouse_inventory_positions WHERE id = :id")
                .param("id", posId).query(PosState.class).single();
        assertEquals(0, startPhys.subtract(new BigDecimal("2")).compareTo(afterSoCancel.physical()));
        assertEquals(0, startReserved.add(new BigDecimal("5")).compareTo(afterSoCancel.reserved()),
                "Only M3 project reservation (3) + M3 transfer hold (2) must remain reserved");
        assertEquals(0, startOutgoing.add(new BigDecimal("2")).compareTo(afterSoCancel.outgoing()));

        // 6. Dispatch M3 transfer -> consumes only its 2 outgoing/reserved units; release M3 reservation -> consumes its 3 reserved units
        assertEquals(200, call("POST", "/api/transfers/" + trId + "/dispatch", m3Maker, """
                {"detail":"AWB-ISO-TR"}
                """).statusCode());
        JsonNode m3ResNow = json.readTree(call("GET", "/api/projects/" + projectId + "/reservations/" + m3ReservationId, m3Maker, null).body());
        assertEquals("ACTIVE", m3ResNow.get("status").asText());

        var relRes = callWithHeaders("POST", "/api/projects/" + projectId + "/reservations/" + m3ReservationId + "/release", m3Maker,
                "{\"version\":0}", "Idempotency-Key", UUID.randomUUID().toString());
        assertEquals(200, relRes.statusCode(), relRes.body());

        var finalPos = db.sql("SELECT id, physical, unavailable, reserved, outgoing, unit_cost FROM warehouse_inventory_positions WHERE id = :id")
                .param("id", posId).query(PosState.class).single();
        assertEquals(0, startPhys.subtract(new BigDecimal("4")).compareTo(finalPos.physical()));
        assertEquals(0, startReserved.compareTo(finalPos.reserved()));
        assertEquals(0, startOutgoing.compareTo(finalPos.outgoing()));
    }

    @Test
    void nullWarehouseScopeAndAuditProjectScopeEnforceFailClosedAuthorization() throws Exception {
        String globalAdmin = token("b2-global-" + tag, List.of(),
                "warehouse.all", "project.all", "roles.manage",
                "purchase_order.manage", "purchase_order.read", "purchase_order.approve",
                "quotation.manage", "quotation.read", "grn.read", "sales_order.read",
                "analytics.read", "catalog.read", "audit.read");
        String noWhUser = token("b2-nowh-" + tag, List.of(),
                "purchase_order.manage", "purchase_order.read", "purchase_order.approve",
                "quotation.manage", "quotation.read", "grn.read", "sales_order.read",
                "warehouse.read", "analytics.read", "audit.read");
        String wh1User = token("b2-wh1only-" + tag, List.of(wh1),
                "purchase_order.manage", "purchase_order.read", "purchase_order.approve",
                "quotation.manage", "quotation.read", "grn.read", "sales_order.read",
                "warehouse.read", "analytics.read", "audit.read");

        // Global admin creates unassigned (warehouseId=null) PO and Quotation, plus wh1 & wh2 POs
        long nullPoId = json.readTree(call("POST", "/api/purchase-orders", globalAdmin, """
                {"supplierId":%d,"warehouseId":null,"notes":"NullWhPO-%s",
                 "items":[{"variantId":%d,"quantity":2,"unitPrice":100.00}]}
                """.formatted(supplierId, tag, variantId)).body()).get("id").asLong();
        long wh1PoId = json.readTree(call("POST", "/api/purchase-orders", globalAdmin, """
                {"supplierId":%d,"warehouseId":%d,"notes":"Wh1PO-%s",
                 "items":[{"variantId":%d,"quantity":2,"unitPrice":100.00}]}
                """.formatted(supplierId, wh1, tag, variantId)).body()).get("id").asLong();
        long nullQuoteId = json.readTree(call("POST", "/api/quotations", globalAdmin, """
                {"customerId":%d,"warehouseId":null,"validUntil":"%s","notes":"NullWhQT-%s",
                 "items":[{"variantId":%d,"quantity":1,"unitPrice":200.00}]}
                """.formatted(customerId, LocalDate.now().plusDays(7), tag, variantId)).body()).get("id").asLong();

        // User with NO warehouse scopes cannot create, read, approve, or export null-warehouse PO/Quotation
        assertEquals(403, call("POST", "/api/purchase-orders", noWhUser, """
                {"supplierId":%d,"warehouseId":null,"items":[{"variantId":%d,"quantity":1,"unitPrice":100.00}]}
                """.formatted(supplierId, variantId)).statusCode());
        assertEquals(403, call("POST", "/api/quotations", noWhUser, """
                {"customerId":%d,"warehouseId":null,"validUntil":"%s","items":[{"variantId":%d,"quantity":1,"unitPrice":100.00}]}
                """.formatted(customerId, LocalDate.now().plusDays(7), variantId)).statusCode());
        assertEquals(404, call("GET", "/api/purchase-orders/" + nullPoId, noWhUser, null).statusCode());
        assertEquals(404, call("GET", "/api/purchase-orders/" + nullPoId + "/export/pdf", noWhUser, null).statusCode());
        assertEquals(404, call("GET", "/api/quotations/" + nullQuoteId, noWhUser, null).statusCode());
        assertEquals(404, call("GET", "/api/quotations/" + nullQuoteId + "/export/excel", noWhUser, null).statusCode());
        assertEquals("[]", call("GET", "/api/purchase-orders", noWhUser, null).body());
        assertEquals("[]", call("GET", "/api/quotations", noWhUser, null).body());

        // Scoped wh1User sees wh1PoId, CANNOT see/mutate nullPoId or nullQuoteId
        assertEquals(200, call("GET", "/api/purchase-orders/" + wh1PoId, wh1User, null).statusCode());
        assertEquals(404, call("GET", "/api/purchase-orders/" + nullPoId, wh1User, null).statusCode());
        assertEquals(404, call("POST", "/api/purchase-orders/" + nullPoId + "/submit", wh1User, null).statusCode());
        assertEquals(404, call("GET", "/api/quotations/" + nullQuoteId, wh1User, null).statusCode());
        assertFalse(call("GET", "/api/purchase-orders", wh1User, null).body().contains("NullWhPO-" + tag));
        assertFalse(call("GET", "/api/quotations", wh1User, null).body().contains("NullWhQT-" + tag));

        // Verification C: Audit failed-login persistence (sanitized) + warehouse & project scope checks
        var failLogin = call("POST", "/api/auth/login", null, """
                {"identifier":"nonexistent-%s@soledify.test","password":"WrongPassword!999"}
                """.formatted(tag));
        assertEquals(401, failLogin.statusCode());

        // Insert a synthetic project-scoped audit log row for an unauthorized projectId=888888
        db.sql("""
                INSERT INTO audit_logs (event_id, occurred_at, actor_subject, category, action, entity_type, entity_id,
                                        warehouse_id, project_id, outcome, detail, metadata)
                VALUES (:eid, UTC_TIMESTAMP(6), :actor, 'PROJECT', 'PROJECT_TEST', 'PROJECT', '888888',
                        NULL, 888888, 'SUCCESS', :detail, NULL)
                """).param("eid", UUID.randomUUID().toString())
                .param("actor", "b2-proj-" + tag)
                .param("detail", "B2ProjScope-" + tag)
                .update();

        // Zero-scope audit.read user gets 0 audit items & 404 on explicit unauthorized projectId/warehouseId
        var emptyAudit = json.readTree(call("GET", "/api/audit-events", noWhUser, null).body());
        assertEquals(0, emptyAudit.get("total").asLong());
        assertEquals(404, call("GET", "/api/audit-events?projectId=888888", noWhUser, null).statusCode());

        // WH1-scoped audit.read user CANNOT see global LOGIN_FAILED (warehouse_id=NULL, project_id=NULL) OR projectId=888888
        var wh1AuditBody = call("GET", "/api/audit-events?size=50", wh1User, null).body();
        assertFalse(wh1AuditBody.contains("WrongPassword!999"));
        assertFalse(wh1AuditBody.contains("LOGIN_FAILED"));
        assertFalse(wh1AuditBody.contains("B2ProjScope-" + tag));
        assertEquals(404, call("GET", "/api/audit-events?projectId=888888", wh1User, null).statusCode());

        // Global admin (roles.manage + warehouse.all + project.all) sees sanitized LOGIN_FAILED and project audit rows
        var globalAudit = call("GET", "/api/audit-events?action=LOGIN_FAILED&size=20", globalAdmin, null);
        assertEquals(200, globalAudit.statusCode());
        assertTrue(globalAudit.body().contains("LOGIN_FAILED"));
        assertFalse(globalAudit.body().contains("WrongPassword!999"));

        // Dashboard with only inventory.cost.read -> omits warehouse KPIs and valuation completely
        String costOnly = token("b2-costonly-" + tag, List.of(wh1), "inventory.cost.read");
        var costOnlyDash = json.readTree(call("GET", "/api/dashboard/summary", costOnly, null).body());
        assertFalse(costOnlyDash.get("costVisible").asBoolean());
        assertFalse(costOnlyDash.has("warehouse"));

        // Dashboard with zero warehouse scopes -> 0 warehouses, 0 open POs (excludes nullPoId), 0 open Quotes (excludes nullQuoteId)
        var noWhDash = json.readTree(call("GET", "/api/dashboard/summary", noWhUser, null).body());
        assertEquals(0, noWhDash.get("warehouse").get("totalWarehouses").asLong());
        assertEquals(0, noWhDash.get("procurement").get("draftPurchaseOrders").asLong());
        assertEquals(0, noWhDash.get("commercial").get("openQuotations").asLong());
    }

    @Test
    void auditEventsEnforceWarehouseProjectGlobalScopeAndPaginationIsolation() throws Exception {
        long aWh1 = insertWarehouse("AU1-" + tag, "Audit Wh1 " + tag);
        extraWarehouses.add(aWh1);
        long aWh2 = insertWarehouse("AU2-" + tag, "Audit Wh2 " + tag);
        extraWarehouses.add(aWh2);

        String projMgrA = "b2-audpma-" + tag;
        String projMgrB = "b2-audpmb-" + tag;
        long aProjA = insertProject("B2P-" + tag + "-AA", "Audit Proj A", projMgrA, "PLANNING");
        long aProjB = insertProject("B2P-" + tag + "-AB", "Audit Proj B", projMgrB, "PLANNING");

        String tokA1 = "AUD1-" + tag;
        String tokA2 = "AUD2-" + tag;
        String tokPA = "AUDPA-" + tag;
        String tokPB = "AUDPB-" + tag;
        String tokMix = "AUDMIX-" + tag;
        String tokRbac = "AUDRBAC-" + tag;

        insertAuditEvent("b2-aud-" + tag, "INVENTORY", "AUDIT_WH1", "INVENTORY_POSITION", "1", aWh1, null, "Wh1-" + tokA1);
        insertAuditEvent("b2-aud-" + tag, "INVENTORY", "AUDIT_WH2", "INVENTORY_POSITION", "2", aWh2, null, "Wh2-" + tokA2);
        insertAuditEvent("b2-aud-" + tag, "PROJECT", "AUDIT_PROJ_A", "PROJECT", Long.toString(aProjA), null, aProjA, "ProjA-" + tokPA);
        insertAuditEvent("b2-aud-" + tag, "PROJECT", "AUDIT_PROJ_B", "PROJECT", Long.toString(aProjB), null, aProjB, "ProjB-" + tokPB);
        insertAuditEvent("b2-aud-" + tag, "PROJECT", "AUDIT_MIXED", "PROJECT", Long.toString(aProjA), aWh2, aProjA, "Wh2ProjA-" + tokMix);
        insertAuditEvent("b2-aud-" + tag, "RBAC", "ROLE_PERMISSION_UPDATED", "ROLE", "USER", null, null, "GlobalRbac-" + tokRbac);

        var failLogin = call("POST", "/api/auth/login", null, """
                {"identifier":"audit-unscoped-%s@soledify.test","password":"AuditSecret!999"}
                """.formatted(tag));
        assertEquals(401, failLogin.statusCode());

        // 1. User with audit.read scoped strictly to aWh1 (no projects) sees only aWh1 across unfiltered and paginated calls
        String wh1Auditor = token("b2-audwh1-" + tag, List.of(aWh1), "audit.read");
        assertEquals(200, call("GET", "/api/workspace", wh1Auditor, null).statusCode());
        var wh1Page0 = json.readTree(call("GET", "/api/audit-events?page=0&size=1&search=" + tag, wh1Auditor, null).body());
        assertEquals(1, wh1Page0.get("total").asLong());
        assertEquals(1, wh1Page0.get("items").size());
        assertTrue(wh1Page0.toString().contains(tokA1));
        var wh1Page1 = json.readTree(call("GET", "/api/audit-events?page=1&size=1&search=" + tag, wh1Auditor, null).body());
        assertEquals(0, wh1Page1.get("items").size());
        String wh1Full = call("GET", "/api/audit-events?page=0&size=50&search=" + tag, wh1Auditor, null).body();
        assertTrue(wh1Full.contains(tokA1));
        assertFalse(wh1Full.contains(tokA2));
        assertFalse(wh1Full.contains(tokPA));
        assertFalse(wh1Full.contains(tokPB));
        assertFalse(wh1Full.contains(tokMix));
        assertFalse(wh1Full.contains(tokRbac));
        assertFalse(wh1Full.contains("LOGIN_FAILED"));
        assertEquals(404, call("GET", "/api/audit-events?warehouseId=" + aWh2, wh1Auditor, null).statusCode());
        assertEquals(404, call("GET", "/api/audit-events?projectId=" + aProjB, wh1Auditor, null).statusCode());

        // 2. Project-scoped audit.read users (manager_subject owner and project_ids claim holder) see only aProjA (wh=null), never aProjB or wh2 or global
        String projAOwner = tokenWithProjects(projMgrA, List.of(), List.of(), "audit.read");
        String projAClaim = tokenWithProjects("b2-audclaim-" + tag, List.of(), List.of(aProjA), "audit.read");
        for (String projUser : List.of(projAOwner, projAClaim)) {
            var pPage0 = json.readTree(call("GET", "/api/audit-events?page=0&size=1&search=" + tag, projUser, null).body());
            assertEquals(1, pPage0.get("total").asLong());
            assertTrue(pPage0.toString().contains(tokPA));
            var pPage1 = json.readTree(call("GET", "/api/audit-events?page=1&size=1&search=" + tag, projUser, null).body());
            assertEquals(0, pPage1.get("items").size());
            String pFull = call("GET", "/api/audit-events?page=0&size=50&search=" + tag, projUser, null).body();
            assertFalse(pFull.contains(tokPB));
            assertFalse(pFull.contains(tokA1));
            assertFalse(pFull.contains(tokA2));
            assertFalse(pFull.contains(tokMix)); // aWh2 + aProjA rejected because user lacks aWh2!
            assertFalse(pFull.contains(tokRbac));
            assertEquals(200, call("GET", "/api/audit-events?projectId=" + aProjA, projUser, null).statusCode());
            assertEquals(404, call("GET", "/api/audit-events?projectId=" + aProjB, projUser, null).statusCode());
            assertEquals(404, call("GET", "/api/audit-events?warehouseId=" + aWh1, projUser, null).statusCode());
        }

        // 3. Non-global user with audit.read + warehouse.all (WITHOUT project.all) STILL cannot retrieve unscoped (NULL, NULL) AUTH/RBAC or project events
        String whAllOnly = token("b2-audwhall-" + tag, List.of(), "audit.read", "warehouse.all");
        String whAllBody = call("GET", "/api/audit-events?page=0&size=50&search=" + tag, whAllOnly, null).body();
        assertTrue(whAllBody.contains(tokA1));
        assertTrue(whAllBody.contains(tokA2));
        assertFalse(whAllBody.contains(tokPA));
        assertFalse(whAllBody.contains(tokPB));
        assertFalse(whAllBody.contains(tokMix));
        assertFalse(whAllBody.contains(tokRbac));
        assertFalse(call("GET", "/api/audit-events?action=LOGIN_FAILED&size=50", whAllOnly, null).body().contains("audit-unscoped-" + tag));

        // 4. Unauthorized user (without audit.read / roles.manage) -> 403
        String noAuditPerm = tokenWithProjects("b2-audno-" + tag, List.of(aWh1), List.of(aProjA), "warehouse.read", "project.read");
        assertEquals(403, call("GET", "/api/audit-events", noAuditPerm, null).statusCode());

        // 5. SUPER_ADMIN authorities (roles.manage + warehouse.all + project.all) retain global visibility + pagination
        String superAdmin = token("b2-audsa-" + tag, List.of(), "roles.manage", "warehouse.all", "project.all");
        var saPage0 = json.readTree(call("GET", "/api/audit-events?page=0&size=3&search=" + tag, superAdmin, null).body());
        assertTrue(saPage0.get("total").asLong() >= 7);
        assertEquals(3, saPage0.get("items").size());
        String saFull = call("GET", "/api/audit-events?page=0&size=50&search=" + tag, superAdmin, null).body();
        assertTrue(saFull.contains(tokA1));
        assertTrue(saFull.contains(tokA2));
        assertTrue(saFull.contains(tokPA));
        assertTrue(saFull.contains(tokPB));
        assertTrue(saFull.contains(tokMix));
        assertTrue(saFull.contains(tokRbac));
        var saLogin = call("GET", "/api/audit-events?action=LOGIN_FAILED&size=30", superAdmin, null);
        assertEquals(200, saLogin.statusCode());
        assertTrue(saLogin.body().contains("LOGIN_FAILED"));
        assertFalse(saLogin.body().contains("AuditSecret!999"));
    }

    @Test
    void dashboardSummaryEnforcesWarehouseProjectCostRedactionAndEmptyStates() throws Exception {
        long dWh1 = insertWarehouse("DW1-" + tag, "Dash Wh1 " + tag);
        extraWarehouses.add(dWh1);
        long dBin1 = insertBin(dWh1, "DW1-BIN");
        long dWh2 = insertWarehouse("DW2-" + tag, "Dash Wh2 " + tag);
        extraWarehouses.add(dWh2);
        long dBin2 = insertBin(dWh2, "DW2-BIN");
        long dWhEmpty = insertWarehouse("DWE-" + tag, "Dash Empty " + tag);
        extraWarehouses.add(dWhEmpty);

        long dVar1 = insertVariant(productId, "DW1-SKU-" + tag, "45");
        long dVar2 = insertVariant(productId, "DW2-SKU-" + tag, "46");

        // dWh1: 4 units @ 125.50 = 502.00 valuation, 1 DRAFT PO, 1 DRAFT GRN, 1 DRAFT Quote, 1 DRAFT SO
        stockService.receiveStock(new InventoryModels.ReceiptCommand(
                dWh1, dBin1, dVar1, new BigDecimal("4"), BigDecimal.ZERO,
                InventoryModels.MovementType.RECEIPT, new BigDecimal("125.50"), BigDecimal.ZERO,
                "DASH-WH1-" + tag, "b2-dash-" + tag));
        // dWh2: 7 units @ 999.00 = 6993.00 valuation, 1 SUBMITTED PO, 1 SENT Quote
        stockService.receiveStock(new InventoryModels.ReceiptCommand(
                dWh2, dBin2, dVar2, new BigDecimal("7"), BigDecimal.ZERO,
                InventoryModels.MovementType.RECEIPT, new BigDecimal("999.00"), BigDecimal.ZERO,
                "DASH-WH2-" + tag, "b2-dash-" + tag));

        String seedAdmin = token("b2-dseed-" + tag, List.of(),
                "warehouse.all", "warehouse.read", "purchase_order.manage", "purchase_order.read",
                "grn.manage", "grn.read", "quotation.manage", "quotation.read", "sales_order.manage", "sales_order.read");
        String seedChecker = token("b2-dchk-" + tag, List.of(),
                "warehouse.all", "purchase_order.approve", "purchase_order.read");

        JsonNode po1 = json.readTree(call("POST", "/api/purchase-orders", seedAdmin, """
                {"supplierId":%d,"warehouseId":%d,"items":[{"variantId":%d,"quantity":5,"unitPrice":125.50}]}
                """.formatted(supplierId, dWh1, dVar1)).body());
        assertEquals(200, call("POST", "/api/purchase-orders/" + po1.get("id").asLong() + "/submit", seedAdmin, null).statusCode());
        assertEquals(200, call("POST", "/api/purchase-orders/" + po1.get("id").asLong() + "/approve", seedChecker, null).statusCode());
        assertEquals(201, call("POST", "/api/purchase-orders", seedAdmin, """
                {"supplierId":%d,"warehouseId":%d,"items":[{"variantId":%d,"quantity":3,"unitPrice":125.50}]}
                """.formatted(supplierId, dWh1, dVar1)).statusCode());

        JsonNode po2 = json.readTree(call("POST", "/api/purchase-orders", seedAdmin, """
                {"supplierId":%d,"warehouseId":%d,"items":[{"variantId":%d,"quantity":2,"unitPrice":999.00}]}
                """.formatted(supplierId, dWh2, dVar2)).body());
        assertEquals(200, call("POST", "/api/purchase-orders/" + po2.get("id").asLong() + "/submit", seedAdmin, null).statusCode());

        assertEquals(201, call("POST", "/api/grns", seedAdmin, """
                {"purchaseOrderId":%d,"warehouseId":%d,"locationId":%d,"receivedDate":"%s","postImmediately":false,
                 "items":[{"poItemId":%d,"receivedQuantity":1,"damagedQuantity":0,"rejectedQuantity":0}]}
                """.formatted(po1.get("id").asLong(), dWh1, dBin1, LocalDate.now(), po1.get("items").get(0).get("id").asLong())).statusCode());

        assertEquals(201, call("POST", "/api/quotations", seedAdmin, """
                {"customerId":%d,"warehouseId":%d,"validUntil":"%s","items":[{"variantId":%d,"quantity":1,"unitPrice":200.00}]}
                """.formatted(customerId, dWh1, LocalDate.now().plusDays(5), dVar1)).statusCode());
        long qt2Id = json.readTree(call("POST", "/api/quotations", seedAdmin, """
                {"customerId":%d,"warehouseId":%d,"validUntil":"%s","items":[{"variantId":%d,"quantity":1,"unitPrice":999.00}]}
                """.formatted(customerId, dWh2, LocalDate.now().plusDays(5), dVar2)).body()).get("id").asLong();
        assertEquals(200, call("POST", "/api/quotations/" + qt2Id + "/send", seedAdmin, null).statusCode());

        createDraftSo(seedAdmin, dWh1, dVar1, BigDecimal.ONE);

        // Projects: dProjA (ACTIVE, owned by dMgrA with 1 active stock_reservation) and dProjB (COMPLETED, owned by dMgrB)
        String dMgrA = "b2-dmga-" + tag;
        String dMgrB = "b2-dmgb-" + tag;
        long dProjA = insertProject("B2P-" + tag + "-DA", "Dash Proj A", dMgrA, "IN_PROGRESS");
        long dProjB = insertProject("B2P-" + tag + "-DB", "Dash Proj B", dMgrB, "COMPLETED");
        long pos1Id = db.sql("SELECT id FROM warehouse_inventory_positions WHERE warehouse_id = :w AND variant_id = :v")
                .param("w", dWh1).param("v", dVar1).query(Long.class).single();
        long pos2Id = db.sql("SELECT id FROM warehouse_inventory_positions WHERE warehouse_id = :w AND variant_id = :v")
                .param("w", dWh2).param("v", dVar2).query(Long.class).single();
        var bomAKey = new GeneratedKeyHolder();
        db.sql("""
                INSERT INTO project_bom (project_id, variant_id, required_quantity, preferred_warehouse_id, required_by)
                VALUES (:pid, :vid, 5.000, :wid, DATE_ADD(CURRENT_DATE, INTERVAL 10 DAY))
                """).param("pid", dProjA).param("vid", dVar1).param("wid", dWh1).update(bomAKey, "id");
        var bomBKey = new GeneratedKeyHolder();
        db.sql("""
                INSERT INTO project_bom (project_id, variant_id, required_quantity, preferred_warehouse_id, required_by)
                VALUES (:pid, :vid, 5.000, :wid, DATE_ADD(CURRENT_DATE, INTERVAL 10 DAY))
                """).param("pid", dProjB).param("vid", dVar2).param("wid", dWh2).update(bomBKey, "id");
        db.sql("""
                INSERT INTO stock_reservations (project_id, bom_id, position_id, warehouse_id, quantity, status, owner, expires_at)
                VALUES (:pid, :bid, :pos, :wid, 1.000, 'ACTIVE', :actor, DATE_ADD(UTC_TIMESTAMP(6), INTERVAL 2 DAY))
                """).param("pid", dProjA).param("bid", bomAKey.getKey().longValue()).param("pos", pos1Id)
                .param("wid", dWh1).param("actor", dMgrA).update();
        // Second active reservation on dProjB / dWh2 verifies project-level isolation in DashboardSummary
        db.sql("""
                INSERT INTO stock_reservations (project_id, bom_id, position_id, warehouse_id, quantity, status, owner, expires_at)
                VALUES (:pid, :bid, :pos, :wid, 2.000, 'ACTIVE', :actor, DATE_ADD(UTC_TIMESTAMP(6), INTERVAL 2 DAY))
                """).param("pid", dProjB).param("bid", bomBKey.getKey().longValue()).param("pos", pos2Id)
                .param("wid", dWh2).param("actor", dMgrB).update();

        // 1. Warehouse-scoped user (dWh1 only, NO inventory.cost.read, NO project.read)
        String wh1NoCost = token("b2-dwh1nc-" + tag, List.of(dWh1),
                "warehouse.read", "purchase_order.read", "grn.read", "quotation.read", "sales_order.read");
        var resWh1Nc = call("GET", "/api/dashboard/summary", wh1NoCost, null);
        assertEquals(200, resWh1Nc.statusCode());
        JsonNode dash1Nc = json.readTree(resWh1Nc.body());
        assertFalse(dash1Nc.get("warehouseAll").asBoolean());
        assertFalse(dash1Nc.get("costVisible").asBoolean());
        assertEquals(1, dash1Nc.get("warehouse").get("totalWarehouses").asLong());
        assertEquals(1, dash1Nc.get("warehouse").get("skuCount").asLong());
        assertEquals(0, new BigDecimal("4").compareTo(dash1Nc.get("warehouse").get("totalPhysicalUnits").decimalValue()));
        assertTrue(dash1Nc.get("warehouse").get("costRedacted").asBoolean());
        assertFalse(dash1Nc.get("warehouse").has("totalInventoryValue"));
        assertFalse(resWh1Nc.body().contains("502"));
        assertFalse(resWh1Nc.body().contains("6993"));
        assertEquals(1, dash1Nc.get("procurement").get("draftPurchaseOrders").asLong());
        assertEquals(0, dash1Nc.get("procurement").get("submittedPurchaseOrders").asLong());
        assertEquals(1, dash1Nc.get("procurement").get("openPurchaseOrders").asLong());
        assertEquals(1, dash1Nc.get("procurement").get("draftGrns").asLong());
        assertEquals(1, dash1Nc.get("commercial").get("openQuotations").asLong());
        assertEquals(1, dash1Nc.get("commercial").get("draftSalesOrders").asLong());
        assertFalse(dash1Nc.has("projects"));
        assertFalse(dash1Nc.has("catalog"));
        assertEquals(1, dash1Nc.get("recentMovements").size());
        assertEquals("DW1-" + tag, dash1Nc.get("recentMovements").get(0).get("warehouseCode").asText());

        // 2. Authorized dWh1 user WITH inventory.cost.read gets exact dWh1 valuation only (502.00, not 6993.00)
        String wh1WithCost = token("b2-dwh1c-" + tag, List.of(dWh1), "warehouse.read", "inventory.cost.read");
        JsonNode dash1C = json.readTree(call("GET", "/api/dashboard/summary", wh1WithCost, null).body());
        assertTrue(dash1C.get("costVisible").asBoolean());
        assertFalse(dash1C.get("warehouse").get("costRedacted").asBoolean());
        assertEquals(0, new BigDecimal("502.00").compareTo(dash1C.get("warehouse").get("totalInventoryValue").decimalValue()));

        // 3. Project-scoped users: owner sees only dProjA; project_ids claim holder sees only dProjB; project.all sees both
        String projAOwner = tokenWithProjects(dMgrA, List.of(), List.of(), "project.read");
        JsonNode pDashA = json.readTree(call("GET", "/api/dashboard/summary", projAOwner, null).body());
        assertFalse(pDashA.has("warehouse"));
        assertEquals(1, pDashA.get("projects").get("totalProjects").asLong());
        assertEquals(1, pDashA.get("projects").get("activeProjects").asLong());
        assertEquals(0, pDashA.get("projects").get("completedProjects").asLong());
        assertEquals(1, pDashA.get("projects").get("activeReservations").asLong());

        String projBClaim = tokenWithProjects("b2-dprojb-" + tag, List.of(), List.of(dProjB), "project.read");
        JsonNode pDashB = json.readTree(call("GET", "/api/dashboard/summary", projBClaim, null).body());
        assertEquals(1, pDashB.get("projects").get("totalProjects").asLong());
        assertEquals(0, pDashB.get("projects").get("activeProjects").asLong());
        assertEquals(1, pDashB.get("projects").get("completedProjects").asLong());
        assertEquals(1, pDashB.get("projects").get("activeReservations").asLong());

        String projAllUser = tokenWithProjects("b2-dpall-" + tag, List.of(), List.of(), "project.read", "project.all");
        JsonNode pDashAll = json.readTree(call("GET", "/api/dashboard/summary", projAllUser, null).body());
        assertTrue(pDashAll.get("projects").get("totalProjects").asLong() >= 2);
        assertTrue(pDashAll.get("projects").get("activeReservations").asLong() >= 2);

        // 4. Empty warehouse & zero-scope user with full read permissions -> clean 200 OK zeros & empty movements
        String emptyWhUser = tokenWithProjects("b2-dempty-" + tag, List.of(dWhEmpty), List.of(),
                "warehouse.read", "inventory.cost.read", "purchase_order.read", "grn.read",
                "quotation.read", "sales_order.read", "project.read");
        var emptyRes = call("GET", "/api/dashboard/summary", emptyWhUser, null);
        assertEquals(200, emptyRes.statusCode());
        JsonNode emptyDash = json.readTree(emptyRes.body());
        assertTrue(emptyDash.get("costVisible").asBoolean());
        assertEquals(1, emptyDash.get("warehouse").get("totalWarehouses").asLong());
        assertEquals(0, emptyDash.get("warehouse").get("skuCount").asLong());
        assertEquals(0, BigDecimal.ZERO.compareTo(emptyDash.get("warehouse").get("totalPhysicalUnits").decimalValue()));
        assertEquals(0, new BigDecimal("0.00").compareTo(emptyDash.get("warehouse").get("totalInventoryValue").decimalValue()));
        assertEquals(0, emptyDash.get("procurement").get("draftPurchaseOrders").asLong());
        assertEquals(0, emptyDash.get("commercial").get("openQuotations").asLong());
        assertEquals(0, emptyDash.get("projects").get("totalProjects").asLong());
        assertEquals(0, emptyDash.get("recentMovements").size());
    }

    private HttpResponse<String> callWithHeaders(String method, String path, String bearer, String body, String hName, String hVal) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header(hName, hVal);
        if (bearer != null) {
            builder.header("Authorization", "Bearer " + bearer);
        }
        builder.header("Content-Type", "application/json");
        builder.method(method, body != null ? HttpRequest.BodyPublishers.ofString(body) : HttpRequest.BodyPublishers.noBody());
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private long createDraftSo(String authUser, long warehouseId, long varId, BigDecimal qty) throws Exception {
        String body = """
                {"customerId":%d,"warehouseId":%d,"orderDate":"%s",
                 "items":[{"variantId":%d,"quantity":%s,"unitPrice":700.00}]}
                """.formatted(customerId, warehouseId, LocalDate.now(), varId, qty.toPlainString());
        var res = call("POST", "/api/sales-orders", authUser, body);
        assertEquals(201, res.statusCode(), res.body());
        return json.readTree(res.body()).get("id").asLong();
    }

    private void runConfirm(CountDownLatch gate, long soId, String authUser, List<Integer> statuses) {
        try {
            gate.await(5, TimeUnit.SECONDS);
            statuses.add(call("POST", "/api/sales-orders/" + soId + "/confirm", authUser, null).statusCode());
        } catch (Exception ex) {
            statuses.add(500);
        }
    }

    private HttpResponse<String> call(String method, String path, String bearer, String body) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        if (bearer != null) {
            builder.header("Authorization", "Bearer " + bearer);
        }
        if (body != null) {
            builder.header("Content-Type", "application/json");
            builder.method(method, HttpRequest.BodyPublishers.ofString(body));
        } else if ("POST".equals(method) || "PUT".equals(method)) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private String token(String subject, List<Long> warehouseIds, String... perms) throws Exception {
        return tokenWithProjects(subject, warehouseIds, List.of(), perms);
    }

    private String tokenWithProjects(String subject, List<Long> warehouseIds, List<Long> projectIds, String... perms) throws Exception {
        var now = Instant.now();
        var claims = new JWTClaimsSet.Builder()
                .issuer("soledify-development")
                .subject(subject)
                .audience(List.of(audience))
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(600)))
                .claim("permissions", Arrays.asList(perms))
                .claim("warehouse_ids", warehouseIds)
                .claim("project_ids", projectIds)
                .build();
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(devSigningKey.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }

    private List<Long> trackedWarehouses() {
        var list = new java.util.ArrayList<Long>();
        list.add(wh1);
        list.add(wh2);
        list.addAll(extraWarehouses);
        return list;
    }

    private long insertProject(String code, String name, String managerSubject, String status) {
        var key = new GeneratedKeyHolder();
        db.sql("""
                INSERT INTO projects (code, name, site, manager_subject, manager_name, capacity, capacity_unit, start_date, deadline, status)
                VALUES (:c, :n, 'Pune Site', :mgr, :mgr, 25.000, 'KW', :s, :d, :st)
                """)
                .param("c", code)
                .param("n", name)
                .param("mgr", managerSubject)
                .param("s", LocalDate.now())
                .param("d", LocalDate.now().plusDays(15))
                .param("st", status)
                .update(key, "id");
        return key.getKey().longValue();
    }

    private void insertAuditEvent(String actor, String category, String action, String entityType,
                                  String entityId, Long warehouseId, Long projectId, String detail) {
        db.sql("""
                INSERT INTO audit_logs (event_id, occurred_at, actor_subject, category, action, entity_type, entity_id,
                                        warehouse_id, project_id, outcome, detail, metadata)
                VALUES (:eid, UTC_TIMESTAMP(6), :actor, :cat, :act, :et, :eId, :wid, :pid, 'SUCCESS', :detail, NULL)
                """)
                .param("eid", UUID.randomUUID().toString())
                .param("actor", actor)
                .param("cat", category)
                .param("act", action)
                .param("et", entityType)
                .param("eId", entityId)
                .param("wid", warehouseId)
                .param("pid", projectId)
                .param("detail", detail)
                .update();
    }

    private long insertWarehouse(String code, String name) {
        var key = new GeneratedKeyHolder();
        db.sql("""
                INSERT INTO warehouses (code, name, address, city, region, postal_code, country, capacity_unit, capacity, used_capacity, active)
                VALUES (:c, :n, '1 Test Way', 'Pune', 'MH', '411001', 'India', 'PALLET_POSITIONS', 500.000, 0.000, TRUE)
                """).param("c", code).param("n", name).update(key, "id");
        return key.getKey().longValue();
    }

    private long insertBin(long whId, String binCode) {
        var z = new GeneratedKeyHolder();
        db.sql("INSERT INTO warehouse_locations (warehouse_id, parent_id, code, name, kind) VALUES (:w, NULL, 'Z1', 'Zone 1', 'ZONE')")
                .param("w", whId).update(z, "id");
        var r = new GeneratedKeyHolder();
        db.sql("INSERT INTO warehouse_locations (warehouse_id, parent_id, code, name, kind) VALUES (:w, :p, 'R1', 'Rack 1', 'RACK')")
                .param("w", whId).param("p", z.getKey().longValue()).update(r, "id");
        var b = new GeneratedKeyHolder();
        db.sql("INSERT INTO warehouse_locations (warehouse_id, parent_id, code, name, kind) VALUES (:w, :p, :c, 'Bin', 'BIN')")
                .param("w", whId).param("p", r.getKey().longValue()).param("c", binCode).update(b, "id");
        return b.getKey().longValue();
    }

    private long insertVariant(long prodId, String sku, String shoeSize) {
        var k = new GeneratedKeyHolder();
        db.sql("""
                INSERT INTO product_variants (product_id, sku, inventory_unit, size_system, shoe_size, colour)
                VALUES (:p, :s, 'each', 'GLOBAL', :sz, 'Black')
                """).param("p", prodId).param("s", sku).param("sz", shoeSize).update(k, "id");
        return k.getKey().longValue();
    }

    private record PosState(long id, BigDecimal physical, BigDecimal unavailable, BigDecimal reserved,
                            BigDecimal outgoing, BigDecimal unitCost) {}
}

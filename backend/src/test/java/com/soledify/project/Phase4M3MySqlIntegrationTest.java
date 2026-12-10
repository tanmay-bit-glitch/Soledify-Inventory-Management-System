package com.soledify.project;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.soledify.audit.AuditEventPublisher;
import com.soledify.audit.SecurityAuditEvent;
import com.soledify.inventory.InventoryModels;
import com.soledify.inventory.InventoryStockService;
import com.soledify.warehouse.ProjectReservationInventory;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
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
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

/**
 * Isolated MySQL 8.4 integration verification for Phase 4 M3 -> InventoryStockService delegation.
 * Runs only when SOLEDIFY_MYSQL_IT=true against soledify_auth_test on port 3307.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@EnabledIfEnvironmentVariable(named = "SOLEDIFY_MYSQL_IT", matches = "true")
class Phase4M3MySqlIntegrationTest {
    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InventoryStockService stockService;

    @Autowired
    private ReservationExpiry reservationExpiry;

    @Autowired
    private JdbcClient db;

    @Autowired
    private ObjectMapper json;

    @MockitoSpyBean
    private AuditEventPublisher auditPublisher;

    @MockitoSpyBean
    private ProjectReservationInventory projectReservationInventory;

    @Autowired
    private org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    @Value("${WAREHOUSE_DEV_SIGNING_KEY:}")
    private String devSigningKey;

    @Value("${JWT_AUDIENCE:soledify-warehouse}")
    private String audience;

    private final String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    private long categoryId;
    private long productId;
    private long moduleVariantId;
    private long cableVariantId;
    private long whA;
    private long binA;
    private long binRes;
    private long whB;
    private long binB;
    private long whRace;
    private long binRace;

    @BeforeAll
    void setUpFixtures() {
        String url = db.sql("SELECT DATABASE()").query(String.class).single();
        Assumptions.assumeTrue(
                "soledify_auth_test".equalsIgnoreCase(url),
                "Refusing to run destructive integration test against non-isolated schema: " + url);

        var catKey = new GeneratedKeyHolder();
        db.sql("INSERT INTO categories (name) VALUES (:name)")
                .param("name", "M3-IT-CAT-" + tag).update(catKey, "id");
        categoryId = catKey.getKey().longValue();

        var prodKey = new GeneratedKeyHolder();
        db.sql("INSERT INTO products (category_id, name, description) VALUES (:cid, :name, 'M3 IT Fixture')")
                .param("cid", categoryId).param("name", "M3 IT Solar Kit " + tag).update(prodKey, "id");
        productId = prodKey.getKey().longValue();

        moduleVariantId = insertVariant(productId, "M3IT-PV-" + tag, "each");
        cableVariantId = insertVariant(productId, "M3IT-CAB-" + tag, "m");

        whA = insertWarehouse("M3A" + tag, "M3 IT Depot A " + tag);
        binA = insertBinHierarchy(whA, "A", "M3A-B1");
        binRes = insertBinHierarchy(whA, "R", "M3A-BR");
        whB = insertWarehouse("M3B" + tag, "M3 IT Depot B " + tag);
        binB = insertBinHierarchy(whB, "B", "M3B-B1");
        whRace = insertWarehouse("M3R" + tag, "M3 IT Race Depot " + tag);
        binRace = insertBinHierarchy(whRace, "C", "M3R-B1");
    }

    @AfterAll
    void cleanUpFixtures() {
        if (categoryId == 0) {
            return;
        }
        List<Long> whIds = List.of(whA, whB, whRace);
        List<Long> varIds = List.of(moduleVariantId, cableVariantId);
        if (whA > 0) {
            db.sql("""
                    DELETE sri FROM stock_transfer_receipt_items sri
                    JOIN stock_transfer_receipts r ON r.id = sri.receipt_id
                    JOIN stock_transfers t ON t.id = r.transfer_id
                    WHERE t.source_id IN (:wids) OR t.destination_id IN (:wids)
                    """).param("wids", whIds).update();
            db.sql("""
                    DELETE r FROM stock_transfer_receipts r
                    JOIN stock_transfers t ON t.id = r.transfer_id
                    WHERE t.source_id IN (:wids) OR t.destination_id IN (:wids)
                    """).param("wids", whIds).update();
            db.sql("""
                    DELETE e FROM stock_transfer_events e
                    JOIN stock_transfers t ON t.id = e.transfer_id
                    WHERE t.source_id IN (:wids) OR t.destination_id IN (:wids)
                    """).param("wids", whIds).update();
            db.sql("""
                    DELETE i FROM stock_transfer_items i
                    JOIN stock_transfers t ON t.id = i.transfer_id
                    WHERE t.source_id IN (:wids) OR t.destination_id IN (:wids)
                    """).param("wids", whIds).update();
            db.sql("DELETE FROM stock_transfers WHERE source_id IN (:wids) OR destination_id IN (:wids)")
                    .param("wids", whIds).update();

            db.sql("""
                    DELETE di FROM material_dispatch_items di
                    JOIN material_dispatches d ON d.id = di.dispatch_id
                    WHERE d.warehouse_id IN (:wids)
                    """).param("wids", whIds).update();
            db.sql("DELETE FROM material_dispatches WHERE warehouse_id IN (:wids)").param("wids", whIds).update();
            db.sql("DELETE FROM project_material_requests WHERE actor LIKE :actorPattern")
                    .param("actorPattern", "usr-m3it-%").update();
            db.sql("DELETE FROM project_reservation_requests WHERE actor LIKE :actorPattern")
                    .param("actorPattern", "usr-m3it-%").update();
            db.sql("""
                    DELETE ma FROM material_allocations ma
                    JOIN stock_reservations r ON r.id = ma.reservation_id
                    WHERE r.warehouse_id IN (:wids)
                    """).param("wids", whIds).update();
            db.sql("""
                    DELETE re FROM project_reservation_events re
                    JOIN stock_reservations r ON r.id = re.reservation_id
                    WHERE r.warehouse_id IN (:wids)
                    """).param("wids", whIds).update();
            db.sql("DELETE FROM stock_reservations WHERE warehouse_id IN (:wids)").param("wids", whIds).update();
            db.sql("DELETE FROM project_bom_revisions WHERE project_id IN (SELECT id FROM projects WHERE code LIKE :code)")
                    .param("code", "M3IT-%" + tag).update();
            if (moduleVariantId > 0) {
                db.sql("DELETE FROM project_bom WHERE variant_id IN (:vids)").param("vids", varIds).update();
            }
            db.sql("DELETE FROM project_activity WHERE project_id IN (SELECT id FROM projects WHERE code LIKE :code)")
                    .param("code", "M3IT-%" + tag).update();
            db.sql("DELETE FROM projects WHERE code LIKE :code").param("code", "M3IT-%" + tag).update();

            db.sql("""
                    DELETE m FROM warehouse_stock_movements m
                    JOIN warehouse_inventory_positions p ON p.id = m.position_id
                    WHERE p.warehouse_id IN (:wids)
                    """).param("wids", whIds).update();
            db.sql("DELETE FROM warehouse_inventory_positions WHERE warehouse_id IN (:wids)").param("wids", whIds).update();
            db.sql("DELETE FROM warehouse_locations WHERE warehouse_id IN (:wids) AND kind = 'BIN'").param("wids", whIds).update();
            db.sql("DELETE FROM warehouse_locations WHERE warehouse_id IN (:wids) AND kind = 'RACK'").param("wids", whIds).update();
            db.sql("DELETE FROM warehouse_locations WHERE warehouse_id IN (:wids) AND kind = 'ZONE'").param("wids", whIds).update();
            db.sql("DELETE FROM warehouses WHERE id IN (:wids)").param("wids", whIds).update();
        }
        if (moduleVariantId > 0) {
            db.sql("DELETE FROM product_variants WHERE id IN (:vids)").param("vids", varIds).update();
        }
        if (productId > 0) {
            db.sql("DELETE FROM products WHERE id = :pid").param("pid", productId).update();
        }
        db.sql("DELETE FROM categories WHERE id = :cid").param("cid", categoryId).update();
    }

    @Test
    void transferLifecycleDamagedReceiptAuditAndInactiveCompensationWorkEndToEnd() throws Exception {
        String mgrActor = "usr-m3it-mgr-" + tag;
        String chkActor = "usr-m3it-chk-" + tag;
        String mgrToken = mintToken(mgrActor, List.of(
                "warehouse.read", "warehouse.manage", "warehouse.all",
                "transfer.create", "transfer.approve", "transfer.dispatch", "transfer.receive"));
        String chkToken = mintToken(chkActor, List.of(
                "warehouse.read", "warehouse.manage", "warehouse.all",
                "transfer.approve", "transfer.dispatch", "transfer.receive"));

        var seeded = stockService.receiveStock(new InventoryModels.ReceiptCommand(
                whA, binA, moduleVariantId,
                new BigDecimal("10"), BigDecimal.ZERO, InventoryModels.MovementType.RECEIPT,
                new BigDecimal("120.00"), new BigDecimal("2"), "INIT-TR-" + tag, mgrActor));
        long srcPosId = seeded.position().id();

        // 1. Draft -> Submit -> Approve (by distinct checker) -> Dispatch transfer (qty = 6)
        long transferId = createAndAdvanceTransfer(mgrToken, chkToken, whA, whB, binB, srcPosId, "6");

        // Verify source and destination positions mid-transit
        BigDecimal srcPhys = db.sql("SELECT physical FROM warehouse_inventory_positions WHERE id = :id")
                .param("id", srcPosId).query(BigDecimal.class).single();
        BigDecimal dstIncoming = db.sql("""
                SELECT incoming FROM warehouse_inventory_positions
                WHERE warehouse_id = :wh AND location_id = :bin AND variant_id = :vid
                """).param("wh", whB).param("bin", binB).param("vid", moduleVariantId).query(BigDecimal.class).single();
        assertEquals(0, new BigDecimal("4").compareTo(srcPhys));
        assertEquals(0, new BigDecimal("6").compareTo(dstIncoming));

        // Put transfer in-transit
        mockMvc.perform(post("/api/transfers/" + transferId + "/in-transit")
                        .header("Authorization", "Bearer " + mgrToken))
                .andExpect(status().isOk());

        long itemId = db.sql("SELECT id FROM stock_transfer_items WHERE transfer_id = :id")
                .param("id", transferId).query(Long.class).single();

        // 2. Compensating in-transit receipt must STILL succeed even after destination warehouse becomes inactive
        db.sql("UPDATE warehouses SET active = FALSE WHERE id = :id").param("id", whB).update();
        try {
            String idemKey = UUID.randomUUID().toString();
            String receiveJson = json.writeValueAsString(java.util.Map.of(
                    "items", List.of(java.util.Map.of("itemId", itemId, "received", 4, "damaged", 1, "missing", 1))));
            mockMvc.perform(post("/api/transfers/" + transferId + "/receive")
                            .header("Authorization", "Bearer " + mgrToken)
                            .header("Idempotency-Key", idemKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(receiveJson))
                    .andExpect(status().isOk());

            // Replay with same key returns same state cleanly; mutated payload returns 409
            mockMvc.perform(post("/api/transfers/" + transferId + "/receive")
                            .header("Authorization", "Bearer " + mgrToken)
                            .header("Idempotency-Key", idemKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(receiveJson))
                    .andExpect(status().isOk());
            String mismatchJson = json.writeValueAsString(java.util.Map.of(
                    "items", List.of(java.util.Map.of("itemId", itemId, "received", 6, "damaged", 0, "missing", 0))));
            mockMvc.perform(post("/api/transfers/" + transferId + "/receive")
                            .header("Authorization", "Bearer " + mgrToken)
                            .header("Idempotency-Key", idemKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(mismatchJson))
                    .andExpect(status().isConflict());
        } finally {
            db.sql("UPDATE warehouses SET active = TRUE WHERE id = :id").param("id", whB).update();
        }

        // Verify destination balances and movement ledger rows + actor attribution
        var dstRow = db.sql("""
                SELECT id, physical, unavailable, incoming FROM warehouse_inventory_positions
                WHERE warehouse_id = :wh AND location_id = :bin AND variant_id = :vid
                """).param("wh", whB).param("bin", binB).param("vid", moduleVariantId)
                .query((r, i) -> new Object[] { r.getLong("id"), r.getBigDecimal("physical"),
                        r.getBigDecimal("unavailable"), r.getBigDecimal("incoming") })
                .single();
        long dstPosId = ((Number) dstRow[0]).longValue();
        assertEquals(0, new BigDecimal("5").compareTo((BigDecimal) dstRow[1]));
        assertEquals(0, new BigDecimal("1").compareTo((BigDecimal) dstRow[2]));
        assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) dstRow[3]));

        long trInCount = db.sql("""
                SELECT COUNT(*) FROM warehouse_stock_movements
                WHERE position_id = :pos AND movement_type = 'TRANSFER_IN' AND quantity_delta = 4 AND actor = :actor
                """).param("pos", dstPosId).param("actor", mgrActor).query(Long.class).single();
        long trDamCount = db.sql("""
                SELECT COUNT(*) FROM warehouse_stock_movements
                WHERE position_id = :pos AND movement_type = 'TRANSFER_DAMAGED' AND quantity_delta = 1 AND actor = :actor
                """).param("pos", dstPosId).param("actor", mgrActor).query(Long.class).single();
        assertEquals(1L, trInCount);
        assertEquals(1L, trDamCount);

        // 3. Approved transfer cancel releases hold even if source warehouse becomes inactive
        String draftBody = json.writeValueAsString(java.util.Map.of(
                "sourceId", whA, "destinationId", whB, "destinationBinId", binB, "reason", "Cancel test",
                "items", List.of(java.util.Map.of("positionId", srcPosId, "quantity", 2))));
        MvcResultHolder createHolder = new MvcResultHolder();
        mockMvc.perform(post("/api/transfers")
                        .header("Authorization", "Bearer " + mgrToken)
                        .contentType(MediaType.APPLICATION_JSON).content(draftBody))
                .andExpect(status().isCreated())
                .andDo(res -> createHolder.body = res.getResponse().getContentAsString());
        long tr2Id = json.readTree(createHolder.body).get("transfer").get("id").asLong();
        mockMvc.perform(post("/api/transfers/" + tr2Id + "/submit").header("Authorization", "Bearer " + mgrToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/transfers/" + tr2Id + "/approve").header("Authorization", "Bearer " + chkToken))
                .andExpect(status().isOk());

        db.sql("UPDATE warehouses SET active = FALSE WHERE id = :id").param("id", whA).update();
        try {
            // New approve/reserve attempt on inactive warehouse rejects 409, while cancelling approved transfer succeeds
            assertThrows(ResponseStatusException.class, () ->
                    stockService.reserveForTransfer(new InventoryModels.TransferReserveCommand(srcPosId, BigDecimal.ONE, mgrActor)));
            mockMvc.perform(post("/api/transfers/" + tr2Id + "/cancel").header("Authorization", "Bearer " + mgrToken))
                    .andExpect(status().isOk());
        } finally {
            db.sql("UPDATE warehouses SET active = TRUE WHERE id = :id").param("id", whA).update();
        }
        BigDecimal afterCancelRes = db.sql("SELECT reserved FROM warehouse_inventory_positions WHERE id = :id")
                .param("id", srcPosId).query(BigDecimal.class).single();
        assertEquals(0, BigDecimal.ZERO.compareTo(afterCancelRes));

        // Verify AuditEventPublisher attribution
        var auditCaptor = ArgumentCaptor.forClass(SecurityAuditEvent.class);
        verify(auditPublisher, atLeastOnce()).publish(auditCaptor.capture());
        assertTrue(auditCaptor.getAllValues().stream().anyMatch(
                e -> "STOCK_TRANSFER_RECEIVED".equals(e.action()) && mgrActor.equals(e.actorSubject())));
    }

    @Test
    void transferMakerCheckerEnforcesCreatorRestrictionAndSerializesConcurrentApprovalsOnMySql() throws Exception {
        String makerActor = "usr-m3it-mc-maker-" + tag;
        String checkerActor = "usr-m3it-mc-chk-" + tag;
        String makerPrivilegedToken = mintTokenWithRoles(makerActor, List.of("SUPER_ADMIN"), List.of(
                "SUPER_ADMIN", "warehouse.read", "warehouse.manage", "warehouse.all",
                "transfer.create", "transfer.approve", "transfer.dispatch", "transfer.receive"));
        String checkerToken = mintTokenWithWarehouseIds(checkerActor, List.of(
                "warehouse.read", "transfer.approve"), List.of(whA, whB));
        String noApproveToken = mintTokenWithWarehouseIds("usr-m3it-noapr-" + tag, List.of(
                "warehouse.read", "transfer.create"), List.of(whA, whB));

        var seeded = stockService.receiveStock(new InventoryModels.ReceiptCommand(
                whA, binA, cableVariantId,
                new BigDecimal("8"), BigDecimal.ZERO, InventoryModels.MovementType.RECEIPT,
                BigDecimal.ZERO, BigDecimal.ZERO, "INIT-MC-" + tag, makerActor));
        long srcPosId = seeded.position().id();

        String draftBody = json.writeValueAsString(java.util.Map.of(
                "sourceId", whA, "destinationId", whB, "destinationBinId", binB, "reason", "Maker-checker IT",
                "items", List.of(java.util.Map.of("positionId", srcPosId, "quantity", 2))));

        // Transfer 1: Creator (even with SUPER_ADMIN + warehouse.all + transfer.approve) blocked 403 on APPROVE and REJECT
        var h1 = new MvcResultHolder();
        mockMvc.perform(post("/api/transfers")
                        .header("Authorization", "Bearer " + makerPrivilegedToken)
                        .contentType(MediaType.APPLICATION_JSON).content(draftBody))
                .andExpect(status().isCreated())
                .andDo(res -> h1.body = res.getResponse().getContentAsString());
        long trApproveId = json.readTree(h1.body).get("transfer").get("id").asLong();
        mockMvc.perform(post("/api/transfers/" + trApproveId + "/submit")
                        .header("Authorization", "Bearer " + makerPrivilegedToken))
                .andExpect(status().isOk());

        // Creator detail hides APPROVE/REJECT and retains CANCEL
        var creatorDetailHolder = new MvcResultHolder();
        mockMvc.perform(get("/api/transfers/" + trApproveId)
                        .header("Authorization", "Bearer " + makerPrivilegedToken))
                .andExpect(status().isOk())
                .andDo(res -> creatorDetailHolder.body = res.getResponse().getContentAsString());
        var creatorActionNodes = json.readTree(creatorDetailHolder.body).get("actions");
        List<String> creatorActionNames = new java.util.ArrayList<>();
        creatorActionNodes.forEach(n -> creatorActionNames.add(n.asText()));
        assertFalse(creatorActionNames.contains("APPROVE"));
        assertFalse(creatorActionNames.contains("REJECT"));
        assertTrue(creatorActionNames.contains("CANCEL"));

        // Checker detail exposes APPROVE and REJECT
        var checkerDetailHolder = new MvcResultHolder();
        mockMvc.perform(get("/api/transfers/" + trApproveId)
                        .header("Authorization", "Bearer " + checkerToken))
                .andExpect(status().isOk())
                .andDo(res -> checkerDetailHolder.body = res.getResponse().getContentAsString());
        List<String> checkerActionNames = new java.util.ArrayList<>();
        json.readTree(checkerDetailHolder.body).get("actions").forEach(n -> checkerActionNames.add(n.asText()));
        assertTrue(checkerActionNames.contains("APPROVE"));
        assertTrue(checkerActionNames.contains("REJECT"));

        // Self-approve & self-reject return 403 ProblemDetail even for SUPER_ADMIN creator
        var selfApprove = mockMvc.perform(post("/api/transfers/" + trApproveId + "/approve")
                        .header("Authorization", "Bearer " + makerPrivilegedToken))
                .andExpect(status().isForbidden())
                .andReturn();
        assertEquals(403, json.readTree(selfApprove.getResponse().getContentAsString()).get("status").asInt());

        mockMvc.perform(post("/api/transfers/" + trApproveId + "/reject")
                        .header("Authorization", "Bearer " + makerPrivilegedToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"detail\":\"Self reject attempt\"}"))
                .andExpect(status().isForbidden());

        // Distinct actor lacking transfer.approve also blocked 403
        mockMvc.perform(post("/api/transfers/" + trApproveId + "/approve")
                        .header("Authorization", "Bearer " + noApproveToken))
                .andExpect(status().isForbidden());

        // Concurrent self-approve vs distinct checker approve under FOR UPDATE lock
        var gate = new CountDownLatch(1);
        var selfOutcome = new CopyOnWriteArrayList<Integer>();
        var checkerOutcome = new CopyOnWriteArrayList<Integer>();
        var pool = Executors.newFixedThreadPool(2);
        try {
            pool.submit(() -> {
                gate.await(5, TimeUnit.SECONDS);
                selfOutcome.add(mockMvc.perform(post("/api/transfers/" + trApproveId + "/approve")
                                .header("Authorization", "Bearer " + makerPrivilegedToken))
                        .andReturn().getResponse().getStatus());
                return null;
            });
            pool.submit(() -> {
                gate.await(5, TimeUnit.SECONDS);
                checkerOutcome.add(mockMvc.perform(post("/api/transfers/" + trApproveId + "/approve")
                                .header("Authorization", "Bearer " + checkerToken))
                        .andReturn().getResponse().getStatus());
                return null;
            });
            gate.countDown();
            pool.shutdown();
            assertTrue(pool.awaitTermination(20, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        assertEquals(List.of(200), checkerOutcome);
        assertTrue(selfOutcome.get(0) == 403 || selfOutcome.get(0) == 409, selfOutcome.toString());

        // Creator retains ability to cancel approved transfer and release reservation
        mockMvc.perform(post("/api/transfers/" + trApproveId + "/cancel")
                        .header("Authorization", "Bearer " + makerPrivilegedToken))
                .andExpect(status().isOk());

        // Transfer 2: Distinct checker rejects cleanly
        var h2 = new MvcResultHolder();
        mockMvc.perform(post("/api/transfers")
                        .header("Authorization", "Bearer " + makerPrivilegedToken)
                        .contentType(MediaType.APPLICATION_JSON).content(draftBody))
                .andExpect(status().isCreated())
                .andDo(res -> h2.body = res.getResponse().getContentAsString());
        long trRejectId = json.readTree(h2.body).get("transfer").get("id").asLong();
        mockMvc.perform(post("/api/transfers/" + trRejectId + "/submit")
                        .header("Authorization", "Bearer " + makerPrivilegedToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/transfers/" + trRejectId + "/reject")
                        .header("Authorization", "Bearer " + checkerToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"detail\":\"Insufficient justification\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void warehouseAndProjectCreationSeparateFromGlobalScopeAndAssignCreatorScopeInMySql() throws Exception {
        String creatorActor = "usr-m3it-cr-" + tag;
        String creatorUsername = "M3IT_CR_" + tag;
        String creatorPassword = "CreatorPass!9" + tag;
        String otherActor = "usr-m3it-other-" + tag;

        var userKey = new GeneratedKeyHolder();
        db.sql("""
                INSERT INTO users (subject, username, email, display_name, password_hash, active, must_change_password)
                VALUES (:sub, :un, :em, 'Scoped Creator', :pw, TRUE, FALSE)
                """)
                .param("sub", creatorActor)
                .param("un", creatorUsername)
                .param("em", creatorUsername.toLowerCase() + "@example.org")
                .param("pw", passwordEncoder.encode(creatorPassword))
                .update(userKey, "id");
        long creatorUserId = userKey.getKey().longValue();

        Long createdWhId = null;
        Long createdProjectId = null;
        try {
            // warehouse.all without warehouse.create -> 403
            String globalNoCreateWh = mintToken(creatorActor, List.of("warehouse.read", "warehouse.manage", "warehouse.all"));
            String whBody = json.writeValueAsString(java.util.Map.of(
                    "code", "CR" + tag, "name", "Creator Scoped Depot " + tag,
                    "address", "Plot 1", "city", "Pune", "region", "MH", "postalCode", "411001", "country", "India"));
            mockMvc.perform(post("/api/warehouses")
                            .header("Authorization", "Bearer " + globalNoCreateWh)
                            .contentType(MediaType.APPLICATION_JSON).content(whBody))
                    .andExpect(status().isForbidden());

            // warehouse.create without warehouse.all -> 201 and inserts user_warehouse_scopes
            String scopedWhCreator = mintToken(creatorActor, List.of("warehouse.read", "warehouse.manage", "warehouse.create"));
            var whHolder = new MvcResultHolder();
            mockMvc.perform(post("/api/warehouses")
                            .header("Authorization", "Bearer " + scopedWhCreator)
                            .contentType(MediaType.APPLICATION_JSON).content(whBody))
                    .andExpect(status().isCreated())
                    .andDo(res -> whHolder.body = res.getResponse().getContentAsString());
            createdWhId = json.readTree(whHolder.body).get("id").asLong();

            long scopeRows = db.sql("""
                    SELECT COUNT(*) FROM user_warehouse_scopes
                    WHERE user_id = :uid AND warehouse_id = :wid AND assigned_by = :actor
                    """).param("uid", creatorUserId).param("wid", createdWhId).param("actor", creatorActor).query(Long.class).single();
            assertEquals(1L, scopeRows);

            // Other user without scope or warehouse.all cannot see newly created warehouse
            String otherWhUser = mintTokenWithWarehouseIds(otherActor, List.of("warehouse.read"), List.of(whA));
            mockMvc.perform(get("/api/warehouses/" + createdWhId)
                            .header("Authorization", "Bearer " + otherWhUser))
                    .andExpect(status().isNotFound());

            // Local login + /api/auth/refresh emits warehouse_ids claim containing createdWhId
            var loginRes = mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(java.util.Map.of(
                                    "identifier", creatorUsername, "password", creatorPassword))))
                    .andExpect(status().isOk())
                    .andReturn();
            var refreshCookie = loginRes.getResponse().getCookie("soledify_refresh");
            assertNotNull(refreshCookie);

            var refreshRes = mockMvc.perform(post("/api/auth/refresh")
                            .header("Origin", "http://127.0.0.1:5173")
                            .cookie(refreshCookie))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode refreshJson = json.readTree(refreshRes.getResponse().getContentAsString());
            String refreshedJwt = refreshJson.get("accessToken").asText();
            var claims = SignedJWT.parse(refreshedJwt).getJWTClaimsSet();
            @SuppressWarnings("unchecked")
            List<Long> claimWhIds = ((List<Object>) claims.getClaim("warehouse_ids")).stream()
                    .map(v -> ((Number) v).longValue()).toList();
            assertTrue(claimWhIds.contains(createdWhId), "Refreshed JWT warehouse_ids missing " + createdWhId);

            // Creator access via refreshed scope without warehouse.all succeeds
            String scopedFromRefreshedClaim = mintTokenWithWarehouseIds(creatorActor, List.of("warehouse.read"), claimWhIds);
            mockMvc.perform(get("/api/warehouses/" + createdWhId)
                            .header("Authorization", "Bearer " + scopedFromRefreshedClaim))
                    .andExpect(status().isOk());

            // project.all without project.create -> 403; project.create without project.all defaults manager_subject
            String globalNoCreatePrj = mintToken(creatorActor, List.of("project.read", "project.manage", "project.all"));
            LocalDate today = LocalDate.now();
            String prjNoManagerBody = json.writeValueAsString(java.util.Map.of(
                    "code", "M3IT-CR-" + tag, "name", "Creator Project " + tag, "site", "Pune",
                    "capacity", 25, "capacityUnit", "KW",
                    "startDate", today.toString(), "deadline", today.plusDays(7).toString(), "status", "PLANNING"));
            mockMvc.perform(post("/api/projects")
                            .header("Authorization", "Bearer " + globalNoCreatePrj)
                            .contentType(MediaType.APPLICATION_JSON).content(prjNoManagerBody))
                    .andExpect(status().isForbidden());

            String scopedPrjCreator = mintToken(creatorActor, List.of("project.read", "project.manage", "project.create"));
            var prjHolder = new MvcResultHolder();
            mockMvc.perform(post("/api/projects")
                            .header("Authorization", "Bearer " + scopedPrjCreator)
                            .contentType(MediaType.APPLICATION_JSON).content(prjNoManagerBody))
                    .andExpect(status().isCreated())
                    .andDo(res -> prjHolder.body = res.getResponse().getContentAsString());
            JsonNode prjNode = json.readTree(prjHolder.body);
            createdProjectId = prjNode.get("id").asLong();
            assertEquals(creatorActor, prjNode.get("managerSubject").asText());
            assertEquals("Scoped Creator", prjNode.get("managerName").asText());

            // Creator can view own created project without project.all; other user sees 404
            mockMvc.perform(get("/api/projects/" + createdProjectId)
                            .header("Authorization", "Bearer " + scopedPrjCreator))
                    .andExpect(status().isOk());
            String otherPrjUser = mintToken(otherActor, List.of("project.read"));
            mockMvc.perform(get("/api/projects/" + createdProjectId)
                            .header("Authorization", "Bearer " + otherPrjUser))
                    .andExpect(status().isNotFound());
        } finally {
            if (createdProjectId != null) {
                db.sql("DELETE FROM project_activity WHERE project_id = :pid").param("pid", createdProjectId).update();
                db.sql("DELETE FROM projects WHERE id = :pid").param("pid", createdProjectId).update();
            }
            db.sql("UPDATE refresh_tokens SET replaced_by_id = NULL WHERE user_id = :uid").param("uid", creatorUserId).update();
            db.sql("DELETE FROM refresh_tokens WHERE user_id = :uid").param("uid", creatorUserId).update();
            db.sql("DELETE FROM user_warehouse_scopes WHERE user_id = :uid").param("uid", creatorUserId).update();
            db.sql("DELETE FROM users WHERE id = :uid").param("uid", creatorUserId).update();
            if (createdWhId != null) {
                db.sql("DELETE FROM warehouse_activity WHERE warehouse_id = :wid").param("wid", createdWhId).update();
                db.sql("DELETE FROM warehouses WHERE id = :wid").param("wid", createdWhId).update();
            }
        }
    }

    @Test
    void reservationLifecycleExpirySystemActorAndDispatchTriggerRollbackWorkEndToEnd() throws Exception {
        String actor = "usr-m3it-res-" + tag;
        String token = mintToken(actor, List.of(
                "warehouse.read", "warehouse.manage", "warehouse.all",
                "project.read", "project.manage", "project.create", "project.all", "bom.manage",
                "reservation.create", "reservation.release", "dispatch.manage"));

        var pvSeed = stockService.receiveStock(new InventoryModels.ReceiptCommand(
                whA, binRes, moduleVariantId,
                new BigDecimal("10"), BigDecimal.ZERO, InventoryModels.MovementType.RECEIPT,
                BigDecimal.ZERO, BigDecimal.ZERO, "INIT-RES-" + tag, actor));
        var cabSeed = stockService.receiveStock(new InventoryModels.ReceiptCommand(
                whA, binRes, cableVariantId,
                new BigDecimal("25.500"), BigDecimal.ZERO, InventoryModels.MovementType.RECEIPT,
                BigDecimal.ZERO, BigDecimal.ZERO, "INIT-CAB-" + tag, actor));
        long pvPosId = pvSeed.position().id();
        long cabPosId = cabSeed.position().id();

        // Create project + 2 BOM lines
        long projectId = createProject(token, "M3IT-PRJ-" + tag);
        long bomPvId = addBomLine(token, projectId, moduleVariantId, whA, "6");
        long bomCabId = addBomLine(token, projectId, cableVariantId, whA, "8.500");

        // Reserve, change quantity (increase then decrease), and verify inactive warehouse release + expiry
        long resPvId = createReservation(token, projectId, bomPvId, pvPosId, "4");
        JsonNode resPvNode = getReservation(token, projectId, resPvId);
        mockMvc.perform(put("/api/projects/" + projectId + "/reservations/" + resPvId)
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":2,\"version\":" + resPvNode.get("version").asLong() + "}"))
                .andExpect(status().isOk());

        long resCabId = createReservation(token, projectId, bomCabId, cabPosId, "4.500");

        // Make resCabId due for expiry, deactivate whA -> positive reservation rejected 409, expiry sweep ("system") succeeds!
        db.sql("UPDATE stock_reservations SET expires_at = UTC_TIMESTAMP(6) - INTERVAL 10 SECOND WHERE id = :id")
                .param("id", resCabId).update();
        db.sql("UPDATE warehouses SET active = FALSE WHERE id = :id").param("id", whA).update();
        try {
            mockMvc.perform(post("/api/projects/" + projectId + "/reservations")
                            .header("Authorization", "Bearer " + token)
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"bomItemId\":" + bomCabId + ",\"positionId\":" + cabPosId + ",\"quantity\":1}"))
                    .andExpect(status().isConflict());

            reservationExpiry.sweep();
            assertEquals("EXPIRED", db.sql("SELECT status FROM stock_reservations WHERE id = :id")
                    .param("id", resCabId).query(String.class).single());
        } finally {
            db.sql("UPDATE warehouses SET active = TRUE WHERE id = :id").param("id", whA).update();
        }

        var auditCaptor = ArgumentCaptor.forClass(SecurityAuditEvent.class);
        verify(auditPublisher, atLeastOnce()).publish(auditCaptor.capture());
        assertTrue(auditCaptor.getAllValues().stream().anyMatch(
                e -> "STOCK_RESERVATION_RELEASED".equals(e.action()) && "system".equals(e.actorSubject())));

        // Now allocate both lines, trigger mid-dispatch MySQL BEFORE INSERT fault on line #2, verify rollback, drop trigger, retry same Idempotency-Key
        long freshCabResId = createReservation(token, projectId, bomCabId, cabPosId, "4.500");
        long allocPvId = allocate(token, projectId, resPvId, getReservation(token, projectId, resPvId).get("version").asLong(), "2");
        long allocCabId = allocate(token, projectId, freshCabResId, getReservation(token, projectId, freshCabResId).get("version").asLong(), "3.500");

        BigDecimal pvPhysBefore = db.sql("SELECT physical FROM warehouse_inventory_positions WHERE id = :id")
                .param("id", pvPosId).query(BigDecimal.class).single();
        long movesBefore = db.sql("SELECT COUNT(*) FROM warehouse_stock_movements WHERE movement_type = 'PROJECT_DISPATCH'")
                .query(Long.class).single();

        String ref = "IT-FAULT-" + tag;
        String dispatchKey = UUID.randomUUID().toString();
        String dispatchJson = json.writeValueAsString(java.util.Map.of(
                "reference", ref,
                "items", List.of(
                        java.util.Map.of("allocationId", allocPvId, "quantity", 2),
                        java.util.Map.of("allocationId", allocCabId, "quantity", 2.5))));
        // Inject failure on 2nd line (cabPosId) AFTER line #1 (pvPosId) already mutated stock -> entire M3+M1 tx rolls back
        doThrow(new DataRetrievalFailureException("Simulated failure on 2nd dispatch line"))
                .doCallRealMethod()
                .when(projectReservationInventory)
                .dispatch(eq(cabPosId), any(), any(), any());
        try {
            assertThrows(Throwable.class, () -> mockMvc.perform(post("/api/projects/" + projectId + "/dispatches")
                    .header("Authorization", "Bearer " + token)
                    .header("Idempotency-Key", dispatchKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(dispatchJson)));
            // Rolled back: zero dispatches, line #1 stock balance & movement untouched
            assertEquals(0L, db.sql("SELECT COUNT(*) FROM material_dispatches WHERE project_id = :pid")
                    .param("pid", projectId).query(Long.class).single());
            assertEquals(0, pvPhysBefore.compareTo(db.sql("SELECT physical FROM warehouse_inventory_positions WHERE id = :id")
                    .param("id", pvPosId).query(BigDecimal.class).single()));
            assertEquals(movesBefore, db.sql("SELECT COUNT(*) FROM warehouse_stock_movements WHERE movement_type = 'PROJECT_DISPATCH'")
                    .query(Long.class).single());
        } finally {
            doCallRealMethod().when(projectReservationInventory).dispatch(eq(cabPosId), any(), any(), any());
        }

        // Retry with SAME Idempotency-Key succeeds and records 2 PROJECT_DISPATCH movements with authenticated actor
        mockMvc.perform(post("/api/projects/" + projectId + "/dispatches")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", dispatchKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(dispatchJson))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/projects/" + projectId + "/dispatches")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", dispatchKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(dispatchJson))
                .andExpect(status().isCreated());

        assertEquals(1L, db.sql("SELECT COUNT(*) FROM material_dispatches WHERE project_id = :pid")
                .param("pid", projectId).query(Long.class).single());
        assertEquals(movesBefore + 2L, db.sql("SELECT COUNT(*) FROM warehouse_stock_movements WHERE movement_type = 'PROJECT_DISPATCH'")
                .query(Long.class).single());
        assertEquals(1L, db.sql("""
                SELECT COUNT(*) FROM warehouse_stock_movements
                WHERE position_id = :pos AND movement_type = 'PROJECT_DISPATCH' AND actor = :actor AND quantity_delta = -2.000
                """).param("pos", pvPosId).param("actor", actor).query(Long.class).single());
    }

    @Test
    void concurrentReservationsAndTransfersMaintainLockOrderWithoutDeadlocksOrOverspend() throws Exception {
        String raceActor = "usr-m3it-race-" + tag;
        var seeded = stockService.receiveStock(new InventoryModels.ReceiptCommand(
                whRace, binRace, moduleVariantId,
                new BigDecimal("10"), BigDecimal.ZERO, InventoryModels.MovementType.RECEIPT,
                BigDecimal.ZERO, BigDecimal.ZERO, "INIT-RACE-" + tag, raceActor));
        long posId = seeded.position().id();

        int threads = 4;
        var gate = new CountDownLatch(1);
        var outcomes = new CopyOnWriteArrayList<Integer>();
        var pool = Executors.newFixedThreadPool(threads);
        try {
            for (int i = 0; i < threads; i++) {
                final int idx = i;
                pool.submit(() -> {
                    gate.await(5, TimeUnit.SECONDS);
                    try {
                        if (idx % 2 == 0) {
                            stockService.reserveStock(new InventoryModels.ReserveCommand(
                                    posId, new BigDecimal("4"), raceActor + "-" + idx));
                        } else {
                            stockService.reserveForTransfer(new InventoryModels.TransferReserveCommand(
                                    posId, new BigDecimal("4"), raceActor + "-" + idx));
                        }
                        outcomes.add(200);
                    } catch (ResponseStatusException ex) {
                        outcomes.add(ex.getStatusCode().value());
                    }
                    return null;
                });
            }
            gate.countDown();
            pool.shutdown();
            assertTrue(pool.awaitTermination(20, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }

        // Only 2 of 4 threads (2 * 4 = 8 <= 10) can reserve; remaining 2 receive 409 CONFLICT, zero deadlocks
        assertEquals(2L, outcomes.stream().filter(s -> s == 200).count(), outcomes.toString());
        assertEquals(2L, outcomes.stream().filter(s -> s == 409).count(), outcomes.toString());
    }

    private long createAndAdvanceTransfer(String makerToken, String checkerToken, long src, long dst, long dstBin, long posId, String qty) throws Exception {
        String body = json.writeValueAsString(java.util.Map.of(
                "sourceId", src, "destinationId", dst, "destinationBinId", dstBin, "reason", "Phase4 test",
                "items", List.of(java.util.Map.of("positionId", posId, "quantity", new BigDecimal(qty)))));
        var holder = new MvcResultHolder();
        mockMvc.perform(post("/api/transfers")
                        .header("Authorization", "Bearer " + makerToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andDo(res -> holder.body = res.getResponse().getContentAsString());
        long id = json.readTree(holder.body).get("transfer").get("id").asLong();
        mockMvc.perform(post("/api/transfers/" + id + "/submit").header("Authorization", "Bearer " + makerToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/transfers/" + id + "/approve").header("Authorization", "Bearer " + checkerToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/transfers/" + id + "/dispatch")
                        .header("Authorization", "Bearer " + makerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"detail\":\"DISP-" + tag + "\"}"))
                .andExpect(status().isOk());
        return id;
    }

    private long createProject(String token, String code) throws Exception {
        LocalDate today = LocalDate.now();
        String body = json.writeValueAsString(java.util.Map.of(
                "code", code, "name", "Phase4 Project " + tag, "site", "Pune Test Site",
                "managerSubject", "usr-mgr", "managerName", "Manager", "capacity", 50, "capacityUnit", "KW",
                "startDate", today.toString(), "deadline", today.plusDays(10).toString(), "status", "PLANNING"));
        var holder = new MvcResultHolder();
        mockMvc.perform(post("/api/projects").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andDo(res -> holder.body = res.getResponse().getContentAsString());
        return json.readTree(holder.body).get("id").asLong();
    }

    private long addBomLine(String token, long projectId, long variantId, long warehouseId, String req) throws Exception {
        String body = json.writeValueAsString(java.util.Map.of(
                "variantId", variantId, "required", new BigDecimal(req),
                "preferredWarehouseId", warehouseId, "requiredBy", LocalDate.now().plusDays(2).toString(), "critical", true));
        var holder = new MvcResultHolder();
        mockMvc.perform(post("/api/projects/" + projectId + "/bom").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andDo(res -> holder.body = res.getResponse().getContentAsString());
        return json.readTree(holder.body).get("id").asLong();
    }

    private long createReservation(String token, long projectId, long bomId, long posId, String qty) throws Exception {
        String body = json.writeValueAsString(java.util.Map.of(
                "bomItemId", bomId, "positionId", posId, "quantity", new BigDecimal(qty)));
        var holder = new MvcResultHolder();
        mockMvc.perform(post("/api/projects/" + projectId + "/reservations")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andDo(res -> holder.body = res.getResponse().getContentAsString());
        return json.readTree(holder.body).get("id").asLong();
    }

    private JsonNode getReservation(String token, long projectId, long resId) throws Exception {
        var holder = new MvcResultHolder();
        mockMvc.perform(get("/api/projects/" + projectId + "/reservations/" + resId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andDo(res -> holder.body = res.getResponse().getContentAsString());
        return json.readTree(holder.body);
    }

    private long allocate(String token, long projectId, long resId, long version, String qty) throws Exception {
        String body = json.writeValueAsString(java.util.Map.of(
                "reservationId", resId, "reservationVersion", version, "quantity", new BigDecimal(qty)));
        var holder = new MvcResultHolder();
        mockMvc.perform(post("/api/projects/" + projectId + "/allocations")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andDo(res -> holder.body = res.getResponse().getContentAsString());
        return json.readTree(holder.body).get("id").asLong();
    }

    private String mintToken(String subject, List<String> permissions) throws Exception {
        return mintTokenCustom(subject, List.of(), permissions, List.of());
    }

    private String mintTokenWithRoles(String subject, List<String> roles, List<String> permissions) throws Exception {
        return mintTokenCustom(subject, roles, permissions, List.of());
    }

    private String mintTokenWithWarehouseIds(String subject, List<String> permissions, List<Long> warehouseIds) throws Exception {
        return mintTokenCustom(subject, List.of(), permissions, warehouseIds);
    }

    private String mintTokenCustom(String subject, List<String> roles, List<String> permissions, List<Long> warehouseIds) throws Exception {
        Instant now = Instant.now();
        var builder = new JWTClaimsSet.Builder()
                .issuer("soledify-development")
                .subject(subject)
                .audience(audience)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(3600)))
                .claim("permissions", permissions);
        if (!roles.isEmpty()) {
            builder.claim("roles", roles);
        }
        if (!warehouseIds.isEmpty()) {
            builder.claim("warehouse_ids", warehouseIds);
        }
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), builder.build());
        jwt.sign(new MACSigner(devSigningKey.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }

    private long insertWarehouse(String code, String name) {
        var key = new GeneratedKeyHolder();
        db.sql("""
                INSERT INTO warehouses (code, name, address, city, region, postal_code, country)
                VALUES (:code, :name, 'Test Plot', 'Pune', 'MH', '411001', 'India')
                """).param("code", code).param("name", name).update(key, "id");
        return key.getKey().longValue();
    }

    private long insertBinHierarchy(long whId, String suffix, String binCode) {
        var zKey = new GeneratedKeyHolder();
        db.sql("INSERT INTO warehouse_locations (warehouse_id, code, name, kind) VALUES (:wh, :code, 'Zone', 'ZONE')")
                .param("wh", whId).param("code", "IT-Z-" + suffix).update(zKey, "id");
        var rKey = new GeneratedKeyHolder();
        db.sql("INSERT INTO warehouse_locations (warehouse_id, parent_id, code, name, kind) VALUES (:wh, :p, :code, 'Rack', 'RACK')")
                .param("wh", whId).param("p", zKey.getKey().longValue()).param("code", "IT-R-" + suffix).update(rKey, "id");
        var bKey = new GeneratedKeyHolder();
        db.sql("INSERT INTO warehouse_locations (warehouse_id, parent_id, code, name, kind) VALUES (:wh, :p, :code, 'Bin', 'BIN')")
                .param("wh", whId).param("p", rKey.getKey().longValue()).param("code", binCode).update(bKey, "id");
        return bKey.getKey().longValue();
    }

    private long insertVariant(long prodId, String sku, String unit) {
        var key = new GeneratedKeyHolder();
        db.sql("INSERT INTO product_variants (product_id, sku, inventory_unit) VALUES (:pid, :sku, :unit)")
                .param("pid", prodId).param("sku", sku).param("unit", unit).update(key, "id");
        return key.getKey().longValue();
    }

    private static final class MvcResultHolder {
        String body;
    }
}

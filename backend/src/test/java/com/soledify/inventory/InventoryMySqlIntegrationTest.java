package com.soledify.inventory;

import static com.soledify.inventory.InventoryModels.*;
import static org.junit.jupiter.api.Assertions.*;

import com.soledify.audit.AuditEventPublisher;
import java.math.BigDecimal;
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
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * Isolated MySQL 8.4 transactional and concurrency verification for {@link InventoryStockService}.
 * Runs only when SOLEDIFY_MYSQL_IT=true against isolated soledify_auth_test on port 3307.
 */
@SpringBootTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@EnabledIfEnvironmentVariable(named = "SOLEDIFY_MYSQL_IT", matches = "true")
class InventoryMySqlIntegrationTest {
    @Autowired
    private InventoryStockService stockService;

    @Autowired
    private InventoryRepository inventoryRepository;

    @Autowired
    private AuditEventPublisher auditPublisher;

    @Autowired
    private JdbcClient db;

    @Autowired
    private PlatformTransactionManager txManager;

    private String tag;
    private long warehouseId;
    private long destWarehouseId;
    private long binId;
    private long destBinId;
    private long categoryId;
    private long productId;
    private long eachVariantId;
    private long cableVariantId;

    @BeforeAll
    void setUpFixtures() {
        String dbName = db.sql("SELECT DATABASE()").query(String.class).single();
        Assumptions.assumeTrue("soledify_auth_test".equals(dbName),
                "Refusing to run MySQL integration test against non-isolated schema: " + dbName);

        tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        warehouseId = insertWarehouse("INVIT-A-" + tag, "IT Warehouse A " + tag);
        destWarehouseId = insertWarehouse("INVIT-B-" + tag, "IT Warehouse B " + tag);
        binId = insertBinHierarchy(warehouseId, "IT-BIN-A");
        destBinId = insertBinHierarchy(destWarehouseId, "IT-BIN-B");

        var catKey = new GeneratedKeyHolder();
        db.sql("INSERT INTO categories (name) VALUES (:name)")
                .param("name", "INVIT Category " + tag)
                .update(catKey, "id");
        categoryId = catKey.getKey().longValue();

        var prodKey = new GeneratedKeyHolder();
        db.sql("INSERT INTO products (category_id, name, description) VALUES (:cid, :name, 'IT Fixture')")
                .param("cid", categoryId)
                .param("name", "INVIT Material " + tag)
                .update(prodKey, "id");
        productId = prodKey.getKey().longValue();

        eachVariantId = insertVariant(productId, "INVIT-EACH-" + tag, "each");
        cableVariantId = insertVariant(productId, "INVIT-CABLE-" + tag, "m");
    }

    @AfterAll
    void cleanUpFixtures() {
        if (tag == null) {
            return;
        }
        List<Long> whIds = List.of(warehouseId, destWarehouseId);
        List<Long> varIds = List.of(eachVariantId, cableVariantId);
        db.sql("DELETE FROM warehouse_stock_movements WHERE position_id IN "
                        + "(SELECT id FROM warehouse_inventory_positions WHERE warehouse_id IN (:whs) OR variant_id IN (:vars))")
                .param("whs", whIds)
                .param("vars", varIds)
                .update();
        db.sql("DELETE FROM warehouse_inventory_positions WHERE warehouse_id IN (:whs) OR variant_id IN (:vars)")
                .param("whs", whIds)
                .param("vars", varIds)
                .update();
        db.sql("DELETE FROM warehouse_locations WHERE warehouse_id IN (:whs) AND kind = 'BIN'").param("whs", whIds).update();
        db.sql("DELETE FROM warehouse_locations WHERE warehouse_id IN (:whs) AND kind = 'RACK'").param("whs", whIds).update();
        db.sql("DELETE FROM warehouse_locations WHERE warehouse_id IN (:whs) AND kind = 'ZONE'").param("whs", whIds).update();
        db.sql("DELETE FROM warehouses WHERE id IN (:whs)").param("whs", whIds).update();
        db.sql("DELETE FROM product_variants WHERE id IN (:vars)").param("vars", varIds).update();
        db.sql("DELETE FROM products WHERE id = :pid").param("pid", productId).update();
        db.sql("DELETE FROM categories WHERE id = :cid").param("cid", categoryId).update();
    }

    @Test
    void receiptReserveIssueMovementAndDecimalPrecisionWorkEndToEnd() {
        var received = stockService.receiveStock(new ReceiptCommand(
                warehouseId, binId, eachVariantId,
                new BigDecimal("20"), new BigDecimal("3"),
                MovementType.RECEIPT, new BigDecimal("100.00"), new BigDecimal("5"),
                "IT-GRN-" + tag, "usr-it"));
        long posId = received.position().id();
        assertEquals(0, new BigDecimal("23.000").compareTo(received.position().physical()));
        assertEquals(0, new BigDecimal("3.000").compareTo(received.position().unavailable()));
        assertEquals(0, new BigDecimal("20.000").compareTo(received.position().available()));
        assertEquals(2, received.movements().size());

        // Reserve 6 units -> available drops to 14
        var reserved = stockService.reserveStock(new ReserveCommand(posId, new BigDecimal("6"), "usr-it"));
        assertEquals(0, new BigDecimal("14.000").compareTo(reserved.available()));

        // Issuing 15 must fail with 409 CONFLICT (reserved + unavailable protect available stock)
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> stockService.issueStock(new IssueCommand(
                        warehouseId, binId, eachVariantId, new BigDecimal("15"), MovementType.SALE, "IT-SO-FAIL", "usr-it")))
                .getStatusCode());

        // Issuing 4 as SALE succeeds -> physical 19, available 10, negative SALE movement recorded
        var issued = stockService.issueStock(new IssueCommand(
                warehouseId, binId, eachVariantId, new BigDecimal("4"), MovementType.SALE, "IT-SO-1", "usr-it"));
        assertEquals(0, new BigDecimal("19.000").compareTo(issued.position().physical()));
        assertEquals(0, new BigDecimal("10.000").compareTo(issued.position().available()));
        assertEquals("SALE", issued.movements().getFirst().movementType());
        assertEquals(0, new BigDecimal("-4.000").compareTo(issued.movements().getFirst().quantityDelta()));

        // Fractional continuous cable precision preserved cleanly
        var cableReceipt = stockService.receiveStock(new ReceiptCommand(
                warehouseId, binId, cableVariantId,
                new BigDecimal("12.375"), BigDecimal.ZERO,
                MovementType.RECEIPT, new BigDecimal("45.00"), new BigDecimal("2.500"),
                "IT-CABLE-GRN-" + tag, "usr-it"));
        assertEquals(0, new BigDecimal("12.375").compareTo(cableReceipt.position().available()));
    }

    @Test
    void callerTransactionRollbackAndMovementFailureRollbackLeaveConsistentBalances() {
        var seed = stockService.receiveStock(new ReceiptCommand(
                destWarehouseId, destBinId, cableVariantId,
                new BigDecimal("50.000"), BigDecimal.ZERO,
                MovementType.RECEIPT, BigDecimal.ZERO, BigDecimal.ZERO,
                "IT-RB-INIT-" + tag, "usr-it"));
        long posId = seed.position().id();
        long initialMovements = db.sql("SELECT COUNT(*) FROM warehouse_stock_movements WHERE position_id = :id")
                .param("id", posId).query(Long.class).single();

        // 1. Outer Spring caller transaction throws mid-workflow -> Propagation.REQUIRED rolls back stock + movement together
        TransactionTemplate outerTx = new TransactionTemplate(txManager);
        assertThrows(IllegalStateException.class, () -> outerTx.executeWithoutResult(status -> {
            stockService.issueStock(new IssueCommand(
                    destWarehouseId, destBinId, cableVariantId, new BigDecimal("12.500"),
                    MovementType.DISPATCH, "IT-OUTER-FAIL-" + tag, "usr-it"));
            throw new IllegalStateException("Simulated downstream dispatch item write fault");
        }));

        var afterOuterFail = inventoryRepository.findPositionView(posId, false).orElseThrow();
        long movementsAfterOuterFail = db.sql("SELECT COUNT(*) FROM warehouse_stock_movements WHERE position_id = :id")
                .param("id", posId).query(Long.class).single();
        assertEquals(0, new BigDecimal("50.000").compareTo(afterOuterFail.physical()));
        assertEquals(initialMovements, movementsAfterOuterFail);

        // 2. Movement insert failure inside real MySQL transaction rolls back position balance update atomically
        var failingMovementRepo = new InventoryRepository(db) {
            @Override
            long insertMovement(long positionId, String type, BigDecimal quantityDelta, String reference, String actor) {
                throw new DataRetrievalFailureException("Simulated movement insert constraint/storage failure");
            }
        };
        var failingStockService = new InventoryService(failingMovementRepo, auditPublisher);
        assertThrows(DataAccessException.class, () -> outerTx.executeWithoutResult(status ->
                failingStockService.issueStock(new IssueCommand(
                        destWarehouseId, destBinId, cableVariantId, new BigDecimal("5.000"),
                        MovementType.DISPATCH, "IT-MVFAIL-" + tag, "usr-it"))));
        var afterMoveFail = inventoryRepository.findPositionView(posId, false).orElseThrow();
        long movementsAfterMoveFail = db.sql("SELECT COUNT(*) FROM warehouse_stock_movements WHERE position_id = :id")
                .param("id", posId).query(Long.class).single();
        assertEquals(0, new BigDecimal("50.000").compareTo(afterMoveFail.physical()));
        assertEquals(initialMovements, movementsAfterMoveFail);
    }

    @Test
    void concurrentIssuesCannotOverspendSameStockPosition() throws Exception {
        var raceVarId = cableVariantId;
        long raceBinId = destBinId;
        var before = stockService.receiveStock(new ReceiptCommand(
                destWarehouseId, raceBinId, raceVarId,
                new BigDecimal("10.000"), BigDecimal.ZERO,
                MovementType.RECEIPT, BigDecimal.ZERO, BigDecimal.ZERO,
                "IT-RACE-SEED-" + tag, "usr-it"));
        BigDecimal startingAvailable = before.position().available();
        BigDecimal issueChunk = startingAvailable.subtract(new BigDecimal("1.000"));

        int threads = 3;
        var startGate = new CountDownLatch(1);
        var statuses = new CopyOnWriteArrayList<Integer>();
        var pool = Executors.newFixedThreadPool(threads);
        try {
            for (int i = 0; i < threads; i++) {
                final int idx = i;
                pool.submit(() -> {
                    startGate.await(5, TimeUnit.SECONDS);
                    try {
                        stockService.issueStock(new IssueCommand(
                                destWarehouseId, raceBinId, raceVarId, issueChunk,
                                MovementType.SALE, "IT-RACE-" + tag + "-" + idx, "usr-race-" + idx));
                        statuses.add(200);
                    } catch (ResponseStatusException ex) {
                        statuses.add(ex.getStatusCode().value());
                    }
                    return null;
                });
            }
            startGate.countDown();
            pool.shutdown();
            assertTrue(pool.awaitTermination(20, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }

        long successCount = statuses.stream().filter(s -> s == 200).count();
        long conflictCount = statuses.stream().filter(s -> s == 409).count();
        assertEquals(1L, successCount, "Expected exactly 1 concurrent issue to succeed, got " + statuses);
        assertEquals(threads - 1L, conflictCount, "Expected remaining concurrent issues to receive 409 CONFLICT");

        var finalPos = inventoryRepository.findPositionView(before.position().id(), false).orElseThrow();
        assertEquals(0, new BigDecimal("1.000").compareTo(finalPos.available()));
        assertTrue(finalPos.physical().compareTo(finalPos.unavailable().add(finalPos.reserved())) >= 0);
    }

    private long insertWarehouse(String code, String name) {
        var key = new GeneratedKeyHolder();
        db.sql("""
                INSERT INTO warehouses (code, name, address, city, region, postal_code, country)
                VALUES (:code, :name, 'Test Plot', 'Pune', 'MH', '411001', 'India')
                """)
                .param("code", code)
                .param("name", name)
                .update(key, "id");
        return key.getKey().longValue();
    }

    private long insertBinHierarchy(long whId, String binCode) {
        var zKey = new GeneratedKeyHolder();
        db.sql("INSERT INTO warehouse_locations (warehouse_id, code, name, kind) VALUES (:wh, 'IT-ZONE', 'Zone', 'ZONE')")
                .param("wh", whId).update(zKey, "id");
        var rKey = new GeneratedKeyHolder();
        db.sql("INSERT INTO warehouse_locations (warehouse_id, parent_id, code, name, kind) VALUES (:wh, :p, 'IT-RACK', 'Rack', 'RACK')")
                .param("wh", whId).param("p", zKey.getKey().longValue()).update(rKey, "id");
        var bKey = new GeneratedKeyHolder();
        db.sql("INSERT INTO warehouse_locations (warehouse_id, parent_id, code, name, kind) VALUES (:wh, :p, :code, 'Bin', 'BIN')")
                .param("wh", whId).param("p", rKey.getKey().longValue()).param("code", binCode).update(bKey, "id");
        return bKey.getKey().longValue();
    }

    private long insertVariant(long prodId, String sku, String unit) {
        var key = new GeneratedKeyHolder();
        db.sql("INSERT INTO product_variants (product_id, sku, inventory_unit) VALUES (:pid, :sku, :unit)")
                .param("pid", prodId)
                .param("sku", sku)
                .param("unit", unit)
                .update(key, "id");
        return key.getKey().longValue();
    }
}

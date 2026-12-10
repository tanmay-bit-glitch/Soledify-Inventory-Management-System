package com.soledify.inventory;

import static com.soledify.inventory.InventoryModels.*;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

/**
 * Parameterized JdbcClient persistence over V3 warehouse_inventory_positions and warehouse_stock_movements.
 */
@Repository
class InventoryRepository {
    record WarehouseLockRow(long id, boolean active) {}

    record LocationInfo(long id, long warehouseId, String code, String kind) {}

    record VariantInfo(long id, String sku, String inventoryUnit) {}

    record PositionKeyRow(long id, long warehouseId, long locationId, long variantId) {}

    record OperationRequestRow(
            String scope,
            String requestKey,
            String payloadSha256,
            String actor,
            Long responsePositionId,
            String responsePayload,
            Instant completedAt) {}

    record PositionLockRow(
            long id,
            long warehouseId,
            long locationId,
            long variantId,
            BigDecimal physical,
            BigDecimal unavailable,
            BigDecimal reserved,
            BigDecimal incoming,
            BigDecimal outgoing,
            BigDecimal reorderLevel,
            BigDecimal unitCost) {}

    private static final String POSITION_FROM = """
            FROM warehouse_inventory_positions s
            JOIN warehouses w ON w.id = s.warehouse_id
            JOIN warehouse_locations l ON l.id = s.location_id
            JOIN product_variants v ON v.id = s.variant_id
            JOIN products p ON p.id = v.product_id
            JOIN categories c ON c.id = p.category_id
            """;

    private static final String POSITION_SELECT = """
            SELECT s.id,
                   s.warehouse_id,
                   w.code AS warehouse_code,
                   w.name AS warehouse_name,
                   s.location_id,
                   l.code AS location_code,
                   l.name AS location_name,
                   s.variant_id,
                   v.sku,
                   p.name AS material_name,
                   c.name AS category_name,
                   v.inventory_unit AS unit,
                   s.physical,
                   s.reserved,
                   s.unavailable,
                   s.physical - s.unavailable - s.reserved AS available,
                   s.incoming,
                   s.outgoing,
                   s.reorder_level,
                   (s.physical - s.unavailable - s.reserved <= s.reorder_level) AS below_reorder,
                   s.unit_cost,
                   s.physical * s.unit_cost AS inventory_value,
                   s.updated_at
            """ + POSITION_FROM;

    private static final String MOVEMENT_FROM = """
            FROM warehouse_stock_movements m
            JOIN warehouse_inventory_positions s ON s.id = m.position_id
            JOIN warehouses w ON w.id = s.warehouse_id
            JOIN warehouse_locations l ON l.id = s.location_id
            JOIN product_variants v ON v.id = s.variant_id
            JOIN products p ON p.id = v.product_id
            """;

    private static final String MOVEMENT_SELECT = """
            SELECT m.id,
                   m.position_id,
                   s.warehouse_id,
                   w.code AS warehouse_code,
                   w.name AS warehouse_name,
                   s.location_id,
                   l.code AS location_code,
                   s.variant_id,
                   v.sku,
                   p.name AS material_name,
                   v.inventory_unit AS unit,
                   m.movement_type,
                   m.source_type,
                   m.source_id,
                   m.quantity_delta,
                   m.before_physical,
                   m.after_physical,
                   m.reference,
                   m.reason_code,
                   m.actor,
                   m.request_key,
                   m.occurred_at
            """ + MOVEMENT_FROM;

    private static final RowMapper<StockMovementView> MOVEMENT_MAPPER = (r, i) -> new StockMovementView(
            r.getLong("id"),
            r.getLong("position_id"),
            r.getLong("warehouse_id"),
            r.getString("warehouse_code"),
            r.getString("warehouse_name"),
            r.getLong("location_id"),
            r.getString("location_code"),
            r.getLong("variant_id"),
            r.getString("sku"),
            r.getString("material_name"),
            r.getString("unit"),
            r.getString("movement_type"),
            r.getBigDecimal("quantity_delta"),
            r.getString("reference"),
            r.getString("actor"),
            r.getTimestamp("occurred_at").toInstant(),
            r.getString("source_type"),
            r.getString("source_id"),
            r.getString("reason_code"),
            r.getBigDecimal("before_physical"),
            r.getBigDecimal("after_physical"),
            r.getString("request_key"));

    private final JdbcClient db;

    InventoryRepository(JdbcClient db) {
        this.db = db;
    }

    List<WarehouseLockRow> lockWarehousesOrdered(List<Long> ids) {
        List<Long> sorted = ids.stream().distinct().sorted().toList();
        if (sorted.isEmpty()) {
            return List.of();
        }
        return db.sql("SELECT id, active FROM warehouses WHERE id IN (:ids) ORDER BY id FOR UPDATE")
                .param("ids", sorted)
                .query((r, i) -> new WarehouseLockRow(r.getLong("id"), r.getBoolean("active")))
                .list();
    }

    Optional<LocationInfo> findLocation(long locationId) {
        return db.sql("SELECT id, warehouse_id, code, kind FROM warehouse_locations WHERE id = :id")
                .param("id", locationId)
                .query((r, i) -> new LocationInfo(
                        r.getLong("id"), r.getLong("warehouse_id"), r.getString("code"), r.getString("kind")))
                .optional();
    }

    Optional<VariantInfo> findVariant(long variantId) {
        return db.sql("SELECT id, sku, inventory_unit FROM product_variants WHERE id = :id")
                .param("id", variantId)
                .query((r, i) -> new VariantInfo(r.getLong("id"), r.getString("sku"), r.getString("inventory_unit")))
                .optional();
    }

    boolean warehouseExists(long warehouseId) {
        return Boolean.TRUE.equals(
                db.sql("SELECT EXISTS(SELECT 1 FROM warehouses WHERE id = :id)")
                        .param("id", warehouseId)
                        .query(Boolean.class)
                        .single());
    }

    Optional<PositionKeyRow> findPositionKey(long positionId) {
        return db.sql("SELECT id, warehouse_id, location_id, variant_id FROM warehouse_inventory_positions WHERE id = :id")
                .param("id", positionId)
                .query((r, i) -> new PositionKeyRow(
                        r.getLong("id"), r.getLong("warehouse_id"), r.getLong("location_id"), r.getLong("variant_id")))
                .optional();
    }

    Optional<PositionLockRow> lockPositionByKey(long warehouseId, long locationId, long variantId) {
        return db.sql("""
                SELECT id, warehouse_id, location_id, variant_id, physical, unavailable, reserved,
                       incoming, outgoing, reorder_level, unit_cost
                FROM warehouse_inventory_positions
                WHERE warehouse_id = :wid AND location_id = :lid AND variant_id = :vid
                FOR UPDATE
                """)
                .param("wid", warehouseId)
                .param("lid", locationId)
                .param("vid", variantId)
                .query(POSITION_LOCK_MAPPER)
                .optional();
    }

    Optional<PositionLockRow> lockPositionById(long positionId) {
        return db.sql("""
                SELECT id, warehouse_id, location_id, variant_id, physical, unavailable, reserved,
                       incoming, outgoing, reorder_level, unit_cost
                FROM warehouse_inventory_positions
                WHERE id = :id
                FOR UPDATE
                """)
                .param("id", positionId)
                .query(POSITION_LOCK_MAPPER)
                .optional();
    }

    void ensurePositionExists(
            long warehouseId, long locationId, long variantId, BigDecimal unitCost, BigDecimal reorderLevel) {
        db.sql("""
                INSERT INTO warehouse_inventory_positions
                    (warehouse_id, location_id, variant_id, physical, unavailable, reserved, incoming, outgoing, reorder_level, unit_cost)
                VALUES (:wid, :lid, :vid, 0, 0, 0, 0, 0, :reorder, :cost)
                ON DUPLICATE KEY UPDATE id = warehouse_inventory_positions.id
                """)
                .param("wid", warehouseId)
                .param("lid", locationId)
                .param("vid", variantId)
                .param("reorder", reorderLevel)
                .param("cost", unitCost)
                .update();
    }

    void upsertIncomingPosition(
            long warehouseId, long locationId, long variantId, BigDecimal incomingDelta, BigDecimal unitCost) {
        db.sql("""
                INSERT INTO warehouse_inventory_positions
                    (warehouse_id, location_id, variant_id, incoming, unit_cost)
                VALUES (:wid, :lid, :vid, :qty, :cost)
                ON DUPLICATE KEY UPDATE incoming = warehouse_inventory_positions.incoming + :qty
                """)
                .param("wid", warehouseId)
                .param("lid", locationId)
                .param("vid", variantId)
                .param("qty", incomingDelta)
                .param("cost", unitCost)
                .update();
    }

    int applyReceiptBalance(long positionId, BigDecimal physicalDelta, BigDecimal unavailableDelta) {
        return db.sql("""
                UPDATE warehouse_inventory_positions
                SET physical = physical + :physDelta,
                    unavailable = unavailable + :unavailDelta
                WHERE id = :id
                  AND physical + :physDelta >= unavailable + :unavailDelta + reserved
                """)
                .param("id", positionId)
                .param("physDelta", physicalDelta)
                .param("unavailDelta", unavailableDelta)
                .update();
    }

    int applyIssueBalance(long positionId, BigDecimal quantity) {
        return db.sql("""
                UPDATE warehouse_inventory_positions
                SET physical = physical - :qty
                WHERE id = :id
                  AND physical - unavailable - reserved >= :qty
                """)
                .param("id", positionId)
                .param("qty", quantity)
                .update();
    }

    int applyPhysicalAdjustment(long positionId, BigDecimal delta) {
        return db.sql("""
                UPDATE warehouse_inventory_positions
                SET physical = physical + :delta
                WHERE id = :id
                  AND physical + :delta >= 0
                  AND physical + :delta >= unavailable + reserved
                """)
                .param("id", positionId)
                .param("delta", delta)
                .update();
    }

    int applyUnavailableAdjustment(long positionId, BigDecimal delta) {
        return db.sql("""
                UPDATE warehouse_inventory_positions
                SET physical = physical + :delta,
                    unavailable = unavailable + :delta
                WHERE id = :id
                  AND physical + :delta >= 0
                  AND unavailable + :delta >= 0
                  AND physical + :delta >= unavailable + :delta + reserved
                """)
                .param("id", positionId)
                .param("delta", delta)
                .update();
    }

    int applyReservationDelta(long positionId, BigDecimal delta) {
        return db.sql("""
                UPDATE warehouse_inventory_positions
                SET reserved = reserved + :delta
                WHERE id = :id
                  AND reserved + :delta BETWEEN 0 AND physical - unavailable
                """)
                .param("id", positionId)
                .param("delta", delta)
                .update();
    }

    int applyConsumeReserved(long positionId, BigDecimal quantity) {
        return db.sql("""
                UPDATE warehouse_inventory_positions
                SET physical = physical - :qty,
                    reserved = reserved - :qty
                WHERE id = :id
                  AND reserved >= :qty
                  AND physical - unavailable >= :qty
                """)
                .param("id", positionId)
                .param("qty", quantity)
                .update();
    }

    int applyTransferReserveDelta(long positionId, BigDecimal delta) {
        return db.sql("""
                UPDATE warehouse_inventory_positions
                SET reserved = reserved + :delta,
                    outgoing = outgoing + :delta
                WHERE id = :id
                  AND reserved + :delta >= 0
                  AND outgoing + :delta >= 0
                  AND reserved + :delta <= physical - unavailable
                """)
                .param("id", positionId)
                .param("delta", delta)
                .update();
    }

    int applyTransferDispatch(long sourcePositionId, BigDecimal quantity) {
        return db.sql("""
                UPDATE warehouse_inventory_positions
                SET physical = physical - :qty,
                    reserved = reserved - :qty,
                    outgoing = outgoing - :qty
                WHERE id = :id
                  AND reserved >= :qty
                  AND outgoing >= :qty
                  AND physical - unavailable >= :qty
                """)
                .param("id", sourcePositionId)
                .param("qty", quantity)
                .update();
    }

    int applyTransferReceive(
            long destPositionId, BigDecimal accountedTotal, BigDecimal physicalAdd, BigDecimal damagedAdd) {
        return db.sql("""
                UPDATE warehouse_inventory_positions
                SET incoming = incoming - :total,
                    physical = physical + :physAdd,
                    unavailable = unavailable + :damagedAdd
                WHERE id = :id
                  AND incoming >= :total
                """)
                .param("id", destPositionId)
                .param("total", accountedTotal)
                .param("physAdd", physicalAdd)
                .param("damagedAdd", damagedAdd)
                .update();
    }

    long insertMovement(long positionId, String type, BigDecimal quantityDelta, String reference, String actor) {
        var key = new GeneratedKeyHolder();
        db.sql("""
                INSERT INTO warehouse_stock_movements (position_id, movement_type, quantity_delta, reference, actor)
                VALUES (:positionId, :type, :delta, :reference, :actor)
                """)
                .param("positionId", positionId)
                .param("type", type)
                .param("delta", quantityDelta)
                .param("reference", reference)
                .param("actor", actor)
                .update(key, "id");
        return key.getKey().longValue();
    }

    void updateMovementLedger(
            long movementId,
            String sourceType,
            String sourceId,
            String reasonCode,
            BigDecimal beforePhysical,
            BigDecimal afterPhysical,
            String requestKey) {
        db.sql("""
                UPDATE warehouse_stock_movements
                SET source_type = :sourceType,
                    source_id = :sourceId,
                    reason_code = :reasonCode,
                    before_physical = :beforePhysical,
                    after_physical = :afterPhysical,
                    request_key = :requestKey
                WHERE id = :id
                """)
                .param("sourceType", sourceType)
                .param("sourceId", sourceId)
                .param("reasonCode", reasonCode)
                .param("beforePhysical", beforePhysical)
                .param("afterPhysical", afterPhysical)
                .param("requestKey", requestKey)
                .param("id", movementId)
                .update();
    }

    boolean tryReserveOperationKey(String scope, String key, String payloadSha256, String actor) {
        int inserted = db.sql("""
                INSERT IGNORE INTO stock_operation_requests (operation_scope, request_key, payload_sha256, actor)
                VALUES (:scope, :key, :sha, :actor)
                """)
                .param("scope", scope)
                .param("key", key)
                .param("sha", payloadSha256)
                .param("actor", actor)
                .update();
        return inserted == 1;
    }

    Optional<OperationRequestRow> lockOperationKey(String scope, String key) {
        return db.sql("""
                SELECT operation_scope, request_key, payload_sha256, actor, response_position_id, response_payload, completed_at
                FROM stock_operation_requests
                WHERE operation_scope = :scope AND request_key = :key
                FOR UPDATE
                """)
                .param("scope", scope)
                .param("key", key)
                .query((r, i) -> {
                    Timestamp ts = r.getTimestamp("completed_at");
                    return new OperationRequestRow(
                            r.getString("operation_scope"),
                            r.getString("request_key"),
                            r.getString("payload_sha256"),
                            r.getString("actor"),
                            r.getObject("response_position_id", Long.class),
                            r.getString("response_payload"),
                            ts == null ? null : ts.toInstant());
                })
                .optional();
    }

    void completeOperationKey(String scope, String key, Long positionId, String payload) {
        db.sql("""
                UPDATE stock_operation_requests
                SET response_position_id = :posId,
                    response_payload = :payload,
                    completed_at = UTC_TIMESTAMP(6)
                WHERE operation_scope = :scope AND request_key = :key
                """)
                .param("posId", positionId)
                .param("payload", payload)
                .param("scope", scope)
                .param("key", key)
                .update();
    }

    Optional<InventoryPositionView> findPositionView(long positionId, boolean includeCost) {
        return db.sql(POSITION_SELECT + " WHERE s.id = :id")
                .param("id", positionId)
                .query(positionMapper(includeCost))
                .optional();
    }

    Optional<StockMovementView> findMovementView(long movementId) {
        return db.sql(MOVEMENT_SELECT + " WHERE m.id = :id")
                .param("id", movementId)
                .query(MOVEMENT_MAPPER)
                .optional();
    }

    List<PermittedWarehouse> listPermittedWarehouses(InventoryService.Scope scope) {
        var params = new HashMap<String, Object>(scope.parameters());
        return db.sql("""
                SELECT id, code, name, active
                FROM warehouses
                WHERE
                """ + scope.condition("id") + " ORDER BY name, id")
                .params(params)
                .query((r, i) -> new PermittedWarehouse(
                        r.getLong("id"), r.getString("code"), r.getString("name"), r.getBoolean("active")))
                .list();
    }

    InventorySummaryView summarizeInventory(InventoryService.Scope scope, Long warehouseId) {
        var params = new HashMap<String, Object>(scope.parameters());
        params.put("warehouseId", warehouseId);
        return db.sql("""
                SELECT COUNT(DISTINCT s.warehouse_id) AS warehouse_count,
                       COUNT(*) AS position_count,
                       COUNT(DISTINCT s.variant_id) AS distinct_variants,
                       COALESCE(SUM(s.physical), 0) AS total_physical,
                       COALESCE(SUM(s.reserved), 0) AS total_reserved,
                       COALESCE(SUM(s.unavailable), 0) AS total_unavailable,
                       COALESCE(SUM(s.physical - s.unavailable - s.reserved), 0) AS total_available,
                       COUNT(CASE WHEN s.physical - s.unavailable - s.reserved <= s.reorder_level THEN 1 END) AS low_stock_count,
                       COALESCE(SUM(s.physical * s.unit_cost), 0) AS total_value
                FROM warehouse_inventory_positions s
                WHERE
                """ + scope.condition("s.warehouse_id") + " AND (:warehouseId IS NULL OR s.warehouse_id = :warehouseId)")
                .params(params)
                .query((r, i) -> new InventorySummaryView(
                        r.getLong("warehouse_count"),
                        r.getLong("position_count"),
                        r.getLong("distinct_variants"),
                        r.getBigDecimal("total_physical"),
                        r.getBigDecimal("total_reserved"),
                        r.getBigDecimal("total_unavailable"),
                        r.getBigDecimal("total_available"),
                        r.getLong("low_stock_count"),
                        scope.includeCost() ? r.getBigDecimal("total_value") : null,
                        !scope.includeCost()))
                .single();
    }

    List<InventoryPositionView> listPositions(
            InventoryService.Scope scope,
            Long warehouseId,
            Long locationId,
            Long variantId,
            Long categoryId,
            String search,
            boolean lowStockOnly,
            int page,
            int size) {
        var params = positionParams(scope, warehouseId, locationId, variantId, categoryId, search, lowStockOnly);
        String where = positionWhereClause(scope);
        return db.sql(POSITION_SELECT + where
                + " ORDER BY p.name ASC, v.sku ASC, w.code ASC, l.code ASC, s.id ASC LIMIT :size OFFSET :offset")
                .params(params)
                .param("size", size)
                .param("offset", (long) page * size)
                .query(positionMapper(scope.includeCost()))
                .list();
    }

    long countPositions(
            InventoryService.Scope scope,
            Long warehouseId,
            Long locationId,
            Long variantId,
            Long categoryId,
            String search,
            boolean lowStockOnly) {
        var params = positionParams(scope, warehouseId, locationId, variantId, categoryId, search, lowStockOnly);
        return db.sql("SELECT COUNT(*) " + POSITION_FROM + positionWhereClause(scope))
                .params(params)
                .query(Long.class)
                .single();
    }

    List<InventoryPositionView> listVariantPositions(InventoryService.Scope scope, long variantId) {
        return db.sql(POSITION_SELECT + " WHERE s.variant_id = :variantId AND " + scope.condition("s.warehouse_id")
                + " ORDER BY (s.physical - s.unavailable - s.reserved) DESC, w.name ASC, l.code ASC, s.id ASC")
                .params(scope.parameters())
                .param("variantId", variantId)
                .query(positionMapper(scope.includeCost()))
                .list();
    }

    List<StockMovementView> listMovements(
            InventoryService.Scope scope,
            Long warehouseId,
            Long locationId,
            Long variantId,
            String movementType,
            String search,
            Instant fromTime,
            Instant toTime,
            int page,
            int size) {
        var params = movementParams(scope, warehouseId, locationId, variantId, movementType, search, fromTime, toTime);
        return db.sql(MOVEMENT_SELECT + movementWhereClause(scope)
                + " ORDER BY m.occurred_at DESC, m.id DESC LIMIT :size OFFSET :offset")
                .params(params)
                .param("size", size)
                .param("offset", (long) page * size)
                .query(MOVEMENT_MAPPER)
                .list();
    }

    long countMovements(
            InventoryService.Scope scope,
            Long warehouseId,
            Long locationId,
            Long variantId,
            String movementType,
            String search,
            Instant fromTime,
            Instant toTime) {
        var params = movementParams(scope, warehouseId, locationId, variantId, movementType, search, fromTime, toTime);
        return db.sql("SELECT COUNT(*) " + MOVEMENT_FROM + movementWhereClause(scope))
                .params(params)
                .query(Long.class)
                .single();
    }

    private static String positionWhereClause(InventoryService.Scope scope) {
        return " WHERE " + scope.condition("s.warehouse_id") + """
                 AND (:warehouseId IS NULL OR s.warehouse_id = :warehouseId)
                 AND (:locationId IS NULL OR s.location_id = :locationId)
                 AND (:variantId IS NULL OR s.variant_id = :variantId)
                 AND (:categoryId IS NULL OR p.category_id = :categoryId)
                 AND (:lowStockOnly = FALSE OR s.physical - s.unavailable - s.reserved <= s.reorder_level)
                 AND (
                   :search = ''
                   OR LOCATE(:search, CONCAT_WS(' ', v.sku, p.name, c.name, w.code, w.name, l.code, l.name)) > 0
                 )
                """;
    }

    private static Map<String, Object> positionParams(
            InventoryService.Scope scope,
            Long warehouseId,
            Long locationId,
            Long variantId,
            Long categoryId,
            String search,
            boolean lowStockOnly) {
        var params = new HashMap<String, Object>(scope.parameters());
        params.put("warehouseId", warehouseId);
        params.put("locationId", locationId);
        params.put("variantId", variantId);
        params.put("categoryId", categoryId);
        params.put("lowStockOnly", lowStockOnly);
        params.put("search", search == null ? "" : search.strip());
        return params;
    }

    private static String movementWhereClause(InventoryService.Scope scope) {
        return " WHERE " + scope.condition("s.warehouse_id") + """
                 AND (:warehouseId IS NULL OR s.warehouse_id = :warehouseId)
                 AND (:locationId IS NULL OR s.location_id = :locationId)
                 AND (:variantId IS NULL OR s.variant_id = :variantId)
                 AND (:movementType IS NULL OR m.movement_type = :movementType)
                 AND (:fromTime IS NULL OR m.occurred_at >= :fromTime)
                 AND (:toTime IS NULL OR m.occurred_at <= :toTime)
                 AND (
                   :search = ''
                   OR LOCATE(:search, CONCAT_WS(' ', v.sku, p.name, w.code, l.code, m.movement_type, m.reference, m.actor)) > 0
                 )
                """;
    }

    private static Map<String, Object> movementParams(
            InventoryService.Scope scope,
            Long warehouseId,
            Long locationId,
            Long variantId,
            String movementType,
            String search,
            Instant fromTime,
            Instant toTime) {
        var params = new HashMap<String, Object>(scope.parameters());
        params.put("warehouseId", warehouseId);
        params.put("locationId", locationId);
        params.put("variantId", variantId);
        params.put("movementType", movementType == null || movementType.isBlank() ? null : movementType.strip());
        params.put("search", search == null ? "" : search.strip());
        params.put("fromTime", fromTime == null ? null : Timestamp.from(fromTime));
        params.put("toTime", toTime == null ? null : Timestamp.from(toTime));
        return params;
    }

    private static RowMapper<InventoryPositionView> positionMapper(boolean includeCost) {
        return (r, i) -> new InventoryPositionView(
                r.getLong("id"),
                r.getLong("warehouse_id"),
                r.getString("warehouse_code"),
                r.getString("warehouse_name"),
                r.getLong("location_id"),
                r.getString("location_code"),
                r.getString("location_name"),
                r.getLong("variant_id"),
                r.getString("sku"),
                r.getString("material_name"),
                r.getString("category_name"),
                r.getString("unit"),
                r.getBigDecimal("physical"),
                r.getBigDecimal("reserved"),
                r.getBigDecimal("unavailable"),
                r.getBigDecimal("available"),
                r.getBigDecimal("incoming"),
                r.getBigDecimal("outgoing"),
                r.getBigDecimal("reorder_level"),
                r.getBoolean("below_reorder"),
                includeCost ? r.getBigDecimal("unit_cost") : null,
                includeCost ? r.getBigDecimal("inventory_value") : null,
                !includeCost,
                r.getTimestamp("updated_at").toInstant());
    }

    private static final RowMapper<PositionLockRow> POSITION_LOCK_MAPPER = (r, i) -> new PositionLockRow(
            r.getLong("id"),
            r.getLong("warehouse_id"),
            r.getLong("location_id"),
            r.getLong("variant_id"),
            r.getBigDecimal("physical"),
            r.getBigDecimal("unavailable"),
            r.getBigDecimal("reserved"),
            r.getBigDecimal("incoming"),
            r.getBigDecimal("outgoing"),
            r.getBigDecimal("reorder_level"),
            r.getBigDecimal("unit_cost"));
}

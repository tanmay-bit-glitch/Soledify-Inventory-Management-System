package com.soledify.warehouse;

import static com.soledify.warehouse.WarehouseModels.*;

import java.util.HashMap;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

// Replace this read projection with Member 1's shared inventory service.
@Repository
class LocalWarehouseInventory implements WarehouseInventory {
    private static final String CATALOGUE = """
            FROM warehouse_inventory_positions s
            JOIN warehouse_locations location ON location.id = s.location_id
            JOIN product_variants variant ON variant.id = s.variant_id
            JOIN products product ON product.id = variant.product_id
            JOIN categories category ON category.id = product.category_id
            """;
    private static final String POSITION_FILTER = """
            WHERE s.warehouse_id = :warehouseId
                AND LOCATE(:search, CONCAT_WS(' ', variant.sku, product.name, location.code, location.name)) > 0
                AND (:category = '' OR category.name = :category)
                AND (:locationId IS NULL OR s.location_id = :locationId)
                AND (:shortageOnly = FALSE OR s.physical - s.unavailable - s.reserved <= s.reorder_level)
            """;
    private static final String POSITION_FIELDS_WITH_COST = """
            SELECT s.id, variant.sku, product.name AS material, category.name AS category, s.location_id,
                location.code AS location, variant.inventory_unit AS unit, s.physical, s.unavailable,
                s.reserved, s.physical - s.unavailable - s.reserved AS available, s.incoming,
                s.outgoing, s.reorder_level, s.physical * s.unit_cost AS inventory_value
            """;
    private static final String POSITION_FIELDS_REDACTED = """
            SELECT s.id, variant.sku, product.name AS material, category.name AS category, s.location_id,
                location.code AS location, variant.inventory_unit AS unit, s.physical, s.unavailable,
                s.reserved, s.physical - s.unavailable - s.reserved AS available, s.incoming,
                s.outgoing, s.reorder_level, NULL AS inventory_value
            """;
    private static final String POSITION_ORDER = " ORDER BY product.name, variant.sku, location.code, s.id";
    private static RowMapper<StockPosition> positionMapper(boolean includeCost) {
        return (row, index) -> new StockPosition(
                row.getLong("id"), row.getString("sku"), row.getString("material"), row.getString("category"),
                row.getLong("location_id"), row.getString("location"), row.getString("unit"), row.getBigDecimal("physical"),
                row.getBigDecimal("unavailable"), row.getBigDecimal("reserved"), row.getBigDecimal("available"),
                row.getBigDecimal("incoming"), row.getBigDecimal("outgoing"), row.getBigDecimal("reorder_level"),
                includeCost ? row.getBigDecimal("inventory_value") : null);
    }
    private final JdbcClient db;

    LocalWarehouseInventory(JdbcClient db) {
        this.db = db;
    }

    @Override
    public StockSummary summary(WarehouseScope scope) {
        boolean includeCost = scope.canViewCost();
        long pending = db.sql("SELECT COUNT(*) FROM stock_transfers WHERE "
                + "status IN ('PENDING_APPROVAL','APPROVED','DISPATCHED','IN_TRANSIT','RECEIVED') AND "
                + scope.condition("source_id") + " AND " + scope.condition("destination_id"))
                .params(scope.parameters()).query(Long.class).single();
        String skuValueExpr = includeCost ? "SUM(physical * unit_cost)" : "NULL";
        String totalValueExpr = includeCost ? "COALESCE(SUM(inventory_value), 0)" : "NULL";
        return db.sql("WITH warehouse_sku AS ("
                + " SELECT variant_id, " + skuValueExpr + " AS inventory_value,"
                + " SUM(physical - unavailable - reserved) AS available, SUM(reserved) AS reserved,"
                + " SUM(incoming) AS incoming, SUM(outgoing) AS outgoing, SUM(reorder_level) AS reorder_level"
                + " FROM warehouse_inventory_positions"
                + " WHERE " + scope.condition("warehouse_id")
                + " GROUP BY warehouse_id, variant_id"
                + ") SELECT " + totalValueExpr + " AS total_value,"
                + " COUNT(DISTINCT variant_id) AS material_skus,"
                + " COUNT(DISTINCT CASE WHEN reserved > 0 THEN variant_id END) AS reserved_skus,"
                + " COUNT(DISTINCT CASE WHEN available > 0 THEN variant_id END) AS available_skus,"
                + " COUNT(DISTINCT CASE WHEN incoming > 0 THEN variant_id END) AS incoming_skus,"
                + " COUNT(DISTINCT CASE WHEN outgoing > 0 THEN variant_id END) AS outgoing_skus,"
                + " COUNT(CASE WHEN available <= reorder_level THEN 1 END) AS critical_shortages"
                + " FROM warehouse_sku")
                .params(scope.parameters())
                .query((row, index) -> new StockSummary(
                        includeCost ? row.getBigDecimal("total_value") : null,
                        row.getLong("material_skus"),
                        row.getLong("reserved_skus"), row.getLong("available_skus"), row.getLong("incoming_skus"),
                        row.getLong("outgoing_skus"), row.getLong("critical_shortages"), pending))
                .single();
    }

    @Override
    public List<String> categories(long warehouseId) {
        return db.sql("SELECT DISTINCT category.name " + CATALOGUE + " WHERE s.warehouse_id = :warehouseId ORDER BY category.name")
                .param("warehouseId", warehouseId).query(String.class).list();
    }

    @Override
    @Transactional(readOnly = true)
    public Page<StockPosition> positions(long warehouseId, InventoryFilter filter, PageRequest page, boolean includeCost) {
        var params = parameters(warehouseId, filter);
        long count = db.sql("SELECT COUNT(*) " + CATALOGUE + POSITION_FILTER).params(params).query(Long.class).single();
        String fields = includeCost ? POSITION_FIELDS_WITH_COST : POSITION_FIELDS_REDACTED;
        var rows = db.sql(fields + CATALOGUE + POSITION_FILTER + POSITION_ORDER + " LIMIT :size OFFSET :offset")
                .params(params).param("size", page.size()).param("offset", page.offset())
                .query(positionMapper(includeCost)).list();
        return new Page<>(rows, count, page.page(), page.size());
    }

    @Override
    public Stream<StockPosition> export(long warehouseId, InventoryFilter filter, boolean includeCost) {
        String fields = includeCost ? POSITION_FIELDS_WITH_COST : POSITION_FIELDS_REDACTED;
        return db.sql(fields + CATALOGUE + POSITION_FILTER + POSITION_ORDER)
                .params(parameters(warehouseId, filter)).query(positionMapper(includeCost)).stream();
    }

    @Override
    @Transactional(readOnly = true)
    public Page<Movement> movements(long warehouseId, String search, PageRequest page) {
        String source = CATALOGUE + """
                JOIN warehouse_stock_movements m ON m.position_id = s.id
                WHERE s.warehouse_id = :id
                    AND LOCATE(:search, CONCAT_WS(' ', variant.sku, product.name, m.reference, m.movement_type, location.code)) > 0
                """;
        String term = search.strip();
        long count = db.sql("SELECT COUNT(*) " + source).param("id", warehouseId).param("search", term)
                .query(Long.class).single();
        var rows = db.sql("""
                SELECT m.id, variant.sku, product.name AS material, location.code AS location, m.movement_type,
                    m.quantity_delta, variant.inventory_unit AS unit, m.reference, m.actor, m.occurred_at
                """ + source + " ORDER BY m.occurred_at DESC, m.id DESC LIMIT :size OFFSET :offset")
                .param("id", warehouseId).param("search", term).param("size", page.size()).param("offset", page.offset())
                .query((row, index) -> new Movement(row.getLong("id"), row.getString("sku"), row.getString("material"),
                        row.getString("location"), row.getString("movement_type"), row.getBigDecimal("quantity_delta"),
                        row.getString("unit"), row.getString("reference"), row.getString("actor"),
                        row.getTimestamp("occurred_at").toInstant()))
                .list();
        return new Page<>(rows, count, page.page(), page.size());
    }

    private static HashMap<String, Object> parameters(long warehouseId, InventoryFilter filter) {
        var params = new HashMap<String, Object>();
        params.put("warehouseId", warehouseId);
        params.put("search", filter.search().strip());
        params.put("category", filter.category().strip());
        params.put("locationId", filter.locationId());
        params.put("shortageOnly", filter.shortageOnly());
        return params;
    }
}

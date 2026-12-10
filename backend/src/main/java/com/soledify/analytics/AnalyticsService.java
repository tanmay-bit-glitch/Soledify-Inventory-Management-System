package com.soledify.analytics;

import static com.soledify.analytics.AnalyticsModels.*;

import com.soledify.export.DocumentExportService;
import com.soledify.export.DocumentExportService.MetaField;
import com.soledify.export.DocumentExportService.ReportDocument;
import com.soledify.export.DocumentExportService.SummaryLine;
import com.soledify.export.DocumentExportService.TableSpec;
import com.soledify.warehouse.WarehouseScope;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class AnalyticsService {

    private final JdbcClient db;
    private final DocumentExportService exports;

    AnalyticsService(JdbcClient db, DocumentExportService exports) {
        this.db = db;
        this.exports = exports;
    }

    record WarehouseOption(long id, String code, String name) {}

    @Transactional(readOnly = true)
    List<WarehouseOption> warehouses(WarehouseScope scope) {
        return db.sql("SELECT id, code, name FROM warehouses WHERE active = TRUE AND "
                        + scope.condition("id") + " ORDER BY name, id")
                .params(scope.parameters())
                .query(WarehouseOption.class).list();
    }

    @Transactional(readOnly = true)
    AnalyticsOverview overview(int periodDays, Long warehouseId, WarehouseScope scope) {
        if (warehouseId != null) {
            scope.requireAccess(warehouseId);
        }
        boolean includeCost = scope.canViewCost();
        int days = Math.max(1, Math.min(365, periodDays));
        LocalDate startDate = LocalDate.now().minusDays(days);

        var scopedParams = new HashMap<String, Object>(scope.parameters());
        scopedParams.put("startDate", startDate);
        scopedParams.put("whId", warehouseId);

        record SalesSummaryRow(long orderCount, BigDecimal revenue, long fulfilledCount) {}
        SalesSummaryRow sales = db.sql("""
                SELECT COUNT(*) AS order_count,
                       COALESCE(SUM(total_amount), 0) AS revenue,
                       COUNT(CASE WHEN status IN ('SHIPPED','DELIVERED') THEN 1 END) AS fulfilled_count
                FROM sales_orders
                WHERE status <> 'CANCELLED'
                  AND order_date >= :startDate
                  AND (:whId IS NULL OR warehouse_id = :whId)
                  AND %s
                """.formatted(scope.condition("warehouse_id")))
                .params(scopedParams)
                .query(SalesSummaryRow.class)
                .single();

        BigDecimal avgOrderValue = sales.orderCount() > 0
                ? sales.revenue().divide(BigDecimal.valueOf(sales.orderCount()), 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal fulfillmentRate = sales.orderCount() > 0
                ? BigDecimal.valueOf(sales.fulfilledCount()).multiply(new BigDecimal("100"))
                        .divide(BigDecimal.valueOf(sales.orderCount()), 1, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);

        record QuoteSummaryRow(long totalQuotes, long convertedQuotes) {}
        QuoteSummaryRow quotes = db.sql("""
                SELECT COUNT(*) AS total_quotes,
                       COUNT(CASE WHEN status = 'CONVERTED' THEN 1 END) AS converted_quotes
                FROM quotations
                WHERE DATE(created_at) >= :startDate
                  AND (:whId IS NULL OR warehouse_id = :whId)
                  AND %s
                """.formatted(scope.condition("warehouse_id")))
                .params(scopedParams)
                .query(QuoteSummaryRow.class)
                .single();

        BigDecimal quoteConvRate = quotes.totalQuotes() > 0
                ? BigDecimal.valueOf(quotes.convertedQuotes()).multiply(new BigDecimal("100"))
                        .divide(BigDecimal.valueOf(quotes.totalQuotes()), 1, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);

        BigDecimal procurementSpend = db.sql("""
                SELECT COALESCE(SUM(total_amount), 0)
                FROM purchase_orders
                WHERE status IN ('APPROVED','PARTIALLY_RECEIVED','RECEIVED')
                  AND DATE(created_at) >= :startDate
                  AND (:whId IS NULL OR warehouse_id = :whId)
                  AND %s
                """.formatted(scope.condition("warehouse_id")))
                .params(scopedParams)
                .query(BigDecimal.class)
                .single();

        record InvSummaryRow(BigDecimal totalValue, BigDecimal physical, BigDecimal available,
                             BigDecimal reserved, BigDecimal incoming, long lowStock) {}
        String totalValueExpr = includeCost ? "COALESCE(SUM(physical * unit_cost), 0)" : "NULL";
        InvSummaryRow inv = db.sql("""
                SELECT %s AS total_value,
                       COALESCE(SUM(physical), 0) AS physical,
                       COALESCE(SUM(physical - unavailable - reserved), 0) AS available,
                       COALESCE(SUM(reserved), 0) AS reserved,
                       COALESCE(SUM(incoming), 0) AS incoming,
                       COUNT(CASE WHEN (physical - unavailable - reserved) <= reorder_level THEN 1 END) AS low_stock
                FROM warehouse_inventory_positions
                WHERE (:whId IS NULL OR warehouse_id = :whId)
                  AND %s
                """.formatted(totalValueExpr, scope.condition("warehouse_id")))
                .params(scopedParams)
                .query(InvSummaryRow.class)
                .single();

        var salesByStatus = db.sql("""
                SELECT status AS label, COUNT(*) AS count, COALESCE(SUM(total_amount), 0) AS value
                FROM sales_orders
                WHERE order_date >= :startDate
                  AND (:whId IS NULL OR warehouse_id = :whId)
                  AND %s
                GROUP BY status
                ORDER BY value DESC
                """.formatted(scope.condition("warehouse_id")))
                .params(scopedParams).query(NamedMetric.class).list();

        String categoryValueExpr = includeCost ? "COALESCE(SUM(pos.physical * pos.unit_cost), 0)" : "NULL";
        String categoryOrderExpr = includeCost ? "value DESC, label" : "count DESC, label";
        var invByCategory = db.sql("""
                SELECT c.name AS label, COUNT(DISTINCT pos.variant_id) AS count,
                       %s AS value
                FROM warehouse_inventory_positions pos
                JOIN product_variants pv ON pv.id = pos.variant_id
                JOIN products p ON p.id = pv.product_id
                JOIN categories c ON c.id = p.category_id
                WHERE (:whId IS NULL OR pos.warehouse_id = :whId)
                  AND %s
                GROUP BY c.id, c.name
                ORDER BY %s
                """.formatted(categoryValueExpr, scope.condition("pos.warehouse_id"), categoryOrderExpr))
                .params(scopedParams)
                .query((r, i) -> new NamedMetric(
                        r.getString("label"),
                        r.getLong("count"),
                        includeCost ? r.getBigDecimal("value") : null))
                .list();

        String whValueExpr = includeCost ? "COALESCE(SUM(pos.physical * pos.unit_cost), 0)" : "NULL";
        String whOrderExpr = includeCost ? "value DESC, label" : "count DESC, label";
        var invByWarehouse = db.sql("""
                SELECT w.name AS label, COUNT(DISTINCT pos.variant_id) AS count,
                       %s AS value
                FROM warehouses w
                LEFT JOIN warehouse_inventory_positions pos ON pos.warehouse_id = w.id
                WHERE w.active = TRUE AND (:whId IS NULL OR w.id = :whId)
                  AND %s
                GROUP BY w.id, w.name
                ORDER BY %s
                """.formatted(whValueExpr, scope.condition("w.id"), whOrderExpr))
                .params(scopedParams)
                .query((r, i) -> new NamedMetric(
                        r.getString("label"),
                        r.getLong("count"),
                        includeCost ? r.getBigDecimal("value") : null))
                .list();

        var movementBreakdown = db.sql("""
                SELECT m.movement_type AS label, COUNT(*) AS count, COALESCE(SUM(ABS(m.quantity_delta)), 0) AS value
                FROM warehouse_stock_movements m
                JOIN warehouse_inventory_positions pos ON pos.id = m.position_id
                WHERE DATE(m.occurred_at) >= :startDate
                  AND (:whId IS NULL OR pos.warehouse_id = :whId)
                  AND %s
                GROUP BY m.movement_type
                ORDER BY count DESC
                """.formatted(scope.condition("pos.warehouse_id")))
                .params(scopedParams).query(NamedMetric.class).list();

        var topProducts = db.sql("""
                SELECT pv.id AS variant_id, pv.sku, p.name AS material,
                       COALESCE(SUM(soi.quantity), 0) AS units_sold,
                       COALESCE(SUM(soi.line_total), 0) AS revenue
                FROM sales_order_items soi
                JOIN sales_orders so ON so.id = soi.sales_order_id
                JOIN product_variants pv ON pv.id = soi.variant_id
                JOIN products p ON p.id = pv.product_id
                WHERE so.status <> 'CANCELLED'
                  AND so.order_date >= :startDate
                  AND (:whId IS NULL OR so.warehouse_id = :whId)
                  AND %s
                GROUP BY pv.id, pv.sku, p.name
                ORDER BY revenue DESC
                LIMIT 10
                """.formatted(scope.condition("so.warehouse_id")))
                .params(scopedParams).query(TopProductMetric.class).list();

        var topCustomers = db.sql("""
                SELECT c.id AS customer_id, c.code, c.company_name,
                       COUNT(so.id) AS order_count,
                       COALESCE(SUM(so.total_amount), 0) AS revenue
                FROM sales_orders so
                JOIN customers c ON c.id = so.customer_id
                WHERE so.status <> 'CANCELLED'
                  AND so.order_date >= :startDate
                  AND (:whId IS NULL OR so.warehouse_id = :whId)
                  AND %s
                GROUP BY c.id, c.code, c.company_name
                ORDER BY revenue DESC
                LIMIT 10
                """.formatted(scope.condition("so.warehouse_id")))
                .params(scopedParams).query(TopCustomerMetric.class).list();

        var salesTrend = db.sql("""
                SELECT order_date AS date, COUNT(*) AS order_count, COALESCE(SUM(total_amount), 0) AS revenue
                FROM sales_orders
                WHERE status <> 'CANCELLED'
                  AND order_date >= :startDate
                  AND (:whId IS NULL OR warehouse_id = :whId)
                  AND %s
                GROUP BY order_date
                ORDER BY order_date ASC
                """.formatted(scope.condition("warehouse_id")))
                .params(scopedParams)
                .query((r, i) -> new TrendPoint(
                        r.getDate("date").toLocalDate(),
                        r.getLong("order_count"),
                        r.getBigDecimal("revenue")
                )).list();

        return new AnalyticsOverview(
                days,
                warehouseId,
                sales.revenue().setScale(2, RoundingMode.HALF_UP),
                sales.orderCount(),
                avgOrderValue,
                quotes.totalQuotes(),
                quotes.convertedQuotes(),
                quoteConvRate,
                fulfillmentRate,
                procurementSpend.setScale(2, RoundingMode.HALF_UP),
                includeCost && inv.totalValue() != null ? inv.totalValue().setScale(2, RoundingMode.HALF_UP) : null,
                inv.physical(),
                inv.available(),
                inv.reserved(),
                inv.incoming(),
                inv.lowStock(),
                salesByStatus,
                invByCategory,
                invByWarehouse,
                movementBreakdown,
                topProducts,
                topCustomers,
                salesTrend
        );
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportPdf(int days, Long warehouseId, WarehouseScope scope) {
        return exports.pdfResponse("sales-inventory-analytics.pdf", buildDoc(overview(days, warehouseId, scope)), true);
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportExcel(int days, Long warehouseId, WarehouseScope scope) {
        return exports.excelResponse("sales-inventory-analytics.xlsx", "Analytics Summary", buildDoc(overview(days, warehouseId, scope)));
    }

    private ReportDocument buildDoc(AnalyticsOverview a) {
        boolean includeCost = a.totalInventoryValue() != null;
        var meta = List.of(
                new MetaField("Period", "Last " + a.periodDays() + " days"),
                new MetaField("Sales Revenue (INR)", a.totalSalesRevenue().toPlainString()),
                new MetaField("Sales Orders", String.valueOf(a.salesOrderCount())),
                new MetaField("Average Order Value", a.averageOrderValue().toPlainString()),
                new MetaField("Quote Conversion", a.quoteConversionRate() + "%"),
                new MetaField("Fulfillment Rate", a.fulfillmentRate() + "%"),
                new MetaField("Inventory Valuation (INR)", includeCost ? a.totalInventoryValue().toPlainString() : "Restricted"),
                new MetaField("Procurement Spend (INR)", a.procurementSpend().toPlainString())
        );
        var rows = new ArrayList<List<Object>>();
        for (NamedMetric cat : a.inventoryByCategory()) {
            rows.add(List.of("Inventory Category", cat.label(), cat.count(),
                    includeCost && cat.value() != null ? cat.value() : "Restricted"));
        }
        for (NamedMetric wh : a.inventoryByWarehouse()) {
            rows.add(List.of("Warehouse Stock", wh.label(), wh.count(),
                    includeCost && wh.value() != null ? wh.value() : "Restricted"));
        }
        for (TopProductMetric tp : a.topProducts()) {
            rows.add(List.of("Top Product Sales", tp.sku() + " · " + tp.material(), tp.unitsSold(), tp.revenue()));
        }
        for (TopCustomerMetric tc : a.topCustomers()) {
            rows.add(List.of("Top Customer", tc.companyName() + " (" + tc.code() + ")", tc.orderCount(), tc.revenue()));
        }
        var summaryLines = new ArrayList<SummaryLine>();
        summaryLines.add(new SummaryLine("Total Sales Revenue (INR)", a.totalSalesRevenue().toPlainString()));
        if (includeCost) {
            summaryLines.add(new SummaryLine("Total Inventory Valuation (INR)", a.totalInventoryValue().toPlainString()));
        }
        return new ReportDocument(
                "Sales & Inventory Analytics Report",
                "Executive revenue, valuation, and movement summary",
                meta,
                new TableSpec(List.of("Dimension", "Name", "Count / Qty", "Value (INR)"), rows),
                summaryLines,
                null
        );
    }
}

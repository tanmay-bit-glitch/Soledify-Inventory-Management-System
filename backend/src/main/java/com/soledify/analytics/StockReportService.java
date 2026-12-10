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
import java.sql.Date;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class StockReportService {

    private final JdbcClient db;
    private final DocumentExportService exports;

    StockReportService(JdbcClient db, DocumentExportService exports) {
        this.db = db;
        this.exports = exports;
    }

    @Transactional(readOnly = true)
    StockAgingReport agingReport(
            Long warehouseId,
            String classification,
            int slowDays,
            int deadDays,
            BigDecimal slowMaxOutbound,
            String search,
            WarehouseScope scope) {
        if (warehouseId != null) {
            scope.requireAccess(warehouseId);
        }
        boolean includeCost = scope.canViewCost();
        int sDays = Math.max(1, Math.min(365, slowDays));
        int dDays = Math.max(sDays, Math.min(730, deadDays));
        BigDecimal threshold = (slowMaxOutbound == null || slowMaxOutbound.signum() < 0)
                ? new BigDecimal("5") : slowMaxOutbound;
        String filterClass = (classification == null || classification.isBlank()) ? null : classification.strip().toUpperCase();
        String term = search == null ? "" : search.strip();

        LocalDate today = LocalDate.now();
        LocalDate slowStart = today.minusDays(sDays);

        record Row(
                long positionId, long warehouseId, String warehouseCode, String warehouseName, String binCode,
                long variantId, String sku, String material, String category, String unit,
                BigDecimal physical, BigDecimal available, BigDecimal unitCost,
                Date lastOutbound, Date firstInbound, BigDecimal outboundWindow
        ) {}

        var params = new HashMap<String, Object>(scope.parameters());
        params.put("slowStart", slowStart);
        params.put("whId", warehouseId);
        params.put("search", term);

        String unitCostSelect = includeCost ? "pos.unit_cost" : "NULL AS unit_cost";
        String orderClause = includeCost ? "pos.physical * pos.unit_cost DESC, pv.sku" : "pos.physical DESC, pv.sku";
        var rows = db.sql("""
                SELECT pos.id AS position_id, w.id AS warehouse_id, w.code AS warehouse_code, w.name AS warehouse_name,
                       l.code AS bin_code, pv.id AS variant_id, pv.sku, p.name AS material, c.name AS category,
                       pv.inventory_unit AS unit, pos.physical,
                       (pos.physical - pos.unavailable - pos.reserved) AS available, %s,
                       (SELECT MAX(DATE(m.occurred_at))
                        FROM warehouse_stock_movements m
                        WHERE m.position_id = pos.id
                          AND m.movement_type IN ('DISPATCH','PROJECT_DISPATCH','SALE','TRANSFER_OUT')
                          AND m.quantity_delta < 0) AS last_outbound,
                       (SELECT MIN(DATE(m.occurred_at))
                        FROM warehouse_stock_movements m
                        WHERE m.position_id = pos.id AND m.quantity_delta > 0) AS first_inbound,
                       (SELECT COALESCE(SUM(ABS(m.quantity_delta)), 0)
                        FROM warehouse_stock_movements m
                        WHERE m.position_id = pos.id
                          AND m.movement_type IN ('DISPATCH','PROJECT_DISPATCH','SALE','TRANSFER_OUT')
                          AND m.quantity_delta < 0
                          AND DATE(m.occurred_at) >= :slowStart) AS outbound_window
                FROM warehouse_inventory_positions pos
                JOIN warehouses w ON w.id = pos.warehouse_id
                JOIN warehouse_locations l ON l.warehouse_id = pos.warehouse_id AND l.id = pos.location_id
                JOIN product_variants pv ON pv.id = pos.variant_id
                JOIN products p ON p.id = pv.product_id
                JOIN categories c ON c.id = p.category_id
                WHERE w.active = TRUE
                  AND pos.physical > 0
                  AND (:whId IS NULL OR pos.warehouse_id = :whId)
                  AND %s
                  AND LOCATE(:search, CONCAT_WS(' ', pv.sku, p.name, c.name, w.code, w.name, l.code)) > 0
                ORDER BY %s
                """.formatted(unitCostSelect, scope.condition("pos.warehouse_id"), orderClause))
                .params(params)
                .query(Row.class)
                .list();

        var allItems = new ArrayList<StockAgingItem>();
        long deadCount = 0;
        BigDecimal deadVal = includeCost ? BigDecimal.ZERO : null;
        long slowCount = 0;
        BigDecimal slowVal = includeCost ? BigDecimal.ZERO : null;
        long healthyCount = 0;
        BigDecimal healthyVal = includeCost ? BigDecimal.ZERO : null;

        for (Row r : rows) {
            BigDecimal stockVal = includeCost && r.unitCost() != null
                    ? r.physical().multiply(r.unitCost()).setScale(2, RoundingMode.HALF_UP)
                    : null;
            LocalDate lastOut = r.lastOutbound() == null ? null : r.lastOutbound().toLocalDate();
            LocalDate firstIn = r.firstInbound() == null ? null : r.firstInbound().toLocalDate();
            long daysSinceOut = lastOut != null ? ChronoUnit.DAYS.between(lastOut, today)
                    : (firstIn != null ? ChronoUnit.DAYS.between(firstIn, today) : 999L);
            long ageDays = firstIn != null ? ChronoUnit.DAYS.between(firstIn, today) : daysSinceOut;

            String cls = classify(lastOut != null, daysSinceOut, ageDays, r.outboundWindow(), sDays, dDays, threshold);
            String rec = recommendation(cls, r.available());

            switch (cls) {
                case "DEAD" -> {
                    deadCount++;
                    if (includeCost && stockVal != null) deadVal = deadVal.add(stockVal);
                }
                case "SLOW" -> {
                    slowCount++;
                    if (includeCost && stockVal != null) slowVal = slowVal.add(stockVal);
                }
                default -> {
                    healthyCount++;
                    if (includeCost && stockVal != null) healthyVal = healthyVal.add(stockVal);
                }
            }

            if (filterClass == null || filterClass.equals(cls)) {
                allItems.add(new StockAgingItem(
                        r.positionId(), r.warehouseId(), r.warehouseCode(), r.warehouseName(), r.binCode(),
                        r.variantId(), r.sku(), r.material(), r.category(), r.unit(),
                        r.physical(), r.available(), includeCost ? r.unitCost() : null, stockVal,
                        lastOut, daysSinceOut, r.outboundWindow(), cls, rec
                ));
            }
        }

        return new StockAgingReport(
                sDays, dDays, threshold,
                rows.size(),
                deadCount, includeCost ? deadVal.setScale(2, RoundingMode.HALF_UP) : null,
                slowCount, includeCost ? slowVal.setScale(2, RoundingMode.HALF_UP) : null,
                healthyCount, includeCost ? healthyVal.setScale(2, RoundingMode.HALF_UP) : null,
                allItems
        );
    }

    static String classify(
            boolean hasOutbound,
            long daysSinceLastMovement,
            long inventoryAgeDays,
            BigDecimal outboundInWindow,
            int slowDays,
            int deadDays,
            BigDecimal slowMaxOutbound) {
        if ((!hasOutbound && inventoryAgeDays >= deadDays) || (hasOutbound && daysSinceLastMovement >= deadDays)) {
            return "DEAD";
        }
        if (inventoryAgeDays >= slowDays && outboundInWindow.compareTo(slowMaxOutbound) <= 0) {
            return "SLOW";
        }
        return "HEALTHY";
    }

    private static String recommendation(String classification, BigDecimal available) {
        return switch (classification) {
            case "DEAD" -> available.signum() > 0
                    ? "Promotional clearance, project substitution, or supplier return"
                    : "Review blocked/reserved hold";
            case "SLOW" -> "Bundle in commercial quotes or transfer to high-demand depot";
            default -> "Healthy turnover; maintain standard reorder point";
        };
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportPdf(Long warehouseId, String classification, int slowDays, int deadDays,
                                     BigDecimal slowMaxOutbound, String search, WarehouseScope scope) {
        return exports.pdfResponse("slow-dead-stock-report.pdf",
                buildDoc(agingReport(warehouseId, classification, slowDays, deadDays, slowMaxOutbound, search, scope),
                        scope.canViewCost()), true);
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportExcel(Long warehouseId, String classification, int slowDays, int deadDays,
                                       BigDecimal slowMaxOutbound, String search, WarehouseScope scope) {
        return exports.excelResponse("slow-dead-stock-report.xlsx", "Stock Aging",
                buildDoc(agingReport(warehouseId, classification, slowDays, deadDays, slowMaxOutbound, search, scope),
                        scope.canViewCost()));
    }

    private ReportDocument buildDoc(StockAgingReport report, boolean includeCost) {
        var rows = new ArrayList<List<Object>>();
        for (StockAgingItem item : report.items()) {
            var row = new ArrayList<Object>();
            row.add(item.warehouseCode() + " / " + item.binCode());
            row.add(item.sku());
            row.add(item.material());
            row.add(item.category());
            row.add(item.physical());
            if (includeCost) {
                row.add(item.stockValue());
            }
            row.add(item.lastOutboundDate() == null ? "Never" : item.lastOutboundDate().toString());
            row.add(item.daysSinceLastMovement());
            row.add(item.outboundInWindow());
            row.add(item.classification());
            row.add(item.recommendation());
            rows.add(row);
        }
        var headers = includeCost
                ? List.of("Location", "SKU", "Material", "Category", "Physical", "Value (INR)", "Last Outbound", "Idle Days", "Window Out", "Status", "Recommendation")
                : List.of("Location", "SKU", "Material", "Category", "Physical", "Last Outbound", "Idle Days", "Window Out", "Status", "Recommendation");
        var meta = List.of(
                new MetaField("Positions Analyzed", String.valueOf(report.totalPositions())),
                new MetaField("Dead Stock Items", includeCost
                        ? report.deadCount() + " (INR " + report.deadStockValue() + ")"
                        : report.deadCount() + " items (cost restricted)"),
                new MetaField("Slow Stock Items", includeCost
                        ? report.slowCount() + " (INR " + report.slowStockValue() + ")"
                        : report.slowCount() + " items (cost restricted)"),
                new MetaField("Healthy Items", includeCost
                        ? report.healthyCount() + " (INR " + report.healthyStockValue() + ")"
                        : report.healthyCount() + " items (cost restricted)")
        );
        var summary = includeCost
                ? List.of(
                        new SummaryLine("Dead Capital Tied Up (INR)", report.deadStockValue().toPlainString()),
                        new SummaryLine("Slow Capital Tied Up (INR)", report.slowStockValue().toPlainString()))
                : List.of(new SummaryLine("Inventory Valuation", "Restricted (requires inventory.cost.read)"));
        return new ReportDocument(
                "Slow & Dead Stock Aging Report",
                "Slow threshold: " + report.slowDays() + "d (<= " + report.slowMaxOutbound() + " outbound) · Dead threshold: " + report.deadDays() + "d",
                meta,
                new TableSpec(headers, rows),
                summary,
                null
        );
    }
}

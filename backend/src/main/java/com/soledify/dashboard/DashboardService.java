package com.soledify.dashboard;

import static com.soledify.dashboard.DashboardModels.*;

import com.soledify.shared.Authz;
import com.soledify.warehouse.WarehouseScope;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DashboardService {
    private final JdbcClient db;

    DashboardService(JdbcClient db) {
        this.db = db;
    }

    @Transactional(readOnly = true)
    DashboardSummary summary(JwtAuthenticationToken auth) {
        WarehouseScope whScope = WarehouseScope.from(auth);

        boolean canReadWarehouse = Authz.has(auth, "warehouse.read") || Authz.has(auth, "warehouse.manage");
        boolean canReadInventory = Authz.has(auth, "inventory.read");
        boolean canReadAnalytics = Authz.has(auth, "analytics.read") || Authz.has(auth, "analytics.manage");
        boolean canReadCatalog = Authz.has(auth, "catalog.read") || Authz.has(auth, "catalog.manage");
        boolean canReadProjects = Authz.has(auth, "project.read") || Authz.has(auth, "project.manage");
        boolean canReadSuppliers = Authz.has(auth, "supplier.read") || Authz.has(auth, "supplier.manage")
                || Authz.has(auth, "purchase_order.manage");
        boolean canReadPo = Authz.has(auth, "purchase_order.read") || Authz.has(auth, "purchase_order.manage")
                || Authz.has(auth, "purchase_order.approve");
        boolean canReadGrn = Authz.has(auth, "grn.read") || Authz.has(auth, "grn.manage")
                || Authz.has(auth, "purchase_order.read") || Authz.has(auth, "purchase_order.manage");
        boolean canReadCustomers = Authz.has(auth, "customer.read") || Authz.has(auth, "customer.manage")
                || Authz.has(auth, "quotation.manage") || Authz.has(auth, "sales_order.manage")
                || Authz.has(auth, "project.manage");
        boolean canReadQuotes = Authz.has(auth, "quotation.read") || Authz.has(auth, "quotation.manage");
        boolean canReadSalesOrders = Authz.has(auth, "sales_order.read") || Authz.has(auth, "sales_order.manage");

        boolean includeWarehouseSection = canReadWarehouse || canReadInventory || canReadAnalytics;
        boolean costVisible = whScope.canViewCost() && includeWarehouseSection;

        WarehouseMetrics warehouseMetrics = includeWarehouseSection ? loadWarehouseMetrics(whScope, costVisible) : null;
        ProcurementMetrics procurementMetrics = (canReadSuppliers || canReadPo || canReadGrn)
                ? loadProcurementMetrics(whScope, canReadSuppliers, canReadPo, canReadGrn) : null;
        CommercialMetrics commercialMetrics = (canReadCustomers || canReadQuotes || canReadSalesOrders)
                ? loadCommercialMetrics(whScope, canReadCustomers, canReadQuotes, canReadSalesOrders) : null;
        ProjectMetrics projectMetrics = canReadProjects ? loadProjectMetrics(auth) : null;
        CatalogMetrics catalogMetrics = canReadCatalog ? loadCatalogMetrics() : null;
        List<RecentMovement> recentMovements = (canReadWarehouse || canReadInventory)
                ? loadRecentMovements(whScope) : List.of();

        return new DashboardSummary(
                auth.getName(),
                Instant.now(),
                whScope.all(),
                costVisible,
                warehouseMetrics,
                procurementMetrics,
                commercialMetrics,
                projectMetrics,
                catalogMetrics,
                recentMovements
        );
    }

    private WarehouseMetrics loadWarehouseMetrics(WarehouseScope scope, boolean includeCost) {
        record WhCounts(long total, long active) {}
        WhCounts whCounts = db.sql("""
                SELECT COUNT(*) AS total,
                       COUNT(CASE WHEN active = TRUE THEN 1 END) AS active
                FROM warehouses
                WHERE %s
                """.formatted(scope.condition("id")))
                .params(scope.parameters())
                .query(WhCounts.class)
                .single();

        record InvAgg(long skuCount, BigDecimal physical, BigDecimal available, BigDecimal reserved,
                      BigDecimal incoming, BigDecimal outgoing, long lowStock, BigDecimal valuation) {}
        String valExpr = includeCost ? "COALESCE(SUM(physical * unit_cost), 0)" : "NULL";
        InvAgg inv = db.sql("""
                SELECT COUNT(DISTINCT variant_id) AS sku_count,
                       COALESCE(SUM(physical), 0) AS physical,
                       COALESCE(SUM(physical - unavailable - reserved), 0) AS available,
                       COALESCE(SUM(reserved), 0) AS reserved,
                       COALESCE(SUM(incoming), 0) AS incoming,
                       COALESCE(SUM(outgoing), 0) AS outgoing,
                       COUNT(CASE WHEN (physical - unavailable - reserved) <= reorder_level THEN 1 END) AS low_stock,
                       %s AS valuation
                FROM warehouse_inventory_positions
                WHERE %s
                """.formatted(valExpr, scope.condition("warehouse_id")))
                .params(scope.parameters())
                .query(InvAgg.class)
                .single();

        long pendingTransfers = db.sql("""
                SELECT COUNT(*) FROM stock_transfers
                WHERE status IN ('PENDING_APPROVAL','APPROVED','DISPATCHED','IN_TRANSIT','RECEIVED')
                  AND %s AND %s
                """.formatted(scope.condition("source_id"), scope.condition("destination_id")))
                .params(scope.parameters())
                .query(Long.class)
                .single();

        return new WarehouseMetrics(
                whCounts.total(),
                whCounts.active(),
                inv.skuCount(),
                inv.physical(),
                inv.available(),
                inv.reserved(),
                inv.incoming(),
                inv.outgoing(),
                inv.lowStock(),
                pendingTransfers,
                includeCost && inv.valuation() != null ? inv.valuation().setScale(2, RoundingMode.HALF_UP) : null,
                !includeCost
        );
    }

    private ProcurementMetrics loadProcurementMetrics(
            WarehouseScope scope, boolean canSuppliers, boolean canPo, boolean canGrn) {
        Long activeSuppliers = canSuppliers
                ? db.sql("SELECT COUNT(*) FROM suppliers WHERE status = 'ACTIVE'").query(Long.class).single()
                : null;

        Long draftPo = null;
        Long submittedPo = null;
        Long openPo = null;
        if (canPo) {
            record PoCounts(long draftCount, long submittedCount, long openCount) {}
            PoCounts po = db.sql("""
                    SELECT COUNT(CASE WHEN status = 'DRAFT' THEN 1 END) AS draft_count,
                           COUNT(CASE WHEN status = 'SUBMITTED' THEN 1 END) AS submitted_count,
                           COUNT(CASE WHEN status IN ('APPROVED','PARTIALLY_RECEIVED') THEN 1 END) AS open_count
                    FROM purchase_orders
                    WHERE %s
                    """.formatted(scope.condition("warehouse_id")))
                    .params(scope.parameters())
                    .query(PoCounts.class)
                    .single();
            draftPo = po.draftCount();
            submittedPo = po.submittedCount();
            openPo = po.openCount();
        }

        Long draftGrns = null;
        Long postedGrns30 = null;
        if (canGrn) {
            record GrnCounts(long draftCount, long posted30) {}
            var params = new HashMap<String, Object>(scope.parameters());
            params.put("since", LocalDate.now().minusDays(30));
            GrnCounts grn = db.sql("""
                    SELECT COUNT(CASE WHEN status = 'DRAFT' THEN 1 END) AS draft_count,
                           COUNT(CASE WHEN status = 'POSTED' AND received_date >= :since THEN 1 END) AS posted30
                    FROM goods_receipt_notes
                    WHERE %s
                    """.formatted(scope.condition("warehouse_id")))
                    .params(params)
                    .query(GrnCounts.class)
                    .single();
            draftGrns = grn.draftCount();
            postedGrns30 = grn.posted30();
        }

        return new ProcurementMetrics(activeSuppliers, draftPo, submittedPo, openPo, draftGrns, postedGrns30);
    }

    private CommercialMetrics loadCommercialMetrics(
            WarehouseScope scope, boolean canCustomers, boolean canQuotes, boolean canSalesOrders) {
        Long activeCustomers = canCustomers
                ? db.sql("SELECT COUNT(*) FROM customers WHERE status = 'ACTIVE'").query(Long.class).single()
                : null;

        Long openQuotes = null;
        if (canQuotes) {
            openQuotes = db.sql("""
                    SELECT COUNT(*) FROM quotations
                    WHERE status IN ('DRAFT','SENT') AND %s
                    """.formatted(scope.condition("warehouse_id")))
                    .params(scope.parameters())
                    .query(Long.class)
                    .single();
        }

        Long draftSo = null;
        Long confirmedSo = null;
        Long shipped30 = null;
        BigDecimal revenue30 = null;
        if (canSalesOrders) {
            record SoCounts(long draftCount, long confirmedCount, long shipped30, BigDecimal revenue30) {}
            var params = new HashMap<String, Object>(scope.parameters());
            params.put("since", LocalDate.now().minusDays(30));
            SoCounts so = db.sql("""
                    SELECT COUNT(CASE WHEN status = 'DRAFT' THEN 1 END) AS draft_count,
                           COUNT(CASE WHEN status IN ('CONFIRMED','PARTIALLY_SHIPPED') THEN 1 END) AS confirmed_count,
                           COUNT(CASE WHEN status IN ('SHIPPED','DELIVERED') AND order_date >= :since THEN 1 END) AS shipped30,
                           COALESCE(SUM(CASE WHEN status <> 'CANCELLED' AND order_date >= :since THEN total_amount ELSE 0 END), 0) AS revenue30
                    FROM sales_orders
                    WHERE %s
                    """.formatted(scope.condition("warehouse_id")))
                    .params(params)
                    .query(SoCounts.class)
                    .single();
            draftSo = so.draftCount();
            confirmedSo = so.confirmedCount();
            shipped30 = so.shipped30();
            revenue30 = so.revenue30().setScale(2, RoundingMode.HALF_UP);
        }

        return new CommercialMetrics(activeCustomers, openQuotes, draftSo, confirmedSo, shipped30, revenue30);
    }

    private ProjectMetrics loadProjectMetrics(JwtAuthenticationToken auth) {
        boolean projectAll = Authz.has(auth, "project.all");
        List<Long> projectIds = Authz.longListClaim(auth, "project_ids");
        String projectFilter = projectAll
                ? "1 = 1"
                : (projectIds.isEmpty() ? "manager_subject = :projectActor"
                        : "(manager_subject = :projectActor OR id IN (:projectIds))");

        var params = new HashMap<String, Object>();
        params.put("projectActor", auth.getName());
        if (!projectIds.isEmpty()) {
            params.put("projectIds", projectIds);
        }

        record ProjAgg(long total, long active, long completed) {}
        ProjAgg proj = db.sql("""
                SELECT COUNT(*) AS total,
                       COUNT(CASE WHEN status NOT IN ('COMPLETED','CANCELLED') THEN 1 END) AS active,
                       COUNT(CASE WHEN status = 'COMPLETED' THEN 1 END) AS completed
                FROM projects
                WHERE %s
                """.formatted(projectFilter))
                .params(params)
                .query(ProjAgg.class)
                .single();

        long activeReservations = db.sql("""
                SELECT COUNT(*) FROM stock_reservations r
                JOIN projects p ON p.id = r.project_id
                WHERE r.status = 'ACTIVE'
                  AND r.expires_at > UTC_TIMESTAMP(6)
                  AND %s
                """.formatted(projectAll ? "1 = 1" : (projectIds.isEmpty()
                        ? "p.manager_subject = :projectActor"
                        : "(p.manager_subject = :projectActor OR p.id IN (:projectIds))")))
                .params(params)
                .query(Long.class)
                .single();

        return new ProjectMetrics(proj.total(), proj.active(), proj.completed(), activeReservations);
    }

    private CatalogMetrics loadCatalogMetrics() {
        return db.sql("""
                SELECT (SELECT COUNT(*) FROM categories) AS categories,
                       (SELECT COUNT(*) FROM products) AS products,
                       (SELECT COUNT(*) FROM product_variants) AS variants
                """).query(CatalogMetrics.class).single();
    }

    private List<RecentMovement> loadRecentMovements(WarehouseScope scope) {
        return db.sql("""
                SELECT m.id, w.code AS warehouse_code, w.name AS warehouse_name, l.code AS bin_code,
                       pv.sku, p.name AS material, m.movement_type, m.quantity_delta,
                       m.reference, m.actor, m.occurred_at
                FROM warehouse_stock_movements m
                JOIN warehouse_inventory_positions pos ON pos.id = m.position_id
                JOIN warehouses w ON w.id = pos.warehouse_id
                JOIN warehouse_locations l ON l.id = pos.location_id
                JOIN product_variants pv ON pv.id = pos.variant_id
                JOIN products p ON p.id = pv.product_id
                WHERE %s
                ORDER BY m.occurred_at DESC, m.id DESC
                LIMIT 8
                """.formatted(scope.condition("pos.warehouse_id")))
                .params(scope.parameters())
                .query((r, i) -> new RecentMovement(
                        r.getLong("id"),
                        r.getString("warehouse_code"),
                        r.getString("warehouse_name"),
                        r.getString("bin_code"),
                        r.getString("sku"),
                        r.getString("material"),
                        r.getString("movement_type"),
                        r.getBigDecimal("quantity_delta"),
                        r.getString("reference"),
                        r.getString("actor"),
                        r.getTimestamp("occurred_at").toInstant()
                ))
                .list();
    }
}

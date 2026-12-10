package com.soledify.project;

import com.soledify.warehouse.ProjectReservationInventory;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
class InsightsService {
    record Warehouse(long id, String code, String name) {}
    record Demand(long warehouseId, String warehouse, String warehouseCode, long variantId, String sku,
            String material, String unit, BigDecimal available, BigDecimal incoming, BigDecimal reorderPoint,
            BigDecimal observedDemand, int activeWeeks, LocalDate historyStart, LocalDate historyEnd, int leadDays,
            boolean supplierLeadKnown, ForecastRules.Estimate forecast, ForecastRules.Restock restock, String reason) {}
    record Forecasts(int horizonDays, int historyWeeks, boolean projectDemandVisible, ProjectController.Page<Demand> rows) {}
    record Risk(long id, String code, String name, LocalDate deadline, LocalDate earliestShortage,
            int shortages, int criticalShortages, int delayRiskLines, Long pendingTransfers, Long pendingPurchaseOrders) {}
    record Insights(boolean canForecast, boolean canReadProjects, List<Warehouse> warehouses, int warningDays,
            boolean procurementConnected, ProjectController.Page<Risk> risks) {}
    private record Base(long warehouseId, String warehouse, String warehouseCode, long variantId, String sku, String material,
            String unit, BigDecimal available, BigDecimal incoming, BigDecimal reorderPoint, BigDecimal observedDemand,
            int activeWeeks, BigDecimal lowWeek, BigDecimal highWeek, Integer supplierLeadDays, LocalDate historyEnd) {}

    private static final String OPEN_PROJECTS = "status NOT IN ('COMPLETED','CANCELLED')";
    private static String stock(ProjectController.Access scope) {
        String projectOnlyMaterials = scope == null ? "" : """
                 UNION ALL SELECT DISTINCT preferred_warehouse_id,variant_id,0,0,0 FROM project_material_coverage
                 WHERE preferred_warehouse_id IN (:sites) AND shortage>0 AND project_id IN (SELECT id FROM projects WHERE
                """ + scope.filter() + " AND " + OPEN_PROJECTS + ")";
        return """
                 FROM (
                    SELECT warehouse_id,variant_id,SUM(available) AS available,SUM(incoming) AS incoming,
                        SUM(reorder_point) AS reorder_point
                    FROM (
                        SELECT warehouse_id,variant_id,physical-unavailable-reserved AS available,incoming,reorder_level AS reorder_point
                        FROM warehouse_inventory_positions WHERE warehouse_id IN (:sites)
                """ + projectOnlyMaterials + """
                    ) planning_pairs GROUP BY warehouse_id,variant_id
                 ) s
                 JOIN warehouses w ON w.id=s.warehouse_id
                 JOIN product_variants v ON v.id=s.variant_id
                 JOIN products p ON p.id=v.product_id
                 LEFT JOIN demand_forecasts f ON f.warehouse_id=s.warehouse_id AND f.variant_id=s.variant_id
                 LEFT JOIN material_supplier_lead_times lead_times ON lead_times.warehouse_id=s.warehouse_id
                     AND lead_times.variant_id=s.variant_id
                 WHERE w.active AND LOCATE(:search,CONCAT_WS(' ',v.sku,p.name,w.code,w.name))>0
                """;
    }
    private final JdbcClient db;
    private final ProjectReservationInventory inventory;
    private final ProjectProcurement procurement;
    private final ZoneId planningZone;
    private final int defaultLeadDays;
    private final int warningDays;

    InsightsService(JdbcClient db, ProjectReservationInventory inventory, ProjectProcurement procurement,
            @Value("${SOLEDIFY_READINESS_ZONE:Asia/Kolkata}") String zone,
            @Value("${SOLEDIFY_READINESS_WARNING_DAYS:7}") int warningDays,
            @Value("${SOLEDIFY_PLANNING_DEFAULT_LEAD_DAYS:14}") int defaultLeadDays) {
        if (defaultLeadDays < 1 || defaultLeadDays > 180) throw new IllegalArgumentException("Default lead time must be 1 to 180 days.");
        this.db = db;
        this.inventory = inventory;
        this.procurement = procurement;
        this.planningZone = ZoneId.of(zone);
        this.defaultLeadDays = defaultLeadDays;
        this.warningDays = warningDays;
    }

    Forecasts forecasts(JwtAuthenticationToken auth, Long warehouseId, String search, int horizon, int page, int size) {
        var sites = inventory.visibleWarehouseIds(auth);
        boolean projectAccess = hasProjects(auth);
        if (warehouseId != null) {
            if (!sites.contains(warehouseId)) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Warehouse not found.");
            sites = List.of(warehouseId);
        }
        if (sites.isEmpty()) {
            return new Forecasts(horizon,ForecastRules.HISTORY_WEEKS,projectAccess,new ProjectController.Page<>(List.of(),0,page,size));
        }
        var scope = projectAccess ? ProjectController.Access.from(auth) : null;
        var params = new HashMap<String,Object>();
        if (scope != null) params.putAll(scope.params());
        params.put("sites",sites);
        params.put("search",search);
        String from = stock(scope);
        long total = db.sql("SELECT COUNT(*)" + from).params(params).query(Long.class).single();
        var base = db.sql("""
                 SELECT w.id AS warehouse_id,w.name AS warehouse,w.code AS warehouse_code,v.id AS variant_id,v.sku,
                     p.name AS material,v.inventory_unit AS unit,s.available,s.incoming,s.reorder_point,
                     COALESCE(f.observed_demand,0) AS observed_demand,COALESCE(f.active_weeks,0) AS active_weeks,
                     COALESCE(f.minimum_week,0) AS low_week,COALESCE(f.maximum_week,0) AS high_week,
                     lead_times.lead_time_days AS supplier_lead_days,UTC_DATE() AS history_end
                """ + from + " ORDER BY active_weeks DESC,v.sku,w.code,w.id LIMIT :size OFFSET :offset")
                .params(params).param("size",size).param("offset",(long)page*size)
                .query(Base.class).list();
        var today = LocalDate.now(planningZone);
        var rows = base.stream().map(row -> demand(row,scope,today,horizon)).toList();
        return new Forecasts(horizon,ForecastRules.HISTORY_WEEKS,projectAccess,new ProjectController.Page<>(rows,total,page,size));
    }

    private Demand demand(Base row, ProjectController.Access scope, LocalDate today, int horizon) {
        int leadDays = row.supplierLeadDays() == null ? defaultLeadDays : row.supplierLeadDays();
        var projectDemand = scope == null ? null : db.sql("""
                SELECT COALESCE(SUM(coverage.shortage),0) FROM project_material_coverage coverage
                WHERE coverage.variant_id=:variant AND coverage.preferred_warehouse_id=:warehouse
                    AND coverage.shortage>0 AND coverage.required_by<=:due
                    AND coverage.project_id IN (SELECT id FROM projects WHERE
                """ + scope.filter() + " AND " + OPEN_PROJECTS + ")")
                .params(scope.params()).param("variant",row.variantId()).param("warehouse",row.warehouseId())
                .param("due",today.plusDays(leadDays)).query(BigDecimal.class).single();
        var forecast = ForecastRules.estimate(row.observedDemand(),row.activeWeeks(),row.lowWeek(),row.highWeek(),horizon);
        var restock = ForecastRules.restock(row.observedDemand(),row.activeWeeks(),projectDemand,
                row.available(),row.reorderPoint(),leadDays,row.unit());
        String reason = "Uses the larger of historical demand and visible project shortages due within lead time, plus reorder stock.";
        if (restock.historyDemand() == null) reason = "History is sparse. Uses visible project shortages due within lead time and reorder stock.";
        if (scope == null) reason = restock.historyDemand() == null ? "History is sparse. Uses reorder stock." : "Uses historical demand during lead time and reorder stock.";
        return new Demand(row.warehouseId(),row.warehouse(),row.warehouseCode(),row.variantId(),row.sku(),row.material(),
                row.unit(),row.available(),row.incoming(),row.reorderPoint(),row.observedDemand(),row.activeWeeks(),
                row.historyEnd().minusWeeks(ForecastRules.HISTORY_WEEKS),row.historyEnd().minusDays(1),
                leadDays,row.supplierLeadDays() != null,forecast,restock,reason);
    }

    Insights insights(JwtAuthenticationToken auth, boolean atRiskOnly, int page, int size) {
        var sites = inventory.visibleWarehouseIds(auth);
        boolean warehouseAccess = has(auth,"warehouse.read","warehouse.manage");
        boolean projectAccess = hasProjects(auth);
        var warehouses = sites.isEmpty() ? List.<Warehouse>of()
                : db.sql("SELECT id,code,name FROM warehouses WHERE active AND id IN (:sites) ORDER BY name,id")
                        .param("sites",sites).query(Warehouse.class).list();
        var risks = projectAccess ? risks(ProjectController.Access.from(auth),sites,atRiskOnly,page,size)
                : new ProjectController.Page<Risk>(List.of(),0,page,size);
        return new Insights(warehouseAccess,projectAccess,warehouses,warningDays,true,risks);
    }

    private record RiskRow(long id, String code, String name, LocalDate deadline, LocalDate earliestShortage,
            int shortages, int criticalShortages, int delayRiskLines) {}

    private ProjectController.Page<Risk> risks(ProjectController.Access scope, List<Long> sites,
            boolean atRiskOnly, int page, int size) {
        String from = """
                FROM projects p JOIN project_material_coverage c ON c.project_id=p.id
                WHERE c.shortage>0 AND p.id IN (SELECT id FROM projects WHERE
                """ + scope.filter() + " AND " + OPEN_PROJECTS + ") GROUP BY p.id,p.code,p.name,p.deadline";
        String fields = """
                 SELECT p.id,p.code,p.name,p.deadline,MIN(c.required_by) AS earliest_shortage,
                     COUNT(*) AS shortages,COUNT(CASE WHEN c.critical THEN 1 END) AS critical_shortages,
                     COUNT(CASE WHEN (c.required_by<=:today OR p.deadline<=:horizon
                                 OR (c.critical AND c.required_by<=:horizon)) THEN 1 END) AS delay_risk_lines
                """;
        String query = fields + from + (atRiskOnly ? " HAVING delay_risk_lines>0" : "");
        var params = new HashMap<>(scope.params());
        LocalDate today = LocalDate.now(planningZone);
        params.put("today",today);
        params.put("horizon",today.plusDays(warningDays));
        long total = db.sql("SELECT COUNT(*) FROM (" + query + ") risks").params(params).query(Long.class).single();
        var rows = db.sql(query + " ORDER BY delay_risk_lines DESC,critical_shortages DESC,earliest_shortage,p.id LIMIT :size OFFSET :offset")
                .params(params).param("size",size).param("offset",(long)page*size).query(RiskRow.class).list();
        var results = rows.stream().map(row -> new Risk(row.id(),row.code(),row.name(),row.deadline(),row.earliestShortage(),
                row.shortages(),row.criticalShortages(),row.delayRiskLines(),sites.isEmpty() ? null : pending(row.id(),sites),
                sites.isEmpty() ? null : procurement.pendingOrders(row.id(),sites))).toList();
        return new ProjectController.Page<>(results,total,page,size);
    }

    private long pending(long project, List<Long> sites) {
        return db.sql("""
                SELECT COUNT(DISTINCT t.id)
                FROM stock_transfers t JOIN stock_transfer_items items ON items.transfer_id=t.id
                JOIN warehouse_inventory_positions p ON p.id=items.source_position_id
                JOIN project_material_coverage c ON c.variant_id=p.variant_id
                    AND (c.preferred_warehouse_id IS NULL OR c.preferred_warehouse_id=t.destination_id)
                WHERE c.project_id=:project AND c.shortage>0 AND t.source_id IN (:sites) AND t.destination_id IN (:sites)
                    AND items.quantity>items.received+items.damaged+items.missing
                    AND t.status IN ('PENDING_APPROVAL','APPROVED','DISPATCHED','IN_TRANSIT')
                """).param("project",project).param("sites",sites).query(Long.class).single();
    }

    private static boolean hasProjects(JwtAuthenticationToken auth) {
        return has(auth,"project.read","project.manage");
    }

    private static boolean has(JwtAuthenticationToken auth, String read, String manage) {
        return auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals(read) || a.getAuthority().equals(manage));
    }
}

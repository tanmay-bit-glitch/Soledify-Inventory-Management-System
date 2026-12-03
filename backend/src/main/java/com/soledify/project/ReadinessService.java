package com.soledify.project;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
class ReadinessService {
    private static final String LINES = """
            SELECT coverage.id,coverage.variant_id,coverage.preferred_warehouse_id,v.sku,p.name AS material,v.inventory_unit AS unit,
                coverage.required_quantity,coverage.dispatched_quantity,coverage.outstanding,coverage.valid_reserved,
                coverage.shortage,coverage.readiness_weight,coverage.required_by,coverage.critical
            FROM project_material_coverage coverage JOIN product_variants v ON v.id=coverage.variant_id
            JOIN products p ON p.id=v.product_id WHERE coverage.project_id=:project
            """;

    record Material(long id, long variantId, Long preferredWarehouseId, String sku, String material, String unit,
            BigDecimal requiredQuantity, BigDecimal dispatchedQuantity, BigDecimal outstanding, BigDecimal validReserved,
            BigDecimal shortage, BigDecimal readinessWeight, LocalDate requiredBy, boolean critical) {
        ReadinessMath.Line coverage() {
            return new ReadinessMath.Line(outstanding,validReserved,readinessWeight,shortage);
        }
        public BigDecimal getPercent() {
            return ReadinessMath.displayedPercent(ReadinessMath.coverage(coverage()),shortage.signum() == 0);
        }
    }

    record MaterialStatus(Material material, boolean delayRisk) {}
    record Summary(ReadinessMath.Status status, BigDecimal percent, int materialLines, int fulfilledLines,
            int shortageLines, int criticalShortages, int delayRiskLines, int warningDays) {}
    record Report(Summary summary, ProjectController.Page<MaterialStatus> materials) {}

    private final JdbcClient db;
    private final ZoneId zone;
    private final int warningDays;

    ReadinessService(JdbcClient db, @Value("${SOLEDIFY_READINESS_ZONE:Asia/Kolkata}") String zone,
            @Value("${SOLEDIFY_READINESS_WARNING_DAYS:7}") int warningDays) {
        if (warningDays < 0) throw new IllegalArgumentException("Readiness warning days must be nonnegative.");
        this.db = db;
        this.zone = ZoneId.of(zone);
        this.warningDays = warningDays;
    }

    Report report(ProjectController.Project project, boolean shortages, boolean criticalOnly, int page, int size) {
        var rows = db.sql(LINES + " ORDER BY coverage.critical DESC,coverage.required_by,coverage.id")
                .param("project",project.id()).query(Material.class).list();
        LocalDate today = LocalDate.now(zone);
        boolean open = project.status() != ProjectController.Status.CANCELLED && project.status() != ProjectController.Status.COMPLETED;
        var states = rows.stream().map(line -> new MaterialStatus(line,open && ReadinessMath.atRisk(line.shortage(),
                line.critical(),line.requiredBy(),project.deadline(),today,warningDays))).toList();
        int shortageLines = 0;
        int criticalShortages = 0;
        int fulfilled = 0;
        int atRisk = 0;
        for (var state : states) {
            var line = state.material();
            if (line.shortage().signum() > 0) {
                shortageLines++;
                if (line.critical()) criticalShortages++;
            }
            if (line.outstanding().signum() == 0) fulfilled++;
            if (state.delayRisk()) atRisk++;
        }
        var result = ReadinessMath.summarize(rows.stream().map(Material::coverage).toList(),atRisk > 0);
        var summary = new Summary(result.status(),result.percent(),rows.size(),fulfilled,shortageLines,criticalShortages,atRisk,warningDays);
        var filtered = states.stream().filter(state -> !shortages || state.material().shortage().signum() > 0)
                .filter(state -> !criticalOnly || state.material().critical()).toList();
        var slice = filtered.stream().skip((long)page*size).limit(size).toList();
        return new Report(summary,new ProjectController.Page<>(slice,filtered.size(),page,size));
    }

    Material material(long project, long line) {
        return db.sql(LINES + " AND coverage.id=:line").param("project",project).param("line",line).query(Material.class)
                .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"BOM item not found."));
    }

    boolean isReady(long project) {
        return db.sql("""
                SELECT COUNT(*)>0 AND COUNT(CASE WHEN shortage>0 THEN 1 END)=0
                FROM project_material_coverage WHERE project_id=:project
                """).param("project",project).query(Boolean.class).single();
    }

    // Called under the same project lock as the BOM or reservation mutation.
    void refreshProjectStatus(long project) {
        int downgraded = db.sql("""
                UPDATE projects SET status='MATERIAL_PROCUREMENT',version=version+1
                WHERE id=:project AND status='MATERIAL_READY'
                  AND (NOT EXISTS (SELECT 1 FROM project_material_coverage WHERE project_id=:project)
                       OR EXISTS (SELECT 1 FROM project_material_coverage WHERE project_id=:project AND shortage>0))
                """).param("project",project).update();
        if (downgraded == 1) {
            db.sql("INSERT INTO project_activity (project_id,actor,detail) VALUES (:project,'system',:detail)")
                    .param("project",project).param("detail","Changed status to MATERIAL_PROCUREMENT after material coverage fell.")
                    .update();
        }
    }

    record Counts(long ready, long shortages, BigDecimal percent) {}

    Counts counts(String scope, java.util.Map<String,Object> parameters) {
        // Round each aggregate only after applying its per-line weights.
        var facts = db.sql("""
                SELECT p.id, c.outstanding,c.valid_reserved,c.readiness_weight,c.shortage
                FROM projects p LEFT JOIN project_material_coverage c ON c.project_id=p.id
                WHERE p.status NOT IN ('COMPLETED','CANCELLED') AND p.id IN (SELECT id FROM projects WHERE
                """ + scope + ") ORDER BY p.id").params(parameters)
                .query((row,index) -> new ProjectLine(row.getLong("id"), row.getBigDecimal("outstanding") == null ? null :
                        new ReadinessMath.Line(row.getBigDecimal("outstanding"), row.getBigDecimal("valid_reserved"),
                            row.getBigDecimal("readiness_weight"),row.getBigDecimal("shortage")))).list();
        var groups = new java.util.LinkedHashMap<Long,List<ReadinessMath.Line>>();
        for (var fact : facts) {
            var lines = groups.computeIfAbsent(fact.project(),key -> new java.util.ArrayList<>());
            if (fact.line() != null) lines.add(fact.line());
        }
        long ready = 0;
        long withShortage = 0;
        BigDecimal total = BigDecimal.ZERO;
        int measured = 0;
        for (var lines : groups.values()) {
            if (lines.isEmpty()) continue;
            measured++;
            var result = ReadinessMath.summarize(lines,false);
            if (result.status() == ReadinessMath.Status.READY) ready++;
            else withShortage++;
            total = total.add(result.percent());
        }
        return new Counts(ready,withShortage,measured == 0 ? null
                : total.divide(BigDecimal.valueOf(measured),2,java.math.RoundingMode.HALF_UP));
    }

    private record ProjectLine(long project, ReadinessMath.Line line) {}
}

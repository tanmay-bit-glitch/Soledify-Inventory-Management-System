package com.soledify.audit;

import static com.soledify.audit.AuditModels.*;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.soledify.warehouse.WarehouseScope;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class AuditService {
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final JdbcClient db;
    private final ObjectMapper json;

    AuditService(JdbcClient db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    @Transactional(readOnly = true)
    AuditPage list(
            int page,
            int size,
            String category,
            String action,
            String actor,
            String entityType,
            String outcome,
            Long warehouseId,
            Long projectId,
            Instant from,
            Instant to,
            String search,
            WarehouseScope scope,
            boolean projectAll,
            List<Long> projectIds) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(100, size));
        long offset = (long) safePage * safeSize;

        if (warehouseId != null) {
            scope.requireAccess(warehouseId);
        }
        if (projectId != null && !projectAll) {
            boolean directClaim = projectIds != null && projectIds.contains(projectId);
            boolean managesProject = !directClaim && Boolean.TRUE.equals(db.sql(
                    "SELECT EXISTS (SELECT 1 FROM projects WHERE id = :id AND manager_subject = :actor)")
                    .param("id", projectId)
                    .param("actor", scope.actor())
                    .query(Boolean.class)
                    .single());
            if (!directClaim && !managesProject) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Project not found.");
            }
        }

        var params = new HashMap<String, Object>(scope.parameters());
        params.put("category", cleanUpper(category));
        params.put("action", cleanUpper(action));
        params.put("actor", clean(actor));
        params.put("entityType", cleanUpper(entityType));
        params.put("outcome", cleanUpper(outcome));
        params.put("warehouseId", warehouseId);
        params.put("projectId", projectId);
        params.put("from", from == null ? null : Timestamp.from(from));
        params.put("to", to == null ? null : Timestamp.from(to));
        params.put("search", search == null ? "" : search.strip());
        params.put("limit", safeSize);
        params.put("offset", offset);
        params.put("currentActor", scope.actor());
        if (projectIds != null && !projectIds.isEmpty()) {
            params.put("projectIds", projectIds);
        }

        String scopeClause;
        if (scope.all() && projectAll) {
            scopeClause = "1 = 1";
        } else {
            String whCheck = scope.all() ? "1 = 1" : "(warehouse_id IS NULL OR " + scope.condition("warehouse_id") + ")";
            String projAccess = (projectIds == null || projectIds.isEmpty())
                    ? "p.manager_subject = :currentActor"
                    : "(p.manager_subject = :currentActor OR p.id IN (:projectIds))";
            String projCheck = projectAll
                    ? "1 = 1"
                    : "(project_id IS NULL OR EXISTS (SELECT 1 FROM projects p WHERE p.id = project_id AND " + projAccess + "))";
            // Non-global callers cannot access unscoped (NULL warehouse and NULL project) system/auth/master events.
            scopeClause = whCheck + " AND " + projCheck + " AND (warehouse_id IS NOT NULL OR project_id IS NOT NULL)";
        }

        String whereClause = """
                WHERE %s
                  AND (:category IS NULL OR category = :category)
                  AND (:action IS NULL OR action = :action)
                  AND (:actor IS NULL OR actor_subject = :actor)
                  AND (:entityType IS NULL OR entity_type = :entityType)
                  AND (:outcome IS NULL OR outcome = :outcome)
                  AND (:warehouseId IS NULL OR warehouse_id = :warehouseId)
                  AND (:projectId IS NULL OR project_id = :projectId)
                  AND (:from IS NULL OR occurred_at >= :from)
                  AND (:to IS NULL OR occurred_at <= :to)
                  AND (:search = '' OR LOCATE(:search, CONCAT_WS(' ', actor_subject, category, action, entity_type, entity_id, outcome, detail)) > 0)
                """.formatted(scopeClause);

        long total = db.sql("SELECT COUNT(*) FROM audit_logs " + whereClause)
                .params(params)
                .query(Long.class)
                .single();

        List<AuditEventView> items = db.sql("""
                SELECT id, event_id, occurred_at, actor_subject, category, action,
                       entity_type, entity_id, warehouse_id, project_id, outcome, detail, metadata
                FROM audit_logs
                """ + whereClause + """
                ORDER BY occurred_at DESC, id DESC
                LIMIT :limit OFFSET :offset
                """)
                .params(params)
                .query((r, i) -> new AuditEventView(
                        r.getLong("id"),
                        r.getString("event_id"),
                        r.getTimestamp("occurred_at").toInstant(),
                        r.getString("actor_subject"),
                        r.getString("category"),
                        r.getString("action"),
                        r.getString("entity_type"),
                        r.getString("entity_id"),
                        r.getObject("warehouse_id", Long.class),
                        r.getObject("project_id", Long.class),
                        r.getString("outcome"),
                        r.getString("detail"),
                        parseMetadata(r.getString("metadata"))
                ))
                .list();

        return new AuditPage(items, total, safePage, safeSize);
    }

    private Map<String, Object> parseMetadata(String raw) {
        if (raw == null || raw.isBlank()) {
            return Map.of();
        }
        try {
            Map<String, Object> parsed = json.readValue(raw, MAP_TYPE);
            return SpringSecurityAuditPublisher.sanitizeMap(parsed);
        } catch (Exception ignored) {
            return Map.of();
        }
    }

    private static String clean(String v) {
        return (v == null || v.isBlank()) ? null : v.strip();
    }

    private static String cleanUpper(String v) {
        return (v == null || v.isBlank()) ? null : v.strip().toUpperCase();
    }
}

package com.soledify.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Publishes audit events to Spring's in-process event bus, emits sanitized structured logs,
 * and persists sanitized audit records into V15 {@code audit_logs}.
 */
@Component
class SpringSecurityAuditPublisher implements AuditEventPublisher {
    private static final Logger LOG = LoggerFactory.getLogger(SpringSecurityAuditPublisher.class);
    private static final List<String> SENSITIVE_KEYS = List.of(
            "password", "token", "secret", "authorization", "hash", "credential", "private", "signing");

    private final ApplicationEventPublisher events;
    private final JdbcClient db;
    private final ObjectMapper json;

    SpringSecurityAuditPublisher(ApplicationEventPublisher events) {
        this.events = events;
        this.db = null;
        this.json = null;
    }

    @Autowired
    SpringSecurityAuditPublisher(
            ApplicationEventPublisher events,
            ObjectProvider<JdbcClient> dbProvider,
            ObjectProvider<ObjectMapper> jsonProvider) {
        this.events = events;
        this.db = dbProvider.getIfAvailable();
        this.json = jsonProvider.getIfAvailable(ObjectMapper::new);
    }

    @Override
    public void publish(SecurityAuditEvent event) {
        Map<String, Object> sanitizedMeta = sanitizeMap(event.metadata());
        events.publishEvent(event);
        LOG.info("AUDIT eventId={} occurredAt={} category={} action={} outcome={} actor={} entityType={} entityId={} detail={} meta={}",
                event.eventId(),
                event.occurredAt(),
                event.category(),
                event.action(),
                event.outcome(),
                event.actorSubject(),
                event.entityType(),
                event.entityId(),
                event.detail(),
                sanitizedMeta);

        if (db != null) {
            persist(event, sanitizedMeta);
        }
    }

    private void persist(SecurityAuditEvent event, Map<String, Object> sanitizedMeta) {
        Long warehouseId = extractLong(sanitizedMeta, "warehouseId", "sourceWarehouseId", "destinationWarehouseId");
        Long projectId = extractLong(sanitizedMeta, "projectId");
        String metadataJson = toJson(sanitizedMeta);

        db.sql("""
                INSERT INTO audit_logs
                    (event_id, occurred_at, actor_subject, category, action, entity_type, entity_id,
                     warehouse_id, project_id, outcome, detail, metadata)
                VALUES
                    (:eventId, :occurredAt, :actor, :category, :action, :entityType, :entityId,
                     :warehouseId, :projectId, :outcome, :detail, :metadata)
                """)
                .param("eventId", event.eventId().toString())
                .param("occurredAt", Timestamp.from(event.occurredAt()))
                .param("actor", clip(event.actorSubject(), 160, "system"))
                .param("category", clip(event.category(), 64, "SYSTEM"))
                .param("action", clip(event.action(), 80, "UNKNOWN"))
                .param("entityType", clip(event.entityType(), 80, "UNKNOWN"))
                .param("entityId", clip(event.entityId(), 120, "-"))
                .param("warehouseId", warehouseId)
                .param("projectId", projectId)
                .param("outcome", clip(event.outcome(), 32, "INFO"))
                .param("detail", clip(event.detail(), 500, ""))
                .param("metadata", metadataJson)
                .update();
    }

    private String toJson(Map<String, Object> sanitizedMeta) {
        if (sanitizedMeta == null || sanitizedMeta.isEmpty()) {
            return null;
        }
        try {
            ObjectMapper mapper = json != null ? json : new ObjectMapper();
            return mapper.writeValueAsString(sanitizedMeta);
        } catch (JsonProcessingException ignored) {
            return "{}";
        }
    }

    static Map<String, Object> sanitizeMap(Map<String, Object> raw) {
        if (raw == null || raw.isEmpty()) {
            return Map.of();
        }
        var out = new LinkedHashMap<String, Object>();
        for (var entry : raw.entrySet()) {
            String key = entry.getKey();
            if (key == null) continue;
            if (isSensitiveKey(key)) {
                out.put(key, "[REDACTED]");
            } else {
                out.put(key, sanitizeValue(entry.getValue()));
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Object sanitizeValue(Object value) {
        if (value == null) return null;
        if (value instanceof Map<?, ?> nested) {
            var copy = new LinkedHashMap<String, Object>();
            for (var e : nested.entrySet()) {
                if (e.getKey() != null) {
                    copy.put(String.valueOf(e.getKey()), entryValue(String.valueOf(e.getKey()), e.getValue()));
                }
            }
            return copy;
        }
        if (value instanceof Collection<?> col) {
            return col.stream().map(SpringSecurityAuditPublisher::sanitizeValue).toList();
        }
        return value;
    }

    private static Object entryValue(String key, Object value) {
        return isSensitiveKey(key) ? "[REDACTED]" : sanitizeValue(value);
    }

    private static boolean isSensitiveKey(String key) {
        String lower = key.toLowerCase(Locale.ROOT);
        for (String s : SENSITIVE_KEYS) {
            if (lower.contains(s)) return true;
        }
        return false;
    }

    private static Long extractLong(Map<String, Object> meta, String... keys) {
        if (meta == null) return null;
        for (String key : keys) {
            Object v = meta.get(key);
            if (v instanceof Number num && num.longValue() > 0) {
                return num.longValue();
            }
            if (v instanceof String str && !str.isBlank()) {
                try {
                    long parsed = Long.parseLong(str.strip());
                    if (parsed > 0) return parsed;
                } catch (NumberFormatException ignored) {
                    // ignore non-numeric metadata identifiers
                }
            }
        }
        return null;
    }

    private static String clip(String val, int max, String fallback) {
        if (val == null || val.isBlank()) return fallback;
        String trimmed = val.strip();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }
}

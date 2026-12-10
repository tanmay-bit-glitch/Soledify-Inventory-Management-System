package com.soledify.audit;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Immutable representation of an auditable security or RBAC administration event.
 */
public record SecurityAuditEvent(
        UUID eventId,
        Instant occurredAt,
        String actorSubject,
        String category,
        String action,
        String entityType,
        String entityId,
        String outcome,
        String detail,
        Map<String, Object> metadata) {

    public static SecurityAuditEvent of(
            String actorSubject,
            String category,
            String action,
            String entityType,
            String entityId,
            String outcome,
            String detail,
            Map<String, Object> metadata) {
        return new SecurityAuditEvent(
                UUID.randomUUID(),
                Instant.now(),
                actorSubject == null || actorSubject.isBlank() ? "anonymous" : actorSubject,
                category,
                action,
                entityType,
                entityId,
                outcome,
                detail,
                metadata == null ? Map.of() : Map.copyOf(metadata));
    }
}

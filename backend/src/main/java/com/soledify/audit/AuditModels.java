package com.soledify.audit;

import java.time.Instant;
import java.util.List;
import java.util.Map;

final class AuditModels {
    private AuditModels() {}

    record AuditEventView(
            long id,
            String eventId,
            Instant occurredAt,
            String actorSubject,
            String category,
            String action,
            String entityType,
            String entityId,
            Long warehouseId,
            Long projectId,
            String outcome,
            String detail,
            Map<String, Object> metadata
    ) {}

    record AuditPage(
            List<AuditEventView> items,
            long total,
            int page,
            int size
    ) {}
}

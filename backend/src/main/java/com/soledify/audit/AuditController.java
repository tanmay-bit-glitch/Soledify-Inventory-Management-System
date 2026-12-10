package com.soledify.audit;

import static com.soledify.audit.AuditModels.*;

import com.soledify.shared.Authz;
import com.soledify.warehouse.WarehouseScope;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/audit-events")
@Tag(name = "Audit Logs")
@SecurityRequirement(name = "warehouseBearer")
class AuditController {
    private final AuditService service;

    AuditController(AuditService service) {
        this.service = service;
    }

    @GetMapping
    AuditPage list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String actor,
            @RequestParam(required = false) String entityType,
            @RequestParam(required = false) String outcome,
            @RequestParam(required = false) Long warehouseId,
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "") String search,
            JwtAuthenticationToken auth) {
        // DEC-12 remains unresolved: keep audit retrieval strictly gated to SUPER_ADMIN (roles.manage) or explicit audit.read.
        Authz.requireAny(auth, "Audit read permission is required.", "audit.read", "roles.manage");
        boolean projectAll = Authz.has(auth, "project.all");
        var projectIds = Authz.longListClaim(auth, "project_ids");
        return service.list(
                page, size, category, action, actor, entityType, outcome,
                warehouseId, projectId, from, to, search,
                WarehouseScope.from(auth), projectAll, projectIds);
    }
}

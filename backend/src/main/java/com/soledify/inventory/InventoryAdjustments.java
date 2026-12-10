package com.soledify.inventory;

import com.soledify.audit.AuditEventPublisher;
import com.soledify.audit.SecurityAuditEvent;
import com.soledify.catalog.UnitRules;
import com.soledify.warehouse.WarehouseScope;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Validated
@RequestMapping("/api/inventory/adjustments")
class InventoryAdjustments {
    enum Reason { CYCLE_COUNT, DAMAGE_WRITEOFF, OPENING_BALANCE, STOCK_RECONCILIATION }
    enum Status { PENDING, APPROVED, REJECTED }

    record Proposal(@Positive long positionId, @NotNull @Digits(integer=13, fraction=3) BigDecimal quantityDelta,
            boolean unavailableAdjustment, @NotNull Reason reason, @NotBlank @Size(max=120) String reference) {}

    record Request(long id, long positionId, long warehouseId, long locationId, long variantId, String sku,
            String warehouseCode, String bin, BigDecimal quantityDelta, boolean unavailableAdjustment,
            Reason reason, String reference, Status status, String createdBy, String decidedBy) {}

    private static final String SELECT = """
            SELECT a.id, a.position_id, p.warehouse_id, p.location_id, p.variant_id, v.sku, w.code AS warehouse_code,
                l.code AS bin, a.quantity_delta, a.unavailable_adjustment, a.reason_code AS reason, a.reference,
                a.status, a.created_by, a.decided_by
            FROM stock_adjustment_requests a
            JOIN warehouse_inventory_positions p ON p.id=a.position_id
            JOIN product_variants v ON v.id=p.variant_id
            JOIN warehouses w ON w.id=p.warehouse_id
            JOIN warehouse_locations l ON l.id=p.location_id
            """;

    private final JdbcClient db;
    private final InventoryRepository repository;
    private final InventoryStockService stock;
    private final AuditEventPublisher audit;

    InventoryAdjustments(JdbcClient db, InventoryRepository repository, InventoryStockService stock, AuditEventPublisher audit) {
        this.db = db;
        this.repository = repository;
        this.stock = stock;
        this.audit = audit;
    }

    @GetMapping
    @Transactional(readOnly=true)
    List<Request> requests(JwtAuthenticationToken auth) {
        var scope = WarehouseScope.from(auth);
        boolean canApprove = auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("inventory.adjust.approve"));
        return db.sql(SELECT + " WHERE " + scope.condition("p.warehouse_id")
                + " AND (:canApprove OR a.created_by=:actor) ORDER BY (a.status='PENDING') DESC, a.id DESC LIMIT 100")
                .params(scope.parameters()).param("canApprove",canApprove).param("actor",scope.actor())
                .query(Request.class).list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Request propose(JwtAuthenticationToken auth, @RequestHeader("Idempotency-Key") UUID requestKey,
            @Valid @RequestBody Proposal proposal) {
        var scope = WarehouseScope.from(auth);
        var position = repository.findPositionView(proposal.positionId(), false)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Stock position not found."));
        scope.requireAccess(position.warehouseId());
        if (!UnitRules.isValidQuantity(position.unit(), proposal.quantityDelta().abs())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a nonzero quantity valid for the stock unit.");
        }
        String reference = proposal.reference().strip();
        boolean created;
        try {
            db.sql("""
                    INSERT INTO stock_adjustment_requests
                        (position_id, quantity_delta, unavailable_adjustment, reason_code, reference, request_key, created_by)
                    VALUES (:position, :delta, :unavailable, :reason, :reference, :key, :actor)
                    """).param("position",proposal.positionId()).param("delta",proposal.quantityDelta())
                    .param("unavailable",proposal.unavailableAdjustment()).param("reason",proposal.reason().name())
                    .param("reference",reference).param("key",requestKey.toString()).param("actor",scope.actor()).update();
            created = true;
        } catch (DuplicateKeyException existing) {
            created = false;
        }
        var request = db.sql(SELECT + " WHERE a.created_by=:actor AND a.request_key=:key FOR UPDATE OF a")
                .param("actor",scope.actor()).param("key",requestKey.toString()).query(Request.class).single();
        if (request.positionId() != proposal.positionId() || request.quantityDelta().compareTo(proposal.quantityDelta()) != 0
                || request.unavailableAdjustment() != proposal.unavailableAdjustment() || request.reason() != proposal.reason()
                || !request.reference().equals(reference)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The request key was already used for a different adjustment.");
        }
        if (created) publish(request, scope.actor(), "STOCK_ADJUSTMENT_REQUESTED");
        return request;
    }

    @PostMapping("/{id}/approve")
    @Transactional
    Request approve(JwtAuthenticationToken auth, @PathVariable @Positive long id) {
        return decide(auth, id, Status.APPROVED);
    }

    @PostMapping("/{id}/reject")
    @Transactional
    Request reject(JwtAuthenticationToken auth, @PathVariable @Positive long id) {
        return decide(auth, id, Status.REJECTED);
    }

    private Request decide(JwtAuthenticationToken auth, long id, Status decision) {
        var scope = WarehouseScope.from(auth);
        var request = db.sql(SELECT + " WHERE a.id=:id FOR UPDATE OF a").param("id",id).query(Request.class)
                .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Adjustment not found."));
        scope.requireAccess(request.warehouseId());
        if (scope.actor().equals(request.createdBy())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A different operator must review the adjustment.");
        }
        if (request.status() == decision) return request;
        if (request.status() != Status.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This adjustment has already been reviewed.");
        }
        if (decision == Status.APPROVED) {
            stock.adjustStock(new InventoryModels.AdjustCommand(
                    request.warehouseId(), request.locationId(), request.variantId(), request.quantityDelta(),
                    request.unavailableAdjustment(), request.reference(), scope.actor(), "STOCK_ADJUSTMENT",
                    Long.toString(id), request.reason().name(), "stock-adjustment:" + id));
        }
        db.sql("""
                UPDATE stock_adjustment_requests SET status=:status, decided_by=:actor, decided_at=CURRENT_TIMESTAMP(6)
                WHERE id=:id
                """).param("status",decision.name()).param("actor",scope.actor()).param("id",id).update();
        publish(request, scope.actor(), "STOCK_ADJUSTMENT_" + decision.name());
        return db.sql(SELECT + " WHERE a.id=:id").param("id",id).query(Request.class).single();
    }

    private void publish(Request request, String actor, String action) {
        audit.publish(SecurityAuditEvent.of(actor, "INVENTORY", action, "STOCK_ADJUSTMENT", Long.toString(request.id()),
                "SUCCESS", "Stock adjustment " + request.reference(),
                Map.of("warehouseId",request.warehouseId(),"variantId",request.variantId(),"reasonCode",request.reason().name())));
    }
}

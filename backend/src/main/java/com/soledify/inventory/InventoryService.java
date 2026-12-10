package com.soledify.inventory;

import static com.soledify.inventory.InventoryModels.*;

import com.soledify.audit.AuditEventPublisher;
import com.soledify.audit.SecurityAuditEvent;
import com.soledify.catalog.UnitRules;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

/**
 * Authoritative transactional implementation of {@link InventoryStockService} and
 * permission/scope-enforced inventory read operations.
 */
@Service
class InventoryService implements InventoryStockService {
    private static final BigDecimal MAX_QUANTITY = new BigDecimal("9999999999999.999");
    private static final BigDecimal MAX_COST = new BigDecimal("99999999999999.99");

    record Scope(boolean all, List<Long> warehouseIds, boolean includeCost, String actor) {
        static Scope from(JwtAuthenticationToken auth) {
            boolean hasAll = auth.getAuthorities().stream()
                    .anyMatch(a -> "warehouse.all".equals(a.getAuthority()));
            boolean costAllowed = auth.getAuthorities().stream()
                    .anyMatch(a -> "inventory.cost.read".equals(a.getAuthority()));
            Object claim = auth.getToken().getClaims().get("warehouse_ids");
            List<Long> ids = claim instanceof Collection<?> items
                    ? items.stream()
                            .filter(v -> v instanceof Integer || v instanceof Long)
                            .map(v -> ((Number) v).longValue())
                            .filter(id -> id > 0)
                            .distinct()
                            .toList()
                    : List.of();
            return new Scope(hasAll, ids, costAllowed, auth.getName());
        }

        boolean canAccess(long warehouseId) {
            return all || warehouseIds.contains(warehouseId);
        }

        String condition(String column) {
            if (all) {
                return "1 = 1";
            }
            return warehouseIds.isEmpty() ? "1 = 0" : column + " IN (:scopeWarehouseIds)";
        }

        Map<String, Object> parameters() {
            return all || warehouseIds.isEmpty() ? Map.of() : Map.of("scopeWarehouseIds", warehouseIds);
        }
    }

    private final InventoryRepository repository;
    private final AuditEventPublisher audit;

    InventoryService(InventoryRepository repository, AuditEventPublisher audit) {
        this.repository = repository;
        this.audit = audit;
    }

    @Override
    @Transactional
    public StockMutationResult receiveStock(ReceiptCommand command) {
        if (command == null) {
            throw invalid("Receipt command is required.");
        }
        String reference = normalizeReference(command.reference());
        String actor = normalizeActor(command.actor());
        BigDecimal accepted = nonNegativeDecimal(command.acceptedQuantity(), "acceptedQuantity");
        BigDecimal damaged = nonNegativeDecimal(command.damagedQuantity(), "damagedQuantity");
        BigDecimal totalReceived = accepted.add(damaged);
        if (totalReceived.signum() <= 0) {
            throw invalid("Receipt total quantity (accepted + damaged) must be positive.");
        }
        MovementType acceptedType = command.acceptedMovementType() == null
                ? MovementType.RECEIPT
                : command.acceptedMovementType();
        if (acceptedType != MovementType.RECEIPT && acceptedType != MovementType.TRANSFER_IN) {
            throw invalid("Accepted receipt movement type must be RECEIPT or TRANSFER_IN.");
        }
        BigDecimal unitCost = normalizeMoney(command.unitCost(), "unitCost");
        BigDecimal reorder = normalizeNonNegativeStockScale(command.reorderLevel(), "reorderLevel");

        lockAndValidateActiveWarehouses(List.of(command.warehouseId()));
        validateBinLocation(command.warehouseId(), command.locationId());
        var variant = requireVariant(command.variantId());
        if (accepted.signum() > 0) {
            validateUnitQuantity(variant.inventoryUnit(), accepted, "acceptedQuantity");
        }
        if (damaged.signum() > 0) {
            validateUnitQuantity(variant.inventoryUnit(), damaged, "damagedQuantity");
        }

        repository.ensurePositionExists(command.warehouseId(), command.locationId(), command.variantId(), unitCost, reorder);
        var pos = repository.lockPositionByKey(command.warehouseId(), command.locationId(), command.variantId())
                .orElseThrow(() -> conflict("Unable to lock target stock position."));

        if (repository.applyReceiptBalance(pos.id(), totalReceived, damaged) != 1) {
            throw conflict("Unable to apply receipt to inventory position " + pos.id() + ".");
        }

        List<Long> movementIds = new ArrayList<>(2);
        if (accepted.signum() > 0) {
            movementIds.add(repository.insertMovement(pos.id(), acceptedType.name(), accepted, reference, actor));
        }
        if (damaged.signum() > 0) {
            movementIds.add(repository.insertMovement(pos.id(), MovementType.GRN_DAMAGED.name(), damaged, reference, actor));
        }

        audit.publish(SecurityAuditEvent.of(
                actor, "INVENTORY", "STOCK_RECEIVED", "INVENTORY_POSITION", Long.toString(pos.id()), "SUCCESS",
                "Recorded stock receipt.",
                Map.of("warehouseId", command.warehouseId(), "variantId", command.variantId(),
                        "accepted", accepted.toPlainString(), "damaged", damaged.toPlainString(), "reference", reference)));

        return mutationResult(pos.id(), movementIds);
    }

    @Override
    @Transactional
    public StockMutationResult issueStock(IssueCommand command) {
        if (command == null) {
            throw invalid("Issue command is required.");
        }
        String reference = normalizeReference(command.reference());
        String actor = normalizeActor(command.actor());
        if (command.movementType() == null || !MovementType.isOutboundIssueType(command.movementType())) {
            throw invalid("Issue movementType must be SALE or DISPATCH.");
        }
        BigDecimal qty = positiveDecimal(command.quantity(), "quantity");

        lockAndValidateActiveWarehouses(List.of(command.warehouseId()));
        validateBinLocation(command.warehouseId(), command.locationId());
        var variant = requireVariant(command.variantId());
        validateUnitQuantity(variant.inventoryUnit(), qty, "quantity");

        var pos = repository.lockPositionByKey(command.warehouseId(), command.locationId(), command.variantId())
                .orElseThrow(() -> conflict("Insufficient available stock: no stock position exists at the requested bin."));
        if (repository.applyIssueBalance(pos.id(), qty) != 1) {
            throw conflict("Insufficient available stock at position " + pos.id() + ".");
        }

        long moveId = repository.insertMovement(pos.id(), command.movementType().name(), qty.negate(), reference, actor);
        audit.publish(SecurityAuditEvent.of(
                actor, "INVENTORY", "STOCK_ISSUED", "INVENTORY_POSITION", Long.toString(pos.id()), "SUCCESS",
                "Recorded outbound stock issue.",
                Map.of("warehouseId", command.warehouseId(), "variantId", command.variantId(),
                        "movementType", command.movementType().name(), "quantity", qty.toPlainString(), "reference", reference)));

        return mutationResult(pos.id(), List.of(moveId));
    }

    @Override
    @Transactional
    public StockMutationResult adjustStock(AdjustCommand command) {
        if (command == null) {
            throw invalid("Adjustment command is required.");
        }
        String reference = normalizeReference(command.reference());
        String actor = normalizeActor(command.actor());
        BigDecimal delta = command.quantityDelta();
        if (delta == null || delta.signum() == 0) {
            throw invalid("Adjustment quantityDelta must be non-zero.");
        }
        BigDecimal absDelta = delta.abs();
        validateScaleAndBounds(absDelta, "quantityDelta");

        lockAndValidateActiveWarehouses(List.of(command.warehouseId()));
        validateBinLocation(command.warehouseId(), command.locationId());
        var variant = requireVariant(command.variantId());
        validateUnitQuantity(variant.inventoryUnit(), absDelta, "quantityDelta");

        InventoryRepository.PositionLockRow pos;
        if (delta.signum() > 0) {
            repository.ensurePositionExists(
                    command.warehouseId(), command.locationId(), command.variantId(), BigDecimal.ZERO, BigDecimal.ZERO);
            pos = repository.lockPositionByKey(command.warehouseId(), command.locationId(), command.variantId())
                    .orElseThrow(() -> conflict("Unable to lock stock position."));
        } else {
            pos = repository.lockPositionByKey(command.warehouseId(), command.locationId(), command.variantId())
                    .orElseThrow(() -> conflict("Cannot reduce stock on a non-existent position."));
        }

        int updated = command.unavailableAdjustment()
                ? repository.applyUnavailableAdjustment(pos.id(), delta)
                : repository.applyPhysicalAdjustment(pos.id(), delta);
        if (updated != 1) {
            throw conflict("Adjustment violates stock balance invariants (available/reserved/unavailable bounds).");
        }

        String moveType = delta.signum() > 0 ? MovementType.ADJUSTMENT_IN.name() : MovementType.ADJUSTMENT_OUT.name();
        long moveId = repository.insertMovement(pos.id(), moveType, delta, reference, actor);

        audit.publish(SecurityAuditEvent.of(
                actor, "INVENTORY", "STOCK_ADJUSTED", "INVENTORY_POSITION", Long.toString(pos.id()), "SUCCESS",
                "Recorded stock balance adjustment.",
                Map.of("warehouseId", command.warehouseId(), "variantId", command.variantId(),
                        "delta", delta.toPlainString(), "unavailableAdjustment", command.unavailableAdjustment(),
                        "reference", reference)));

        return mutationResult(pos.id(), List.of(moveId));
    }

    @Override
    @Transactional
    public InventoryPositionView reserveStock(ReserveCommand command) {
        if (command == null || command.delta() == null || command.delta().signum() == 0) {
            throw invalid("Reservation delta must be non-zero.");
        }
        String actor = normalizeActor(command.actor());
        var key = repository.findPositionKey(command.positionId())
                .orElseThrow(() -> notFound("Stock position not found."));
        // Positive reservations require an active warehouse; releases/cancellations/expiry may compensate inactive sites.
        lockAndValidateWarehouses(List.of(key.warehouseId()), command.delta().signum() > 0);
        var pos = repository.lockPositionById(command.positionId())
                .orElseThrow(() -> notFound("Stock position not found."));
        var variant = requireVariant(pos.variantId());
        validateUnitQuantity(variant.inventoryUnit(), command.delta().abs(), "delta");

        if (repository.applyReservationDelta(pos.id(), command.delta()) != 1) {
            throw conflict("The stock position does not have enough available stock for this reservation change.");
        }

        String action = command.delta().signum() > 0 ? "STOCK_RESERVED" : "STOCK_RESERVATION_RELEASED";
        audit.publish(SecurityAuditEvent.of(
                actor, "INVENTORY", action, "INVENTORY_POSITION", Long.toString(pos.id()), "SUCCESS",
                "Updated reserved quantity.",
                Map.of("delta", command.delta().toPlainString(), "variantId", pos.variantId())));

        return repository.findPositionView(pos.id(), false)
                .orElseThrow(() -> notFound("Stock position not found."));
    }

    @Override
    @Transactional
    public StockMutationResult consumeReservedStock(ConsumeReservedCommand command) {
        if (command == null) {
            throw invalid("Consume-reserved command is required.");
        }
        String reference = normalizeReference(command.reference());
        String actor = normalizeActor(command.actor());
        MovementType moveType = command.movementType() == null
                ? MovementType.PROJECT_DISPATCH
                : command.movementType();
        if (moveType.isDefaultPositive()) {
            throw invalid("Consuming reserved stock requires an outbound movement type.");
        }
        BigDecimal qty = positiveDecimal(command.quantity(), "quantity");

        var key = repository.findPositionKey(command.positionId())
                .orElseThrow(() -> notFound("Stock position not found."));
        lockAndValidateActiveWarehouses(List.of(key.warehouseId()));
        var pos = repository.lockPositionById(command.positionId())
                .orElseThrow(() -> notFound("Stock position not found."));
        var variant = requireVariant(pos.variantId());
        validateUnitQuantity(variant.inventoryUnit(), qty, "quantity");

        if (repository.applyConsumeReserved(pos.id(), qty) != 1) {
            throw conflict("Insufficient eligible reserved stock at position " + pos.id() + ".");
        }

        long moveId = repository.insertMovement(pos.id(), moveType.name(), qty.negate(), reference, actor);
        audit.publish(SecurityAuditEvent.of(
                actor, "INVENTORY", "STOCK_RESERVED_CONSUMED", "INVENTORY_POSITION", Long.toString(pos.id()), "SUCCESS",
                "Consumed reserved stock with movement.",
                Map.of("movementType", moveType.name(), "quantity", qty.toPlainString(), "reference", reference)));

        return mutationResult(pos.id(), List.of(moveId));
    }

    @Override
    @Transactional
    public InventoryPositionView reserveForTransfer(TransferReserveCommand command) {
        if (command == null || command.delta() == null || command.delta().signum() == 0) {
            throw invalid("Transfer reservation delta must be non-zero.");
        }
        String actor = normalizeActor(command.actor());
        var key = repository.findPositionKey(command.positionId())
                .orElseThrow(() -> notFound("Stock position not found."));
        // Transfer approval requires active warehouse; cancelling an APPROVED transfer can release holds even if inactive.
        lockAndValidateWarehouses(List.of(key.warehouseId()), command.delta().signum() > 0);
        var pos = repository.lockPositionById(command.positionId())
                .orElseThrow(() -> notFound("Stock position not found."));
        var variant = requireVariant(pos.variantId());
        validateUnitQuantity(variant.inventoryUnit(), command.delta().abs(), "delta");

        if (repository.applyTransferReserveDelta(pos.id(), command.delta()) != 1) {
            throw conflict("Insufficient stock or changed transfer reservation at position " + pos.id() + ".");
        }
        audit.publish(SecurityAuditEvent.of(
                actor, "INVENTORY", "TRANSFER_STOCK_RESERVED", "INVENTORY_POSITION", Long.toString(pos.id()), "SUCCESS",
                "Updated outgoing transfer hold.", Map.of("delta", command.delta().toPlainString())));

        return repository.findPositionView(pos.id(), false)
                .orElseThrow(() -> notFound("Stock position not found."));
    }

    @Override
    @Transactional
    public StockMutationResult dispatchTransfer(TransferDispatchCommand command) {
        if (command == null) {
            throw invalid("Transfer dispatch command is required.");
        }
        String reference = normalizeReference(command.reference());
        String actor = normalizeActor(command.actor());
        BigDecimal qty = positiveDecimal(command.quantity(), "quantity");

        var sourceKey = repository.findPositionKey(command.sourcePositionId())
                .orElseThrow(() -> notFound("Source stock position not found."));
        if (sourceKey.warehouseId() == command.destinationWarehouseId()
                && sourceKey.locationId() == command.destinationLocationId()) {
            throw invalid("Transfer destination bin must differ from source bin.");
        }
        lockAndValidateActiveWarehouses(List.of(sourceKey.warehouseId(), command.destinationWarehouseId()));
        validateBinLocation(command.destinationWarehouseId(), command.destinationLocationId());
        var variant = requireVariant(sourceKey.variantId());
        validateUnitQuantity(variant.inventoryUnit(), qty, "quantity");

        var source = repository.lockPositionById(sourceKey.id())
                .orElseThrow(() -> notFound("Source stock position not found."));
        if (repository.applyTransferDispatch(source.id(), qty) != 1) {
            throw conflict("Insufficient reserved/outgoing stock for transfer dispatch at position " + source.id() + ".");
        }
        repository.upsertIncomingPosition(
                command.destinationWarehouseId(), command.destinationLocationId(), source.variantId(), qty, source.unitCost());

        long moveId = repository.insertMovement(source.id(), MovementType.TRANSFER_OUT.name(), qty.negate(), reference, actor);
        audit.publish(SecurityAuditEvent.of(
                actor, "INVENTORY", "STOCK_TRANSFER_DISPATCHED", "INVENTORY_POSITION", Long.toString(source.id()), "SUCCESS",
                "Dispatched transfer stock.",
                Map.of("destinationWarehouseId", command.destinationWarehouseId(), "quantity", qty.toPlainString(), "reference", reference)));

        return mutationResult(source.id(), List.of(moveId));
    }

    @Override
    @Transactional
    public StockMutationResult receiveTransfer(TransferReceiveCommand command) {
        if (command == null) {
            throw invalid("Transfer receive command is required.");
        }
        String reference = normalizeReference(command.reference());
        String actor = normalizeActor(command.actor());
        BigDecimal received = nonNegativeDecimal(command.receivedQuantity(), "receivedQuantity");
        BigDecimal damaged = nonNegativeDecimal(command.damagedQuantity(), "damagedQuantity");
        BigDecimal missing = nonNegativeDecimal(command.missingQuantity(), "missingQuantity");
        BigDecimal accounted = received.add(damaged).add(missing);
        if (accounted.signum() <= 0) {
            throw invalid("Transfer receipt must account for positive quantity.");
        }

        var sourceKey = repository.findPositionKey(command.sourcePositionId())
                .orElseThrow(() -> notFound("Source stock position not found."));
        if (sourceKey.warehouseId() == command.destinationWarehouseId()
                && sourceKey.locationId() == command.destinationLocationId()) {
            throw invalid("Transfer destination bin must differ from source bin.");
        }
        // In-transit transfers already left source; allow receiving even if a warehouse became inactive while in transit.
        lockAndValidateWarehouses(List.of(sourceKey.warehouseId(), command.destinationWarehouseId()), false);
        validateBinLocation(command.destinationWarehouseId(), command.destinationLocationId());
        var variant = requireVariant(sourceKey.variantId());
        if (received.signum() > 0) {
            validateUnitQuantity(variant.inventoryUnit(), received, "receivedQuantity");
        }
        if (damaged.signum() > 0) {
            validateUnitQuantity(variant.inventoryUnit(), damaged, "damagedQuantity");
        }
        if (missing.signum() > 0) {
            validateUnitQuantity(variant.inventoryUnit(), missing, "missingQuantity");
        }

        var dest = repository.lockPositionByKey(
                        command.destinationWarehouseId(), command.destinationLocationId(), sourceKey.variantId())
                .orElseThrow(() -> conflict("Destination no longer holds expected in-transit stock."));

        BigDecimal physicalAdd = received.add(damaged);
        if (repository.applyTransferReceive(dest.id(), accounted, physicalAdd, damaged) != 1) {
            throw conflict("Destination no longer holds expected incoming stock quantity.");
        }

        List<Long> movementIds = new ArrayList<>(2);
        if (received.signum() > 0) {
            movementIds.add(repository.insertMovement(dest.id(), MovementType.TRANSFER_IN.name(), received, reference, actor));
        }
        if (damaged.signum() > 0) {
            movementIds.add(repository.insertMovement(dest.id(), MovementType.TRANSFER_DAMAGED.name(), damaged, reference, actor));
        }

        audit.publish(SecurityAuditEvent.of(
                actor, "INVENTORY", "STOCK_TRANSFER_RECEIVED", "INVENTORY_POSITION", Long.toString(dest.id()), "SUCCESS",
                "Received transfer stock at destination.",
                Map.of("received", received.toPlainString(), "damaged", damaged.toPlainString(),
                        "missing", missing.toPlainString(), "reference", reference)));

        return mutationResult(dest.id(), movementIds);
    }

    @Override
    @Transactional
    public void validateAvailableForTransfer(long sourceWarehouseId, long positionId, BigDecimal quantity) {
        BigDecimal qty = positiveDecimal(quantity, "quantity");
        lockAndValidateActiveWarehouses(List.of(sourceWarehouseId));
        var pos = repository.lockPositionById(positionId).orElse(null);
        if (pos == null || pos.warehouseId() != sourceWarehouseId) {
            throw invalid("Select a source stock position at the source warehouse.");
        }
        var variant = requireVariant(pos.variantId());
        validateUnitQuantity(variant.inventoryUnit(), qty, "quantity");
        BigDecimal available = pos.physical().subtract(pos.unavailable()).subtract(pos.reserved());
        if (qty.compareTo(available) > 0) {
            throw conflict("Insufficient available stock at source position " + positionId + ".");
        }
    }

    @Transactional(readOnly = true)
    List<PermittedWarehouse> permittedWarehouses(Scope scope) {
        return repository.listPermittedWarehouses(scope);
    }

    @Transactional(readOnly = true)
    InventorySummaryView summary(Scope scope, Long warehouseId) {
        if (warehouseId != null && (!scope.canAccess(warehouseId) || !repository.warehouseExists(warehouseId))) {
            throw notFound("Warehouse not found.");
        }
        return repository.summarizeInventory(scope, warehouseId);
    }

    @Transactional(readOnly = true)
    Page<InventoryPositionView> listPositions(
            Scope scope,
            Long warehouseId,
            Long locationId,
            Long variantId,
            Long categoryId,
            String search,
            boolean lowStockOnly,
            int page,
            int size) {
        if (warehouseId != null && (!scope.canAccess(warehouseId) || !repository.warehouseExists(warehouseId))) {
            throw notFound("Warehouse not found.");
        }
        if (locationId != null) {
            var loc = repository.findLocation(locationId).orElseThrow(() -> notFound("Location not found."));
            if (!scope.canAccess(loc.warehouseId()) || (warehouseId != null && loc.warehouseId() != warehouseId)) {
                throw notFound("Location not found.");
            }
        }
        long total = repository.countPositions(scope, warehouseId, locationId, variantId, categoryId, search, lowStockOnly);
        var items = repository.listPositions(scope, warehouseId, locationId, variantId, categoryId, search, lowStockOnly, page, size);
        return new Page<>(items, total, page, size);
    }

    @Transactional(readOnly = true)
    VariantAvailabilitySummary variantAvailability(Scope scope, long variantId) {
        var variant = repository.findVariant(variantId).orElseThrow(() -> notFound("Product variant not found."));
        var positions = repository.listVariantPositions(scope, variantId);
        BigDecimal totalPhysical = BigDecimal.ZERO;
        BigDecimal totalReserved = BigDecimal.ZERO;
        BigDecimal totalUnavailable = BigDecimal.ZERO;
        BigDecimal totalAvailable = BigDecimal.ZERO;
        BigDecimal totalIncoming = BigDecimal.ZERO;
        BigDecimal totalOutgoing = BigDecimal.ZERO;
        String materialName = "";
        for (var pos : positions) {
            totalPhysical = totalPhysical.add(pos.physical());
            totalReserved = totalReserved.add(pos.reserved());
            totalUnavailable = totalUnavailable.add(pos.unavailable());
            totalAvailable = totalAvailable.add(pos.available());
            totalIncoming = totalIncoming.add(pos.incoming());
            totalOutgoing = totalOutgoing.add(pos.outgoing());
            if (materialName.isEmpty()) {
                materialName = pos.materialName();
            }
        }
        return new VariantAvailabilitySummary(
                variant.id(),
                variant.sku(),
                materialName,
                variant.inventoryUnit(),
                totalPhysical,
                totalReserved,
                totalUnavailable,
                totalAvailable,
                totalIncoming,
                totalOutgoing,
                positions);
    }

    @Transactional(readOnly = true)
    Page<StockMovementView> listMovements(
            Scope scope,
            Long warehouseId,
            Long locationId,
            Long variantId,
            String movementType,
            String search,
            LocalDate fromDate,
            LocalDate toDate,
            int page,
            int size) {
        if (warehouseId != null && !scope.canAccess(warehouseId)) {
            throw notFound("Warehouse not found.");
        }
        if (locationId != null) {
            var loc = repository.findLocation(locationId).orElseThrow(() -> notFound("Location not found."));
            if (!scope.canAccess(loc.warehouseId())) {
                throw notFound("Location not found.");
            }
        }
        String validatedType = null;
        if (StringUtils.hasText(movementType)) {
            try {
                validatedType = MovementType.valueOf(movementType.strip().toUpperCase(Locale.ROOT)).name();
            } catch (IllegalArgumentException error) {
                throw invalid("Unsupported movementType filter.");
            }
        }
        Instant fromInstant = fromDate == null ? null : fromDate.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant toInstant = toDate == null ? null : toDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).minusNanos(1).toInstant();
        if (fromInstant != null && toInstant != null && fromInstant.isAfter(toInstant)) {
            throw invalid("fromDate must not be after toDate.");
        }
        long total = repository.countMovements(scope, warehouseId, locationId, variantId, validatedType, search, fromInstant, toInstant);
        var items = repository.listMovements(scope, warehouseId, locationId, variantId, validatedType, search, fromInstant, toInstant, page, size);
        return new Page<>(items, total, page, size);
    }

    private void lockAndValidateActiveWarehouses(List<Long> warehouseIds) {
        lockAndValidateWarehouses(warehouseIds, true);
    }

    private void lockAndValidateWarehouses(List<Long> warehouseIds, boolean requireActive) {
        List<Long> unique = warehouseIds.stream().distinct().sorted().toList();
        var locked = repository.lockWarehousesOrdered(unique);
        if (locked.size() != unique.size()) {
            throw invalid("Referenced warehouse does not exist.");
        }
        if (requireActive && locked.stream().anyMatch(w -> !w.active())) {
            throw conflict("Warehouse is inactive.");
        }
    }

    private void validateBinLocation(long warehouseId, long locationId) {
        var loc = repository.findLocation(locationId)
                .orElseThrow(() -> invalid("Referenced storage location does not exist."));
        if (loc.warehouseId() != warehouseId) {
            throw invalid("Storage location does not belong to warehouse " + warehouseId + ".");
        }
        if (!"BIN".equalsIgnoreCase(loc.kind())) {
            throw invalid("Stock can only be held at a BIN location.");
        }
    }

    private InventoryRepository.VariantInfo requireVariant(long variantId) {
        return repository.findVariant(variantId)
                .orElseThrow(() -> invalid("Referenced product variant does not exist."));
    }

    private StockMutationResult mutationResult(long positionId, List<Long> movementIds) {
        var position = repository.findPositionView(positionId, false)
                .orElseThrow(() -> notFound("Stock position not found."));
        var movements = movementIds.stream()
                .map(id -> repository.findMovementView(id).orElse(null))
                .filter(Objects::nonNull)
                .toList();
        return new StockMutationResult(position, movements);
    }

    private static BigDecimal positiveDecimal(BigDecimal value, String field) {
        if (value == null || value.signum() <= 0) {
            throw invalid(field + " must be greater than zero.");
        }
        validateScaleAndBounds(value, field);
        return value;
    }

    private static BigDecimal nonNegativeDecimal(BigDecimal value, String field) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value.signum() < 0) {
            throw invalid(field + " must be zero or positive.");
        }
        validateScaleAndBounds(value, field);
        return value;
    }

    private static void validateScaleAndBounds(BigDecimal value, String field) {
        if (Math.max(0, value.stripTrailingZeros().scale()) > 3 || value.compareTo(MAX_QUANTITY) > 0) {
            throw invalid(field + " exceeds DECIMAL(16,3) stock precision bounds.");
        }
    }

    private static BigDecimal normalizeNonNegativeStockScale(BigDecimal value, String field) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value.signum() < 0) {
            throw invalid(field + " must be zero or positive.");
        }
        validateScaleAndBounds(value, field);
        return value;
    }

    private static BigDecimal normalizeMoney(BigDecimal value, String field) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value.signum() < 0 || Math.max(0, value.stripTrailingZeros().scale()) > 2 || value.compareTo(MAX_COST) > 0) {
            throw invalid(field + " must be zero or positive with at most 2 decimal places.");
        }
        return value;
    }

    private static void validateUnitQuantity(String unit, BigDecimal qty, String field) {
        if (!UnitRules.isValidQuantity(unit, qty)) {
            throw invalid("Quantity for unit '" + unit + "' violates precision rules for " + field + ".");
        }
    }

    private static String normalizeReference(String reference) {
        if (!StringUtils.hasText(reference)) {
            throw invalid("Stock movement reference is required.");
        }
        String trimmed = reference.strip();
        if (trimmed.length() > 120) {
            throw invalid("Stock movement reference must not exceed 120 characters.");
        }
        return trimmed;
    }

    private static String normalizeActor(String actor) {
        if (!StringUtils.hasText(actor)) {
            throw invalid("Authenticated actor subject is required.");
        }
        String trimmed = actor.strip();
        if (trimmed.length() > 160) {
            throw invalid("Actor identifier exceeds 160 characters.");
        }
        return trimmed;
    }

    private static ResponseStatusException invalid(String detail) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, detail);
    }

    private static ResponseStatusException conflict(String detail) {
        return new ResponseStatusException(HttpStatus.CONFLICT, detail);
    }

    private static ResponseStatusException notFound(String detail) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, detail);
    }
}

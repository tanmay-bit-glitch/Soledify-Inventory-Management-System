package com.soledify.inventory;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Shared stock DTOs, movement types, and transactional command models for M1 core inventory
 * and future M2/M3 integration.
 */
public final class InventoryModels {
    private InventoryModels() {}

    public enum MovementType {
        RECEIPT(true),
        GRN_DAMAGED(true),
        DISPATCH(false),
        PROJECT_DISPATCH(false),
        SALE(false),
        TRANSFER_OUT(false),
        TRANSFER_IN(true),
        TRANSFER_DAMAGED(true),
        ADJUSTMENT_IN(true),
        ADJUSTMENT_OUT(false),
        REVERSAL(true);

        private final boolean defaultPositive;

        MovementType(boolean defaultPositive) {
            this.defaultPositive = defaultPositive;
        }

        public boolean isDefaultPositive() {
            return defaultPositive;
        }

        public static boolean isOutboundIssueType(MovementType type) {
            return type == SALE || type == DISPATCH;
        }
    }

    public record Page<T>(List<T> items, long total, int page, int size) {}

    public record PermittedWarehouse(long id, String code, String name, boolean active) {}

    public record InventoryPositionView(
            long id,
            long warehouseId,
            String warehouseCode,
            String warehouseName,
            long locationId,
            String locationCode,
            String locationName,
            long variantId,
            String sku,
            String materialName,
            String categoryName,
            String unit,
            BigDecimal physical,
            BigDecimal reserved,
            BigDecimal unavailable,
            BigDecimal available,
            BigDecimal incoming,
            BigDecimal outgoing,
            BigDecimal reorderLevel,
            boolean belowReorder,
            BigDecimal unitCost,
            BigDecimal inventoryValue,
            boolean costRedacted,
            Instant updatedAt) {}

    public record VariantAvailabilitySummary(
            long variantId,
            String sku,
            String materialName,
            String unit,
            BigDecimal totalPhysical,
            BigDecimal totalReserved,
            BigDecimal totalUnavailable,
            BigDecimal totalAvailable,
            BigDecimal totalIncoming,
            BigDecimal totalOutgoing,
            List<InventoryPositionView> positions) {}

    public record InventorySummaryView(
            long warehouseCount,
            long positionCount,
            long distinctVariants,
            BigDecimal totalPhysical,
            BigDecimal totalReserved,
            BigDecimal totalUnavailable,
            BigDecimal totalAvailable,
            long lowStockCount,
            BigDecimal totalInventoryValue,
            boolean costRedacted) {}

    public record StockMovementView(
            long id,
            long positionId,
            long warehouseId,
            String warehouseCode,
            String warehouseName,
            long locationId,
            String locationCode,
            long variantId,
            String sku,
            String materialName,
            String unit,
            String movementType,
            BigDecimal quantityDelta,
            String reference,
            String actor,
            Instant occurredAt,
            @JsonInclude(JsonInclude.Include.NON_NULL) String sourceType,
            @JsonInclude(JsonInclude.Include.NON_NULL) String sourceId,
            @JsonInclude(JsonInclude.Include.NON_NULL) String reasonCode,
            @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal beforePhysical,
            @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal afterPhysical,
            @JsonInclude(JsonInclude.Include.NON_NULL) String requestKey) {
        public StockMovementView(
                long id,
                long positionId,
                long warehouseId,
                String warehouseCode,
                String warehouseName,
                long locationId,
                String locationCode,
                long variantId,
                String sku,
                String materialName,
                String unit,
                String movementType,
                BigDecimal quantityDelta,
                String reference,
                String actor,
                Instant occurredAt) {
            this(id, positionId, warehouseId, warehouseCode, warehouseName, locationId, locationCode,
                    variantId, sku, materialName, unit, movementType, quantityDelta, reference, actor, occurredAt,
                    null, null, null, null, null, null);
        }
    }

    public record StockMutationResult(
            InventoryPositionView position,
            List<StockMovementView> movements) {}

    public record ReceiptCommand(
            long warehouseId,
            long locationId,
            long variantId,
            BigDecimal acceptedQuantity,
            BigDecimal damagedQuantity,
            MovementType acceptedMovementType,
            BigDecimal unitCost,
            BigDecimal reorderLevel,
            String reference,
            String actor,
            String sourceType,
            String sourceId,
            String reasonCode,
            String idempotencyKey) {
        public ReceiptCommand(
                long warehouseId,
                long locationId,
                long variantId,
                BigDecimal acceptedQuantity,
                BigDecimal damagedQuantity,
                MovementType acceptedMovementType,
                BigDecimal unitCost,
                BigDecimal reorderLevel,
                String reference,
                String actor) {
            this(warehouseId, locationId, variantId, acceptedQuantity, damagedQuantity,
                    acceptedMovementType, unitCost, reorderLevel, reference, actor,
                    null, null, null, null);
        }
    }

    public record IssueCommand(
            long warehouseId,
            long locationId,
            long variantId,
            BigDecimal quantity,
            MovementType movementType,
            String reference,
            String actor,
            String sourceType,
            String sourceId,
            String reasonCode,
            String idempotencyKey) {
        public IssueCommand(
                long warehouseId,
                long locationId,
                long variantId,
                BigDecimal quantity,
                MovementType movementType,
                String reference,
                String actor) {
            this(warehouseId, locationId, variantId, quantity, movementType, reference, actor,
                    null, null, null, null);
        }
    }

    public record AdjustCommand(
            long warehouseId,
            long locationId,
            long variantId,
            BigDecimal quantityDelta,
            boolean unavailableAdjustment,
            String reference,
            String actor,
            String sourceType,
            String sourceId,
            String reasonCode,
            String idempotencyKey) {
        public AdjustCommand(
                long warehouseId,
                long locationId,
                long variantId,
                BigDecimal quantityDelta,
                boolean unavailableAdjustment,
                String reference,
                String actor) {
            this(warehouseId, locationId, variantId, quantityDelta, unavailableAdjustment, reference, actor,
                    null, null, null, null);
        }
    }

    public record ReserveCommand(
            long positionId,
            BigDecimal delta,
            String actor,
            String sourceType,
            String sourceId,
            String reasonCode,
            String idempotencyKey) {
        public ReserveCommand(long positionId, BigDecimal delta, String actor) {
            this(positionId, delta, actor, null, null, null, null);
        }
    }

    public record ConsumeReservedCommand(
            long positionId,
            BigDecimal quantity,
            MovementType movementType,
            String reference,
            String actor,
            String sourceType,
            String sourceId,
            String reasonCode,
            String idempotencyKey) {
        public ConsumeReservedCommand(
                long positionId,
                BigDecimal quantity,
                MovementType movementType,
                String reference,
                String actor) {
            this(positionId, quantity, movementType, reference, actor, null, null, null, null);
        }
    }

    public record TransferReserveCommand(
            long positionId,
            BigDecimal delta,
            String actor,
            String sourceType,
            String sourceId,
            String reasonCode,
            String idempotencyKey) {
        public TransferReserveCommand(long positionId, BigDecimal delta, String actor) {
            this(positionId, delta, actor, null, null, null, null);
        }
    }

    public record TransferDispatchCommand(
            long sourcePositionId,
            long destinationWarehouseId,
            long destinationLocationId,
            BigDecimal quantity,
            String reference,
            String actor,
            String sourceType,
            String sourceId,
            String reasonCode,
            String idempotencyKey) {
        public TransferDispatchCommand(
                long sourcePositionId,
                long destinationWarehouseId,
                long destinationLocationId,
                BigDecimal quantity,
                String reference,
                String actor) {
            this(sourcePositionId, destinationWarehouseId, destinationLocationId, quantity, reference, actor,
                    null, null, null, null);
        }
    }

    public record TransferReceiveCommand(
            long sourcePositionId,
            long destinationWarehouseId,
            long destinationLocationId,
            BigDecimal receivedQuantity,
            BigDecimal damagedQuantity,
            BigDecimal missingQuantity,
            String reference,
            String actor,
            String sourceType,
            String sourceId,
            String reasonCode,
            String idempotencyKey) {
        public TransferReceiveCommand(
                long sourcePositionId,
                long destinationWarehouseId,
                long destinationLocationId,
                BigDecimal receivedQuantity,
                BigDecimal damagedQuantity,
                BigDecimal missingQuantity,
                String reference,
                String actor) {
            this(sourcePositionId, destinationWarehouseId, destinationLocationId,
                    receivedQuantity, damagedQuantity, missingQuantity, reference, actor,
                    null, null, null, null);
        }
    }
}

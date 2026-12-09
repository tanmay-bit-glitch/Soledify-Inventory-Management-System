package com.soledify.purchase;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

final class PurchaseOrderModels {

    private PurchaseOrderModels() {}

    enum Status {
        DRAFT,
        SUBMITTED,
        APPROVED,
        PARTIALLY_RECEIVED,
        RECEIVED,
        CANCELLED
    }

    record LineInput(
            @NotNull @Positive Long variantId,
            @NotNull @DecimalMin("0.001") BigDecimal quantity,
            @NotNull @DecimalMin("0.01") BigDecimal unitPrice
    ) {}

    record PurchaseOrderInput(
            @NotNull @Positive Long supplierId,
            @Positive Long warehouseId,
            LocalDate expectedDeliveryDate,
            @Size(max = 500) String notes,
            @NotEmpty @Size(max = 100)
            List<@Valid LineInput> items
    ) {}

    record CatalogVariant(
        long id,
        String sku,
        String productName,
        String inventoryUnit,
        String sizeSystem,
        String shoeSize,
        String colour
    ) {}

    record WarehouseOption(
        long id,
        String code,
        String name
    ) {}

    record Line(
            long id,
            long variantId,
            String sku,
            String productName,
            String inventoryUnit,
            String sizeSystem,
            String shoeSize,
            String colour,
            BigDecimal quantity,
            BigDecimal receivedQuantity,
            BigDecimal remainingQuantity,
            BigDecimal unitPrice,
            BigDecimal lineTotal
    ) {}

    record PurchaseOrder(
            long id,
            long supplierId,
            String supplierName,
            Long warehouseId,
            String warehouseName,
            Status status,
            BigDecimal totalAmount,
            LocalDate expectedDeliveryDate,
            String notes,
            String createdBy,
            String submittedBy,
            String approvedBy,
            String cancelledBy,
            Instant supplierAcknowledgedAt,
            LocalDate supplierPromisedDate,
            String supplierNotes,
            Instant createdAt,
            Instant updatedAt,
            List<Line> items
    ) {}
}

package com.soledify.grn;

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

final class GrnModels {
    private GrnModels() {}

    enum Status {
        DRAFT,
        POSTED,
        CANCELLED
    }

    record GrnLineInput(
            @NotNull @Positive Long poItemId,
            @NotNull @DecimalMin("0") BigDecimal receivedQuantity,
            @NotNull @DecimalMin("0") BigDecimal damagedQuantity,
            @NotNull @DecimalMin("0") BigDecimal rejectedQuantity,
            @Size(max = 240) String remarks
    ) {}

    record GrnInput(
            @NotNull @Positive Long purchaseOrderId,
            @NotNull @Positive Long warehouseId,
            @NotNull @Positive Long locationId,
            @Size(max = 80) String supplierInvoiceNo,
            @NotNull LocalDate receivedDate,
            @Size(max = 500) String notes,
            Boolean postImmediately,
            @NotEmpty @Size(max = 100) List<@Valid GrnLineInput> items
    ) {}

    record GrnLine(
            long id,
            long poItemId,
            long variantId,
            String sku,
            String productName,
            String inventoryUnit,
            BigDecimal orderedQuantity,
            BigDecimal receivedQuantity,
            BigDecimal damagedQuantity,
            BigDecimal rejectedQuantity,
            BigDecimal unitPrice,
            BigDecimal lineTotal,
            String remarks
    ) {}

    record Grn(
            long id,
            String grnNumber,
            long purchaseOrderId,
            String poNumber,
            long warehouseId,
            String warehouseCode,
            String warehouseName,
            long locationId,
            String binCode,
            long supplierId,
            String supplierName,
            String supplierInvoiceNo,
            LocalDate receivedDate,
            Status status,
            String notes,
            String receivedBy,
            String postedBy,
            Instant postedAt,
            Instant createdAt,
            BigDecimal totalAcceptedValue,
            List<GrnLine> items
    ) {}

    record BinOption(long id, String code, String name) {}

    record WarehouseWithBins(long id, String code, String name, List<BinOption> bins) {}

    record PendingPoLine(
            long poItemId,
            long variantId,
            String sku,
            String productName,
            String inventoryUnit,
            BigDecimal orderedQuantity,
            BigDecimal receivedQuantity,
            BigDecimal remainingQuantity,
            BigDecimal unitPrice
    ) {}

    record PendingPo(
            long id,
            String poNumber,
            long supplierId,
            String supplierName,
            Long warehouseId,
            String status,
            LocalDate expectedDeliveryDate,
            BigDecimal totalAmount,
            List<PendingPoLine> items
    ) {}
}

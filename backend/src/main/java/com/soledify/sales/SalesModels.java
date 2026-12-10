package com.soledify.sales;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

final class SalesModels {
    private SalesModels() {}

    enum QuotationStatus {
        DRAFT,
        SENT,
        ACCEPTED,
        REJECTED,
        EXPIRED,
        CONVERTED
    }

    enum SalesOrderStatus {
        DRAFT,
        CONFIRMED,
        PARTIALLY_SHIPPED,
        SHIPPED,
        DELIVERED,
        CANCELLED
    }

    record LineInput(
            @NotNull @Positive Long variantId,
            @NotNull @DecimalMin("0.001") BigDecimal quantity,
            @NotNull @DecimalMin("0.01") BigDecimal unitPrice,
            @DecimalMin("0.00") @DecimalMax("100.00") BigDecimal discountPercent,
            @DecimalMin("0.00") @DecimalMax("100.00") BigDecimal taxPercent
    ) {}

    record QuotationInput(
            @NotNull @Positive Long customerId,
            @Positive Long warehouseId,
            @NotNull LocalDate validUntil,
            @Size(max = 500) String notes,
            @NotEmpty @Size(max = 100) List<@Valid LineInput> items
    ) {}

    record SalesOrderInput(
            @NotNull @Positive Long customerId,
            @NotNull @Positive Long warehouseId,
            @NotNull LocalDate orderDate,
            LocalDate expectedDeliveryDate,
            @Size(max = 240) String shippingAddress,
            @Size(max = 500) String notes,
            @Size(max = 160) String salespersonSubject,
            @Size(max = 120) String salespersonName,
            @NotEmpty @Size(max = 100) List<@Valid LineInput> items
    ) {}

    record ShipLineInput(
            @NotNull @Positive Long salesOrderItemId,
            @NotNull @DecimalMin("0.001") BigDecimal quantity
    ) {}

    record ShipInput(
            @Size(max = 120) String reference,
            @Size(max = 500) String notes,
            @NotEmpty @Size(max = 100) List<@Valid ShipLineInput> items
    ) {}

    record ConvertInput(
            @Positive Long warehouseId,
            LocalDate expectedDeliveryDate,
            @Size(max = 240) String shippingAddress
    ) {}

    record CatalogVariant(
            long id,
            String sku,
            String productName,
            String inventoryUnit,
            BigDecimal suggestedPrice,
            BigDecimal availableStock
    ) {}

    record WarehouseOption(long id, String code, String name) {}

    record CustomerOption(long id, String code, String companyName, String address, String status) {}

    record QuoteLine(
            long id,
            long variantId,
            String sku,
            String productName,
            String inventoryUnit,
            BigDecimal quantity,
            BigDecimal unitPrice,
            BigDecimal discountPercent,
            BigDecimal taxPercent,
            BigDecimal lineTotal
    ) {}

    record Quotation(
            long id,
            String quoteNumber,
            long customerId,
            String customerCode,
            String customerName,
            Long warehouseId,
            String warehouseName,
            QuotationStatus status,
            LocalDate validUntil,
            BigDecimal subtotal,
            BigDecimal discountAmount,
            BigDecimal taxAmount,
            BigDecimal totalAmount,
            String notes,
            String createdBy,
            Instant createdAt,
            Instant updatedAt,
            List<QuoteLine> items
    ) {}

    record SalesOrderLine(
            long id,
            long variantId,
            String sku,
            String productName,
            String inventoryUnit,
            BigDecimal quantity,
            BigDecimal fulfilledQuantity,
            BigDecimal remainingQuantity,
            BigDecimal unitPrice,
            BigDecimal discountPercent,
            BigDecimal taxPercent,
            BigDecimal lineTotal
    ) {}

    record SalesOrder(
            long id,
            String orderNumber,
            long customerId,
            String customerCode,
            String customerName,
            Long quotationId,
            String quoteNumber,
            long warehouseId,
            String warehouseCode,
            String warehouseName,
            SalesOrderStatus status,
            LocalDate orderDate,
            LocalDate expectedDeliveryDate,
            BigDecimal subtotal,
            BigDecimal discountAmount,
            BigDecimal taxAmount,
            BigDecimal totalAmount,
            String shippingAddress,
            String notes,
            String salespersonSubject,
            String salespersonName,
            String confirmedBy,
            String cancelledBy,
            String createdBy,
            Instant createdAt,
            Instant updatedAt,
            List<SalesOrderLine> items
    ) {}
}

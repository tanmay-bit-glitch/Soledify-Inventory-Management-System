package com.soledify.portal;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

final class PortalModels {
    private PortalModels() {}

    record PartnerOption(long id, String code, String name) {}

    record PortalInteraction(
            long id,
            String portalType,
            long partnerId,
            String entityType,
            long entityId,
            String action,
            String message,
            String actor,
            Instant createdAt
    ) {}

    // Supplier Portal
    record SupplierProfile(
            long id,
            String companyName,
            String contactPerson,
            String email,
            String phone,
            String address,
            String status
    ) {}

    record SupplierStats(
            long openOrders,
            long completedOrders,
            long totalGrns,
            BigDecimal totalOrderValue
    ) {}

    record SupplierPoLine(
            long id,
            String sku,
            String productName,
            String unit,
            BigDecimal quantity,
            BigDecimal receivedQuantity,
            BigDecimal unitPrice,
            BigDecimal lineTotal
    ) {}

    record SupplierPo(
            long id,
            String poNumber,
            String status,
            String warehouseName,
            BigDecimal totalAmount,
            LocalDate expectedDeliveryDate,
            Instant supplierAcknowledgedAt,
            LocalDate supplierPromisedDate,
            String supplierNotes,
            Instant createdAt,
            List<SupplierPoLine> items
    ) {}

    record SupplierGrn(
            long id,
            String grnNumber,
            String poNumber,
            String warehouseName,
            LocalDate receivedDate,
            String status,
            String supplierInvoiceNo,
            BigDecimal totalAcceptedValue
    ) {}

    record SupplierDashboard(
            boolean scoped,
            List<PartnerOption> suppliers,
            SupplierProfile supplier,
            SupplierStats stats,
            List<SupplierPo> purchaseOrders,
            List<SupplierGrn> grns,
            List<PortalInteraction> interactions
    ) {}

    record AcknowledgeInput(
            @NotNull LocalDate promisedDeliveryDate,
            @Size(max = 500) String note
    ) {}

    record MessageInput(
            @NotBlank @Size(max = 500) String message
    ) {}

    // Customer Portal
    record CustomerProfile(
            long id,
            String code,
            String companyName,
            String contactPerson,
            String email,
            String phone,
            String address,
            String city,
            String taxId,
            BigDecimal creditLimit,
            String status
    ) {}

    record CustomerStats(
            long openQuotations,
            long activeOrders,
            long deliveredOrders,
            BigDecimal totalSpend
    ) {}

    record CustomerItemLine(
            long id,
            String sku,
            String productName,
            String unit,
            BigDecimal quantity,
            BigDecimal fulfilledQuantity,
            BigDecimal unitPrice,
            BigDecimal discountPercent,
            BigDecimal taxPercent,
            BigDecimal lineTotal
    ) {}

    record CustomerQuotation(
            long id,
            String quoteNumber,
            String status,
            LocalDate validUntil,
            BigDecimal totalAmount,
            String notes,
            Instant createdAt,
            List<CustomerItemLine> items
    ) {}

    record CustomerSalesOrder(
            long id,
            String orderNumber,
            String status,
            String warehouseName,
            LocalDate orderDate,
            LocalDate expectedDeliveryDate,
            BigDecimal totalAmount,
            String shippingAddress,
            String notes,
            List<CustomerItemLine> items
    ) {}

    record CustomerDashboard(
            boolean scoped,
            List<PartnerOption> customers,
            CustomerProfile customer,
            CustomerStats stats,
            List<CustomerQuotation> quotations,
            List<CustomerSalesOrder> salesOrders,
            List<PortalInteraction> interactions
    ) {}

    record QuoteResponseInput(
            @NotNull Boolean accept,
            @Size(max = 500) String note
    ) {}
}

package com.soledify.analytics;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

final class AnalyticsModels {
    private AnalyticsModels() {}

    record SupplierPerformance(
            long supplierId,
            String companyName,
            String contactPerson,
            String status,
            long totalOrders,
            long completedOrders,
            long cancelledOrders,
            BigDecimal totalSpend,
            long grnCount,
            BigDecimal onTimeDeliveryRate,
            BigDecimal averageLeadDays,
            BigDecimal qualityAcceptanceRate,
            BigDecimal overallScore,
            String ratingTier
    ) {}

    record EmployeePerformance(
            long employeeId,
            String subject,
            String fullName,
            String email,
            String department,
            String roleTitle,
            BigDecimal salesTarget,
            boolean active,
            long salesOrderCount,
            BigDecimal salesRevenue,
            BigDecimal targetAttainmentPercent,
            long quotationCount,
            long convertedQuotationCount,
            BigDecimal quoteConversionPercent,
            long purchaseOrdersCreated,
            long purchaseOrdersApproved,
            long grnsProcessed,
            BigDecimal totalScore
    ) {}

    record EmployeeInput(
            @NotBlank @Size(max = 160) String subject,
            @NotBlank @Size(max = 120) String fullName,
            @NotBlank @Email @Size(max = 160) String email,
            @NotBlank @Size(max = 80) String department,
            @NotBlank @Size(max = 80) String roleTitle,
            @DecimalMin("0.00") BigDecimal salesTarget,
            Boolean active
    ) {}

    record NamedMetric(
            String label,
            long count,
            @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal value
    ) {}

    record TopProductMetric(long variantId, String sku, String material, BigDecimal unitsSold, BigDecimal revenue) {}

    record TopCustomerMetric(long customerId, String code, String companyName, long orderCount, BigDecimal revenue) {}

    record TrendPoint(LocalDate date, long orderCount, BigDecimal revenue) {}

    record AnalyticsOverview(
            int periodDays,
            Long warehouseId,
            BigDecimal totalSalesRevenue,
            long salesOrderCount,
            BigDecimal averageOrderValue,
            long quotationCount,
            long convertedQuotationCount,
            BigDecimal quoteConversionRate,
            BigDecimal fulfillmentRate,
            BigDecimal procurementSpend,
            @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal totalInventoryValue,
            BigDecimal totalPhysicalUnits,
            BigDecimal totalAvailableUnits,
            BigDecimal totalReservedUnits,
            BigDecimal totalIncomingUnits,
            long lowStockPositions,
            List<NamedMetric> salesByStatus,
            List<NamedMetric> inventoryByCategory,
            List<NamedMetric> inventoryByWarehouse,
            List<NamedMetric> movementBreakdown,
            List<TopProductMetric> topProducts,
            List<TopCustomerMetric> topCustomers,
            List<TrendPoint> salesTrend
    ) {}

    record StockAgingItem(
            long positionId,
            long warehouseId,
            String warehouseCode,
            String warehouseName,
            String binCode,
            long variantId,
            String sku,
            String material,
            String category,
            String unit,
            BigDecimal physical,
            BigDecimal available,
            @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal unitCost,
            @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal stockValue,
            LocalDate lastOutboundDate,
            long daysSinceLastMovement,
            BigDecimal outboundInWindow,
            String classification,
            String recommendation
    ) {}

    record StockAgingReport(
            int slowDays,
            int deadDays,
            BigDecimal slowMaxOutbound,
            long totalPositions,
            long deadCount,
            @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal deadStockValue,
            long slowCount,
            @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal slowStockValue,
            long healthyCount,
            @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal healthyStockValue,
            List<StockAgingItem> items
    ) {}
}

package com.soledify.dashboard;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

final class DashboardModels {
    private DashboardModels() {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record WarehouseMetrics(
            long totalWarehouses,
            long activeWarehouses,
            long skuCount,
            BigDecimal totalPhysicalUnits,
            BigDecimal totalAvailableUnits,
            BigDecimal totalReservedUnits,
            BigDecimal totalIncomingUnits,
            BigDecimal totalOutgoingUnits,
            long lowStockPositions,
            long pendingTransfers,
            BigDecimal totalInventoryValue,
            boolean costRedacted
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ProcurementMetrics(
            Long activeSuppliers,
            Long draftPurchaseOrders,
            Long submittedPurchaseOrders,
            Long openPurchaseOrders,
            Long draftGrns,
            Long postedGrnsLast30Days
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record CommercialMetrics(
            Long activeCustomers,
            Long openQuotations,
            Long draftSalesOrders,
            Long confirmedSalesOrders,
            Long shippedSalesOrdersLast30Days,
            BigDecimal salesRevenueLast30Days
    ) {}

    record ProjectMetrics(
            long totalProjects,
            long activeProjects,
            long completedProjects,
            long activeReservations
    ) {}

    record CatalogMetrics(
            long categories,
            long products,
            long variants
    ) {}

    record RecentMovement(
            long id,
            String warehouseCode,
            String warehouseName,
            String binCode,
            String sku,
            String material,
            String movementType,
            BigDecimal quantityDelta,
            String reference,
            String actor,
            Instant occurredAt
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record DashboardSummary(
            String actor,
            Instant generatedAt,
            boolean warehouseAll,
            boolean costVisible,
            WarehouseMetrics warehouse,
            ProcurementMetrics procurement,
            CommercialMetrics commercial,
            ProjectMetrics projects,
            CatalogMetrics catalog,
            List<RecentMovement> recentMovements
    ) {}
}

package com.soledify.warehouse;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;

final class WarehouseModels {
    private WarehouseModels() {}

    enum CapacityUnit { PALLET_POSITIONS, SQUARE_METRES, CUBIC_METRES }

    enum LocationKind {
        ZONE, RACK, BIN;

        LocationKind parentKind() {
            return switch (this) {
                case ZONE -> null;
                case RACK -> ZONE;
                case BIN -> RACK;
            };
        }
    }

    record WarehouseInput(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9_-]{0,23}") String code,
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Size(max = 240) String address,
            @NotBlank @Size(max = 80) String city,
            @NotBlank @Size(max = 80) String region,
            @NotBlank @Size(max = 20) String postalCode,
            @NotBlank @Size(max = 80) String country,
            @Size(max = 120) String contactName,
            @Email @Size(max = 160) String contactEmail,
            @Pattern(regexp = "[0-9+() .-]*") @Size(max = 32) String contactPhone,
            @Size(max = 160) String managerSubject,
            @Size(max = 120) String managerName,
            CapacityUnit capacityUnit,
            @DecimalMin(value = "0", inclusive = false) @Digits(integer = 11, fraction = 3) BigDecimal capacity,
            @PositiveOrZero @Digits(integer = 11, fraction = 3) BigDecimal usedCapacity,
            @PositiveOrZero Long version) {}

    record Warehouse(
            long id, String code, String name, String address, String city, String region, String postalCode,
            String country, String contactName, String contactEmail, String contactPhone, String managerSubject,
            String managerName, CapacityUnit capacityUnit, BigDecimal capacity, BigDecimal usedCapacity,
            boolean active, long version, Instant createdAt, Instant updatedAt) {
        public BigDecimal getUtilizationPercent() {
            return utilization(capacity, usedCapacity);
        }
    }

    static BigDecimal utilization(BigDecimal capacity, BigDecimal usedCapacity) {
        return capacity == null ? null
                : usedCapacity.multiply(BigDecimal.valueOf(100)).divide(capacity, 1, RoundingMode.HALF_UP);
    }

    record LocationInput(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9_-]{0,23}") String code,
            @NotBlank @Size(max = 120) String name,
            @NotNull LocationKind kind,
            @Positive Long parentId) {}

    record Location(long id, Long parentId, String code, String name, LocationKind kind, Instant createdAt) {}

    record Page<T>(List<T> items, long total, int page, int size) {}

    record PageRequest(int page, int size) {
        long offset() {
            return (long) page * size;
        }
    }

    record InventoryFilter(String search, String category, Long locationId, boolean shortageOnly) {}

    record StockPosition(long id, String sku, String material, String category, long locationId, String location,
            String unit, BigDecimal physical, BigDecimal unavailable, BigDecimal reserved, BigDecimal available,
            BigDecimal incoming, BigDecimal outgoing, BigDecimal reorderLevel,
            @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal inventoryValue) {}

    record Movement(long id, String sku, String material, String location, String type, BigDecimal quantity,
            String unit, String reference, String actor, Instant occurredAt) {}

    record Activity(long id, String action, String actor, String detail, Instant occurredAt) {}

    record StockSummary(@JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal inventoryValue, long materialSkus,
            long reservedSkus, long availableSkus, long incomingSkus, long outgoingSkus,
            long criticalShortages, Long pendingTransfers) {}

    record Overview(long totalWarehouses, long activeWarehouses, BigDecimal averageUtilization,
            long measuredWarehouses, String currency, StockSummary stock, boolean canManage, boolean canCreate,
            boolean developmentData) {}
}

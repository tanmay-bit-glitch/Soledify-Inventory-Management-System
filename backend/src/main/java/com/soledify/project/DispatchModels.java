package com.soledify.project;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

final class DispatchModels {
    private DispatchModels() {}

    enum Status { ALLOCATED, DISPATCHED, CANCELLED }

    record Allocate(@Positive long reservationId, @NotNull @PositiveOrZero Long reservationVersion,
            @NotNull @Positive @Digits(integer=13, fraction=3) BigDecimal quantity) {}

    record DispatchInput(@NotBlank @Size(max=120) String reference, @Size(max=500) String remarks,
            @NotNull @Size(min=1,max=50) List<@NotNull @Valid DispatchLine> items) {}

    record DispatchLine(@Positive long allocationId, @NotNull @Positive @Digits(integer=13, fraction=3) BigDecimal quantity) {}

    record Allocation(long id, long reservationId, long bomId, long positionId, long warehouseId, String warehouse,
            String bin, String sku, String material, String unit, BigDecimal quantity, BigDecimal dispatchedQuantity,
            Status status, String owner, Instant createdAt, String cancelledBy, Instant cancelledAt,
            String cancellationReason, Instant expiresAt) {
        public BigDecimal getRemaining() {
            return status == Status.ALLOCATED ? quantity.subtract(dispatchedQuantity) : BigDecimal.ZERO;
        }
    }

    record Dispatch(long id, long warehouseId, String warehouse, String destination, String reference,
            String remarks, String actor, Instant dispatchedAt) {}

    record Item(long allocationId, String sku, String material, String bin, String unit, BigDecimal quantity) {}

    record Details(Dispatch dispatch, List<Item> items) {}
}

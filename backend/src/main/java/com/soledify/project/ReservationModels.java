package com.soledify.project;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.math.BigDecimal;
import java.time.Instant;

final class ReservationModels {
    private ReservationModels() {}

    enum State { ACTIVE, RELEASED, EXPIRED, CANCELLED, CONSUMED }

    record Create(@Positive long bomItemId, @Positive long positionId,
            @NotNull @Positive @Digits(integer=13,fraction=3) BigDecimal quantity, Instant expiresAt) {}
    record Change(@NotNull @Positive @Digits(integer=13,fraction=3) BigDecimal quantity,
            Instant expiresAt, @NotNull @PositiveOrZero Long version) {}
    record Release(@NotNull @PositiveOrZero Long version) {}
    record Reservation(long id, long projectId, long bomId, long positionId, long warehouseId, String warehouse,
            String bin, String sku, String unit, BigDecimal quantity, State status, String owner, Instant expiresAt,
            long version, Instant createdAt, Instant updatedAt) {}
    record Event(long id, String action, String actor, BigDecimal previousQuantity, BigDecimal activeQuantity,
            Instant previousExpiry, Instant expiresAt, Instant occurredAt) {}
    record Line(long id, long variantId, String sku, String unit, BigDecimal required,
            BigDecimal reserved, BigDecimal dispatched) {
        BigDecimal outstanding() { return required.subtract(reserved).subtract(dispatched); }
    }
}

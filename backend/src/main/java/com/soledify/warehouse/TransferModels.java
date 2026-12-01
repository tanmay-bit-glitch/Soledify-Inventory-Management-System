package com.soledify.warehouse;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

final class TransferModels {
    private TransferModels() {}

    enum Status {
        DRAFT, PENDING_APPROVAL, APPROVED, DISPATCHED, IN_TRANSIT, RECEIVED, COMPLETED, REJECTED, CANCELLED
    }

    enum Action {
        SUBMIT, APPROVE, REJECT, DISPATCH, IN_TRANSIT, RECEIVE, COMPLETE, CANCEL;

        String permission() {
            return switch (this) {
                case SUBMIT, CANCEL -> "transfer.create";
                case APPROVE, REJECT -> "transfer.approve";
                case DISPATCH, IN_TRANSIT -> "transfer.dispatch";
                case RECEIVE, COMPLETE -> "transfer.receive";
            };
        }

        boolean allowedFrom(Status status) {
            return switch (this) {
                case SUBMIT -> status == Status.DRAFT;
                case APPROVE, REJECT -> status == Status.PENDING_APPROVAL;
                case DISPATCH -> status == Status.APPROVED;
                case IN_TRANSIT -> status == Status.DISPATCHED;
                case RECEIVE -> status == Status.IN_TRANSIT;
                case COMPLETE -> status == Status.RECEIVED;
                case CANCEL -> status == Status.DRAFT || status == Status.PENDING_APPROVAL || status == Status.APPROVED;
            };
        }

        Status nextStatus() {
            return switch (this) {
                case SUBMIT -> Status.PENDING_APPROVAL;
                case APPROVE -> Status.APPROVED;
                case REJECT -> Status.REJECTED;
                case DISPATCH -> Status.DISPATCHED;
                case IN_TRANSIT -> Status.IN_TRANSIT;
                case RECEIVE -> Status.RECEIVED;
                case COMPLETE -> Status.COMPLETED;
                case CANCEL -> Status.CANCELLED;
            };
        }
    }

    record DraftInput(@Positive long sourceId, @Positive long destinationId, @Positive long destinationBinId,
            @NotBlank @Size(max = 500) String reason, @NotNull @Size(min = 1, max = 100) List<@NotNull @Valid DraftLine> items) {}

    record DraftLine(@Positive long positionId, @NotNull @Positive @Digits(integer = 13, fraction = 3) BigDecimal quantity) {}

    record ActionInput(@NotBlank @Size(max = 500) String detail) {}

    record ReceiveInput(@NotNull @Size(min = 1, max = 100) List<@NotNull @Valid ReceiptLine> items) {}

    record ReceiptLine(@Positive long itemId,
            @NotNull @PositiveOrZero @Digits(integer = 13, fraction = 3) BigDecimal received,
            @NotNull @PositiveOrZero @Digits(integer = 13, fraction = 3) BigDecimal damaged,
            @NotNull @PositiveOrZero @Digits(integer = 13, fraction = 3) BigDecimal missing) {
        BigDecimal total() {
            return received.add(damaged).add(missing);
        }
    }

    record Transfer(long id, long sourceId, String source, long destinationId, String destination, long destinationBinId,
            String destinationBin, Status status, String reason, String dispatchReference, String createdBy,
            Instant createdAt, Instant updatedAt) {}

    record Item(long id, long sourcePositionId, String sku, String material, String sourceBin, String unit,
            BigDecimal quantity, BigDecimal received, BigDecimal damaged, BigDecimal missing) {
        public BigDecimal getOutstanding() {
            return quantity.subtract(received).subtract(damaged).subtract(missing);
        }
    }

    record Event(String action, String actor, String detail, Instant occurredAt) {}

    record Receipt(long id, String actor, Instant occurredAt, List<ReceiptLine> items) {}

    record Detail(Transfer transfer, List<Item> items, List<Event> events, List<Receipt> receipts, List<Action> actions) {}
}

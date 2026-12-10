package com.soledify.inventory;

import static com.soledify.inventory.InventoryModels.*;

import java.math.BigDecimal;

/**
 * Authoritative transactional inventory contract for M1 core stock and future M2/M3 integration.
 * All mutating operations participate in the caller's Spring JDBC transaction (Propagation.REQUIRED)
 * so domain rows, stock balances, and movement entries commit or roll back atomically.
 */
public interface InventoryStockService {

    StockMutationResult receiveStock(ReceiptCommand command);

    StockMutationResult issueStock(IssueCommand command);

    /**
     * Low-level balance adjustment primitive. Remains service-only (unexposed on HTTP)
     * until DEC-01 approval thresholds and workflow rules are decided.
     */
    StockMutationResult adjustStock(AdjustCommand command);

    InventoryPositionView reserveStock(ReserveCommand command);

    StockMutationResult consumeReservedStock(ConsumeReservedCommand command);

    InventoryPositionView reserveForTransfer(TransferReserveCommand command);

    StockMutationResult dispatchTransfer(TransferDispatchCommand command);

    StockMutationResult receiveTransfer(TransferReceiveCommand command);

    /**
     * Locks the active source warehouse and position row for transfer draft/submit validation
     * without mutating stock balances.
     */
    void validateAvailableForTransfer(long sourceWarehouseId, long positionId, BigDecimal quantity);
}

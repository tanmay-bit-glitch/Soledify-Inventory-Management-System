package com.soledify.warehouse;

import com.soledify.inventory.InventoryModels;
import com.soledify.inventory.InventoryStockService;
import java.math.BigDecimal;
import org.springframework.stereotype.Repository;

/**
 * Thin M3 transfer-to-inventory adapter delegating all stock balance mutations and movements
 * to Member 1's shared transactional {@link InventoryStockService}.
 */
@Repository
class LocalTransferInventory implements TransferInventory {
    private final InventoryStockService stockService;

    LocalTransferInventory(InventoryStockService stockService) {
        this.stockService = stockService;
    }

    @Override
    public void checkAvailable(long sourceId, long positionId, BigDecimal quantity) {
        stockService.validateAvailableForTransfer(sourceId, positionId, quantity);
    }

    @Override
    public void reserve(long positionId, BigDecimal quantity, String actor) {
        stockService.reserveForTransfer(new InventoryModels.TransferReserveCommand(positionId, quantity, actor));
    }

    @Override
    public void release(long positionId, BigDecimal quantity, String actor) {
        stockService.reserveForTransfer(new InventoryModels.TransferReserveCommand(positionId, quantity.negate(), actor));
    }

    @Override
    public void dispatch(long positionId, long destinationId, long destinationBinId, BigDecimal quantity,
            String reference, String actor) {
        stockService.dispatchTransfer(new InventoryModels.TransferDispatchCommand(
                positionId, destinationId, destinationBinId, quantity, reference, actor));
    }

    @Override
    public void receive(long positionId, long destinationId, long destinationBinId, TransferModels.ReceiptLine line,
            String reference, String actor) {
        stockService.receiveTransfer(new InventoryModels.TransferReceiveCommand(
                positionId, destinationId, destinationBinId,
                line.received(), line.damaged(), line.missing(), reference, actor));
    }
}

package com.soledify.warehouse;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.soledify.inventory.InventoryModels;
import com.soledify.inventory.InventoryStockService;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class LocalTransferInventoryTest {
    @Test
    void delegatesAllTransferStockOperationsAndActorsToSharedService() {
        var stockService = mock(InventoryStockService.class);
        var adapter = new LocalTransferInventory(stockService);

        adapter.checkAvailable(1L, 10L, new BigDecimal("5"));
        verify(stockService).validateAvailableForTransfer(1L, 10L, new BigDecimal("5"));

        adapter.reserve(10L, new BigDecimal("5"), "usr-mgr");
        verify(stockService).reserveForTransfer(new InventoryModels.TransferReserveCommand(
                10L, new BigDecimal("5"), "usr-mgr"));

        adapter.release(10L, new BigDecimal("5"), "usr-cancel");
        verify(stockService).reserveForTransfer(new InventoryModels.TransferReserveCommand(
                10L, new BigDecimal("-5"), "usr-cancel"));

        adapter.dispatch(10L, 2L, 20L, new BigDecimal("5"), "TR-9", "usr-disp");
        verify(stockService).dispatchTransfer(new InventoryModels.TransferDispatchCommand(
                10L, 2L, 20L, new BigDecimal("5"), "TR-9", "usr-disp"));

        var line = new TransferModels.ReceiptLine(3L, new BigDecimal("3"), new BigDecimal("1"), new BigDecimal("1"));
        adapter.receive(10L, 2L, 20L, line, "TR-9/R-4", "usr-recv");
        verify(stockService).receiveTransfer(new InventoryModels.TransferReceiveCommand(
                10L, 2L, 20L,
                new BigDecimal("3"), new BigDecimal("1"), new BigDecimal("1"),
                "TR-9/R-4", "usr-recv"));
    }
}

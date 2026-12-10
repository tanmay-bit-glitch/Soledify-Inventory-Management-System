package com.soledify.warehouse;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.soledify.inventory.InventoryModels;
import com.soledify.inventory.InventoryStockService;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

class ProjectReservationInventoryTest {
    @Test
    void delegatesReservationsAndDispatchesWithExplicitActor() {
        var db = mock(JdbcClient.class);
        var stockService = mock(InventoryStockService.class);
        var adapter = new ProjectReservationInventory(db, stockService);

        adapter.adjust(15L, BigDecimal.ZERO, "usr-noop");
        verifyNoInteractions(stockService);

        adapter.adjust(15L, new BigDecimal("4"), "usr-res");
        verify(stockService).reserveStock(new InventoryModels.ReserveCommand(15L, new BigDecimal("4"), "usr-res"));

        adapter.adjust(15L, new BigDecimal("-4"), "system");
        verify(stockService).reserveStock(new InventoryModels.ReserveCommand(15L, new BigDecimal("-4"), "system"));

        adapter.dispatch(15L, new BigDecimal("2"), "PD-7", "usr-disp");
        verify(stockService).consumeReservedStock(new InventoryModels.ConsumeReservedCommand(
                15L, new BigDecimal("2"), InventoryModels.MovementType.PROJECT_DISPATCH, "PD-7", "usr-disp"));
    }
}

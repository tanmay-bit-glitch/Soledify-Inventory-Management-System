package com.soledify.warehouse;

import static com.soledify.warehouse.WarehouseModels.*;

import java.util.List;
import java.util.stream.Stream;

interface WarehouseInventory {
    StockSummary summary(WarehouseScope scope);
    List<String> categories(long warehouseId);
    Page<StockPosition> positions(long warehouseId, InventoryFilter filter, PageRequest page, boolean includeCost);
    Stream<StockPosition> export(long warehouseId, InventoryFilter filter, boolean includeCost);
    Page<Movement> movements(long warehouseId, String search, PageRequest page);
}

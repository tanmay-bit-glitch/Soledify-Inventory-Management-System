package com.soledify.warehouse;

import java.math.BigDecimal;

interface TransferInventory {
    void checkAvailable(long sourceId, long positionId, BigDecimal quantity);
    void reserve(long positionId, BigDecimal quantity, String actor);
    void release(long positionId, BigDecimal quantity, String actor);
    void dispatch(long positionId, long destinationId, long destinationBinId, BigDecimal quantity, String reference, String actor);
    void receive(long positionId, long destinationId, long destinationBinId, TransferModels.ReceiptLine line,
            String reference, String actor);
}

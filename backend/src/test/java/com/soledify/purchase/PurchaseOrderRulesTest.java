package com.soledify.purchase;

import static com.soledify.purchase.PurchaseOrderModels.LineInput;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class PurchaseOrderRulesTest {

    @Test
    void calculatesTotalAcrossFractionalAndDecimalLines() {
        var items = List.of(
                new LineInput(1L, new BigDecimal("2.500"), new BigDecimal("100.00")),
                new LineInput(2L, new BigDecimal("3"), new BigDecimal("33.335"))
        );
        assertEquals(new BigDecimal("350.01"), PurchaseOrderService.calculateTotal(items));
    }
}

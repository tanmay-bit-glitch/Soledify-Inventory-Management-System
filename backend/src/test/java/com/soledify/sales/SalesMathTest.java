package com.soledify.sales;

import static com.soledify.sales.SalesModels.LineInput;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class SalesMathTest {

    @Test
    void computesLineDiscountTaxAndOrderTotals() {
        var line1 = new LineInput(1L, new BigDecimal("10"), new BigDecimal("1000.00"),
                new BigDecimal("10"), new BigDecimal("18"));
        // gross = 10000, disc = 1000, net = 9000, tax = 1620, total = 10620.00
        var breakdown = SalesMath.line(line1);
        assertEquals(new BigDecimal("10620.00"), breakdown.lineTotal());

        var line2 = new LineInput(2L, new BigDecimal("2"), new BigDecimal("500.00"), null, new BigDecimal("5"));
        // gross = 1000, disc = 0, net = 1000, tax = 50, total = 1050.00
        var totals = SalesMath.totals(List.of(line1, line2));
        assertEquals(new BigDecimal("11000.00"), totals.subtotal());
        assertEquals(new BigDecimal("1000.00"), totals.discountAmount());
        assertEquals(new BigDecimal("1670.00"), totals.taxAmount());
        assertEquals(new BigDecimal("11670.00"), totals.totalAmount());
    }
}

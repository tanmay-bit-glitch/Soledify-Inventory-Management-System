package com.soledify.analytics;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class StockAgingRulesTest {

    @Test
    void classifiesDeadSlowAndHealthyStockCorrectly() {
        assertEquals("DEAD", StockReportService.classify(
                false, 120, 120, BigDecimal.ZERO, 30, 90, new BigDecimal("5")));
        assertEquals("DEAD", StockReportService.classify(
                true, 95, 130, BigDecimal.ZERO, 30, 90, new BigDecimal("5")));
        assertEquals("SLOW", StockReportService.classify(
                true, 20, 45, new BigDecimal("3"), 30, 90, new BigDecimal("5")));
        assertEquals("HEALTHY", StockReportService.classify(
                true, 4, 60, new BigDecimal("12"), 30, 90, new BigDecimal("5")));
        assertEquals("HEALTHY", StockReportService.classify(
                false, 10, 10, BigDecimal.ZERO, 30, 90, new BigDecimal("5")));
    }
}

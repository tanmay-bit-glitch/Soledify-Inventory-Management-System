package com.soledify.project;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import static com.soledify.project.ForecastRules.Confidence.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ForecastRulesTest {
    @Test
    void suppressesEstimatesForSparseHistoryAndReturnsObservedRangeForEnoughHistory() {
        var sparse = ForecastRules.estimate(amount("12"),1,amount("0"),amount("12"),28);
        assertEquals(INSUFFICIENT_HISTORY,sparse.confidence());
        assertNull(sparse.demand());
        var established = ForecastRules.estimate(amount("21"),6,amount("0"),amount("5"),28);
        assertEquals(MODERATE,established.confidence());
        assertEquals(amount("10.500"),established.demand());
        assertEquals(amount("0.000"),established.low());
        assertEquals(amount("20.000"),established.high());
    }

    @Test
    void usesLeadTimeAndDoesNotCountOverlappingDemandTwice() {
        var stock = ForecastRules.restock(amount("28"),5,amount("9.5"),amount("7"),amount("2"),14,"each");
        assertEquals(amount("7.000"),stock.historyDemand());
        assertEquals(amount("9.5"),stock.planningDemand());
        assertEquals(amount("5"),stock.quantity());

        var sparse = ForecastRules.restock(amount("9"),1,amount("2.25"),amount("1.1"),amount("0"),14,"m");
        assertNull(sparse.historyDemand());
        assertEquals(amount("1.150"),sparse.quantity());
    }

    private static BigDecimal amount(String value) {
        return new BigDecimal(value);
    }
}

package com.soledify.project;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReadinessMathTest {
    @Test
    void weightsRatiosAndCountsFullyDispatchedLines() {
        var result = ReadinessMath.summarize(List.of(line("180","90","2"),line("0","0","1")),false);
        assertEquals(ReadinessMath.Status.PARTIALLY_READY,result.status());
        assertEquals(new BigDecimal("66.67"),result.percent());
    }

    @Test
    void smallShortageCannotRoundToReady() {
        var result = ReadinessMath.summarize(List.of(line("1000","999.999","1")),false);
        assertEquals(ReadinessMath.Status.PARTIALLY_READY,result.status());
        assertEquals(new BigDecimal("99.99"),result.percent());
        assertEquals(ReadinessMath.Status.NOT_READY,ReadinessMath.summarize(List.of(),false).status());
    }

    @Test
    void flagsOnlyShortagesWithinRelevantDates() {
        var today = LocalDate.of(2027,1,1);
        var future = today.plusDays(50);
        assertTrue(ReadinessMath.atRisk(BigDecimal.ONE,true,today.plusDays(7),future,today,7));
        assertFalse(ReadinessMath.atRisk(BigDecimal.ONE,false,today.plusDays(7),future,today,7));
        assertTrue(ReadinessMath.atRisk(BigDecimal.ONE,false,today,future,today,7));
        assertFalse(ReadinessMath.atRisk(BigDecimal.ZERO,true,today,today,today,7));
    }

    private ReadinessMath.Line line(String outstanding, String reserved, String weight) {
        var required = new BigDecimal(outstanding);
        var held = new BigDecimal(reserved);
        return new ReadinessMath.Line(required,held,new BigDecimal(weight),required.subtract(held));
    }
}

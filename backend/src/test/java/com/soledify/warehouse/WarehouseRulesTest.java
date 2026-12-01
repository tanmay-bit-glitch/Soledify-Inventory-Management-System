package com.soledify.warehouse;

import static com.soledify.warehouse.WarehouseModels.*;
import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class WarehouseRulesTest {
    @Test
    void computesAndRoundsUtilizationForOneCapacityUnit() {
        assertEquals(new BigDecimal("66.7"), utilization(new BigDecimal("300.000"), new BigDecimal("200")));
        assertNull(utilization(null, null));
    }

    @Test
    void permitsFractionalVolumeButRequiresWholePalletPositions() {
        assertDoesNotThrow(() -> WarehouseService.validateCapacity(capacity(CapacityUnit.CUBIC_METRES, "10.25", "2.5")));
        var failure = assertThrows(ResponseStatusException.class,
                () -> WarehouseService.validateCapacity(capacity(CapacityUnit.PALLET_POSITIONS, "10.25", "2")));
        assertEquals(HttpStatus.BAD_REQUEST, failure.getStatusCode());
    }

    @Test
    void rejectsIncompleteOrExcessCapacity() {
        assertThrows(ResponseStatusException.class,
                () -> WarehouseService.validateCapacity(capacity(null, "10", "9")));
        assertThrows(ResponseStatusException.class,
                () -> WarehouseService.validateCapacity(capacity(CapacityUnit.SQUARE_METRES, "10", "11")));
    }

    @Test
    void warehouseScopeHidesAnInaccessibleWarehouseAndRejectsCreation() {
        var scope = new WarehouseScope(false, true, List.of(12L), "manager");
        assertTrue(scope.canAccess(12L));
        assertEquals(HttpStatus.NOT_FOUND,
                assertThrows(ResponseStatusException.class, () -> scope.requireAccess(13)).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN,
                assertThrows(ResponseStatusException.class, scope::requireCreation).getStatusCode());
    }

    @Test
    void escapesCsvTextAndNeutralizesSpreadsheetFormulas() {
        assertEquals("\"Material, \"\"A\"\"\"", InventoryCsv.textCell("Material, \"A\""));
        assertEquals("\"'  =12+5\"", InventoryCsv.textCell("  =12+5"));
        assertEquals("\"SOLAR-1\"", InventoryCsv.textCell("SOLAR-1"));
    }

    private WarehouseInput capacity(CapacityUnit unit, String total, String used) {
        return new WarehouseInput("DEMO", "Example depot", "Sample Road", "Pune", "Maharashtra", "411001", "India",
                null, null, null, null, null, unit, new BigDecimal(total), new BigDecimal(used), null);
    }
}

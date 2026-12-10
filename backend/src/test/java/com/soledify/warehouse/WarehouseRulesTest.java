package com.soledify.warehouse;

import static com.soledify.warehouse.WarehouseModels.*;
import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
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
        assertFalse(scope.canViewCost());
        assertTrue(scope.canAccess(12L));
        assertEquals(HttpStatus.NOT_FOUND,
                assertThrows(ResponseStatusException.class, () -> scope.requireAccess(13)).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN,
                assertThrows(ResponseStatusException.class, scope::requireCreation).getStatusCode());
    }

    @Test
    void warehouseScopeEnablesCostVisibilityOnlyWithInventoryCostRead() {
        var withoutCost = WarehouseScope.from(authWith(List.of("warehouse.read", "warehouse.manage", "warehouse.all")));
        assertFalse(withoutCost.canViewCost());

        var withCost = WarehouseScope.from(authWith(List.of("warehouse.read", "inventory.cost.read")));
        assertTrue(withCost.canViewCost());
    }

    @Test
    void warehouseCreationRequiresWarehouseCreateNotWarehouseAll() {
        var globalWithoutCreate = WarehouseScope.from(authWith(List.of("warehouse.read", "warehouse.manage", "warehouse.all")));
        assertTrue(globalWithoutCreate.all());
        assertFalse(globalWithoutCreate.canCreate());
        assertEquals(HttpStatus.FORBIDDEN,
                assertThrows(ResponseStatusException.class, globalWithoutCreate::requireCreation).getStatusCode());

        var scopedCreator = WarehouseScope.from(authWith(List.of("warehouse.read", "warehouse.manage", "warehouse.create")));
        assertFalse(scopedCreator.all());
        assertTrue(scopedCreator.canCreate());
        assertDoesNotThrow(scopedCreator::requireCreation);
    }

    @Test
    void nullWarehouseAccessRequiresWarehouseAllAndRejectsEmptyOrOtherWarehouseScopes() {
        var globalScope = new WarehouseScope(true, false, List.of(), "admin");
        assertDoesNotThrow(() -> globalScope.requireNullableAccess(null, "Missing"));

        var emptyScope = new WarehouseScope(false, false, List.of(), "unscoped");
        assertEquals(HttpStatus.NOT_FOUND,
                assertThrows(ResponseStatusException.class, () -> emptyScope.requireNullableAccess(null, "Missing")).getStatusCode());

        var wh1Scope = new WarehouseScope(false, false, List.of(1L), "wh1-user");
        assertEquals(HttpStatus.NOT_FOUND,
                assertThrows(ResponseStatusException.class, () -> wh1Scope.requireNullableAccess(null, "Missing")).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND,
                assertThrows(ResponseStatusException.class, () -> wh1Scope.requireNullableAccess(2L, "Missing")).getStatusCode());
        assertDoesNotThrow(() -> wh1Scope.requireNullableAccess(1L, "Missing"));
    }

    private static JwtAuthenticationToken authWith(List<String> permissions) {
        Jwt jwt = Jwt.withTokenValue("tok")
                .header("alg", "HS256")
                .issuer("soledify-auth")
                .subject("usr-wh")
                .audience(List.of("soledify-warehouse"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(600))
                .claim("warehouse_ids", List.of(1L))
                .build();
        var authorities = permissions.stream()
                .<org.springframework.security.core.GrantedAuthority>map(SimpleGrantedAuthority::new)
                .toList();
        return new JwtAuthenticationToken(jwt, authorities);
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

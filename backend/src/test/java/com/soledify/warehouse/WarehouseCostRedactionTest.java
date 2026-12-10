package com.soledify.warehouse;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class WarehouseCostRedactionTest {
    private final ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    void unauthorizedWarehouseOverviewAndStockResponsesOmitSerializedCostFields() throws Exception {
        var summary = new WarehouseModels.StockSummary(null, 4L, 1L, 3L, 1L, 0L, 1L, 2L);
        var overview = new WarehouseModels.Overview(2L, 2L, new BigDecimal("42.5"), 2L, "INR", summary, true, true, true);
        var pos = new WarehouseModels.StockPosition(
                11L, "DEMO-PV550", "550 W Module", "Solar modules", 3L, "BIN-01", "each",
                new BigDecimal("100"), new BigDecimal("5"), new BigDecimal("10"), new BigDecimal("85"),
                new BigDecimal("0"), new BigDecimal("0"), new BigDecimal("20"), null);

        String overviewJson = json.writeValueAsString(overview);
        var overviewNode = json.readTree(overviewJson);
        assertFalse(overviewNode.get("stock").has("inventoryValue"));
        assertFalse(overviewNode.has("unitCost"));
        assertFalse(overviewNode.has("totalInventoryValue"));
        assertEquals(4L, overviewNode.get("stock").get("materialSkus").asLong());

        String posJson = json.writeValueAsString(pos);
        var posNode = json.readTree(posJson);
        assertFalse(posNode.has("inventoryValue"));
        assertFalse(posNode.has("unitCost"));
        assertEquals(85, posNode.get("available").intValue());
    }

    @Test
    void authorizedWarehouseResponsesAndCsvIncludeCostWhileRedactedCsvOmitsColumn() throws Exception {
        var authSummary = new WarehouseModels.StockSummary(new BigDecimal("125000.00"), 4L, 1L, 3L, 1L, 0L, 1L, 2L);
        var authOverview = new WarehouseModels.Overview(2L, 2L, new BigDecimal("42.5"), 2L, "INR", authSummary, true, true, true);
        var overviewNode = json.readTree(json.writeValueAsString(authOverview));
        assertEquals(0, new BigDecimal("125000.00").compareTo(overviewNode.get("stock").get("inventoryValue").decimalValue()));

        var pos = new WarehouseModels.StockPosition(
                11L, "DEMO-PV550", "550 W Module", "Solar modules", 3L, "BIN-01", "each",
                new BigDecimal("100"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("100"),
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("20"), new BigDecimal("125000.00"));
        var posRedacted = new WarehouseModels.StockPosition(
                11L, "DEMO-PV550", "550 W Module", "Solar modules", 3L, "BIN-01", "each",
                new BigDecimal("100"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("100"),
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("20"), null);

        var redactedCsvOut = new ByteArrayOutputStream();
        InventoryCsv.write(redactedCsvOut, Stream.of(posRedacted), "INR", false);
        String redactedCsv = redactedCsvOut.toString(StandardCharsets.UTF_8);
        assertFalse(redactedCsv.contains("Inventory value"));
        assertFalse(redactedCsv.contains("125000"));
        assertTrue(redactedCsv.contains("DEMO-PV550"));

        var costCsvOut = new ByteArrayOutputStream();
        InventoryCsv.write(costCsvOut, Stream.of(pos), "INR", true);
        String costCsv = costCsvOut.toString(StandardCharsets.UTF_8);
        assertTrue(costCsv.contains("Inventory value (INR)"));
        assertTrue(costCsv.contains("125000.00"));
    }

    @Test
    void controllerForwardsCostPermissionStrictlyFromInventoryCostReadEvenForManagers() {
        var warehouses = mock(WarehouseService.class);
        var inventory = mock(WarehouseInventory.class);
        var controller = new WarehouseController(warehouses, inventory, "INR");

        var wh = new WarehouseModels.Warehouse(
                5L, "PNQ", "Pune Depot", "Road", "Pune", "MH", "411001", "India",
                null, null, null, null, null, WarehouseModels.CapacityUnit.PALLET_POSITIONS,
                BigDecimal.TEN, BigDecimal.ONE, true, 1L, Instant.now(), Instant.now());
        when(warehouses.get(any(), eq(5L))).thenReturn(wh);

        var managerNoCost = authWith(List.of("warehouse.manage", "warehouse.read", "warehouse.all"));
        controller.stock(managerNoCost, 5L, "", "", null, false, 0, 20);
        verify(inventory).positions(eq(5L), any(), any(), eq(false));

        var readerWithCost = authWith(List.of("warehouse.read", "inventory.cost.read"));
        controller.stock(readerWithCost, 5L, "", "", null, false, 0, 20);
        verify(inventory).positions(eq(5L), any(), any(), eq(true));
    }

    private static JwtAuthenticationToken authWith(List<String> permissions) {
        Jwt jwt = Jwt.withTokenValue("tok")
                .header("alg", "HS256")
                .issuer("soledify-auth")
                .subject("usr-wh")
                .audience(List.of("soledify-warehouse"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(600))
                .claim("warehouse_ids", List.of(5L))
                .build();
        var authorities = permissions.stream()
                .<org.springframework.security.core.GrantedAuthority>map(SimpleGrantedAuthority::new)
                .toList();
        return new JwtAuthenticationToken(jwt, authorities);
    }
}

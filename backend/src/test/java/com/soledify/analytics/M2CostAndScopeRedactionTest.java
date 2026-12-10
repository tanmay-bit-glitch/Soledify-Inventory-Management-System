package com.soledify.analytics;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.soledify.export.DocumentExportService;
import com.soledify.warehouse.WarehouseScope;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class M2CostAndScopeRedactionTest {
    private final ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    void unauthorizedAnalyticsOverviewAndStockAgingOmitCostFieldsInJson() throws Exception {
        var overview = new AnalyticsModels.AnalyticsOverview(
                30, 1L,
                new BigDecimal("5000.00"), 2L, new BigDecimal("2500.00"),
                3L, 1L, new BigDecimal("33.3"), new BigDecimal("50.0"),
                new BigDecimal("1800.00"),
                null,
                new BigDecimal("100"), new BigDecimal("80"), new BigDecimal("20"), BigDecimal.ZERO, 1L,
                List.of(new AnalyticsModels.NamedMetric("CONFIRMED", 2L, new BigDecimal("5000.00"))),
                List.of(new AnalyticsModels.NamedMetric("Solar Modules", 4L, null)),
                List.of(new AnalyticsModels.NamedMetric("Pune Depot", 4L, null)),
                List.of(new AnalyticsModels.NamedMetric("SALE", 2L, new BigDecimal("20"))),
                List.of(),
                List.of(),
                List.of()
        );

        var overviewNode = json.readTree(json.writeValueAsString(overview));
        assertFalse(overviewNode.has("totalInventoryValue"));
        assertFalse(overviewNode.get("inventoryByCategory").get(0).has("value"));
        assertFalse(overviewNode.get("inventoryByWarehouse").get(0).has("value"));
        assertEquals(0, new BigDecimal("5000.00").compareTo(overviewNode.get("totalSalesRevenue").decimalValue()));
        assertEquals(80, overviewNode.get("totalAvailableUnits").intValue());

        var agingItem = new AnalyticsModels.StockAgingItem(
                10L, 1L, "PNQ", "Pune Depot", "BIN-01", 99L, "DEMO-PV550", "550W Panel",
                "Solar", "each", new BigDecimal("10"), new BigDecimal("8"),
                null, null, LocalDate.now().minusDays(120), 120L, BigDecimal.ZERO,
                "DEAD", "Clearance");
        var report = new AnalyticsModels.StockAgingReport(
                30, 90, new BigDecimal("5"), 1L, 1L, null, 0L, null, 0L, null, List.of(agingItem));

        var reportNode = json.readTree(json.writeValueAsString(report));
        assertFalse(reportNode.has("deadStockValue"));
        assertFalse(reportNode.has("slowStockValue"));
        assertFalse(reportNode.has("healthyStockValue"));
        assertFalse(reportNode.get("items").get(0).has("unitCost"));
        assertFalse(reportNode.get("items").get(0).has("stockValue"));
        assertEquals(10, reportNode.get("items").get(0).get("physical").intValue());
    }

    @Test
    void stockAgingAndAnalyticsExportsDoNotLeakValuationWithoutCostPermission() throws Exception {
        var exports = new DocumentExportService();
        var reportService = mock(StockReportService.class);
        var analyticsService = mock(AnalyticsService.class);
        var controller = new StockReportController(reportService, analyticsService);

        var noCostScope = new WarehouseScope(true, false, false, false, List.of(1L), "analyst-nocost");
        var auth = token("analyst-nocost", List.of("analytics.read", "warehouse.all"), List.of(1L));

        controller.report(1L, null, 30, 90, new BigDecimal("5"), "", auth);
        org.mockito.Mockito.verify(reportService).agingReport(
                1L, null, 30, 90, new BigDecimal("5"), "", noCostScope);

        var redactedOverview = new AnalyticsModels.AnalyticsOverview(
                30, 1L,
                new BigDecimal("7500.00"), 1L, new BigDecimal("7500.00"),
                1L, 1L, new BigDecimal("100.0"), new BigDecimal("100.0"),
                new BigDecimal("1200.00"),
                null,
                new BigDecimal("10"), new BigDecimal("10"), BigDecimal.ZERO, BigDecimal.ZERO, 0L,
                List.of(),
                List.of(new AnalyticsModels.NamedMetric("Modules", 2L, null)),
                List.of(new AnalyticsModels.NamedMetric("Pune Depot", 2L, null)),
                List.of(), List.of(), List.of(), List.of()
        );
        var analyticsController = new AnalyticsController(analyticsService);
        when(analyticsService.exportPdf(30, 1L, noCostScope))
                .thenReturn(exports.pdfResponse("test.pdf", new DocumentExportService.ReportDocument(
                        "Report", "Summary",
                        List.of(new DocumentExportService.MetaField("Inventory Valuation (INR)", "Restricted")),
                        new DocumentExportService.TableSpec(List.of("Dimension", "Name", "Count", "Value"), List.of(
                                List.of("Inventory Category", "Modules", 2L, "Restricted"))),
                        List.of(), null), true));

        var pdf = analyticsController.exportPdf(30, 1L, auth);
        assertEquals(200, pdf.getStatusCode().value());
        assertTrue(new String(pdf.getBody(), StandardCharsets.ISO_8859_1).startsWith("%PDF-"));
    }

    private static JwtAuthenticationToken token(String subject, List<String> perms, List<Long> warehouseIds) {
        Jwt jwt = Jwt.withTokenValue("test")
                .header("alg", "HS256")
                .subject(subject)
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .claim("permissions", perms)
                .claim("warehouse_ids", warehouseIds)
                .build();
        return new JwtAuthenticationToken(jwt, perms.stream().map(SimpleGrantedAuthority::new).toList(), subject);
    }
}

package com.soledify.analytics;

import static com.soledify.analytics.AnalyticsModels.*;

import com.soledify.shared.Authz;
import com.soledify.warehouse.WarehouseScope;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.math.BigDecimal;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/reports/stock-aging")
@Tag(name = "Slow & Dead Stock Reports")
@SecurityRequirement(name = "warehouseBearer")
class StockReportController {

    private final StockReportService service;
    private final AnalyticsService analytics;

    StockReportController(StockReportService service, AnalyticsService analytics) {
        this.service = service;
        this.analytics = analytics;
    }

    @GetMapping("/warehouses")
    java.util.List<AnalyticsService.WarehouseOption> warehouses(JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Report read permission is required.",
                "analytics.read", "analytics.manage", "warehouse.read", "warehouse.manage");
        return analytics.warehouses(WarehouseScope.from(auth));
    }

    @GetMapping
    StockAgingReport report(
            @RequestParam(required = false) Long warehouseId,
            @RequestParam(required = false) String classification,
            @RequestParam(defaultValue = "30") int slowDays,
            @RequestParam(defaultValue = "90") int deadDays,
            @RequestParam(defaultValue = "5") BigDecimal slowMaxOutbound,
            @RequestParam(defaultValue = "") String search,
            JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Report read permission is required.",
                "analytics.read", "analytics.manage", "warehouse.read", "warehouse.manage");
        return service.agingReport(warehouseId, classification, slowDays, deadDays, slowMaxOutbound, search,
                WarehouseScope.from(auth));
    }

    @GetMapping("/export/pdf")
    ResponseEntity<byte[]> exportPdf(
            @RequestParam(required = false) Long warehouseId,
            @RequestParam(required = false) String classification,
            @RequestParam(defaultValue = "30") int slowDays,
            @RequestParam(defaultValue = "90") int deadDays,
            @RequestParam(defaultValue = "5") BigDecimal slowMaxOutbound,
            @RequestParam(defaultValue = "") String search,
            JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Report read permission is required.",
                "analytics.read", "analytics.manage", "warehouse.read", "warehouse.manage");
        return service.exportPdf(warehouseId, classification, slowDays, deadDays, slowMaxOutbound, search,
                WarehouseScope.from(auth));
    }

    @GetMapping("/export/excel")
    ResponseEntity<byte[]> exportExcel(
            @RequestParam(required = false) Long warehouseId,
            @RequestParam(required = false) String classification,
            @RequestParam(defaultValue = "30") int slowDays,
            @RequestParam(defaultValue = "90") int deadDays,
            @RequestParam(defaultValue = "5") BigDecimal slowMaxOutbound,
            @RequestParam(defaultValue = "") String search,
            JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Report read permission is required.",
                "analytics.read", "analytics.manage", "warehouse.read", "warehouse.manage");
        return service.exportExcel(warehouseId, classification, slowDays, deadDays, slowMaxOutbound, search,
                WarehouseScope.from(auth));
    }
}

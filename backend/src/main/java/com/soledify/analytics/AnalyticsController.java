package com.soledify.analytics;

import static com.soledify.analytics.AnalyticsModels.*;

import com.soledify.shared.Authz;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/analytics")
@Tag(name = "Sales & Inventory Analytics")
@SecurityRequirement(name = "warehouseBearer")
class AnalyticsController {

    private final AnalyticsService service;

    AnalyticsController(AnalyticsService service) {
        this.service = service;
    }

    @GetMapping("/warehouses")
    java.util.List<AnalyticsService.WarehouseOption> warehouses(JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Analytics permission is required.", "analytics.read", "analytics.manage", "warehouse.read", "warehouse.manage");
        return service.warehouses();
    }

    @GetMapping("/overview")
    AnalyticsOverview overview(
            @RequestParam(defaultValue = "30") int days,
            @RequestParam(required = false) Long warehouseId,
            JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Analytics permission is required.", "analytics.read", "analytics.manage");
        return service.overview(days, warehouseId);
    }

    @GetMapping("/export/pdf")
    ResponseEntity<byte[]> exportPdf(
            @RequestParam(defaultValue = "30") int days,
            @RequestParam(required = false) Long warehouseId,
            JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Analytics permission is required.", "analytics.read", "analytics.manage");
        return service.exportPdf(days, warehouseId);
    }

    @GetMapping("/export/excel")
    ResponseEntity<byte[]> exportExcel(
            @RequestParam(defaultValue = "30") int days,
            @RequestParam(required = false) Long warehouseId,
            JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Analytics permission is required.", "analytics.read", "analytics.manage");
        return service.exportExcel(days, warehouseId);
    }
}

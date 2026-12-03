package com.soledify.project;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Inventory forecasts and project insights")
@SecurityRequirement(name = "warehouseBearer")
class InsightsController {
    private final InsightsService service;

    InsightsController(InsightsService service) {
        this.service = service;
    }

    @GetMapping("/api/forecasts")
    @Transactional(readOnly=true)
    InsightsService.Forecasts forecasts(JwtAuthenticationToken auth,
            @RequestParam(required=false) @Positive Long warehouseId, @RequestParam(defaultValue="") @Size(max=120) String search,
            @RequestParam(defaultValue="28") @Min(7) @Max(90) int horizonDays,
            @RequestParam(defaultValue="0") @Min(0) int page, @RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return service.forecasts(auth,warehouseId,search.strip(),horizonDays,page,size);
    }

    @GetMapping("/api/insights")
    @Transactional(readOnly=true)
    InsightsService.Insights insights(JwtAuthenticationToken auth,@RequestParam(defaultValue="false") boolean atRiskOnly,
            @RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return service.insights(auth,atRiskOnly,page,size);
    }
}

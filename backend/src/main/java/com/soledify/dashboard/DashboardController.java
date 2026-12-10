package com.soledify.dashboard;

import static com.soledify.dashboard.DashboardModels.DashboardSummary;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/dashboard")
@Tag(name = "Unified Dashboard")
@SecurityRequirement(name = "warehouseBearer")
class DashboardController {
    private final DashboardService service;

    DashboardController(DashboardService service) {
        this.service = service;
    }

    @GetMapping("/summary")
    DashboardSummary summary(JwtAuthenticationToken auth) {
        return service.summary(auth);
    }
}

package com.soledify.analytics;

import static com.soledify.analytics.AnalyticsModels.*;

import com.soledify.shared.Authz;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/performance")
@Tag(name = "Performance")
@SecurityRequirement(name = "warehouseBearer")
class PerformanceController {

    private final PerformanceService service;

    PerformanceController(PerformanceService service) {
        this.service = service;
    }

    @GetMapping("/suppliers")
    List<SupplierPerformance> suppliers(JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Analytics permission is required.", "analytics.read", "analytics.manage");
        return service.supplierPerformance();
    }

    @GetMapping("/employees")
    List<EmployeePerformance> employees(JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Analytics permission is required.", "analytics.read", "analytics.manage");
        return service.employeePerformance();
    }

    @PostMapping("/employees")
    @ResponseStatus(HttpStatus.CREATED)
    EmployeePerformance createEmployee(@Valid @RequestBody EmployeeInput input, JwtAuthenticationToken auth) {
        Authz.require(auth, "analytics.manage");
        return service.createEmployee(input);
    }

    @PutMapping("/employees/{id}")
    EmployeePerformance updateEmployee(
            @PathVariable long id,
            @Valid @RequestBody EmployeeInput input,
            JwtAuthenticationToken auth) {
        Authz.require(auth, "analytics.manage");
        return service.updateEmployee(id, input);
    }

    @GetMapping("/suppliers/export/pdf")
    ResponseEntity<byte[]> exportSuppliersPdf(JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Analytics permission is required.", "analytics.read", "analytics.manage");
        return service.exportSuppliersPdf();
    }

    @GetMapping("/suppliers/export/excel")
    ResponseEntity<byte[]> exportSuppliersExcel(JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Analytics permission is required.", "analytics.read", "analytics.manage");
        return service.exportSuppliersExcel();
    }

    @GetMapping("/employees/export/pdf")
    ResponseEntity<byte[]> exportEmployeesPdf(JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Analytics permission is required.", "analytics.read", "analytics.manage");
        return service.exportEmployeesPdf();
    }

    @GetMapping("/employees/export/excel")
    ResponseEntity<byte[]> exportEmployeesExcel(JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Analytics permission is required.", "analytics.read", "analytics.manage");
        return service.exportEmployeesExcel();
    }
}

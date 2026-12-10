package com.soledify.project;

import com.soledify.warehouse.ProjectStock;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import java.util.List;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/projects/{projectId}")
@Tag(name = "Project material readiness")
@SecurityRequirement(name = "warehouseBearer")
class ReadinessController {
    private final ProjectController projects;
    private final ReadinessService readiness;
    private final BomController bom;
    private final ProjectStock stock;
    private final ProjectProcurement procurement;

    record Supply(List<ProjectStock.Availability> warehouses, List<ProjectStock.PendingTransfer> pendingTransfers,
            List<BomController.Material> alternatives, boolean procurementConnected, boolean warehouseScopeAvailable,
            List<ProjectProcurement.Delivery> deliveries) {}

    ReadinessController(ProjectController projects, ReadinessService readiness, BomController bom, ProjectStock stock,
            ProjectProcurement procurement) {
        this.projects = projects;
        this.readiness = readiness;
        this.bom = bom;
        this.stock = stock;
        this.procurement = procurement;
    }

    @GetMapping("/readiness")
    @Transactional(readOnly=true)
    ReadinessService.Report report(JwtAuthenticationToken auth,@PathVariable @Positive long projectId,
            @RequestParam(defaultValue="false") boolean shortages, @RequestParam(defaultValue="false") boolean criticalOnly,
            @RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        var project = projects.requireProject(auth,projectId,false);
        return readiness.report(project,shortages,criticalOnly,page,size);
    }

    @GetMapping("/shortages")
    @Transactional(readOnly=true)
    ProjectController.Page<ReadinessService.MaterialStatus> shortages(JwtAuthenticationToken auth,
            @PathVariable @Positive long projectId, @RequestParam(defaultValue="false") boolean criticalOnly,
            @RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        var project = projects.requireProject(auth,projectId,false);
        return readiness.report(project,true,criticalOnly,page,size).materials();
    }

    @GetMapping("/readiness/{lineId}/supply")
    @Transactional(readOnly=true)
    Supply supply(JwtAuthenticationToken auth,@PathVariable @Positive long projectId,@PathVariable @Positive long lineId) {
        var item = readiness.material(projects.requireProject(auth,projectId,false).id(),lineId);
        var sourcing = bom.stock(auth,projectId,lineId);
        var sites = stock.sites(auth).stream().map(ProjectStock.Site::id).toList();
        return new Supply(sourcing.warehouses(),stock.pendingTransfers(auth,item.variantId(),item.preferredWarehouseId()),
                sourcing.alternatives(),true,!sites.isEmpty(),
                procurement.deliveries(item.variantId(),item.preferredWarehouseId(),sites));
    }
}

package com.soledify.project;

import com.soledify.warehouse.ProjectReservationInventory;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static com.soledify.project.DispatchModels.*;

@RestController
@RequestMapping("/api/projects/{projectId}")
@Tag(name = "Project material allocation and dispatch")
@SecurityRequirement(name = "warehouseBearer")
public class DispatchController {
    record Options(boolean canManage, boolean projectOpen) {}
    private final ProjectController projects;
    private final DispatchService service;
    private final ProjectReservationInventory inventory;

    DispatchController(ProjectController projects, DispatchService service, ProjectReservationInventory inventory) {
        this.projects = projects;
        this.service = service;
        this.inventory = inventory;
    }

    @GetMapping("/allocations/options")
    Options options(JwtAuthenticationToken auth, @PathVariable @Positive long projectId) {
        var project = projects.requireProject(auth,projectId,false);
        return new Options(canManage(auth) && !inventory.visibleWarehouseIds(auth).isEmpty(),
                project.status() != ProjectController.Status.CANCELLED && project.status() != ProjectController.Status.COMPLETED);
    }

    @GetMapping("/allocations")
    @Transactional(readOnly=true)
    ProjectController.Page<Allocation> allocations(JwtAuthenticationToken auth, @PathVariable @Positive long projectId,
            @RequestParam(required=false) Status status, @RequestParam(defaultValue="0") @Min(0) int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        projects.requireProject(auth,projectId,false);
        return service.allocations(projectId,inventory.visibleWarehouseIds(auth),status,page,size);
    }

    @PostMapping("/allocations")
    @Transactional
    ResponseEntity<Allocation> allocate(JwtAuthenticationToken auth, @PathVariable @Positive long projectId,
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody Allocate input) {
        requireManage(auth);
        var project = projects.requireProject(auth,projectId,true);
        var allocation = service.allocate(project,inventory.visibleWarehouseIds(auth),auth.getName(),key,input);
        return ResponseEntity.status(HttpStatus.CREATED).body(allocation);
    }

    @PostMapping("/allocations/{id}/cancel")
    @Transactional
    Allocation cancel(JwtAuthenticationToken auth, @PathVariable @Positive long projectId, @PathVariable @Positive long id,
            @RequestHeader("Idempotency-Key") UUID key) {
        requireManage(auth);
        projects.requireProject(auth,projectId,true);
        return service.cancel(projectId,id,inventory.visibleWarehouseIds(auth),auth.getName(),key);
    }

    @GetMapping("/dispatches")
    @Transactional(readOnly=true)
    ProjectController.Page<Dispatch> dispatches(JwtAuthenticationToken auth, @PathVariable @Positive long projectId,
            @RequestParam(defaultValue="0") @Min(0) int page, @RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        projects.requireProject(auth,projectId,false);
        return service.dispatches(projectId,inventory.visibleWarehouseIds(auth),page,size);
    }

    @GetMapping("/dispatches/{id}")
    @Transactional(readOnly=true)
    Details dispatch(JwtAuthenticationToken auth, @PathVariable @Positive long projectId, @PathVariable @Positive long id) {
        projects.requireProject(auth,projectId,false);
        return service.detail(projectId,id,inventory.visibleWarehouseIds(auth));
    }

    @PostMapping("/dispatches")
    @Transactional
    ResponseEntity<Details> dispatch(JwtAuthenticationToken auth, @PathVariable @Positive long projectId,
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody DispatchInput input) {
        requireManage(auth);
        var project = projects.requireProject(auth,projectId,true);
        var details = service.dispatch(project,inventory.visibleWarehouseIds(auth),auth.getName(),key,input);
        return ResponseEntity.created(URI.create("/api/projects/" + projectId + "/dispatches/" + details.dispatch().id())).body(details);
    }

    private static boolean canManage(JwtAuthenticationToken auth) {
        return auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("dispatch.manage"));
    }

    private static void requireManage(JwtAuthenticationToken auth) {
        if (!canManage(auth)) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Dispatch management permission is required.");
    }
}

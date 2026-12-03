package com.soledify.project;

import com.soledify.warehouse.ProjectReservationInventory;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static com.soledify.project.ReservationModels.*;

@RestController
@RequestMapping("/api/projects/{projectId}/reservations")
@Tag(name = "Project stock reservations")
@SecurityRequirement(name = "warehouseBearer")
public class ReservationController {
    record Options(boolean canReserve, boolean canRelease, long defaultExpirySeconds) {}

    private final ProjectController projects;
    private final ReservationService reservations;
    private final ProjectReservationInventory inventory;

    ReservationController(ProjectController projects, ReservationService reservations, ProjectReservationInventory inventory) {
        this.projects = projects;
        this.reservations = reservations;
        this.inventory = inventory;
    }

    @GetMapping("/options")
    Options options(JwtAuthenticationToken auth, @PathVariable @Positive long projectId) {
        var project = projects.requireProject(auth,projectId,false);
        boolean open = project.status() != ProjectController.Status.CANCELLED && project.status() != ProjectController.Status.COMPLETED;
        boolean visibleStock = !inventory.visibleWarehouseIds(auth).isEmpty();
        return new Options(open && visibleStock && has(auth,"reservation.create"),
                visibleStock && has(auth,"reservation.release"),reservations.defaultExpirySeconds());
    }

    @GetMapping("/positions")
    @Transactional(readOnly=true)
    List<ProjectReservationInventory.Position> positions(JwtAuthenticationToken auth, @PathVariable @Positive long projectId,
            @RequestParam @Positive long bomItemId, @RequestParam(defaultValue="") @Size(max=120) String search) {
        projects.requireProject(auth,projectId,false);
        var line = reservations.line(projectId,bomItemId);
        return inventory.positions(line.variantId(),inventory.visibleWarehouseIds(auth),search.strip());
    }

    @GetMapping
    @Transactional(readOnly=true)
    ProjectController.Page<Reservation> list(JwtAuthenticationToken auth, @PathVariable @Positive long projectId,
            @RequestParam(required=false) State status, @RequestParam(required=false) @Positive Long bomItemId,
            @RequestParam(defaultValue="false") boolean unallocated,
            @RequestParam(defaultValue="0") @Min(0) int page, @RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        projects.requireProject(auth,projectId,false);
        return reservations.list(projectId,inventory.visibleWarehouseIds(auth),status,bomItemId,unallocated,page,size);
    }

    @GetMapping("/{id}/history")
    @Transactional(readOnly=true)
    ProjectController.Page<Event> history(JwtAuthenticationToken auth, @PathVariable @Positive long projectId,
            @PathVariable @Positive long id, @RequestParam(defaultValue="0") @Min(0) int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        projects.requireProject(auth,projectId,false);
        reservations.visible(projectId,id,inventory.visibleWarehouseIds(auth));
        return reservations.history(id,page,size);
    }

    @PostMapping
    @Transactional
    ResponseEntity<Reservation> create(JwtAuthenticationToken auth, @PathVariable @Positive long projectId,
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody Create input) {
        require(auth,"reservation.create");
        var project = projects.requireProject(auth,projectId,true);
        var reservation = reservations.create(project,auth.getName(),inventory.visibleWarehouseIds(auth),key,input);
        return ResponseEntity.created(URI.create("/api/projects/" + projectId + "/reservations/" + reservation.id())).body(reservation);
    }

    @GetMapping("/{id}")
    @Transactional(readOnly=true)
    Reservation detail(JwtAuthenticationToken auth, @PathVariable @Positive long projectId, @PathVariable @Positive long id) {
        projects.requireProject(auth,projectId,false);
        return reservations.visible(projectId,id,inventory.visibleWarehouseIds(auth));
    }

    @PutMapping("/{id}")
    @Transactional
    Reservation edit(JwtAuthenticationToken auth, @PathVariable @Positive long projectId, @PathVariable @Positive long id,
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody Change input) {
        require(auth,"reservation.create");
        var project = projects.requireProject(auth,projectId,true);
        return reservations.change(project,id,auth.getName(),inventory.visibleWarehouseIds(auth),key,input);
    }

    @PostMapping("/{id}/release")
    @Transactional
    Reservation release(JwtAuthenticationToken auth, @PathVariable @Positive long projectId, @PathVariable @Positive long id,
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody Release input) {
        require(auth,"reservation.release");
        projects.requireProject(auth,projectId,true);
        return reservations.release(projectId,id,auth.getName(),inventory.visibleWarehouseIds(auth),key,input);
    }

    private static boolean has(JwtAuthenticationToken auth, String permission) {
        return auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals(permission));
    }

    private static void require(JwtAuthenticationToken auth, String permission) {
        if (!has(auth,permission)) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Reservation permission is required.");
    }
}

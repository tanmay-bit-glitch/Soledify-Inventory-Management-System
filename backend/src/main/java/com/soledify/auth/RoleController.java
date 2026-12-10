package com.soledify.auth;

import static com.soledify.auth.AuthModels.*;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@RequestMapping("/api/roles")
@Tag(name = "Roles & RBAC")
@SecurityRequirement(name = "warehouseBearer")
public class RoleController {
    private final RbacAdminService admin;

    RoleController(RbacAdminService admin) {
        this.admin = admin;
    }

    @GetMapping
    Page<RoleSummary> list(
            JwtAuthenticationToken auth,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        UserController.requireAny(auth, "users.read", "users.manage", "roles.manage");
        return admin.listRoles(page, size);
    }

    @GetMapping("/{id}")
    RoleDetail detail(JwtAuthenticationToken auth, @PathVariable @Positive long id) {
        UserController.requireAny(auth, "users.read", "users.manage", "roles.manage");
        return admin.getRole(id);
    }

    @PostMapping
    ResponseEntity<RoleDetail> create(JwtAuthenticationToken auth, @Valid @RequestBody CreateRoleRequest input) {
        UserController.requireAny(auth, "roles.manage");
        var created = admin.createRole(input, auth.getName());
        return ResponseEntity.created(URI.create("/api/roles/" + created.id())).body(created);
    }

    @PutMapping("/{id}")
    RoleDetail update(
            JwtAuthenticationToken auth,
            @PathVariable @Positive long id,
            @Valid @RequestBody UpdateRoleRequest input) {
        UserController.requireAny(auth, "roles.manage");
        return admin.updateRole(id, input, auth.getName());
    }
}

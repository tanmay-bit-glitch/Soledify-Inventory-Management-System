package com.soledify.auth;

import static com.soledify.auth.AuthModels.*;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.net.URI;
import org.springframework.http.HttpStatus;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Validated
@RequestMapping("/api/users")
@Tag(name = "Users & Scopes")
@SecurityRequirement(name = "warehouseBearer")
public class UserController {
    private final RbacAdminService admin;

    UserController(RbacAdminService admin) {
        this.admin = admin;
    }

    @GetMapping("/directory")
    Page<DirectoryUser> directory(
            JwtAuthenticationToken auth,
            @RequestParam(defaultValue = "") @Size(max = 120) String search,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        requireAny(auth, "users.read", "users.manage", "warehouse.manage", "project.manage");
        return admin.directory(search, page, size);
    }

    @GetMapping
    Page<UserSummary> list(
            JwtAuthenticationToken auth,
            @RequestParam(defaultValue = "") @Size(max = 120) String search,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "") @Size(max = 64) String role,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        requireAny(auth, "users.read", "users.manage");
        return admin.listUsers(search, active, role, page, size);
    }

    @GetMapping("/{id}")
    UserDetail detail(JwtAuthenticationToken auth, @PathVariable @Positive long id) {
        requireAny(auth, "users.read", "users.manage");
        return admin.getUser(id);
    }

    @PostMapping
    ResponseEntity<UserDetail> create(JwtAuthenticationToken auth, @Valid @RequestBody CreateUserRequest input) {
        requireAny(auth, "users.manage");
        var created = admin.createUser(input, auth.getName());
        return ResponseEntity.created(URI.create("/api/users/" + created.id())).body(created);
    }

    @PutMapping("/{id}")
    UserDetail update(
            JwtAuthenticationToken auth,
            @PathVariable @Positive long id,
            @Valid @RequestBody UpdateUserRequest input) {
        requireAny(auth, "users.manage");
        return admin.updateUser(id, input, auth.getName());
    }

    @PostMapping("/{id}/disable")
    UserDetail disable(
            JwtAuthenticationToken auth,
            @PathVariable @Positive long id,
            @Valid @RequestBody VersionRequest input) {
        requireAny(auth, "users.manage");
        return admin.disableUser(id, input, auth.getName());
    }

    @PostMapping("/{id}/enable")
    UserDetail enable(
            JwtAuthenticationToken auth,
            @PathVariable @Positive long id,
            @Valid @RequestBody VersionRequest input) {
        requireAny(auth, "users.manage");
        return admin.enableUser(id, input, auth.getName());
    }

    @PutMapping("/{id}/roles")
    UserDetail assignRoles(
            JwtAuthenticationToken auth,
            @PathVariable @Positive long id,
            @Valid @RequestBody AssignRolesRequest input) {
        requireAny(auth, "users.manage");
        return admin.assignRoles(id, input, auth.getName());
    }

    @PutMapping("/{id}/scopes")
    UserDetail assignScopes(
            JwtAuthenticationToken auth,
            @PathVariable @Positive long id,
            @Valid @RequestBody AssignScopesRequest input) {
        requireAny(auth, "users.manage");
        return admin.assignScopes(id, input, auth.getName());
    }

    @PostMapping("/{id}/reset-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void resetPassword(
            JwtAuthenticationToken auth,
            @PathVariable @Positive long id,
            @Valid @RequestBody ResetPasswordRequest input) {
        requireAny(auth, "users.manage");
        admin.resetPassword(id, input, auth.getName());
    }

    static void requireAny(JwtAuthenticationToken auth, String... permissions) {
        var allowed = java.util.Set.of(permissions);
        boolean ok = auth.getAuthorities().stream().anyMatch(a -> allowed.contains(a.getAuthority()));
        if (!ok) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have the required permission.");
        }
    }
}

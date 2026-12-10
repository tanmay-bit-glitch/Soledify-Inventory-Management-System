package com.soledify.auth;

import static com.soledify.auth.AuthModels.*;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/permissions")
@Tag(name = "Permissions Catalog")
@SecurityRequirement(name = "warehouseBearer")
public class PermissionController {
    private final RbacAdminService admin;

    PermissionController(RbacAdminService admin) {
        this.admin = admin;
    }

    @GetMapping
    List<PermissionItem> list(JwtAuthenticationToken auth) {
        UserController.requireAny(auth, "users.read", "users.manage", "roles.manage");
        return admin.listPermissions();
    }
}

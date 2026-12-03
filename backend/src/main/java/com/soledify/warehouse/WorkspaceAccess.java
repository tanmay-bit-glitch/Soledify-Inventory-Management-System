package com.soledify.warehouse;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@SecurityRequirement(name = "warehouseBearer")
class WorkspaceAccess {
    private final boolean development;
    WorkspaceAccess(Environment environment) {
        development = environment.acceptsProfiles(Profiles.of("dev"));
    }

    record Session(boolean warehouses, boolean projects, boolean canCreate, boolean canManage, boolean developmentData) {}

    @GetMapping("/api/workspace")
    Session session(JwtAuthenticationToken auth) {
        var permissions = auth.getAuthorities().stream().map(a -> a.getAuthority()).toList();
        boolean manage = permissions.contains("warehouse.manage");
        return new Session(manage || permissions.contains("warehouse.read"),
                permissions.contains("project.manage") || permissions.contains("project.read"),
                manage && permissions.contains("warehouse.all"),manage,development);
    }
}

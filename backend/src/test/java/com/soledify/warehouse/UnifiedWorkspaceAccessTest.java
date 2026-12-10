package com.soledify.warehouse;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class UnifiedWorkspaceAccessTest {

    @Test
    void separatesWarehouseAllFromCanCreateAndHidesUnclaimedProdPortals() {
        var prodEnv = new MockEnvironment();
        var access = new WorkspaceAccess(prodEnv);

        var globalWithoutCreate = token(List.of(
                "warehouse.read", "warehouse.manage", "warehouse.all",
                "catalog.read", "inventory.read", "supplier.read",
                "portal.supplier", "portal.customer"), Map.of());
        WorkspaceAccess.Session prodSession = access.session(globalWithoutCreate);

        assertFalse(prodSession.canCreate(), "warehouse.all must never grant warehouse creation");
        assertTrue(prodSession.warehouses());
        assertTrue(prodSession.canManage());
        assertTrue(prodSession.catalog());
        assertFalse(prodSession.canManageCatalog());
        assertTrue(prodSession.inventory());
        assertTrue(prodSession.suppliers());
        assertFalse(prodSession.supplierPortal(), "Prod portal requires supplier_id claim");
        assertFalse(prodSession.customerPortal(), "Prod portal requires customer_id claim");
        assertFalse(prodSession.developmentData());

        var creatorWithClaims = token(List.of(
                "warehouse.create", "catalog.manage", "users.manage",
                "purchase_order.approve", "portal.supplier", "portal.customer"),
                Map.of("supplier_id", 7L, "customer_id", 9L));
        WorkspaceAccess.Session adminSession = access.session(creatorWithClaims);

        assertTrue(adminSession.canCreate());
        assertTrue(adminSession.admin());
        assertTrue(adminSession.catalog());
        assertTrue(adminSession.canManageCatalog());
        assertTrue(adminSession.purchaseOrders());
        assertTrue(adminSession.purchaseOrderApprove());
        assertTrue(adminSession.supplierPortal());
        assertEquals(7L, adminSession.supplierPortalId());
        assertTrue(adminSession.customerPortal());
        assertEquals(9L, adminSession.customerPortalId());
    }

    private static JwtAuthenticationToken token(List<String> permissions, Map<String, Object> extra) {
        var builder = Jwt.withTokenValue("test-token")
                .header("alg", "HS256")
                .subject("test-user")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .claim("permissions", permissions);
        extra.forEach(builder::claim);
        var authorities = permissions.stream().map(SimpleGrantedAuthority::new).toList();
        return new JwtAuthenticationToken(builder.build(), authorities, "test-user");
    }
}

package com.soledify.portal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

import com.soledify.export.DocumentExportService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

class PortalSecurityTest {

    @Test
    void productionPortalAccessFailsClosedWhenPartnerClaimIsMissingEvenWithPreviewAuthority() {
        var prodEnv = new MockEnvironment();
        var service = new PortalService(mock(JdbcClient.class), new DocumentExportService(), prodEnv);
        var supController = new SupplierPortalController(service);
        var custController = new CustomerPortalController(service);

        var tokenWithoutSupClaim = token("portal-user", List.of("portal.supplier", "supplier.manage"), Map.of());
        ResponseStatusException supEx = assertThrows(ResponseStatusException.class,
                () -> supController.dashboard(1L, tokenWithoutSupClaim));
        assertEquals(HttpStatus.FORBIDDEN, supEx.getStatusCode());

        var tokenWithoutCustClaim = token("portal-user", List.of("portal.customer", "customer.manage"), Map.of());
        ResponseStatusException custEx = assertThrows(ResponseStatusException.class,
                () -> custController.dashboard(1L, tokenWithoutCustClaim));
        assertEquals(HttpStatus.FORBIDDEN, custEx.getStatusCode());
    }

    @Test
    void devPortalAccessStillFailsClosedWithoutPreviewPermissionOrCrossPartnerRequest() {
        var devEnv = new MockEnvironment();
        devEnv.setActiveProfiles("dev");
        var service = new PortalService(mock(JdbcClient.class), new DocumentExportService(), devEnv);
        var supController = new SupplierPortalController(service);
        var custController = new CustomerPortalController(service);

        var barePortalSup = token("portal-sup", List.of("portal.supplier"), Map.of());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> supController.dashboard(1L, barePortalSup)).getStatusCode());

        var barePortalCust = token("portal-cust", List.of("portal.customer"), Map.of());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> custController.dashboard(1L, barePortalCust)).getStatusCode());

        var scopedSup = token("portal-sup", List.of("portal.supplier"), Map.of("supplier_id", 10L));
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> supController.dashboard(11L, scopedSup)).getStatusCode());

        var scopedCust = token("portal-cust", List.of("portal.customer"), Map.of("customer_id", 20L));
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> custController.dashboard(21L, scopedCust)).getStatusCode());
    }

    private static JwtAuthenticationToken token(String subject, List<String> permissions, Map<String, Object> extra) {
        var builder = Jwt.withTokenValue("test-token")
                .header("alg", "HS256")
                .subject(subject)
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .claim("permissions", permissions);
        extra.forEach(builder::claim);
        var authorities = permissions.stream().map(SimpleGrantedAuthority::new).toList();
        return new JwtAuthenticationToken(builder.build(), authorities, subject);
    }
}

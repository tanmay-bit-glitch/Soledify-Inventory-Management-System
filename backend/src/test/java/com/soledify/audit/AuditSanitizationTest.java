package com.soledify.audit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.soledify.audit.AuditModels.AuditPage;
import com.soledify.warehouse.WarehouseScope;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

class AuditSanitizationTest {

    @Test
    void sanitizesSensitiveMetadataKeysRecursivelyBeforeLoggingOrPersistence() {
        var sanitized = SpringSecurityAuditPublisher.sanitizeMap(Map.of(
                "warehouseId", 7L,
                "password", "SuperSecret123!",
                "refreshToken", "raw-token-value",
                "nested", Map.of("apiSecret", "abc", "sku", "DEMO-PV550")
        ));

        assertEquals(7L, sanitized.get("warehouseId"));
        assertEquals("[REDACTED]", sanitized.get("password"));
        assertEquals("[REDACTED]", sanitized.get("refreshToken"));
        @SuppressWarnings("unchecked")
        var nested = (Map<String, Object>) sanitized.get("nested");
        assertEquals("[REDACTED]", nested.get("apiSecret"));
        assertEquals("DEMO-PV550", nested.get("sku"));
    }

    @Test
    void auditPublisherKeepsSingleArgUnitTestCompatibilityWithoutDatabaseBean() {
        ApplicationEventPublisher bus = mock(ApplicationEventPublisher.class);
        var publisher = new SpringSecurityAuditPublisher(bus);
        var ev = SecurityAuditEvent.of("admin", "PROCUREMENT", "GRN_POSTED", "GRN", "1", "SUCCESS",
                "Posted GRN", Map.of("warehouseId", 1L, "token", "secret"));
        assertDoesNotThrow(() -> publisher.publish(ev));
    }

    @Test
    void auditControllerRejectsNonAdminUsersWithoutAuditRead() {
        var controller = new AuditController(mock(AuditService.class));
        Jwt jwt = Jwt.withTokenValue("tok")
                .header("alg", "none")
                .subject("wh-mgr")
                .claim("permissions", List.of("warehouse.read", "warehouse.manage"))
                .build();
        var auth = new JwtAuthenticationToken(jwt,
                List.of(new SimpleGrantedAuthority("warehouse.read"), new SimpleGrantedAuthority("warehouse.manage")),
                "wh-mgr");

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> controller.list(0, 25, null, null, null, null, null, null, null, null, null, "", auth));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void auditControllerForwardsScopedClaimsAndFilterParamsForAuditReadAndRolesManage() {
        AuditService service = mock(AuditService.class);
        var expected = new AuditPage(List.of(), 0L, 1, 10);
        when(service.list(anyInt(), anyInt(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), anyBoolean(), anyList()))
                .thenReturn(expected);
        var controller = new AuditController(service);

        Jwt auditOnlyJwt = Jwt.withTokenValue("tok-audit")
                .header("alg", "none")
                .subject("scoped-auditor")
                .claim("permissions", List.of("audit.read"))
                .claim("warehouse_ids", List.of(10L, 12L))
                .claim("project_ids", List.of(77L))
                .build();
        var auditOnlyAuth = new JwtAuthenticationToken(auditOnlyJwt,
                List.of(new SimpleGrantedAuthority("audit.read")), "scoped-auditor");

        AuditPage page = controller.list(1, 10, "INVENTORY", "STOCK_RECEIVED", null, null, null,
                10L, 77L, null, null, "SKU", auditOnlyAuth);
        assertSame(expected, page);

        var scopeCap = ArgumentCaptor.forClass(WarehouseScope.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Long>> projCap = ArgumentCaptor.forClass(List.class);
        verify(service).list(eq(1), eq(10), eq("INVENTORY"), eq("STOCK_RECEIVED"), isNull(), isNull(), isNull(),
                eq(10L), eq(77L), isNull(), isNull(), eq("SKU"), scopeCap.capture(), eq(false), projCap.capture());
        assertFalse(scopeCap.getValue().all());
        assertTrue(scopeCap.getValue().canAccess(10L));
        assertFalse(scopeCap.getValue().canAccess(99L));
        assertEquals(List.of(77L), projCap.getValue());

        Jwt adminJwt = Jwt.withTokenValue("tok-admin")
                .header("alg", "none")
                .subject("super-admin")
                .claim("permissions", List.of("roles.manage", "warehouse.all", "project.all"))
                .build();
        var adminAuth = new JwtAuthenticationToken(adminJwt,
                List.of(new SimpleGrantedAuthority("roles.manage"),
                        new SimpleGrantedAuthority("warehouse.all"),
                        new SimpleGrantedAuthority("project.all")),
                "super-admin");
        assertSame(expected, controller.list(0, 25, null, null, null, null, null,
                null, null, null, null, "", adminAuth));
        verify(service).list(eq(0), eq(25), isNull(), isNull(), isNull(), isNull(), isNull(),
                isNull(), isNull(), isNull(), isNull(), eq(""), scopeCap.capture(), eq(true), eq(List.of()));
        assertTrue(scopeCap.getValue().all());
    }
}

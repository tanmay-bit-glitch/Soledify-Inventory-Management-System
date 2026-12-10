package com.soledify.catalog;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.soledify.audit.AuditEventPublisher;
import com.soledify.audit.SecurityAuditEvent;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

class CatalogTest {
    private CatalogRepository repository;
    private List<SecurityAuditEvent> events;
    private CatalogService service;
    private CatalogController controller;

    @BeforeEach
    void setUp() {
        repository = mock(CatalogRepository.class);
        events = new ArrayList<>();
        AuditEventPublisher audit = events::add;
        service = new CatalogService(repository, audit);
        controller = new CatalogController(service);
    }

    @Test
    void unitRulesValidateAllowedUnitsAndPrecision() {
        assertEquals("each", UnitRules.normalizeAndValidate(" EACH "));
        assertEquals("m", UnitRules.normalizeAndValidate("m"));
        assertTrue(UnitRules.isValidQuantity("each", new BigDecimal("5.000")));
        assertFalse(UnitRules.isValidQuantity("each", new BigDecimal("5.5")));
        assertTrue(UnitRules.isValidQuantity("m", new BigDecimal("12.250")));
        assertFalse(UnitRules.isValidQuantity("m", new BigDecimal("1.1234")));
        assertThrows(IllegalArgumentException.class, () -> UnitRules.normalizeAndValidate("litres"));
    }

    @Test
    void categoryCrudRejectsDuplicatesAndReferencedDeletes() {
        when(repository.categoryNameExists("Solar modules", null)).thenReturn(true);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> service.createCategory(new CatalogModels.CategoryInput("Solar modules"), "usr-1")).getStatusCode());

        when(repository.categoryNameExists("Mounting", null)).thenReturn(false);
        when(repository.insertCategory("Mounting")).thenReturn(9L);
        when(repository.findCategoryById(9L, false))
                .thenReturn(Optional.of(new CatalogRepository.CategoryRow(9L, "Mounting", 0L)));
        var created = service.createCategory(new CatalogModels.CategoryInput(" Mounting "), "usr-1");
        assertEquals("Mounting", created.name());
        assertEquals("CATEGORY_CREATED", events.getLast().action());

        when(repository.findCategoryById(9L, true))
                .thenReturn(Optional.of(new CatalogRepository.CategoryRow(9L, "Mounting", 2L)));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> service.deleteCategory(9L, "usr-1")).getStatusCode());
    }

    @Test
    void variantLifecyclePreservesIdBlocksUnsafeEditsAndGatesCost() {
        var row = new CatalogRepository.VariantRow(
                44L, 10L, "550 W Panel", 1L, "Solar modules",
                "DEMO-PV550", "each", null, null, null,
                "550 W bifacial", "GRP-A",
                "PV_MODULE", "SolarCo", "{\"ratedPowerW\":550}",
                new BigDecimal("8950.00"), "INR", true);

        when(repository.findVariantById(44L, false)).thenReturn(Optional.of(row));
        when(repository.findVariantReferenceSources(44L))
                .thenReturn(List.of("warehouse_inventory_positions", "project_bom"));

        var redacted = service.getVariant(44L, false);
        assertNull(redacted.technicalProfile().unitPrice());
        assertNull(redacted.technicalProfile().currency());
        assertTrue(redacted.technicalProfile().costRedacted());

        var withCost = service.getVariant(44L, true);
        assertEquals(new BigDecimal("8950.00"), withCost.technicalProfile().unitPrice());
        assertEquals("INR", withCost.technicalProfile().currency());
        assertFalse(withCost.technicalProfile().costRedacted());

        when(repository.findVariantById(44L, true)).thenReturn(Optional.of(row));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> service.deleteVariant(44L, "usr-1")).getStatusCode());

        when(repository.skuExists("DEMO-PV550", 44L)).thenReturn(false);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> service.updateVariant(
                        44L,
                        new CatalogModels.VariantInput("DEMO-PV550", "m", null, null, null),
                        "usr-1",
                        false)).getStatusCode());

        assertEquals(HttpStatus.NOT_IMPLEMENTED, service.lifecycleMigrationRequired("Product").getStatusCode());
    }

    @Test
    void inactiveFilterRejectsWith501AndPermissionsEnforced() {
        assertEquals(HttpStatus.NOT_IMPLEMENTED, assertThrows(ResponseStatusException.class,
                () -> service.listCategories("", false, 0, 20)).getStatusCode());
        assertEquals(HttpStatus.NOT_IMPLEMENTED, assertThrows(ResponseStatusException.class,
                () -> service.listProducts("", null, false, "name", 0, 20)).getStatusCode());
        assertEquals(HttpStatus.NOT_IMPLEMENTED, assertThrows(ResponseStatusException.class,
                () -> service.listVariants("", null, "", "", false, 0, 20)).getStatusCode());

        var reader = authWith("catalog.read");
        assertEquals(6, controller.units(reader).size());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> controller.createCategory(reader, new CatalogModels.CategoryInput("Cables"))).getStatusCode());

        var outsider = authWith("warehouse.read");
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> controller.listCategories(outsider, "", null, 0, 20)).getStatusCode());
    }

    @Test
    void repositoryJsonObjectParserHandlesInvalidJsonGracefully() {
        var repo = new CatalogRepository(null, new ObjectMapper());
        assertEquals(Map.of(), repo.parseJsonObject(null));
        assertEquals(Map.of(), repo.parseJsonObject("not-json"));
        assertEquals(550, repo.parseJsonObject("{\"ratedPowerW\":550}").get("ratedPowerW"));
    }

    private static JwtAuthenticationToken authWith(String... perms) {
        Jwt jwt = Jwt.withTokenValue("tok")
                .header("alg", "HS256")
                .issuer("soledify-auth")
                .subject("usr-tester")
                .audience(List.of("soledify-warehouse"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(600))
                .build();
        var authorities = java.util.Arrays.stream(perms)
                .<org.springframework.security.core.GrantedAuthority>map(SimpleGrantedAuthority::new)
                .toList();
        return new JwtAuthenticationToken(jwt, authorities);
    }
}

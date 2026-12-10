package com.soledify.catalog;

import static com.soledify.catalog.CatalogModels.*;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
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
@RequestMapping("/api/catalog")
@Tag(name = "Product & Material Catalogue")
@SecurityRequirement(name = "warehouseBearer")
public class CatalogController {
    private final CatalogService service;

    CatalogController(CatalogService service) {
        this.service = service;
    }

    @GetMapping("/units")
    List<UnitRules.UnitDefinition> units(JwtAuthenticationToken auth) {
        requireRead(auth);
        return UnitRules.supportedUnits();
    }

    @GetMapping("/categories")
    Page<CategorySummary> listCategories(
            JwtAuthenticationToken auth,
            @RequestParam(defaultValue = "") @Size(max = 120) String search,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size) {
        requireRead(auth);
        return service.listCategories(search, active, page, size);
    }

    @GetMapping("/categories/{id}")
    CategorySummary getCategory(JwtAuthenticationToken auth, @PathVariable @Positive long id) {
        requireRead(auth);
        return service.getCategory(id);
    }

    @PostMapping("/categories")
    ResponseEntity<CategorySummary> createCategory(
            JwtAuthenticationToken auth,
            @Valid @RequestBody CategoryInput input) {
        requireManage(auth);
        var created = service.createCategory(input, auth.getName());
        return ResponseEntity.created(URI.create("/api/catalog/categories/" + created.id())).body(created);
    }

    @PutMapping("/categories/{id}")
    CategorySummary updateCategory(
            JwtAuthenticationToken auth,
            @PathVariable @Positive long id,
            @Valid @RequestBody CategoryInput input) {
        requireManage(auth);
        return service.updateCategory(id, input, auth.getName());
    }

    @DeleteMapping("/categories/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteCategory(JwtAuthenticationToken auth, @PathVariable @Positive long id) {
        requireManage(auth);
        service.deleteCategory(id, auth.getName());
    }

    @PostMapping("/categories/{id}/deactivate")
    CategorySummary deactivateCategory(JwtAuthenticationToken auth, @PathVariable @Positive long id) {
        requireManage(auth);
        return service.setCategoryActive(id, false, auth.getName());
    }

    @PostMapping("/categories/{id}/activate")
    CategorySummary activateCategory(JwtAuthenticationToken auth, @PathVariable @Positive long id) {
        requireManage(auth);
        return service.setCategoryActive(id, true, auth.getName());
    }

    @GetMapping("/products")
    Page<ProductSummary> listProducts(
            JwtAuthenticationToken auth,
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(required = false) @Positive Long categoryId,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "name") @Size(max = 24) String sort,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        requireRead(auth);
        return service.listProducts(search, categoryId, active, sort, page, size);
    }

    @GetMapping("/products/{id}")
    ProductDetail getProduct(JwtAuthenticationToken auth, @PathVariable @Positive long id) {
        requireRead(auth);
        return service.getProduct(id, canReadCost(auth));
    }

    @PostMapping("/products")
    ResponseEntity<ProductDetail> createProduct(
            JwtAuthenticationToken auth,
            @Valid @RequestBody ProductInput input) {
        requireManage(auth);
        var created = service.createProduct(input, auth.getName(), canReadCost(auth));
        return ResponseEntity.created(URI.create("/api/catalog/products/" + created.id())).body(created);
    }

    @PutMapping("/products/{id}")
    ProductDetail updateProduct(
            JwtAuthenticationToken auth,
            @PathVariable @Positive long id,
            @Valid @RequestBody ProductInput input) {
        requireManage(auth);
        return service.updateProduct(id, input, auth.getName(), canReadCost(auth));
    }

    @DeleteMapping("/products/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteProduct(JwtAuthenticationToken auth, @PathVariable @Positive long id) {
        requireManage(auth);
        service.deleteProduct(id, auth.getName());
    }

    @PostMapping("/products/{id}/deactivate")
    ProductDetail deactivateProduct(JwtAuthenticationToken auth, @PathVariable @Positive long id) {
        requireManage(auth);
        return service.setProductActive(id, false, auth.getName(), canReadCost(auth));
    }

    @PostMapping("/products/{id}/activate")
    ProductDetail activateProduct(JwtAuthenticationToken auth, @PathVariable @Positive long id) {
        requireManage(auth);
        return service.setProductActive(id, true, auth.getName(), canReadCost(auth));
    }

    @GetMapping("/variants")
    Page<VariantSummary> listVariants(
            JwtAuthenticationToken auth,
            @RequestParam(defaultValue = "") @Size(max = 120) String search,
            @RequestParam(required = false) @Positive Long categoryId,
            @RequestParam(defaultValue = "") @Size(max = 20) String unit,
            @RequestParam(defaultValue = "") @Size(max = 20) String family,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        requireRead(auth);
        return service.listVariants(search, categoryId, unit, family, active, page, size);
    }

    @GetMapping("/variants/{variantId}")
    VariantDetail getVariant(JwtAuthenticationToken auth, @PathVariable @Positive long variantId) {
        requireRead(auth);
        return service.getVariant(variantId, canReadCost(auth));
    }

    @GetMapping("/products/{id}/variants")
    List<VariantDetail> listVariantsForProduct(JwtAuthenticationToken auth, @PathVariable @Positive long id) {
        requireRead(auth);
        return service.listVariantsByProduct(id, canReadCost(auth));
    }

    @PostMapping("/products/{id}/variants")
    ResponseEntity<VariantDetail> createVariant(
            JwtAuthenticationToken auth,
            @PathVariable @Positive long id,
            @Valid @RequestBody VariantInput input) {
        requireManage(auth);
        var created = service.createVariant(id, input, auth.getName(), canReadCost(auth));
        return ResponseEntity.created(URI.create("/api/catalog/variants/" + created.id())).body(created);
    }

    @PutMapping("/variants/{variantId}")
    VariantDetail updateVariant(
            JwtAuthenticationToken auth,
            @PathVariable @Positive long variantId,
            @Valid @RequestBody VariantInput input) {
        requireManage(auth);
        return service.updateVariant(variantId, input, auth.getName(), canReadCost(auth));
    }

    @DeleteMapping("/variants/{variantId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteVariant(JwtAuthenticationToken auth, @PathVariable @Positive long variantId) {
        requireManage(auth);
        service.deleteVariant(variantId, auth.getName());
    }

    @PutMapping("/variants/{variantId}/bom-profile")
    VariantDetail upsertBomProfile(
            JwtAuthenticationToken auth,
            @PathVariable @Positive long variantId,
            @Valid @RequestBody BomProfileInput input) {
        requireManage(auth);
        return service.upsertBomProfile(variantId, input, auth.getName(), canReadCost(auth));
    }

    @PutMapping("/variants/{variantId}/technical-profile")
    VariantDetail upsertTechnicalProfile(
            JwtAuthenticationToken auth,
            @PathVariable @Positive long variantId,
            @Valid @RequestBody TechnicalProfileInput input) {
        requireManage(auth);
        return service.upsertTechnicalProfile(variantId, input, auth.getName(), canReadCost(auth));
    }

    @PostMapping("/variants/{variantId}/deactivate")
    VariantDetail deactivateVariant(JwtAuthenticationToken auth, @PathVariable @Positive long variantId) {
        requireManage(auth);
        return service.setVariantActive(variantId, false, auth.getName(), canReadCost(auth));
    }

    @PostMapping("/variants/{variantId}/activate")
    VariantDetail activateVariant(JwtAuthenticationToken auth, @PathVariable @Positive long variantId) {
        requireManage(auth);
        return service.setVariantActive(variantId, true, auth.getName(), canReadCost(auth));
    }

    private static void requireRead(JwtAuthenticationToken auth) {
        requireAny(auth, "catalog.read", "catalog.manage");
    }

    private static void requireManage(JwtAuthenticationToken auth) {
        requireAny(auth, "catalog.manage");
    }

    private static boolean canReadCost(JwtAuthenticationToken auth) {
        return auth.getAuthorities().stream().anyMatch(a -> "inventory.cost.read".equals(a.getAuthority()));
    }

    private static void requireAny(JwtAuthenticationToken auth, String... permissions) {
        var allowed = Set.of(permissions);
        boolean ok = auth.getAuthorities().stream().anyMatch(a -> allowed.contains(a.getAuthority()));
        if (!ok) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have the required permission.");
        }
    }
}

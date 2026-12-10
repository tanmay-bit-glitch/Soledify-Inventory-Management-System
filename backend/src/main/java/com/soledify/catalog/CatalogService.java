package com.soledify.catalog;

import static com.soledify.catalog.CatalogModels.*;

import com.soledify.audit.AuditEventPublisher;
import com.soledify.audit.SecurityAuditEvent;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

/**
 * Business rules, uniqueness/reference validation, cost gating, and audit publication
 * for product categories, products, variants, and profiles.
 */
@Service
class CatalogService {
    private final CatalogRepository repository;
    private final AuditEventPublisher audit;

    CatalogService(CatalogRepository repository, AuditEventPublisher audit) {
        this.repository = repository;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    Page<CategorySummary> listCategories(String search, Boolean active, int page, int size) {
        long total = repository.countCategories(search, active);
        var items = repository.listCategories(search, active, page, size).stream()
                .map(c -> new CategorySummary(c.id(), c.name(), c.productCount(), c.active(), true))
                .toList();
        return new Page<>(items, total, page, size);
    }

    @Transactional(readOnly = true)
    CategorySummary getCategory(long id) {
        var row = repository.findCategoryById(id, false)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found."));
        return new CategorySummary(row.id(), row.name(), row.productCount(), row.active(), true);
    }

    @Transactional
    CategorySummary createCategory(CategoryInput input, String actor) {
        String name = input.name().strip();
        if (repository.categoryNameExists(name, null)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A category with that name already exists.");
        }
        long id;
        try {
            id = repository.insertCategory(name);
        } catch (DuplicateKeyException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A category with that name already exists.");
        }
        audit.publish(SecurityAuditEvent.of(
                actor, "CATALOG", "CATEGORY_CREATED", "CATEGORY", Long.toString(id), "SUCCESS",
                "Created product category.", Map.of("name", name)));
        return getCategory(id);
    }

    @Transactional
    CategorySummary updateCategory(long id, CategoryInput input, String actor) {
        var existing = repository.findCategoryById(id, true)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found."));
        String name = input.name().strip();
        if (repository.categoryNameExists(name, id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A category with that name already exists.");
        }
        try {
            repository.updateCategory(id, name);
        } catch (DuplicateKeyException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A category with that name already exists.");
        }
        audit.publish(SecurityAuditEvent.of(
                actor, "CATALOG", "CATEGORY_UPDATED", "CATEGORY", Long.toString(id), "SUCCESS",
                "Updated product category.", Map.of("previousName", existing.name(), "name", name)));
        return getCategory(id);
    }

    @Transactional
    void deleteCategory(long id, String actor) {
        var existing = repository.findCategoryById(id, true)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found."));
        if (existing.productCount() > 0) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Cannot delete category referenced by existing products.");
        }
        try {
            repository.deleteCategory(id);
        } catch (DataIntegrityViolationException error) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Cannot delete category referenced by existing products.");
        }
        audit.publish(SecurityAuditEvent.of(
                actor, "CATALOG", "CATEGORY_DELETED", "CATEGORY", Long.toString(id), "SUCCESS",
                "Deleted unreferenced category.", Map.of("name", existing.name())));
    }

    @Transactional
    CategorySummary setCategoryActive(long id, boolean active, String actor) {
        var existing = repository.findCategoryById(id, true)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found."));
        if (existing.active() != active) {
            repository.setCategoryActive(id, active);
            audit.publish(SecurityAuditEvent.of(
                    actor,
                    "CATALOG",
                    active ? "CATEGORY_ACTIVATED" : "CATEGORY_DEACTIVATED",
                    "CATEGORY",
                    Long.toString(id),
                    "SUCCESS",
                    active ? "Activated product category." : "Deactivated product category and cascaded to its products and variants.",
                    Map.of("name", existing.name(), "active", active)));
        }
        return getCategory(id);
    }

    @Transactional(readOnly = true)
    Page<ProductSummary> listProducts(String search, Long categoryId, Boolean active, String sort, int page, int size) {
        long total = repository.countProducts(search, categoryId, active);
        var items = repository.listProducts(search, categoryId, active, sort, page, size).stream()
                .map(p -> {
                    var skus = repository.findSkusForProduct(p.id());
                    return new ProductSummary(
                            p.id(), p.categoryId(), p.categoryName(), p.name(), p.brand(), p.description(),
                            skus.size(), skus, p.active(), true);
                })
                .toList();
        return new Page<>(items, total, page, size);
    }

    @Transactional(readOnly = true)
    ProductDetail getProduct(long id, boolean includeCost) {
        var product = repository.findProductById(id, false)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found."));
        var variants = repository.listVariantsForProduct(id).stream()
                .map(v -> toVariantDetail(v, includeCost))
                .toList();
        boolean hasRefs = variants.stream().anyMatch(VariantDetail::referencedByOperations);
        return new ProductDetail(
                product.id(),
                product.categoryId(),
                product.categoryName(),
                product.name(),
                product.brand(),
                product.description(),
                product.active(),
                true,
                hasRefs,
                variants);
    }

    @Transactional
    ProductDetail createProduct(ProductInput input, String actor, boolean includeCost) {
        var category = repository.findCategoryById(input.categoryId(), true)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selected category does not exist."));
        if (!category.active()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Cannot create product under a deactivated category.");
        }
        String name = input.name().strip();
        String brand = cleanNullable(input.brand());
        String description = cleanNullable(input.description());
        if (repository.productNameExistsInCategory(input.categoryId(), name, null)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "A product with that name already exists in this category.");
        }
        long id = repository.insertProduct(input.categoryId(), name, brand, description);
        audit.publish(SecurityAuditEvent.of(
                actor, "CATALOG", "PRODUCT_CREATED", "PRODUCT", Long.toString(id), "SUCCESS",
                "Created catalogue product.", Map.of("categoryId", input.categoryId(), "name", name)));
        return getProduct(id, includeCost);
    }

    @Transactional
    ProductDetail updateProduct(long id, ProductInput input, String actor, boolean includeCost) {
        repository.findProductById(id, true)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found."));
        var category = repository.findCategoryById(input.categoryId(), false)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selected category does not exist."));
        if (!category.active()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Cannot move product into a deactivated category.");
        }
        String name = input.name().strip();
        String brand = cleanNullable(input.brand());
        String description = cleanNullable(input.description());
        if (repository.productNameExistsInCategory(input.categoryId(), name, id)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "A product with that name already exists in this category.");
        }
        repository.updateProduct(id, input.categoryId(), name, brand, description);
        audit.publish(SecurityAuditEvent.of(
                actor, "CATALOG", "PRODUCT_UPDATED", "PRODUCT", Long.toString(id), "SUCCESS",
                "Updated catalogue product.", Map.of("categoryId", input.categoryId(), "name", name)));
        return getProduct(id, includeCost);
    }

    @Transactional
    ProductDetail setProductActive(long id, boolean active, String actor, boolean includeCost) {
        var existing = repository.findProductById(id, true)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found."));
        if (active) {
            var category = repository.findCategoryById(existing.categoryId(), true)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found."));
            if (!category.active()) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Cannot activate product while its category (" + category.name() + ") is deactivated.");
            }
        }
        if (existing.active() != active) {
            repository.setProductActive(id, active);
            audit.publish(SecurityAuditEvent.of(
                    actor,
                    "CATALOG",
                    active ? "PRODUCT_ACTIVATED" : "PRODUCT_DEACTIVATED",
                    "PRODUCT",
                    Long.toString(id),
                    "SUCCESS",
                    active ? "Activated catalogue product." : "Deactivated catalogue product and its variants.",
                    Map.of("name", existing.name(), "active", active)));
        }
        return getProduct(id, includeCost);
    }

    @Transactional
    void deleteProduct(long id, String actor) {
        var existing = repository.findProductById(id, true)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found."));
        if (repository.countProductVariants(id) > 0) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Cannot delete product that still has variants.");
        }
        try {
            repository.deleteProduct(id);
        } catch (DataIntegrityViolationException error) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Cannot delete product referenced by variants or workflows.");
        }
        audit.publish(SecurityAuditEvent.of(
                actor, "CATALOG", "PRODUCT_DELETED", "PRODUCT", Long.toString(id), "SUCCESS",
                "Deleted unreferenced product.", Map.of("name", existing.name())));
    }

    @Transactional(readOnly = true)
    Page<VariantSummary> listVariants(
            String search, Long categoryId, String unit, String family, Boolean active, int page, int size) {
        String normalizedUnit = null;
        if (StringUtils.hasText(unit)) {
            normalizedUnit = validateUnitOrThrow(unit);
        }
        String normalizedFamily = null;
        if (StringUtils.hasText(family)) {
            normalizedFamily = family.strip().toUpperCase(Locale.ROOT);
            if (!List.of("PV_MODULE", "INVERTER", "DC_CABLE").contains(normalizedFamily)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported technical family filter.");
            }
        }
        long total = repository.countVariants(search, categoryId, normalizedUnit, normalizedFamily, active);
        var items = repository.listVariants(search, categoryId, normalizedUnit, normalizedFamily, active, page, size).stream()
                .map(CatalogService::toVariantSummary)
                .toList();
        return new Page<>(items, total, page, size);
    }

    @Transactional(readOnly = true)
    List<VariantDetail> listVariantsByProduct(long productId, boolean includeCost) {
        repository.findProductById(productId, false)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found."));
        return repository.listVariantsForProduct(productId).stream()
                .map(v -> toVariantDetail(v, includeCost))
                .toList();
    }

    @Transactional(readOnly = true)
    VariantDetail getVariant(long variantId, boolean includeCost) {
        var row = repository.findVariantById(variantId, false)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Variant not found."));
        return toVariantDetail(row, includeCost);
    }

    @Transactional
    VariantDetail createVariant(long productId, VariantInput input, String actor, boolean includeCost) {
        var product = repository.findProductById(productId, true)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found."));
        if (!product.active()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Cannot create SKU variant under a deactivated product.");
        }
        String sku = normalizeSku(input.sku());
        String unit = validateUnitOrThrow(input.inventoryUnit());
        if (repository.skuExists(sku, null)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "SKU already exists.");
        }
        long id;
        try {
            id = repository.insertVariant(
                    productId, sku, unit,
                    cleanNullable(input.sizeSystem()),
                    cleanNullable(input.shoeSize()),
                    cleanNullable(input.colour()));
        } catch (DuplicateKeyException error) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "SKU or variant option combination already exists.");
        }
        audit.publish(SecurityAuditEvent.of(
                actor, "CATALOG", "VARIANT_CREATED", "VARIANT", Long.toString(id), "SUCCESS",
                "Created product variant.", Map.of("productId", productId, "sku", sku, "unit", unit)));
        return getVariant(id, includeCost);
    }

    @Transactional
    VariantDetail updateVariant(long variantId, VariantInput input, String actor, boolean includeCost) {
        var existing = repository.findVariantById(variantId, true)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Variant not found."));
        String sku = normalizeSku(input.sku());
        String unit = validateUnitOrThrow(input.inventoryUnit());
        if (repository.skuExists(sku, variantId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "SKU already exists.");
        }
        if (!existing.inventoryUnit().equalsIgnoreCase(unit) && existing.referencedByOperations()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot change inventory unit for a variant referenced by warehouse stock or project BOMs.");
        }
        try {
            repository.updateVariant(
                    variantId, sku, unit,
                    cleanNullable(input.sizeSystem()),
                    cleanNullable(input.shoeSize()),
                    cleanNullable(input.colour()));
        } catch (DuplicateKeyException error) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "SKU or variant option combination already exists.");
        }
        audit.publish(SecurityAuditEvent.of(
                actor, "CATALOG", "VARIANT_UPDATED", "VARIANT", Long.toString(variantId), "SUCCESS",
                "Updated product variant preserving variant_id.",
                Map.of("previousSku", existing.sku(), "sku", sku, "unit", unit)));
        return getVariant(variantId, includeCost);
    }

    @Transactional
    void deleteVariant(long variantId, String actor) {
        var existing = repository.findVariantById(variantId, true)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Variant not found."));
        var refs = repository.findVariantReferenceSources(variantId);
        if (!refs.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot delete variant referenced by historical or operational records (" + String.join(", ", refs) + ").");
        }
        try {
            repository.deleteVariantAndProfiles(variantId);
        } catch (DataIntegrityViolationException error) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Cannot delete variant referenced by operational records.");
        }
        audit.publish(SecurityAuditEvent.of(
                actor, "CATALOG", "VARIANT_DELETED", "VARIANT", Long.toString(variantId), "SUCCESS",
                "Deleted unreferenced variant.", Map.of("sku", existing.sku())));
    }

    @Transactional
    VariantDetail upsertBomProfile(long variantId, BomProfileInput input, String actor, boolean includeCost) {
        repository.findVariantById(variantId, true)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Variant not found."));
        repository.upsertBomProfile(variantId, input.specifications().strip(), cleanNullable(input.compatibilityGroup()));
        audit.publish(SecurityAuditEvent.of(
                actor, "CATALOG", "BOM_PROFILE_UPDATED", "VARIANT", Long.toString(variantId), "SUCCESS",
                "Updated BOM material profile.", Map.of()));
        return getVariant(variantId, includeCost);
    }

    @Transactional
    VariantDetail upsertTechnicalProfile(
            long variantId, TechnicalProfileInput input, String actor, boolean includeCost) {
        repository.findVariantById(variantId, true)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Variant not found."));
        String currency = cleanNullable(input.currency());
        if (currency != null) {
            currency = currency.toUpperCase(Locale.ROOT);
        }
        if ((input.unitPrice() == null) != (currency == null)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Provide both unitPrice and 3-letter currency, or omit both.");
        }
        if (input.specifications().isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Technical profile specifications must include at least one attribute.");
        }
        repository.upsertTechnicalProfile(
                variantId,
                input.family().strip().toUpperCase(Locale.ROOT),
                input.manufacturer().strip(),
                input.specifications(),
                input.unitPrice(),
                currency);
        audit.publish(SecurityAuditEvent.of(
                actor, "CATALOG", "TECHNICAL_PROFILE_UPDATED", "VARIANT", Long.toString(variantId), "SUCCESS",
                "Updated variant technical profile.", Map.of("family", input.family().strip())));
        return getVariant(variantId, includeCost);
    }

    @Transactional
    VariantDetail setVariantActive(long variantId, boolean active, String actor, boolean includeCost) {
        var existing = repository.findVariantById(variantId, true)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Variant not found."));
        if (active && (!existing.categoryActive() || !existing.productActive())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot activate SKU " + existing.sku() + " while its parent product or category is deactivated.");
        }
        if (existing.active() != active) {
            repository.setVariantActive(variantId, active);
            audit.publish(SecurityAuditEvent.of(
                    actor,
                    "CATALOG",
                    active ? "VARIANT_ACTIVATED" : "VARIANT_DEACTIVATED",
                    "VARIANT",
                    Long.toString(variantId),
                    "SUCCESS",
                    active ? "Activated SKU variant." : "Deactivated SKU variant while preserving historical references.",
                    Map.of("sku", existing.sku(), "active", active)));
        }
        return getVariant(variantId, includeCost);
    }

    private VariantDetail toVariantDetail(CatalogRepository.VariantRow v, boolean includeCost) {
        List<String> refs = v.referencedByOperations()
                ? repository.findVariantReferenceSources(v.id())
                : List.of();
        BomMaterialProfileView bomProfile = v.bomSpecifications() != null
                ? new BomMaterialProfileView(v.bomSpecifications(), v.bomCompatibilityGroup())
                : null;
        TechnicalProfileView technicalProfile = null;
        if (v.techFamily() != null) {
            boolean costPresent = v.techUnitPrice() != null;
            technicalProfile = new TechnicalProfileView(
                    v.techFamily(),
                    v.techManufacturer(),
                    repository.parseJsonObject(v.techSpecificationsJson()),
                    includeCost ? v.techUnitPrice() : null,
                    includeCost ? v.techCurrency() : null,
                    costPresent && !includeCost);
        }
        return new VariantDetail(
                v.id(),
                v.productId(),
                v.productName(),
                v.categoryId(),
                v.categoryName(),
                v.sku(),
                v.inventoryUnit(),
                v.sizeSystem(),
                v.shoeSize(),
                v.colour(),
                v.active(),
                true,
                !refs.isEmpty(),
                refs,
                bomProfile,
                technicalProfile);
    }

    private static VariantSummary toVariantSummary(CatalogRepository.VariantRow v) {
        return new VariantSummary(
                v.id(),
                v.productId(),
                v.productName(),
                v.categoryId(),
                v.categoryName(),
                v.sku(),
                v.inventoryUnit(),
                v.sizeSystem(),
                v.shoeSize(),
                v.colour(),
                v.active(),
                true,
                v.referencedByOperations(),
                v.techFamily() != null,
                v.bomSpecifications() != null);
    }

    private static String normalizeSku(String rawSku) {
        return rawSku.strip().toUpperCase(Locale.ROOT);
    }

    private static String validateUnitOrThrow(String rawUnit) {
        try {
            return UnitRules.normalizeAndValidate(rawUnit);
        } catch (IllegalArgumentException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, error.getMessage());
        }
    }

    private static String cleanNullable(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }
}

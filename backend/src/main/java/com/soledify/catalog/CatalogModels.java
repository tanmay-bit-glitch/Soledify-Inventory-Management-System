package com.soledify.catalog;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Request and response DTOs for Product / Material Catalogue endpoints.
 */
public final class CatalogModels {
    private CatalogModels() {}

    public record Page<T>(List<T> items, long total, int page, int size) {}

    public record CategorySummary(
            long id,
            String name,
            long productCount,
            boolean active,
            boolean lifecycleToggleSupported) {}

    public record CategoryInput(
            @NotBlank @Size(max = 120) String name) {}

    public record ProductSummary(
            long id,
            long categoryId,
            String categoryName,
            String name,
            String brand,
            String description,
            long variantCount,
            List<String> skus,
            boolean active,
            boolean lifecycleToggleSupported) {
        public ProductSummary(
                long id,
                long categoryId,
                String categoryName,
                String name,
                String description,
                long variantCount,
                List<String> skus,
                boolean active,
                boolean lifecycleToggleSupported) {
            this(id, categoryId, categoryName, name, null, description, variantCount, skus, active, lifecycleToggleSupported);
        }
    }

    public record BomMaterialProfileView(
            String specifications,
            String compatibilityGroup) {}

    public record TechnicalProfileView(
            String family,
            String manufacturer,
            Map<String, Object> specifications,
            BigDecimal unitPrice,
            String currency,
            boolean costRedacted) {}

    public record VariantSummary(
            long id,
            long productId,
            String productName,
            long categoryId,
            String categoryName,
            String sku,
            String inventoryUnit,
            String sizeSystem,
            String shoeSize,
            String colour,
            boolean active,
            boolean lifecycleToggleSupported,
            boolean referencedByOperations,
            boolean hasTechnicalProfile,
            boolean hasBomProfile) {}

    public record VariantDetail(
            long id,
            long productId,
            String productName,
            long categoryId,
            String categoryName,
            String sku,
            String inventoryUnit,
            String sizeSystem,
            String shoeSize,
            String colour,
            boolean active,
            boolean lifecycleToggleSupported,
            boolean referencedByOperations,
            List<String> referenceSources,
            BomMaterialProfileView bomProfile,
            TechnicalProfileView technicalProfile) {}

    public record ProductDetail(
            long id,
            long categoryId,
            String categoryName,
            String name,
            String brand,
            String description,
            boolean active,
            boolean lifecycleToggleSupported,
            boolean hasReferencedVariants,
            List<VariantDetail> variants) {
        public ProductDetail(
                long id,
                long categoryId,
                String categoryName,
                String name,
                String description,
                boolean active,
                boolean lifecycleToggleSupported,
                boolean hasReferencedVariants,
                List<VariantDetail> variants) {
            this(id, categoryId, categoryName, name, null, description, active, lifecycleToggleSupported, hasReferencedVariants, variants);
        }
    }

    public record ProductInput(
            @NotNull @Positive Long categoryId,
            @NotBlank @Size(max = 160) String name,
            @Size(max = 120) String brand,
            @Size(max = 4000) String description) {
        public ProductInput(Long categoryId, String name, String description) {
            this(categoryId, name, null, description);
        }
    }

    public record VariantInput(
            @NotBlank
            @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._-]{1,63}", message = "SKU must be 2-64 chars, start with alphanumeric, and use only letters, digits, '.', '_', or '-'.")
            String sku,
            @NotBlank @Size(max = 20) String inventoryUnit,
            @Size(max = 12) String sizeSystem,
            @Size(max = 16) String shoeSize,
            @Size(max = 64) String colour) {}

    public record BomProfileInput(
            @NotBlank @Size(max = 1000) String specifications,
            @Size(max = 120) String compatibilityGroup) {}

    public record TechnicalProfileInput(
            @NotBlank @Pattern(regexp = "PV_MODULE|INVERTER|DC_CABLE", message = "Family must be PV_MODULE, INVERTER, or DC_CABLE.") String family,
            @NotBlank @Size(max = 120) String manufacturer,
            @NotNull Map<String, Object> specifications,
            @DecimalMin("0.00") @Digits(integer = 14, fraction = 2) BigDecimal unitPrice,
            @Pattern(regexp = "[A-Za-z]{3}", message = "Currency must be a 3-letter ISO code.") String currency) {}
}

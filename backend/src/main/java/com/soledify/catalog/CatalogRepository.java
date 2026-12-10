package com.soledify.catalog;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

/**
 * JdbcClient persistence for V1/V2/V6/V10 catalogue, variant, BOM profile, and technical profile tables.
 */
@Repository
class CatalogRepository {
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    record CategoryRow(long id, String name, long productCount, boolean active) {
        CategoryRow(long id, String name, long productCount) {
            this(id, name, productCount, true);
        }
    }

    record ProductRow(
            long id,
            long categoryId,
            String categoryName,
            String name,
            String brand,
            String description,
            boolean active) {
        ProductRow(long id, long categoryId, String categoryName, String name, String description) {
            this(id, categoryId, categoryName, name, null, description, true);
        }
    }

    record VariantRow(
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
            String bomSpecifications,
            String bomCompatibilityGroup,
            String techFamily,
            String techManufacturer,
            String techSpecificationsJson,
            BigDecimal techUnitPrice,
            String techCurrency,
            boolean referencedByOperations,
            boolean active,
            boolean productActive,
            boolean categoryActive) {
        VariantRow(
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
                String bomSpecifications,
                String bomCompatibilityGroup,
                String techFamily,
                String techManufacturer,
                String techSpecificationsJson,
                BigDecimal techUnitPrice,
                String techCurrency,
                boolean referencedByOperations) {
            this(id, productId, productName, categoryId, categoryName, sku, inventoryUnit, sizeSystem, shoeSize, colour,
                    bomSpecifications, bomCompatibilityGroup, techFamily, techManufacturer, techSpecificationsJson,
                    techUnitPrice, techCurrency, referencedByOperations, true, true, true);
        }
    }

    private static final RowMapper<CategoryRow> CATEGORY_MAPPER = (r, i) -> new CategoryRow(
            r.getLong("id"),
            r.getString("name"),
            r.getLong("product_count"),
            r.getBoolean("active"));

    private static final RowMapper<ProductRow> PRODUCT_MAPPER = (r, i) -> new ProductRow(
            r.getLong("id"),
            r.getLong("category_id"),
            r.getString("category_name"),
            r.getString("name"),
            r.getString("brand"),
            r.getString("description"),
            r.getBoolean("active"));

    private static final RowMapper<VariantRow> VARIANT_MAPPER = (r, i) -> new VariantRow(
            r.getLong("id"),
            r.getLong("product_id"),
            r.getString("product_name"),
            r.getLong("category_id"),
            r.getString("category_name"),
            r.getString("sku"),
            r.getString("inventory_unit"),
            r.getString("size_system"),
            r.getString("shoe_size"),
            r.getString("colour"),
            r.getString("bom_specifications"),
            r.getString("bom_compatibility_group"),
            r.getString("tech_family"),
            r.getString("tech_manufacturer"),
            r.getString("tech_specifications"),
            r.getBigDecimal("tech_unit_price"),
            r.getString("tech_currency"),
            r.getBoolean("referenced_by_operations"),
            r.getBoolean("active"),
            r.getBoolean("product_active"),
            r.getBoolean("category_active"));

    private static final String VARIANT_SELECT = """
            SELECT v.id,
                   v.product_id,
                   p.name AS product_name,
                   p.category_id,
                   c.name AS category_name,
                   v.sku,
                   v.inventory_unit,
                   v.size_system,
                   v.shoe_size,
                   v.colour,
                   v.active,
                   p.active AS product_active,
                   c.active AS category_active,
                   bp.specifications AS bom_specifications,
                   bp.compatibility_group AS bom_compatibility_group,
                   tp.family AS tech_family,
                   tp.manufacturer AS tech_manufacturer,
                   CAST(tp.specifications AS CHAR) AS tech_specifications,
                   tp.unit_price AS tech_unit_price,
                   tp.currency AS tech_currency,
                   (EXISTS (SELECT 1 FROM warehouse_inventory_positions wip WHERE wip.variant_id = v.id)
                    OR EXISTS (SELECT 1 FROM project_bom pb WHERE pb.variant_id = v.id)
                    OR EXISTS (SELECT 1 FROM product_recommendation_reviews prr
                               WHERE prr.source_variant_id = v.id OR prr.candidate_variant_id = v.id)
                    OR EXISTS (SELECT 1 FROM material_supplier_lead_times msl WHERE msl.variant_id = v.id)
                    OR EXISTS (SELECT 1 FROM inventory leg WHERE leg.variant_id = v.id)) AS referenced_by_operations
            FROM product_variants v
            JOIN products p ON p.id = v.product_id
            JOIN categories c ON c.id = p.category_id
            LEFT JOIN bom_material_profiles bp ON bp.variant_id = v.id
            LEFT JOIN product_technical_profiles tp ON tp.variant_id = v.id
            """;

    private final JdbcClient db;
    private final ObjectMapper json;

    CatalogRepository(JdbcClient db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    List<CategoryRow> listCategories(String search, Boolean active, int page, int size) {
        String term = search == null ? "" : search.strip();
        var params = new HashMap<String, Object>();
        params.put("search", term);
        params.put("active", active);
        return db.sql("""
                SELECT c.id, c.name, COUNT(p.id) AS product_count, c.active
                FROM categories c
                LEFT JOIN products p ON p.category_id = c.id
                WHERE LOCATE(:search, c.name) > 0
                  AND (:active IS NULL OR c.active = :active)
                GROUP BY c.id, c.name, c.active
                ORDER BY c.name, c.id
                LIMIT :size OFFSET :offset
                """)
                .params(params)
                .param("size", size)
                .param("offset", (long) page * size)
                .query(CATEGORY_MAPPER)
                .list();
    }

    long countCategories(String search, Boolean active) {
        String term = search == null ? "" : search.strip();
        var params = new HashMap<String, Object>();
        params.put("search", term);
        params.put("active", active);
        return db.sql("""
                SELECT COUNT(*) FROM categories
                WHERE LOCATE(:search, name) > 0
                  AND (:active IS NULL OR active = :active)
                """)
                .params(params)
                .query(Long.class)
                .single();
    }

    Optional<CategoryRow> findCategoryById(long id, boolean lock) {
        if (lock) {
            var present = db.sql("SELECT id FROM categories WHERE id = :id FOR UPDATE")
                    .param("id", id)
                    .query(Long.class)
                    .optional();
            if (present.isEmpty()) {
                return Optional.empty();
            }
        }
        return db.sql("""
                SELECT c.id, c.name, COUNT(p.id) AS product_count, c.active
                FROM categories c
                LEFT JOIN products p ON p.category_id = c.id
                WHERE c.id = :id
                GROUP BY c.id, c.name, c.active
                """)
                .param("id", id)
                .query(CATEGORY_MAPPER)
                .optional();
    }

    void setCategoryActive(long id, boolean active) {
        db.sql("UPDATE categories SET active = :active WHERE id = :id")
                .param("active", active)
                .param("id", id)
                .update();
        if (!active) {
            db.sql("UPDATE products SET active = FALSE WHERE category_id = :id")
                    .param("id", id)
                    .update();
            db.sql("""
                    UPDATE product_variants v
                    JOIN products p ON p.id = v.product_id
                    SET v.active = FALSE
                    WHERE p.category_id = :id
                    """)
                    .param("id", id)
                    .update();
        }
    }

    boolean categoryNameExists(String name, Long excludeId) {
        return db.sql("""
                SELECT EXISTS(
                    SELECT 1 FROM categories
                    WHERE LOWER(TRIM(name)) = LOWER(:name)
                      AND (:excludeId IS NULL OR id <> :excludeId)
                )
                """)
                .param("name", name)
                .param("excludeId", excludeId)
                .query(Boolean.class)
                .single();
    }

    long insertCategory(String name) {
        var key = new GeneratedKeyHolder();
        db.sql("INSERT INTO categories (name) VALUES (:name)")
                .param("name", name)
                .update(key, "id");
        return key.getKey().longValue();
    }

    void updateCategory(long id, String name) {
        db.sql("UPDATE categories SET name = :name WHERE id = :id")
                .param("name", name)
                .param("id", id)
                .update();
    }

    void deleteCategory(long id) {
        db.sql("DELETE FROM categories WHERE id = :id").param("id", id).update();
    }

    List<ProductRow> listProducts(String search, Long categoryId, Boolean active, String sort, int page, int size) {
        var params = productFilterParams(search, categoryId, active);
        String orderBy = switch (sort == null ? "" : sort) {
            case "name_desc" -> "ORDER BY p.name DESC, p.id DESC";
            case "newest" -> "ORDER BY p.id DESC";
            case "category" -> "ORDER BY c.name ASC, p.name ASC, p.id ASC";
            default -> "ORDER BY p.name ASC, p.id ASC";
        };
        return db.sql("""
                SELECT p.id, p.category_id, c.name AS category_name, p.name, p.brand, p.description, p.active
                FROM products p
                JOIN categories c ON c.id = p.category_id
                """ + productWhereClause() + " " + orderBy + " LIMIT :size OFFSET :offset")
                .params(params)
                .param("size", size)
                .param("offset", (long) page * size)
                .query(PRODUCT_MAPPER)
                .list();
    }

    long countProducts(String search, Long categoryId, Boolean active) {
        var params = productFilterParams(search, categoryId, active);
        return db.sql("""
                SELECT COUNT(*)
                FROM products p
                JOIN categories c ON c.id = p.category_id
                """ + productWhereClause())
                .params(params)
                .query(Long.class)
                .single();
    }

    private static String productWhereClause() {
        return """
                WHERE (:categoryId IS NULL OR p.category_id = :categoryId)
                  AND (:active IS NULL OR p.active = :active)
                  AND (
                    :search = ''
                    OR LOCATE(:search, CONCAT_WS(' ', p.name, COALESCE(p.brand, ''), COALESCE(p.description, ''), c.name)) > 0
                    OR EXISTS (
                        SELECT 1 FROM product_variants pv
                        WHERE pv.product_id = p.id AND LOCATE(:search, pv.sku) > 0
                    )
                  )
                """;
    }

    private static Map<String, Object> productFilterParams(String search, Long categoryId, Boolean active) {
        var params = new HashMap<String, Object>();
        params.put("search", search == null ? "" : search.strip());
        params.put("categoryId", categoryId);
        params.put("active", active);
        return params;
    }

    Optional<ProductRow> findProductById(long id, boolean lock) {
        if (lock) {
            var present = db.sql("SELECT id FROM products WHERE id = :id FOR UPDATE")
                    .param("id", id)
                    .query(Long.class)
                    .optional();
            if (present.isEmpty()) {
                return Optional.empty();
            }
        }
        return db.sql("""
                SELECT p.id, p.category_id, c.name AS category_name, p.name, p.brand, p.description, p.active
                FROM products p
                JOIN categories c ON c.id = p.category_id
                WHERE p.id = :id
                """)
                .param("id", id)
                .query(PRODUCT_MAPPER)
                .optional();
    }

    boolean productNameExistsInCategory(long categoryId, String name, Long excludeId) {
        return db.sql("""
                SELECT EXISTS(
                    SELECT 1 FROM products
                    WHERE category_id = :categoryId
                      AND LOWER(TRIM(name)) = LOWER(:name)
                      AND (:excludeId IS NULL OR id <> :excludeId)
                )
                """)
                .param("categoryId", categoryId)
                .param("name", name)
                .param("excludeId", excludeId)
                .query(Boolean.class)
                .single();
    }

    long insertProduct(long categoryId, String name, String brand, String description) {
        var key = new GeneratedKeyHolder();
        db.sql("INSERT INTO products (category_id, name, brand, description) VALUES (:categoryId, :name, :brand, :description)")
                .param("categoryId", categoryId)
                .param("name", name)
                .param("brand", brand)
                .param("description", description)
                .update(key, "id");
        return key.getKey().longValue();
    }

    void updateProduct(long id, long categoryId, String name, String brand, String description) {
        db.sql("UPDATE products SET category_id = :categoryId, name = :name, brand = :brand, description = :description WHERE id = :id")
                .param("categoryId", categoryId)
                .param("name", name)
                .param("brand", brand)
                .param("description", description)
                .param("id", id)
                .update();
    }

    void setProductActive(long id, boolean active) {
        db.sql("UPDATE products SET active = :active WHERE id = :id")
                .param("active", active)
                .param("id", id)
                .update();
        if (!active) {
            db.sql("UPDATE product_variants SET active = FALSE WHERE product_id = :id")
                    .param("id", id)
                    .update();
        }
    }

    long countProductVariants(long productId) {
        return db.sql("SELECT COUNT(*) FROM product_variants WHERE product_id = :productId")
                .param("productId", productId)
                .query(Long.class)
                .single();
    }

    void deleteProduct(long id) {
        db.sql("DELETE FROM products WHERE id = :id").param("id", id).update();
    }

    List<String> findSkusForProduct(long productId) {
        return db.sql("SELECT sku FROM product_variants WHERE product_id = :productId ORDER BY sku, id")
                .param("productId", productId)
                .query(String.class)
                .list();
    }

    List<VariantRow> listVariantsForProduct(long productId) {
        return db.sql(VARIANT_SELECT + " WHERE v.product_id = :productId ORDER BY v.sku, v.id")
                .param("productId", productId)
                .query(VARIANT_MAPPER)
                .list();
    }

    List<VariantRow> listVariants(
            String search, Long categoryId, String unit, String family, Boolean active, int page, int size) {
        var params = variantFilterParams(search, categoryId, unit, family, active);
        return db.sql(VARIANT_SELECT + variantWhereClause() + " ORDER BY v.sku ASC, v.id ASC LIMIT :size OFFSET :offset")
                .params(params)
                .param("size", size)
                .param("offset", (long) page * size)
                .query(VARIANT_MAPPER)
                .list();
    }

    long countVariants(String search, Long categoryId, String unit, String family, Boolean active) {
        var params = variantFilterParams(search, categoryId, unit, family, active);
        return db.sql("""
                SELECT COUNT(*)
                FROM product_variants v
                JOIN products p ON p.id = v.product_id
                JOIN categories c ON c.id = p.category_id
                LEFT JOIN product_technical_profiles tp ON tp.variant_id = v.id
                """ + variantWhereClause())
                .params(params)
                .query(Long.class)
                .single();
    }

    private static String variantWhereClause() {
        return """
                WHERE (:categoryId IS NULL OR p.category_id = :categoryId)
                  AND (:unit IS NULL OR v.inventory_unit = :unit)
                  AND (:family IS NULL OR tp.family = :family)
                  AND (:active IS NULL OR v.active = :active)
                  AND (
                    :search = ''
                    OR LOCATE(:search, CONCAT_WS(' ', v.sku, p.name, COALESCE(p.brand, ''), c.name, COALESCE(tp.manufacturer, ''))) > 0
                  )
                """;
    }

    private static Map<String, Object> variantFilterParams(
            String search, Long categoryId, String unit, String family, Boolean active) {
        var params = new HashMap<String, Object>();
        params.put("search", search == null ? "" : search.strip());
        params.put("categoryId", categoryId);
        params.put("unit", unit == null || unit.isBlank() ? null : unit.strip());
        params.put("family", family == null || family.isBlank() ? null : family.strip());
        params.put("active", active);
        return params;
    }

    void setVariantActive(long variantId, boolean active) {
        db.sql("UPDATE product_variants SET active = :active WHERE id = :id")
                .param("active", active)
                .param("id", variantId)
                .update();
    }

    Optional<VariantRow> findVariantById(long variantId, boolean lock) {
        if (lock) {
            var present = db.sql("SELECT id FROM product_variants WHERE id = :id FOR UPDATE")
                    .param("id", variantId)
                    .query(Long.class)
                    .optional();
            if (present.isEmpty()) {
                return Optional.empty();
            }
        }
        return db.sql(VARIANT_SELECT + " WHERE v.id = :id")
                .param("id", variantId)
                .query(VARIANT_MAPPER)
                .optional();
    }

    boolean skuExists(String sku, Long excludeVariantId) {
        return db.sql("""
                SELECT EXISTS(
                    SELECT 1 FROM product_variants
                    WHERE LOWER(sku) = LOWER(:sku)
                      AND (:excludeId IS NULL OR id <> :excludeId)
                )
                """)
                .param("sku", sku)
                .param("excludeId", excludeVariantId)
                .query(Boolean.class)
                .single();
    }

    long insertVariant(
            long productId, String sku, String unit, String sizeSystem, String shoeSize, String colour) {
        var key = new GeneratedKeyHolder();
        db.sql("""
                INSERT INTO product_variants (product_id, sku, size_system, shoe_size, colour, inventory_unit)
                VALUES (:productId, :sku, :sizeSystem, :shoeSize, :colour, :unit)
                """)
                .param("productId", productId)
                .param("sku", sku)
                .param("sizeSystem", sizeSystem)
                .param("shoeSize", shoeSize)
                .param("colour", colour)
                .param("unit", unit)
                .update(key, "id");
        return key.getKey().longValue();
    }

    void updateVariant(
            long id, String sku, String unit, String sizeSystem, String shoeSize, String colour) {
        db.sql("""
                UPDATE product_variants
                SET sku = :sku,
                    inventory_unit = :unit,
                    size_system = :sizeSystem,
                    shoe_size = :shoeSize,
                    colour = :colour
                WHERE id = :id
                """)
                .param("sku", sku)
                .param("unit", unit)
                .param("sizeSystem", sizeSystem)
                .param("shoeSize", shoeSize)
                .param("colour", colour)
                .param("id", id)
                .update();
    }

    List<String> findVariantReferenceSources(long variantId) {
        List<String> refs = new ArrayList<>();
        checkRef(refs, "warehouse_inventory_positions",
                "SELECT EXISTS(SELECT 1 FROM warehouse_inventory_positions WHERE variant_id = :id)", variantId);
        checkRef(refs, "project_bom",
                "SELECT EXISTS(SELECT 1 FROM project_bom WHERE variant_id = :id)", variantId);
        checkRef(refs, "product_recommendation_reviews",
                "SELECT EXISTS(SELECT 1 FROM product_recommendation_reviews WHERE source_variant_id = :id OR candidate_variant_id = :id)",
                variantId);
        checkRef(refs, "material_supplier_lead_times",
                "SELECT EXISTS(SELECT 1 FROM material_supplier_lead_times WHERE variant_id = :id)", variantId);
        checkRef(refs, "inventory",
                "SELECT EXISTS(SELECT 1 FROM inventory WHERE variant_id = :id)", variantId);
        return refs;
    }

    private void checkRef(List<String> refs, String label, String sql, long variantId) {
        if (Boolean.TRUE.equals(db.sql(sql).param("id", variantId).query(Boolean.class).single())) {
            refs.add(label);
        }
    }

    void deleteVariantAndProfiles(long variantId) {
        db.sql("DELETE FROM bom_material_profiles WHERE variant_id = :id").param("id", variantId).update();
        db.sql("DELETE FROM product_technical_profiles WHERE variant_id = :id").param("id", variantId).update();
        db.sql("DELETE FROM product_variants WHERE id = :id").param("id", variantId).update();
    }

    void upsertBomProfile(long variantId, String specifications, String compatibilityGroup) {
        db.sql("""
                INSERT INTO bom_material_profiles (variant_id, specifications, compatibility_group)
                VALUES (:id, :specs, :group)
                ON DUPLICATE KEY UPDATE specifications = VALUES(specifications),
                                        compatibility_group = VALUES(compatibility_group)
                """)
                .param("id", variantId)
                .param("specs", specifications)
                .param("group", compatibilityGroup)
                .update();
    }

    void upsertTechnicalProfile(
            long variantId,
            String family,
            String manufacturer,
            Map<String, Object> specifications,
            BigDecimal unitPrice,
            String currency) {
        String specsJson;
        try {
            specsJson = json.writeValueAsString(specifications);
        } catch (Exception error) {
            throw new IllegalArgumentException("Invalid technical profile specifications JSON.", error);
        }
        db.sql("""
                INSERT INTO product_technical_profiles (variant_id, family, manufacturer, specifications, unit_price, currency)
                VALUES (:id, :family, :manufacturer, CAST(:specs AS JSON), :unitPrice, :currency)
                ON DUPLICATE KEY UPDATE family = VALUES(family),
                                        manufacturer = VALUES(manufacturer),
                                        specifications = VALUES(specifications),
                                        unit_price = VALUES(unit_price),
                                        currency = VALUES(currency)
                """)
                .param("id", variantId)
                .param("family", family)
                .param("manufacturer", manufacturer)
                .param("specs", specsJson)
                .param("unitPrice", unitPrice)
                .param("currency", currency)
                .update();
    }

    Map<String, Object> parseJsonObject(String raw) {
        if (raw == null || raw.isBlank()) {
            return Map.of();
        }
        try {
            return json.readValue(raw, MAP_TYPE);
        } catch (Exception ignored) {
            return Map.of();
        }
    }
}

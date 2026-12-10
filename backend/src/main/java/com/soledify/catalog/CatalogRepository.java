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

    record CategoryRow(long id, String name, long productCount) {}

    record ProductRow(long id, long categoryId, String categoryName, String name, String description) {}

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
            boolean referencedByOperations) {}

    private static final RowMapper<CategoryRow> CATEGORY_MAPPER = (r, i) -> new CategoryRow(
            r.getLong("id"),
            r.getString("name"),
            r.getLong("product_count"));

    private static final RowMapper<ProductRow> PRODUCT_MAPPER = (r, i) -> new ProductRow(
            r.getLong("id"),
            r.getLong("category_id"),
            r.getString("category_name"),
            r.getString("name"),
            r.getString("description"));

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
            r.getBoolean("referenced_by_operations"));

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

    List<CategoryRow> listCategories(String search, int page, int size) {
        String term = search == null ? "" : search.strip();
        return db.sql("""
                SELECT c.id, c.name, COUNT(p.id) AS product_count
                FROM categories c
                LEFT JOIN products p ON p.category_id = c.id
                WHERE LOCATE(:search, c.name) > 0
                GROUP BY c.id, c.name
                ORDER BY c.name, c.id
                LIMIT :size OFFSET :offset
                """)
                .param("search", term)
                .param("size", size)
                .param("offset", (long) page * size)
                .query(CATEGORY_MAPPER)
                .list();
    }

    long countCategories(String search) {
        String term = search == null ? "" : search.strip();
        return db.sql("SELECT COUNT(*) FROM categories WHERE LOCATE(:search, name) > 0")
                .param("search", term)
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
                SELECT c.id, c.name, COUNT(p.id) AS product_count
                FROM categories c
                LEFT JOIN products p ON p.category_id = c.id
                WHERE c.id = :id
                GROUP BY c.id, c.name
                """)
                .param("id", id)
                .query(CATEGORY_MAPPER)
                .optional();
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

    List<ProductRow> listProducts(String search, Long categoryId, String sort, int page, int size) {
        var params = productFilterParams(search, categoryId);
        String orderBy = switch (sort == null ? "" : sort) {
            case "name_desc" -> "ORDER BY p.name DESC, p.id DESC";
            case "newest" -> "ORDER BY p.id DESC";
            case "category" -> "ORDER BY c.name ASC, p.name ASC, p.id ASC";
            default -> "ORDER BY p.name ASC, p.id ASC";
        };
        return db.sql("""
                SELECT p.id, p.category_id, c.name AS category_name, p.name, p.description
                FROM products p
                JOIN categories c ON c.id = p.category_id
                """ + productWhereClause() + " " + orderBy + " LIMIT :size OFFSET :offset")
                .params(params)
                .param("size", size)
                .param("offset", (long) page * size)
                .query(PRODUCT_MAPPER)
                .list();
    }

    long countProducts(String search, Long categoryId) {
        var params = productFilterParams(search, categoryId);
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
                  AND (
                    :search = ''
                    OR LOCATE(:search, CONCAT_WS(' ', p.name, COALESCE(p.description, ''), c.name)) > 0
                    OR EXISTS (
                        SELECT 1 FROM product_variants pv
                        WHERE pv.product_id = p.id AND LOCATE(:search, pv.sku) > 0
                    )
                  )
                """;
    }

    private static Map<String, Object> productFilterParams(String search, Long categoryId) {
        var params = new HashMap<String, Object>();
        params.put("search", search == null ? "" : search.strip());
        params.put("categoryId", categoryId);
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
                SELECT p.id, p.category_id, c.name AS category_name, p.name, p.description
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

    long insertProduct(long categoryId, String name, String description) {
        var key = new GeneratedKeyHolder();
        db.sql("INSERT INTO products (category_id, name, description) VALUES (:categoryId, :name, :description)")
                .param("categoryId", categoryId)
                .param("name", name)
                .param("description", description)
                .update(key, "id");
        return key.getKey().longValue();
    }

    void updateProduct(long id, long categoryId, String name, String description) {
        db.sql("UPDATE products SET category_id = :categoryId, name = :name, description = :description WHERE id = :id")
                .param("categoryId", categoryId)
                .param("name", name)
                .param("description", description)
                .param("id", id)
                .update();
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

    List<VariantRow> listVariants(String search, Long categoryId, String unit, String family, int page, int size) {
        var params = variantFilterParams(search, categoryId, unit, family);
        return db.sql(VARIANT_SELECT + variantWhereClause() + " ORDER BY v.sku ASC, v.id ASC LIMIT :size OFFSET :offset")
                .params(params)
                .param("size", size)
                .param("offset", (long) page * size)
                .query(VARIANT_MAPPER)
                .list();
    }

    long countVariants(String search, Long categoryId, String unit, String family) {
        var params = variantFilterParams(search, categoryId, unit, family);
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
                  AND (
                    :search = ''
                    OR LOCATE(:search, CONCAT_WS(' ', v.sku, p.name, c.name, COALESCE(tp.manufacturer, ''))) > 0
                  )
                """;
    }

    private static Map<String, Object> variantFilterParams(String search, Long categoryId, String unit, String family) {
        var params = new HashMap<String, Object>();
        params.put("search", search == null ? "" : search.strip());
        params.put("categoryId", categoryId);
        params.put("unit", unit == null || unit.isBlank() ? null : unit.strip());
        params.put("family", family == null || family.isBlank() ? null : family.strip());
        return params;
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

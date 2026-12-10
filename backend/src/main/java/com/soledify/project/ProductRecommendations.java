package com.soledify.project;

import static com.soledify.project.CompatibilityRules.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.soledify.warehouse.ProjectStock;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
class ProductRecommendations {
    enum ReviewState { PENDING, APPROVED, REJECTED }
    record Profile(long variantId, long productId, long categoryId, String sku, String name, String category, String unit,
            String description, Family family, String manufacturer, JsonNode specifications, BigDecimal price, String currency) {
        BomController.Material material() {
            return new BomController.Material(variantId,productId,sku,name,category,unit,description);
        }
    }
    record Comparison(String field, String requested, String alternative, boolean required, boolean differs) {}
    record Candidate(long variantId, String sku, String material, String manufacturer, String compatibilityStatus,
            List<Comparison> comparison, List<String> differences, List<ProjectStock.Availability> warehouses, BigDecimal available,
            BigDecimal preferredAvailable, BigDecimal price, BigDecimal priceDifference, String currency, String reason,
            boolean approvalRequired) {}
    record Result(BomController.Material requested, boolean completeProfile, boolean warehouseScopeAvailable,
            boolean canRequest, boolean canReview, BigDecimal requestedPrice,
            String requestedCurrency, List<Candidate> candidates) {}
    record Review(long id, long candidateVariantId, String sourceSku, String candidateSku, ReviewState state,
            List<Comparison> comparison, String requestedBy, Instant requestedAt, String reviewedBy, Instant reviewedAt,
            String reviewNote) {}
    private record StoredReview(Review review, long sourceVariantId, String fingerprint) {}

    private static final String PROFILES = """
            SELECT v.id,v.product_id,p.category_id,v.sku,p.name,c.name AS category,v.inventory_unit,p.description,
                old_profile.specifications AS legacy_specs,t.family,t.manufacturer,t.specifications,t.unit_price,t.currency
            FROM product_technical_profiles t JOIN product_variants v ON v.id=t.variant_id
            JOIN products p ON p.id=v.product_id JOIN categories c ON c.id=p.category_id
            LEFT JOIN bom_material_profiles old_profile ON old_profile.variant_id=v.id
            """;

    private final JdbcClient db;
    private final ProjectStock stock;
    private final ObjectMapper json;
    private final RowMapper<Profile> profile = (row,index) -> {
        String description = row.getString("legacy_specs");
        return new Profile(row.getLong("id"),row.getLong("product_id"),row.getLong("category_id"),row.getString("sku"),
                row.getString("name"),row.getString("category"),row.getString("inventory_unit"),
                description == null ? row.getString("description") : description,Family.valueOf(row.getString("family")),
                row.getString("manufacturer"),readJson(row.getString("specifications")),row.getBigDecimal("unit_price"),
                row.getString("currency"));
    };

    ProductRecommendations(JdbcClient db, ProjectStock stock, ObjectMapper json) {
        this.db = db;
        this.stock = stock;
        this.json = json;
    }

    List<BomController.Material> alternatives(long variantId) {
        return findProfile(variantId).filter(this::complete).stream().flatMap(source -> matches(source).stream())
                .limit(20).map(Profile::material).toList();
    }

    Result recommend(JwtAuthenticationToken auth, BomController.Line line, boolean canRequest, boolean canReview) {
        var requested = new BomController.Material(line.variantId(),line.productId(),line.sku(),line.material(),
                line.category(),line.unit(),line.specifications());
        var source = findProfile(line.variantId()).filter(this::complete);
        boolean scopeAvailable = !stock.sites(auth).isEmpty();
        if (source.isEmpty()) return new Result(requested,false,scopeAvailable,canRequest,canReview,null,null,List.of());
        var matches = matches(source.get());
        var availability = stock.availability(auth,matches.stream().map(Profile::variantId).toList());
        var candidates = matches.stream().map(alternative -> candidate(source.get(),alternative,
                        availability.getOrDefault(alternative.variantId(),List.of()),line.preferredWarehouseId()))
                .sorted(Comparator.comparing(Candidate::preferredAvailable).reversed()
                        .thenComparing(Candidate::available,Comparator.reverseOrder())
                        .thenComparing(Candidate::priceDifference,Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(Candidate::sku))
                .limit(20).toList();
        return new Result(requested,true,scopeAvailable,canRequest,canReview,source.get().price(),source.get().currency(),candidates);
    }

    ProjectController.Page<Review> reviews(long projectId, long lineId, int page, int size) {
        String filter = " FROM product_recommendation_reviews WHERE project_id=:project AND bom_item_id=:line";
        long count = db.sql("SELECT COUNT(*)" + filter).param("project",projectId).param("line",lineId).query(Long.class).single();
        var entries = db.sql("SELECT *" + filter + " ORDER BY id DESC LIMIT :size OFFSET :offset")
                .param("project",projectId).param("line",lineId).param("size",size).param("offset",(long)page*size)
                .query(this::review).list();
        return new ProjectController.Page<>(entries,count,page,size);
    }

    Review request(long projectId, BomController.Line line, long candidateId, String actor) {
        var source = findProfile(line.variantId()).filter(this::complete)
                .orElseThrow(() -> invalid("The requested SKU lacks a complete technical profile."));
        var candidate = findProfile(candidateId).filter(option -> compatible(source,option))
                .orElseThrow(() -> invalid("Only catalog SKUs that pass the required checks can be submitted."));
        var latest = db.sql("""
                SELECT * FROM product_recommendation_reviews
                WHERE project_id=:project AND bom_item_id=:line AND candidate_variant_id=:candidate
                ORDER BY id DESC LIMIT 1
                """).param("project",projectId).param("line",line.id()).param("candidate",candidateId)
                .query((row,index) -> new StoredReview(review(row,index),row.getLong("source_variant_id"),
                        row.getString("profile_fingerprint"))).optional();
        String fingerprint = fingerprint(source,candidate);
        if (latest.isPresent()) {
            var previous = latest.get();
            if (previous.review().state() == ReviewState.PENDING
                    || (previous.review().state() == ReviewState.APPROVED && fingerprint.equals(previous.fingerprint()))) {
                return previous.review();
            }
        }
        var evidence = json.createObjectNode().put("sourceSku",source.sku()).put("candidateSku",candidate.sku());
        evidence.set("comparison",json.valueToTree(compare(source,candidate)));
        var generated = new GeneratedKeyHolder();
        db.sql("""
                INSERT INTO product_recommendation_reviews(project_id,bom_item_id,source_variant_id,candidate_variant_id,
                    state,evidence,profile_fingerprint,requested_by)
                VALUES (:project,:line,:source,:candidate,'PENDING',:evidence,:fingerprint,:actor)
                """).param("project",projectId).param("line",line.id()).param("source",source.variantId())
                .param("candidate",candidateId).param("evidence",evidence.toString()).param("fingerprint",fingerprint)
                .param("actor",actor).update(generated,"id");
        return stored(projectId,line.id(),generated.getKey().longValue()).review();
    }

    Review decide(long projectId, BomController.Line line, long id, boolean approve, String note, String actor) {
        var current = stored(projectId,line.id(),id);
        ReviewState outcome = approve ? ReviewState.APPROVED : ReviewState.REJECTED;
        if (current.review().state() != ReviewState.PENDING) {
            if (current.review().state() == outcome && actor.equals(current.review().reviewedBy())
                    && note.equals(current.review().reviewNote())) return current.review();
            throw conflict("This recommendation already has a decision.");
        }
        if (approve) {
            var source = findProfile(line.variantId());
            var candidate = findProfile(current.review().candidateVariantId());
            if (current.sourceVariantId() != line.variantId() || source.isEmpty() || candidate.isEmpty()
                    || !compatible(source.get(),candidate.get())
                    || !fingerprint(source.get(),candidate.get()).equals(current.fingerprint())) {
                throw conflict("The reviewed technical profiles have changed. Reject this request and submit a new comparison.");
            }
        }
        db.sql("""
                UPDATE product_recommendation_reviews SET state=:state,reviewed_by=:actor,
                    reviewed_at=UTC_TIMESTAMP(6),review_note=:note WHERE id=:id AND state='PENDING'
                """).param("state",outcome.name()).param("actor",actor).param("note",note).param("id",id).update();
        return stored(projectId,line.id(),id).review();
    }

    private boolean complete(Profile value) {
        return CompatibilityRules.complete(value.family(),value.specifications());
    }

    private boolean compatible(Profile source, Profile alternative) {
        return source.variantId() != alternative.variantId() && source.family() == alternative.family()
                && source.categoryId() == alternative.categoryId() && source.unit().equalsIgnoreCase(alternative.unit())
                && CompatibilityRules.compatible(source.family(),source.specifications(),alternative.specifications());
    }

    private List<Profile> matches(Profile source) {
        return db.sql(PROFILES + " WHERE t.family=:family AND p.category_id=:category AND v.id<>:source AND v.active=TRUE AND p.active=TRUE AND c.active=TRUE ORDER BY v.sku")
                .param("family",source.family().name()).param("category",source.categoryId()).param("source",source.variantId())
                .query(profile).list().stream().filter(alternative -> compatible(source,alternative)).toList();
    }

    private Optional<Profile> findProfile(long id) {
        return db.sql(PROFILES + " WHERE v.id=:id").param("id",id).query(profile).optional();
    }

    private Candidate candidate(Profile source, Profile alternative, List<ProjectStock.Availability> warehouses, Long preferredId) {
        BigDecimal available = warehouses.stream().map(ProjectStock.Availability::available)
                .reduce(BigDecimal.ZERO,BigDecimal::add);
        BigDecimal preferred = warehouses.stream().filter(site -> Objects.equals(site.id(),preferredId))
                .map(ProjectStock.Availability::available).reduce(BigDecimal.ZERO,BigDecimal::add);
        var difference = source.price() != null && alternative.price() != null && Objects.equals(source.currency(),alternative.currency())
                ? alternative.price().subtract(source.price()) : null;
        var comparison = compare(source,alternative);
        String reason = "Matches required specifications and certifications.";
        if (preferred.signum() > 0) reason += " Stock is available at the preferred warehouse.";
        else if (available.signum() > 0) reason += " Stock is available at an accessible warehouse.";
        return new Candidate(alternative.variantId(),alternative.sku(),alternative.name(),alternative.manufacturer(),
                "CATALOG_MATCH",comparison,comparison.stream().filter(Comparison::differs).map(Comparison::field).toList(),
                warehouses,available,preferred,alternative.price(),difference,alternative.currency(),reason,true);
    }

    private static List<Comparison> compare(Profile source, Profile candidate) {
        var result = new ArrayList<Comparison>();
        result.add(new Comparison("Manufacturer",source.manufacturer(),candidate.manufacturer(),false,
                !source.manufacturer().equalsIgnoreCase(candidate.manufacturer())));
        result.add(new Comparison("Product category",source.category(),candidate.category(),true,false));
        result.add(new Comparison("Inventory unit",source.unit(),candidate.unit(),true,false));
        for (var field : required(source.family())) result.add(compareField(source,candidate,field,true));
        for (var field : PREFERENCES) result.add(compareField(source,candidate,field,false));
        var original = certifications(source.specifications());
        var alternative = certifications(candidate.specifications());
        result.add(new Comparison("Certifications",String.join(", ",original),String.join(", ",alternative),
                true,!original.equals(alternative)));
        return List.copyOf(result);
    }

    private static Comparison compareField(Profile source, Profile candidate, Field field, boolean required) {
        var left = source.specifications().path(field.key());
        var right = candidate.specifications().path(field.key());
        String from = display(left,field);
        String to = display(right,field);
        return new Comparison(field.label(),from,to,required,
                from == null || to == null ? !Objects.equals(from,to) : !equal(left,right,field));
    }

    private static String display(JsonNode node, Field field) {
        if (!known(node,field)) return null;
        if (!field.numeric()) return node.asText();
        return node.decimalValue().stripTrailingZeros().toPlainString() + (field.unit().isEmpty() ? "" : " " + field.unit());
    }

    private StoredReview stored(long projectId, long lineId, long id) {
        return db.sql("SELECT * FROM product_recommendation_reviews WHERE project_id=:project AND bom_item_id=:line AND id=:id")
                .param("project",projectId).param("line",lineId).param("id",id)
                .query((row,index) -> new StoredReview(review(row,index),row.getLong("source_variant_id"),
                        row.getString("profile_fingerprint"))).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"Recommendation review not found."));
    }

    private Review review(java.sql.ResultSet row, int index) throws java.sql.SQLException {
        var evidence = readJson(row.getString("evidence"));
        var comparison = new ArrayList<Comparison>();
        for (var field : evidence.path("comparison")) comparison.add(json.convertValue(field,Comparison.class));
        return new Review(row.getLong("id"),row.getLong("candidate_variant_id"),evidence.path("sourceSku").asText(),
                evidence.path("candidateSku").asText(),ReviewState.valueOf(row.getString("state")),comparison,
                row.getString("requested_by"),utc(row.getObject("requested_at",LocalDateTime.class)),
                row.getString("reviewed_by"),utc(row.getObject("reviewed_at",LocalDateTime.class)),row.getString("review_note"));
    }

    private JsonNode readJson(String text) {
        try {
            return json.readTree(text);
        } catch (IOException error) {
            throw new IllegalStateException("Invalid catalog or review JSON.",error);
        }
    }

    private static String fingerprint(Profile source, Profile candidate) {
        try {
            var bytes = List.of(source.variantId(),candidate.variantId(),source.family(),candidate.family(),source.categoryId(),
                    candidate.categoryId(),source.unit(),candidate.unit(),source.manufacturer(),candidate.manufacturer(),
                    source.specifications(),candidate.specifications()).toString().getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private static Instant utc(LocalDateTime time) { return time == null ? null : time.toInstant(ZoneOffset.UTC); }
    private static ResponseStatusException conflict(String detail) { return new ResponseStatusException(HttpStatus.CONFLICT,detail); }
    private static ResponseStatusException invalid(String detail) { return new ResponseStatusException(HttpStatus.BAD_REQUEST,detail); }
}

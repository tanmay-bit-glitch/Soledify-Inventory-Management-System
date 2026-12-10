package com.soledify.project;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.soledify.warehouse.InventoryCsv;
import com.soledify.warehouse.ProjectStock;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import jakarta.validation.constraints.*;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/projects/{projectId}/bom")
@Tag(name = "Project bills of materials")
@SecurityRequirement(name = "warehouseBearer")
public class BomController {
    private static final String CATALOG = """
             FROM product_variants v JOIN products p ON p.id=v.product_id
             JOIN categories c ON c.id=p.category_id LEFT JOIN bom_material_profiles profile ON profile.variant_id=v.id
            """;
    private static final String MATERIAL = """
            v.id AS variant_id, p.id AS product_id, v.sku, p.name AS material, c.name AS category,
            v.inventory_unit AS unit, COALESCE(profile.specifications,p.description) AS specifications
            """;
    private static final String LINES = "SELECT b.id,b.required_quantity,b.reserved_quantity,b.dispatched_quantity,"
            + " b.required_quantity-b.reserved_quantity-b.dispatched_quantity AS shortage,"
            + " b.preferred_warehouse_id,b.required_by,b.critical,b.remarks,b.version,b.readiness_weight," + MATERIAL
            + CATALOG + " JOIN project_bom b ON b.variant_id=v.id WHERE b.project_id=:project";
    private static final String LINE_ORDER = " ORDER BY b.critical DESC,b.required_by,b.id";
    private static final MediaType CSV = MediaType.parseMediaType("text/csv;charset=UTF-8");

    record Input(@Positive long variantId, @NotNull @Positive @Digits(integer=13,fraction=3) BigDecimal required,
            @Positive Long preferredWarehouseId, @NotNull LocalDate requiredBy, boolean critical,
            @Size(max=500) String remarks, @PositiveOrZero Long version,
            @Positive @Digits(integer=5,fraction=3) BigDecimal readinessWeight) {}
    record Material(long variantId, long productId, String sku, String material, String category,
            String unit, String specifications) {}
    record Line(long id, long variantId, long productId, String sku, String material, String category,
            String unit, String specifications, BigDecimal requiredQuantity, BigDecimal reservedQuantity,
            BigDecimal dispatchedQuantity, BigDecimal shortage, Long preferredWarehouseId, LocalDate requiredBy,
            boolean critical, String remarks, long version, BigDecimal readinessWeight) {}
    record Revision(long id, String sku, String action, String actor, JsonNode before, JsonNode after, Instant occurredAt) {}
    record Options(boolean canEdit, boolean canTransfer, List<ProjectStock.Site> warehouses) {}
    record Stock(List<ProjectStock.Availability> warehouses, List<Material> alternatives) {}
    record Imported(int added) {}

    private final ProjectController projects;
    private final ProjectStock stock;
    private final JdbcClient db;
    private final ObjectMapper json;
    private final Validator validator;
    private final ReadinessService readiness;
    private final ProductRecommendations recommendations;

    BomController(ProjectController projects, ProjectStock stock, JdbcClient db, ObjectMapper json, Validator validator,
            ReadinessService readiness, ProductRecommendations recommendations) {
        this.projects = projects;
        this.stock = stock;
        this.db = db;
        this.json = json;
        this.validator = validator;
        this.readiness = readiness;
        this.recommendations = recommendations;
    }

    @GetMapping("/options")
    Options options(JwtAuthenticationToken auth, @PathVariable @Positive long projectId) {
        projects.requireProject(auth, projectId, false);
        return new Options(canEdit(auth), auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("transfer.create")), stock.sites(auth));
    }

    @GetMapping
    @Transactional(readOnly=true)
    ProjectController.Page<Line> list(JwtAuthenticationToken auth, @PathVariable @Positive long projectId,
            @RequestParam(defaultValue="") @Size(max=120) String search,
            @RequestParam(defaultValue="false") boolean shortages,
            @RequestParam(defaultValue="0") @Min(0) int page, @RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        projects.requireProject(auth, projectId, false);
        String filter = " AND LOCATE(:search,CONCAT_WS(' ',v.sku,p.name,c.name))>0"
                + (shortages ? " AND b.required_quantity>b.reserved_quantity+b.dispatched_quantity" : "");
        long total = db.sql("SELECT COUNT(*) FROM (" + LINES + filter + ") entries")
                .param("project",projectId).param("search",search.strip()).query(Long.class).single();
        var lines = db.sql(LINES + filter + LINE_ORDER + " LIMIT :size OFFSET :offset")
                .param("project",projectId).param("search",search.strip()).param("size",size)
                .param("offset",(long)page*size).query(Line.class).list();
        return new ProjectController.Page<>(lines,total,page,size);
    }

    @GetMapping("/materials")
    @Transactional(readOnly=true)
    ProjectController.Page<Material> materials(JwtAuthenticationToken auth, @PathVariable @Positive long projectId,
            @RequestParam(defaultValue="") @Size(max=120) String search,
            @RequestParam(defaultValue="0") @Min(0) int page, @RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        projects.requireProject(auth, projectId, false);
        String filter = CATALOG + " WHERE v.active=TRUE AND p.active=TRUE AND c.active=TRUE"
                + " AND LOCATE(:search,CONCAT_WS(' ',v.sku,p.name,c.name))>0";
        long total = db.sql("SELECT COUNT(*)" + filter).param("search",search.strip()).query(Long.class).single();
        var rows = db.sql("SELECT " + MATERIAL + filter + " ORDER BY v.sku LIMIT :size OFFSET :offset")
                .param("search",search.strip()).param("size",size).param("offset",(long)page*size).query(Material.class).list();
        return new ProjectController.Page<>(rows,total,page,size);
    }

    @GetMapping("/{lineId}/stock")
    @Transactional(readOnly=true)
    Stock stock(JwtAuthenticationToken auth, @PathVariable @Positive long projectId, @PathVariable @Positive long lineId) {
        projects.requireProject(auth, projectId, false);
        var item = find(projectId,lineId);
        return new Stock(stock.availability(auth,item.variantId()),recommendations.alternatives(item.variantId()));
    }

    @GetMapping("/revisions")
    @Transactional(readOnly=true)
    ProjectController.Page<Revision> revisions(JwtAuthenticationToken auth, @PathVariable @Positive long projectId,
            @RequestParam(defaultValue="0") @Min(0) int page, @RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        projects.requireProject(auth, projectId, false);
        String filter = " FROM project_bom_revisions WHERE project_id=:project";
        long total = db.sql("SELECT COUNT(*)" + filter).param("project",projectId).query(Long.class).single();
        var rows = db.sql("SELECT *" + filter + " ORDER BY id DESC LIMIT :size OFFSET :offset")
                .param("project",projectId).param("size",size).param("offset",(long)page*size)
                .query((row,i) -> new Revision(row.getLong("id"),row.getString("sku"),row.getString("action"),row.getString("actor"),
                        parse(row.getString("before_state")),parse(row.getString("after_state")),row.getTimestamp("occurred_at").toInstant())).list();
        return new ProjectController.Page<>(rows,total,page,size);
    }

    @PostMapping
    @Transactional
    ResponseEntity<Line> create(JwtAuthenticationToken auth, @PathVariable @Positive long projectId, @Valid @RequestBody Input input) {
        checkWrite(auth,projectId);
        var line = insert(auth,projectId,input,stock.sites(auth));
        readiness.refreshProjectStatus(projectId);
        return ResponseEntity.created(URI.create("/api/projects/" + projectId + "/bom/" + line.id())).body(line);
    }

    @GetMapping("/{lineId}")
    Line detail(JwtAuthenticationToken auth, @PathVariable @Positive long projectId, @PathVariable @Positive long lineId) {
        projects.requireProject(auth,projectId,false);
        return find(projectId,lineId);
    }

    @PutMapping("/{lineId}")
    @Transactional
    Line edit(JwtAuthenticationToken auth, @PathVariable @Positive long projectId, @PathVariable @Positive long lineId,
            @Valid @RequestBody Input input) {
        checkWrite(auth,projectId);
        Line before = find(projectId,lineId);
        checkVersion(input.version(),before);
        if (before.variantId() != input.variantId()) throw invalid("Create a separate BOM item for a different SKU.");
        if (input.required().compareTo(before.reservedQuantity().add(before.dispatchedQuantity())) < 0) {
            throw conflict("Required quantity cannot be lower than the reserved and dispatched quantities.");
        }
        db.sql("""
                UPDATE project_bom SET required_quantity=:required,preferred_warehouse_id=:warehouse,
                    required_by=:date,critical=:critical,remarks=:remarks,readiness_weight=:weight,version=version+1
                WHERE id=:line AND project_id=:project
                """).params(parameters(input,material(input.variantId()),stock.sites(auth),before))
                .param("line",lineId).param("project",projectId).update();
        Line after = find(projectId,lineId);
        revise(projectId,auth.getName(),"UPDATE",before,after);
        readiness.refreshProjectStatus(projectId);
        return after;
    }

    @DeleteMapping("/{lineId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void remove(JwtAuthenticationToken auth, @PathVariable @Positive long projectId, @PathVariable @Positive long lineId,
            @RequestParam @PositiveOrZero long version) {
        checkWrite(auth,projectId);
        Line before = find(projectId,lineId);
        checkVersion(version,before);
        if (before.reservedQuantity().signum() != 0 || before.dispatchedQuantity().signum() != 0) {
            throw conflict("This BOM item has reserved or dispatched stock.");
        }
        db.sql("DELETE FROM project_bom WHERE id=:line AND project_id=:project")
                .param("line",lineId).param("project",projectId).update();
        revise(projectId,auth.getName(),"REMOVE",before,null);
        readiness.refreshProjectStatus(projectId);
    }

    @PostMapping(value="/import", consumes="text/csv")
    @Transactional
    Imported importCsv(JwtAuthenticationToken auth, @PathVariable @Positive long projectId, HttpServletRequest request)
            throws IOException {
        checkWrite(auth,projectId);
        var rows = BomCsv.read(new InputStreamReader(request.getInputStream(),StandardCharsets.UTF_8));
        var sites = stock.sites(auth);
        for (int i = 0; i < rows.size(); i++) {
            try {
                insert(auth,projectId,parseInput(rows.get(i),sites),sites);
            } catch (ResponseStatusException error) {
                throw new ResponseStatusException(error.getStatusCode(),"CSV row " + (i+2) + ". " + error.getReason(),error);
            }
        }
        readiness.refreshProjectStatus(projectId);
        return new Imported(rows.size());
    }

    @GetMapping(value="/export", produces="text/csv")
    @Transactional(readOnly=true)
    ResponseEntity<String> export(JwtAuthenticationToken auth, @PathVariable @Positive long projectId,
            @RequestParam(defaultValue="false") boolean shortages) throws IOException {
        projects.requireProject(auth,projectId,false);
        var output = new StringWriter();
        InventoryCsv.csvRow(output,"product_id","sku","material","category","specifications","unit","required","reserved",
                "dispatched","shortage","preferred_warehouse","required_by","critical","remarks");
        var sites = stock.sites(auth);
        String filter = shortages ? " AND b.required_quantity>b.reserved_quantity+b.dispatched_quantity" : "";
        try (var rows = db.sql(LINES + filter + LINE_ORDER).param("project",projectId).query(Line.class).stream()) {
            var iterator = rows.iterator();
            while (iterator.hasNext()) {
                var line = iterator.next();
                String site = sites.stream().filter(s -> Long.valueOf(s.id()).equals(line.preferredWarehouseId()))
                        .map(ProjectStock.Site::code).findFirst().orElse("");
                InventoryCsv.csvRow(output,line.productId(),line.sku(),line.material(),line.category(),line.specifications(),
                        line.unit(),line.requiredQuantity(),line.reservedQuantity(),line.dispatchedQuantity(),line.shortage(),
                        site,line.requiredBy(),line.critical(),line.remarks());
            }
        }
        return ResponseEntity.ok().contentType(CSV).header("Content-Disposition","attachment; filename=project-" + projectId + "-bom.csv")
                .body(output.toString());
    }

    private Line insert(JwtAuthenticationToken auth, long projectId, Input input, List<ProjectStock.Site> sites) {
        requireActiveMaterial(input.variantId());
        var values = parameters(input,material(input.variantId()),sites,null);
        var key = new GeneratedKeyHolder();
        try {
            db.sql("""
                    INSERT INTO project_bom (project_id,variant_id,required_quantity,preferred_warehouse_id,required_by,critical,remarks,readiness_weight)
                    VALUES (:project,:variant,:required,:warehouse,:date,:critical,:remarks,:weight)
                    """).params(values).param("project",projectId).update(key,"id");
        } catch (DuplicateKeyException error) {
            throw conflict("This SKU already has a BOM item in the project.");
        }
        var line = find(projectId,key.getKey().longValue());
        revise(projectId,auth.getName(),"ADD",null,line);
        return line;
    }

    Line find(long projectId, long lineId) {
        return db.sql(LINES + " AND b.id=:line").param("project",projectId).param("line",lineId).query(Line.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"BOM item not found."));
    }

    private Material material(long variantId) {
        return db.sql("SELECT " + MATERIAL + CATALOG + " WHERE v.id=:id").param("id",variantId).query(Material.class)
                .optional().orElseThrow(() -> invalid("Choose an existing catalog SKU."));
    }

    private void requireActiveMaterial(long variantId) {
        Boolean active = db.sql("""
                SELECT (v.active AND p.active AND c.active)
                FROM product_variants v
                JOIN products p ON p.id = v.product_id
                JOIN categories c ON c.id = p.category_id
                WHERE v.id = :id
                """)
                .param("id", variantId)
                .query(Boolean.class)
                .optional()
                .orElseThrow(() -> invalid("Choose an existing catalog SKU."));
        if (!Boolean.TRUE.equals(active)) {
            throw conflict("Selected catalog SKU is deactivated and cannot be added to a BOM.");
        }
    }

    private Map<String,Object> parameters(Input input, Material material, List<ProjectStock.Site> sites, Line existing) {
        if (input.requiredBy().getYear() < 1000 || input.requiredBy().getYear() > 9999) {
            throw invalid("The required-by year must be between 1000 and 9999.");
        }
        if ("each".equalsIgnoreCase(material.unit()) && input.required().stripTrailingZeros().scale()>0) {
            throw invalid("Materials measured in each must use whole units.");
        }
        Long site = input.preferredWarehouseId();
        if (site != null && (existing == null || !site.equals(existing.preferredWarehouseId()))
                && sites.stream().noneMatch(s -> site == s.id())) {
            throw invalid("Choose an active warehouse within your access scope.");
        }
        Map<String,Object> values = new HashMap<>();
        values.put("variant",input.variantId());
        values.put("required",input.required());
        values.put("weight",input.readinessWeight() != null ? input.readinessWeight()
                : existing == null ? BigDecimal.ONE : existing.readinessWeight());
        values.put("warehouse",site);
        values.put("date",input.requiredBy());
        values.put("critical",input.critical());
        values.put("remarks",input.remarks() == null ? null : input.remarks().strip());
        return values;
    }

    private Input parseInput(List<String> fields, List<ProjectStock.Site> sites) {
        long variant = db.sql("SELECT id FROM product_variants WHERE sku=:sku").param("sku",fields.get(0).strip())
                .query(Long.class).optional().orElseThrow(() -> invalid("Unknown SKU."));
        String warehouseCode = fields.get(2).strip();
        Long warehouse = warehouseCode.isEmpty() ? null : sites.stream().filter(s -> s.code().equalsIgnoreCase(warehouseCode))
                .map(ProjectStock.Site::id).findFirst().orElseThrow(() -> invalid("Unknown or inaccessible warehouse code."));
        String critical = fields.get(4).strip();
        if (!critical.equalsIgnoreCase("true") && !critical.equalsIgnoreCase("false")) throw invalid("Critical must be true or false.");
        Input input;
        try {
            input = new Input(variant,new BigDecimal(fields.get(1).strip()),warehouse,
                    LocalDate.parse(fields.get(3).strip()),Boolean.parseBoolean(critical),fields.get(5),null,null);
        } catch (NumberFormatException | DateTimeParseException error) {
            throw invalid("Use a numeric quantity and a required-by date in YYYY-MM-DD format.");
        }
        var violations = validator.validate(input);
        if (!violations.isEmpty()) {
            var violation = violations.iterator().next();
            throw invalid(violation.getPropertyPath() + " " + violation.getMessage());
        }
        return input;
    }

    private void revise(long project, String actor, String action, Line before, Line after) {
        db.sql("""
                INSERT INTO project_bom_revisions (project_id,sku,action,actor,before_state,after_state)
                VALUES (:project,:sku,:action,:actor,:before,:after)
                """).param("project",project).param("sku",after == null ? before.sku() : after.sku()).param("action",action)
                .param("actor",actor).param("before",before == null ? null : json.valueToTree(before).toString())
                .param("after",after == null ? null : json.valueToTree(after).toString()).update();
    }

    private JsonNode parse(String value) {
        try {
            return value == null ? null : json.readTree(value);
        } catch (IOException error) {
            throw new IllegalStateException("Invalid BOM revision data.",error);
        }
    }

    private void checkWrite(JwtAuthenticationToken auth, long projectId) {
        if (!canEdit(auth)) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"BOM management permission is required.");
        projects.requireProject(auth,projectId,true);
    }

    private boolean canEdit(JwtAuthenticationToken auth) {
        var permissions = auth.getAuthorities().stream().map(a -> a.getAuthority()).toList();
        return permissions.contains("bom.manage") && permissions.contains("project.manage");
    }

    private void checkVersion(Long version, Line before) {
        if (version == null) throw invalid("The current version is required.");
        if (version != before.version()) throw conflict("BOM item changed. Reload before editing.");
    }

    private static ResponseStatusException invalid(String detail) { return new ResponseStatusException(HttpStatus.BAD_REQUEST,detail); }
    private static ResponseStatusException conflict(String detail) { return new ResponseStatusException(HttpStatus.CONFLICT,detail); }
}

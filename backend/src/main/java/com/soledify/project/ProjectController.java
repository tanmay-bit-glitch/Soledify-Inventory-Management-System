package com.soledify.project;

import com.soledify.warehouse.ProjectReservationInventory;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDate;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/projects")
@Tag(name = "Solar projects")
@SecurityRequirement(name = "warehouseBearer")
public class ProjectController {
    enum Status { PLANNING, MATERIAL_PROCUREMENT, MATERIAL_READY, IN_PROGRESS, ON_HOLD, COMPLETED, CANCELLED }
    enum Unit { KW, MW }

    record Input(@NotBlank @Pattern(regexp="[a-zA-Z0-9][a-zA-Z0-9_-]{0,23}") String code,
            @NotBlank @Size(max=160) String name, @NotBlank @Size(max=240) String site,
            @Size(max=160) String managerSubject, @Size(max=120) String managerName,
            @Size(max=120) String customerRef, @NotNull @Positive @Digits(integer=11,fraction=3) BigDecimal capacity,
            @NotNull Unit capacityUnit, @NotNull LocalDate startDate, @NotNull LocalDate deadline,
            @NotNull Status status, @PositiveOrZero Long version) {}

    record Project(long id, String code, String name, String site, String managerSubject, String managerName,
            String customerRef, String customerName, BigDecimal capacity, Unit capacityUnit, LocalDate startDate,
            LocalDate deadline, Status status, long version) {}
    record Page<T>(List<T> items, long total, int page, int size) {}
    record Activity(long id, String actor, String detail, java.time.Instant occurredAt) {}
    record Deadline(long id, String name, LocalDate deadline) {}
    record Overview(long total, long active, long completed, long pendingAllocations, ReadinessService.Counts readiness, List<Deadline> upcoming, boolean canCreate, boolean canManage) {}
    private static final String OPEN = "status NOT IN ('COMPLETED','CANCELLED')";
    private final JdbcClient db;
    private final ProjectCustomers customers;
    private final ReservationService reservations;
    private final ProjectReservationInventory inventory;
    private final ReadinessService readiness;

    ProjectController(JdbcClient db, ProjectCustomers customers, ReservationService reservations,
            ProjectReservationInventory inventory, ReadinessService readiness) {
        this.db = db;
        this.customers = customers;
        this.reservations = reservations;
        this.inventory = inventory;
        this.readiness = readiness;
    }

    record Access(boolean global, boolean manage, boolean create, String actor, List<Long> ids) {
        Access(boolean global, boolean manage, String actor, List<Long> ids) {
            this(global, manage, false, actor, ids);
        }
        static Access from(JwtAuthenticationToken auth) {
            var authorities = auth.getAuthorities().stream().map(a -> a.getAuthority()).toList();
            Object claim = auth.getToken().getClaims().get("project_ids");
            List<Long> ids = claim instanceof List<?> values ? values.stream()
                    .filter(v -> v instanceof Long || v instanceof Integer).map(v -> ((Number)v).longValue()).toList() : List.of();
            return new Access(authorities.contains("project.all"), authorities.contains("project.manage"),
                    authorities.contains("project.create"), auth.getName(), ids);
        }
        String filter() {
            if (global) return "1=1";
            return ids.isEmpty() ? "manager_subject=:actor" : "(manager_subject=:actor OR id IN (:ids))";
        }
        Map<String,Object> params() {
            var p = new HashMap<String,Object>();
            p.put("actor",actor);
            if (!ids.isEmpty()) p.put("ids",ids);
            return p;
        }
    }

    @GetMapping("/overview")
    @Transactional(readOnly=true)
    Overview overview(JwtAuthenticationToken auth) {
        var access = Access.from(auth);
        var deadlines = db.sql("SELECT id,name,deadline FROM projects WHERE " + access.filter() + " AND " + OPEN
                + " AND deadline BETWEEN CURRENT_DATE AND CURRENT_DATE + INTERVAL 30 DAY ORDER BY deadline,id LIMIT 10")
                .params(access.params()).query(Deadline.class).list();
        var sites = inventory.visibleWarehouseIds(auth);
        long pending = sites.isEmpty() ? 0 : db.sql("""
                SELECT COUNT(*) FROM material_allocations a JOIN stock_reservations r ON r.id=a.reservation_id
                WHERE a.status='ALLOCATED' AND r.expires_at>UTC_TIMESTAMP(6) AND r.warehouse_id IN (:sites)
                    AND a.project_id IN (SELECT id FROM projects WHERE
                """ + access.filter() + " AND " + OPEN + ")")
                .params(access.params()).param("sites",sites).query(Long.class).single();
        var materialCounts = readiness.counts(access.filter(),access.params());
        return db.sql("SELECT COUNT(*), COUNT(CASE WHEN " + OPEN + " THEN 1 END), COUNT(CASE WHEN status='COMPLETED' THEN 1 END)"
                + " FROM projects WHERE " + access.filter()).params(access.params())
                .query((r,i) -> new Overview(r.getLong(1), r.getLong(2), r.getLong(3), pending, materialCounts, deadlines,
                        access.create, access.manage)).single();
    }

    @GetMapping("/customers")
    List<ProjectCustomers.Customer> customers() { return customers.choices(); }

    @GetMapping
    @Transactional(readOnly=true)
    Page<Project> list(JwtAuthenticationToken auth, @RequestParam(defaultValue="") @Size(max=120) String search,
            @RequestParam(required=false) Status status, @RequestParam(defaultValue="0") @Min(0) int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        var access = Access.from(auth);
        var params = access.params();
        params.put("search",search.strip());
        params.put("status",status == null ? null : status.name());
        String filter = " FROM projects WHERE " + access.filter()
                + " AND (:status IS NULL OR status=:status) AND LOCATE(:search,CONCAT_WS(' ',code,name,site,manager_name,customer_name))>0";
        long total = db.sql("SELECT COUNT(*)" + filter).params(params).query(Long.class).single();
        var rows = db.sql("SELECT *" + filter + " ORDER BY deadline,id LIMIT :size OFFSET :offset").params(params)
                .param("size",size).param("offset",(long)page*size).query(Project.class).list();
        return new Page<>(rows,total,page,size);
    }

    @GetMapping("/{id}")
    Project detail(JwtAuthenticationToken auth, @PathVariable @Positive long id) {
        return find(Access.from(auth),id,false);
    }

    Project requireProject(JwtAuthenticationToken auth, long id, boolean lock) {
        return find(Access.from(auth), id, lock);
    }

    private Project find(Access access, long id, boolean lock) {
        return db.sql("SELECT * FROM projects WHERE id=:id AND " + access.filter() + (lock ? " FOR UPDATE" : ""))
                .params(access.params()).param("id",id).query(Project.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"Project not found."));
    }

    @GetMapping("/{id}/activity")
    @Transactional(readOnly=true)
    Page<Activity> activity(JwtAuthenticationToken auth, @PathVariable @Positive long id,
            @RequestParam(defaultValue="0") @Min(0) int page, @RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        detail(auth,id);
        long total = db.sql("SELECT COUNT(*) FROM project_activity WHERE project_id=:id").param("id",id).query(Long.class).single();
        var rows = db.sql("SELECT * FROM project_activity WHERE project_id=:id ORDER BY id DESC LIMIT :size OFFSET :offset")
                .param("id",id).param("size",size).param("offset",(long)page*size)
                .query((r,i) -> new Activity(r.getLong("id"),r.getString("actor"),r.getString("detail"),
                        r.getTimestamp("occurred_at").toInstant())).list();
        return new Page<>(rows,total,page,size);
    }

    @PostMapping
    @Transactional
    ResponseEntity<Project> create(JwtAuthenticationToken auth, @Valid @RequestBody Input input) {
        var access = Access.from(auth);
        if (!access.create) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Creating a project requires the project.create permission.");
        var params = parameters(input,null,access);
        var key = new GeneratedKeyHolder();
        try {
            db.sql("""
                    INSERT INTO projects (code,name,site,manager_subject,manager_name,customer_ref,customer_name,
                        capacity,capacity_unit,start_date,deadline,status)
                    VALUES (:code,:name,:site,:manager,:managerName,:customer,:customerName,:capacity,:unit,:start,:deadline,:status)
                    """).params(params).update(key,"id");
        } catch (DuplicateKeyException error) { throw duplicateCode(); }
        long id = key.getKey().longValue();
        audit(id,access.actor,"Created project.");
        return ResponseEntity.created(URI.create("/api/projects/" + id)).body(find(access,id,false));
    }

    @PutMapping("/{id}")
    @Transactional
    Project edit(JwtAuthenticationToken auth, @PathVariable @Positive long id, @Valid @RequestBody Input input) {
        var access = Access.from(auth);
        var old = find(access,id,true);
        if (input.version == null) throw invalid("The current version is required.");
        if (input.version != old.version) throw new ResponseStatusException(HttpStatus.CONFLICT,"Project changed. Reload before editing.");
        var params = parameters(input,old,access);
        if (!access.global && !access.ids.contains(id) && !access.actor.equals(input.managerSubject.strip()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Manager reassignment requires explicit project access.");
        try {
            db.sql("""
                    UPDATE projects SET code=:code,name=:name,site=:site,manager_subject=:manager,manager_name=:managerName,
                        customer_ref=:customer,customer_name=:customerName,capacity=:capacity,capacity_unit=:unit,
                        start_date=:start,deadline=:deadline,status=:status,version=version+1 WHERE id=:id
                    """).params(params).param("id",id).update();
        } catch (DuplicateKeyException error) { throw duplicateCode(); }
        if (input.status == Status.CANCELLED && old.status != Status.CANCELLED) {
            reservations.cancelProject(id,access.actor);
        }
        audit(id,access.actor,old.status == input.status ? "Updated project details." : "Changed status from " + old.status + " to " + input.status + ".");
        return find(access,id,false);
    }

    private Map<String,Object> parameters(Input input, Project old, Access access) {
        if (input.deadline.isBefore(input.startDate)) throw invalid("The deadline must be on or after the start date.");
        if (input.status == Status.MATERIAL_READY && (old == null || !readiness.isReady(old.id())))
            throw invalid("Material Ready requires a BOM with every outstanding quantity reserved.");
        String managerSubject;
        String managerName;
        if (old != null) {
            if (input.managerSubject == null || input.managerSubject.isBlank()) throw invalid("Manager user ID is required.");
            if (input.managerName == null || input.managerName.isBlank()) throw invalid("Manager display name is required.");
            managerSubject = input.managerSubject.strip();
            managerName = input.managerName.strip();
        } else {
            managerSubject = input.managerSubject == null || input.managerSubject.isBlank()
                    ? access.actor
                    : input.managerSubject.strip();
            if (!access.global && !access.actor.equals(managerSubject)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "Assigning another project manager requires global project access.");
            }
            if (input.managerName != null && !input.managerName.isBlank()) {
                managerName = input.managerName.strip();
            } else if (managerSubject.equals(access.actor)) {
                managerName = db.sql("SELECT display_name FROM users WHERE subject = :subject")
                        .param("subject", access.actor).query(String.class).optional()
                        .filter(name -> !name.isBlank())
                        .orElse(access.actor);
                if (managerName.length() > 120) managerName = managerName.substring(0, 120);
            } else {
                throw invalid("Manager display name is required.");
            }
        }
        String ref = input.customerRef == null || input.customerRef.isBlank() ? null : input.customerRef.strip();
        String customerName = null;
        if (ref != null) {
            customerName = old != null && ref.equals(old.customerRef) ? old.customerName : customers.choices().stream()
                    .filter(c -> ref.equals(c.id())).findFirst().orElseThrow(() -> invalid("Choose a customer from the directory.")).name();
        }
        var p = new HashMap<String,Object>();
        p.put("code",input.code.toUpperCase(Locale.ROOT));
        p.put("name",input.name.strip());
        p.put("site",input.site.strip());
        p.put("manager",managerSubject);
        p.put("managerName",managerName);
        p.put("customer",ref);
        p.put("customerName",customerName);
        p.put("capacity",input.capacity);
        p.put("unit",input.capacityUnit.name());
        p.put("start",input.startDate);
        p.put("deadline",input.deadline);
        p.put("status",input.status.name());
        return p;
    }

    private void audit(long id, String actor, String detail) {
        db.sql("INSERT INTO project_activity (project_id,actor,detail) VALUES (:id,:actor,:detail)")
                .param("id",id).param("actor",actor).param("detail",detail).update();
    }

    private static ResponseStatusException invalid(String detail) { return new ResponseStatusException(HttpStatus.BAD_REQUEST,detail); }
    private static ResponseStatusException duplicateCode() { return new ResponseStatusException(HttpStatus.CONFLICT,"Project code already exists."); }
}

package com.soledify.project;

import com.soledify.warehouse.ProjectReservationInventory;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import static com.soledify.project.DispatchModels.*;

@Service
class DispatchService {
    private static final String ALLOCATION_FROM = """
             FROM material_allocations a JOIN stock_reservations r ON r.id=a.reservation_id
             JOIN warehouse_inventory_positions p ON p.id=r.position_id JOIN warehouses w ON w.id=r.warehouse_id
             JOIN warehouse_locations b ON b.id=p.location_id JOIN product_variants v ON v.id=p.variant_id
             JOIN products material ON material.id=v.product_id
            """;
    private static final String ALLOCATIONS = """
            SELECT a.*,r.bom_id,r.position_id,r.warehouse_id,r.expires_at,w.name AS warehouse,b.code AS bin,
                v.sku,v.inventory_unit AS unit,material.name AS material
            """ + ALLOCATION_FROM;
    private static final String DISPATCH_FROM = " FROM material_dispatches d JOIN warehouses w ON w.id=d.warehouse_id";
    private static final RowMapper<Allocation> ALLOCATION = (row,index) -> new Allocation(row.getLong("id"),
            row.getLong("reservation_id"),row.getLong("bom_id"),row.getLong("position_id"),row.getLong("warehouse_id"),
            row.getString("warehouse"),row.getString("bin"),row.getString("sku"),row.getString("material"),
            row.getString("unit"),row.getBigDecimal("quantity"),row.getBigDecimal("dispatched_quantity"),
            Status.valueOf(row.getString("status")),row.getString("owner"),utc(row.getObject("created_at",LocalDateTime.class)),
            row.getString("cancelled_by"),utc(row.getObject("cancelled_at",LocalDateTime.class)),
            row.getString("cancellation_reason"),utc(row.getObject("expires_at",LocalDateTime.class)));
    private static final RowMapper<Dispatch> DISPATCH = (row,index) -> new Dispatch(row.getLong("id"),
            row.getLong("warehouse_id"),row.getString("warehouse"),row.getString("destination"),row.getString("reference"),
            row.getString("remarks"),row.getString("actor"),utc(row.getObject("dispatched_at",LocalDateTime.class)));

    private final JdbcClient db;
    private final ReservationService reservations;
    private final ProjectReservationInventory inventory;

    DispatchService(JdbcClient db, ReservationService reservations, ProjectReservationInventory inventory) {
        this.db = db;
        this.reservations = reservations;
        this.inventory = inventory;
    }

    ProjectController.Page<Allocation> allocations(long project, List<Long> sites, Status status, int page, int size) {
        if (sites.isEmpty()) return new ProjectController.Page<>(List.of(),0,page,size);
        String filter = " WHERE a.project_id=:project AND r.warehouse_id IN (:sites)"
                + (status == null ? "" : " AND a.status=:status");
        var params = new HashMap<String,Object>();
        params.put("project",project);
        params.put("sites",sites);
        if (status != null) params.put("status",status.name());
        long total = db.sql("SELECT COUNT(*)" + ALLOCATION_FROM + filter).params(params).query(Long.class).single();
        var items = db.sql(ALLOCATIONS + filter + " ORDER BY a.id DESC LIMIT :size OFFSET :offset")
                .params(params).param("size",size).param("offset",(long)page*size).query(ALLOCATION).list();
        return new ProjectController.Page<>(items,total,page,size);
    }

    ProjectController.Page<Dispatch> dispatches(long project, List<Long> sites, int page, int size) {
        if (sites.isEmpty()) return new ProjectController.Page<>(List.of(),0,page,size);
        String filter = " WHERE d.project_id=:project AND d.warehouse_id IN (:sites)";
        long total = db.sql("SELECT COUNT(*)" + DISPATCH_FROM + filter)
                .param("project",project).param("sites",sites).query(Long.class).single();
        var items = db.sql("SELECT d.*,w.name AS warehouse" + DISPATCH_FROM + filter + " ORDER BY d.id DESC LIMIT :size OFFSET :offset")
                .param("project",project).param("sites",sites).param("size",size).param("offset",(long)page*size)
                .query(DISPATCH).list();
        return new ProjectController.Page<>(items,total,page,size);
    }

    Details detail(long project, long id, List<Long> sites) {
        if (sites.isEmpty()) throw missing();
        var dispatch = db.sql("SELECT d.*,w.name AS warehouse" + DISPATCH_FROM
                + " WHERE d.project_id=:project AND d.id=:id AND d.warehouse_id IN (:sites)")
                .param("project",project).param("id",id).param("sites",sites).query(DISPATCH).optional()
                .orElseThrow(DispatchService::missing);
        var items = db.sql("SELECT allocation_id,sku,material,bin,unit,quantity FROM material_dispatch_items WHERE dispatch_id=:id ORDER BY allocation_id")
                .param("id",id).query(Item.class).list();
        return new Details(dispatch,items);
    }

    Allocation allocate(ProjectController.Project project, List<Long> sites, String actor, UUID key, Allocate input) {
        String fingerprint = fingerprint(input.reservationId() + ":" + input.reservationVersion() + ":" + decimal(input.quantity()));
        var prior = replay(project.id(),key,actor,"ALLOCATE",fingerprint);
        if (prior.isPresent()) return allocation(project.id(),prior.get(),sites);
        requireOpen(project);
        var reservation = reservations.visible(project.id(),input.reservationId(),sites);
        if (reservation.version() != input.reservationVersion() || reservation.status() != ReservationModels.State.ACTIVE
                || !reservation.expiresAt().isAfter(Instant.now())) {
            throw conflict("The reservation changed or expired. Reload before allocating.");
        }
        if (input.quantity().compareTo(reservation.quantity()) > 0) throw conflict("Allocation exceeds the reserved quantity.");
        requireUnit(reservation.unit(),input.quantity());
        if (reservations.allocated(reservation.id()).signum() > 0) throw conflict("This reservation already has an open allocation.");
        var generated = new GeneratedKeyHolder();
        db.sql("""
                INSERT INTO material_allocations(project_id,reservation_id,quantity,status,owner)
                VALUES (:project,:reservation,:quantity,'ALLOCATED',:actor)
                """).param("project",project.id()).param("reservation",reservation.id()).param("quantity",input.quantity())
                .param("actor",actor).update(generated,"id");
        long id = generated.getKey().longValue();
        remember(project.id(),key,actor,"ALLOCATE",fingerprint,id);
        return allocation(project.id(),id,sites);
    }

    Allocation cancel(long project, long id, List<Long> sites, String actor, UUID key) {
        String fingerprint = fingerprint(Long.toString(id));
        var prior = replay(project,key,actor,"CANCEL",fingerprint);
        if (prior.isPresent()) return allocation(project,prior.get(),sites);
        var allocation = allocation(project,id,sites);
        if (allocation.status() != Status.ALLOCATED) throw conflict("Only an open allocation can be cancelled.");
        db.sql("""
                UPDATE material_allocations SET status='CANCELLED',cancelled_by=:actor,
                    cancelled_at=UTC_TIMESTAMP(6),cancellation_reason='Cancelled by user' WHERE id=:id
                """).param("id",id).param("actor",actor).update();
        remember(project,key,actor,"CANCEL",fingerprint,id);
        return allocation(project,id,sites);
    }

    Details dispatch(ProjectController.Project project, List<Long> sites, String actor, UUID key, DispatchInput input) {
        var lines = input.items().stream().sorted(Comparator.comparingLong(DispatchLine::allocationId)).toList();
        if (lines.stream().map(DispatchLine::allocationId).distinct().count() != lines.size()) {
            throw invalid("Include each allocation only once per dispatch.");
        }
        String reference = input.reference().strip();
        String remarks = input.remarks() == null ? "" : input.remarks().strip();
        var signature = new StringBuilder().append(reference.length()).append(':').append(reference)
                .append(remarks.length()).append(':').append(remarks);
        lines.forEach(line -> signature.append('|').append(line.allocationId()).append(':').append(decimal(line.quantity())));
        String fingerprint = fingerprint(signature.toString());
        var prior = replay(project.id(),key,actor,"DISPATCH",fingerprint);
        if (prior.isPresent()) return detail(project.id(),prior.get(),sites);
        requireOpen(project);

        var picks = new ArrayList<Pick>(lines.size());
        for (var line : lines) {
            var allocation = allocation(project.id(),line.allocationId(),sites);
            if (allocation.status() != Status.ALLOCATED || line.quantity().compareTo(allocation.getRemaining()) > 0) {
                throw conflict("The requested dispatch exceeds the open allocation.");
            }
            requireUnit(allocation.unit(),line.quantity());
            var reservation = reservations.visible(project.id(),allocation.reservationId(),sites);
            if (reservation.status() != ReservationModels.State.ACTIVE || !reservation.expiresAt().isAfter(Instant.now())) {
                throw conflict("An allocation's reservation has expired or closed.");
            }
            picks.add(new Pick(allocation,reservation,line.quantity()));
        }
        long site = picks.getFirst().allocation().warehouseId();
        if (picks.stream().anyMatch(pick -> pick.allocation().warehouseId() != site)) {
            throw invalid("A dispatch can contain materials from only one source warehouse.");
        }
        inventory.lockWarehouses(List.of(site),true);
        var generated = new GeneratedKeyHolder();
        db.sql("""
                INSERT INTO material_dispatches(project_id,warehouse_id,destination,reference,remarks,actor)
                VALUES (:project,:site,:destination,:reference,:remarks,:actor)
                """).param("project",project.id()).param("site",site).param("destination",project.site())
                .param("reference",reference).param("remarks",remarks.isEmpty() ? null : remarks).param("actor",actor)
                .update(generated,"id");
        long id = generated.getKey().longValue();
        for (var pick : picks) shipLine(pick,id,actor);
        remember(project.id(),key,actor,"DISPATCH",fingerprint,id);
        return detail(project.id(),id,sites);
    }

    private record Pick(Allocation allocation, ReservationModels.Reservation reservation, BigDecimal quantity) {}

    private void shipLine(Pick pick, long dispatchId, String actor) {
        var allocation = pick.allocation();
        var quantity = pick.quantity();
        reservations.consume(pick.reservation(),quantity,actor,"PD-" + dispatchId);
        db.sql("""
                UPDATE material_allocations SET dispatched_quantity=dispatched_quantity+:quantity,status=:status WHERE id=:id
                """).param("quantity",quantity).param("status",allocation.getRemaining().compareTo(quantity) == 0
                        ? Status.DISPATCHED.name() : Status.ALLOCATED.name()).param("id",allocation.id()).update();
        db.sql("""
                INSERT INTO material_dispatch_items(dispatch_id,allocation_id,sku,material,bin,unit,quantity)
                VALUES (:dispatch,:allocation,:sku,:material,:bin,:unit,:quantity)
                """).param("dispatch",dispatchId).param("allocation",allocation.id()).param("sku",allocation.sku())
                .param("material",allocation.material()).param("bin",allocation.bin()).param("unit",allocation.unit())
                .param("quantity",quantity).update();
    }

    private Allocation allocation(long project, long id, List<Long> sites) {
        if (sites.isEmpty()) throw missing();
        return db.sql(ALLOCATIONS + " WHERE a.project_id=:project AND a.id=:id AND r.warehouse_id IN (:sites)")
                .param("project",project).param("id",id).param("sites",sites).query(ALLOCATION).optional()
                .orElseThrow(DispatchService::missing);
    }

    private Optional<Long> replay(long project, UUID key, String actor, String operation, String fingerprint) {
        return db.sql("""
                SELECT actor,operation,fingerprint,result_id FROM project_material_requests
                WHERE project_id=:project AND request_key=:key
                """).param("project",project).param("key",key.toString()).query((row,index) -> {
                    if (!actor.equals(row.getString("actor")) || !operation.equals(row.getString("operation"))
                            || !fingerprint.equals(row.getString("fingerprint"))) {
                        throw conflict("This request key was already used for a different operation.");
                    }
                    return row.getLong("result_id");
                }).optional();
    }

    private void remember(long project, UUID key, String actor, String operation, String fingerprint, long id) {
        db.sql("""
                INSERT INTO project_material_requests(project_id,request_key,actor,operation,fingerprint,result_id)
                VALUES (:project,:key,:actor,:operation,:fingerprint,:id)
                """).param("project",project).param("key",key.toString()).param("actor",actor)
                .param("operation",operation).param("fingerprint",fingerprint).param("id",id).update();
    }

    private static void requireUnit(String unit, BigDecimal quantity) {
        if ("each".equalsIgnoreCase(unit) && quantity.stripTrailingZeros().scale() > 0) {
            throw invalid("Materials measured in each require whole units.");
        }
    }

    private static void requireOpen(ProjectController.Project project) {
        if (project.status() == ProjectController.Status.CANCELLED || project.status() == ProjectController.Status.COMPLETED) {
            throw conflict("Only open projects can allocate or dispatch materials.");
        }
    }

    private static String decimal(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    private static Instant utc(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    private static String fingerprint(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private static ResponseStatusException invalid(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST,message); }
    private static ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT,message); }
    private static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND,"Allocation or dispatch not found."); }
}

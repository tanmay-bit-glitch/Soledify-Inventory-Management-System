package com.soledify.project;

import com.soledify.warehouse.ProjectReservationInventory;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import static com.soledify.project.ReservationModels.*;

@Service
class ReservationService {
    private static final String SELECT = """
            SELECT r.*,w.name AS warehouse,b.code AS bin,v.sku,v.inventory_unit AS unit
            FROM stock_reservations r JOIN warehouse_inventory_positions p ON p.id=r.position_id
            JOIN warehouses w ON w.id=r.warehouse_id JOIN warehouse_locations b ON b.id=p.location_id
            JOIN product_variants v ON v.id=p.variant_id
            """;
    private static final RowMapper<Reservation> RESERVATION = (row, index) -> new Reservation(
            row.getLong("id"),row.getLong("project_id"),row.getLong("bom_id"),row.getLong("position_id"),
            row.getLong("warehouse_id"),row.getString("warehouse"),row.getString("bin"),row.getString("sku"),row.getString("unit"),
            row.getBigDecimal("quantity"),State.valueOf(row.getString("status")),row.getString("owner"),
            utc(row.getObject("expires_at",LocalDateTime.class)),row.getLong("version"),
            utc(row.getObject("created_at",LocalDateTime.class)),utc(row.getObject("updated_at",LocalDateTime.class)));

    private final JdbcClient db;
    private final ProjectReservationInventory inventory;
    private final Duration defaultExpiry;
    private final ReadinessService readiness;

    ReservationService(JdbcClient db, ProjectReservationInventory inventory, ReadinessService readiness,
            @Value("${soledify.reservations.default-expiry:PT24H}") Duration defaultExpiry) {
        if (defaultExpiry.isZero() || defaultExpiry.isNegative()) throw new IllegalArgumentException("Reservation expiry must be positive.");
        this.db = db;
        this.inventory = inventory;
        this.defaultExpiry = defaultExpiry;
        this.readiness = readiness;
    }

    long defaultExpirySeconds() {
        return defaultExpiry.toSeconds();
    }

    ProjectController.Page<Reservation> list(long project, List<Long> sites, State status, Long bomItemId, boolean unallocated, int page, int size) {
        if (sites.isEmpty()) return new ProjectController.Page<>(List.of(),0,page,size);
        String filter = " WHERE r.project_id=:project AND r.warehouse_id IN (:sites)"
                + (status == null ? "" : " AND r.status=:status")
                + (bomItemId == null ? "" : " AND r.bom_id=:bom")
                + (unallocated ? " AND r.status='ACTIVE' AND r.expires_at>UTC_TIMESTAMP(6)"
                        + " AND NOT EXISTS (SELECT 1 FROM material_allocations a WHERE a.active_reservation_id=r.id)" : "");
        var params = new java.util.HashMap<String,Object>();
        params.put("project",project);
        params.put("sites",sites);
        if (status != null) params.put("status",status.name());
        if (bomItemId != null) params.put("bom",bomItemId);
        long total = db.sql("SELECT COUNT(*) FROM stock_reservations r" + filter).params(params).query(Long.class).single();
        var items = db.sql(SELECT + filter + " ORDER BY r.id DESC LIMIT :size OFFSET :offset")
                .params(params).param("size",size).param("offset",(long)page*size).query(RESERVATION).list();
        return new ProjectController.Page<>(items,total,page,size);
    }

    Reservation visible(long project, long reservation, List<Long> sites) {
        var current = find(project,reservation);
        if (!sites.contains(current.warehouseId())) throw missing();
        return current;
    }

    ProjectController.Page<Event> history(long reservation, int page, int size) {
        String filter = " FROM project_reservation_events WHERE reservation_id=:id";
        long total = db.sql("SELECT COUNT(*)" + filter).param("id",reservation).query(Long.class).single();
        var events = db.sql("SELECT *" + filter + " ORDER BY id DESC LIMIT :size OFFSET :offset")
                .param("id",reservation).param("size",size).param("offset",(long)page*size)
                .query((row,i) -> new Event(row.getLong("id"),row.getString("action"),row.getString("actor"),
                        row.getBigDecimal("previous_quantity"),row.getBigDecimal("active_quantity"),
                        utc(row.getObject("previous_expiry",LocalDateTime.class)),utc(row.getObject("expires_at",LocalDateTime.class)),
                        utc(row.getObject("occurred_at",LocalDateTime.class)))).list();
        return new ProjectController.Page<>(events,total,page,size);
    }

    Reservation create(ProjectController.Project project, String actor, List<Long> sites, UUID key, Create input) {
        String signature = "CREATE|" + input.bomItemId() + "|" + input.positionId() + "|" + amount(input.quantity()) + "|" + input.expiresAt();
        var replay = replay(project.id(),actor,key,signature,sites);
        if (replay.isPresent()) return replay.get();
        requireOpen(project);
        var line = line(project.id(),input.bomItemId());
        checkQuantity(line,input.quantity(),input.quantity());
        long site = inventory.warehouseFor(input.positionId(),line.variantId(),sites);
        var expiry = validateExpiry(input.expiresAt() == null ? Instant.now().plus(defaultExpiry) : input.expiresAt());
        if (db.sql("""
                SELECT EXISTS(SELECT 1 FROM stock_reservations WHERE bom_id=:bom AND active_position_id=:position)
                """).param("bom",line.id()).param("position",input.positionId()).query(Boolean.class).single()) {
            throw conflict("This BOM item already has an active reservation at that bin. Edit the existing reservation.");
        }
        inventory.lockWarehouses(List.of(site),true);
        inventory.adjust(input.positionId(),input.quantity(),actor);
        adjustLine(line.id(),input.quantity());
        var generated = new GeneratedKeyHolder();
        db.sql("""
                INSERT INTO stock_reservations (project_id,bom_id,position_id,warehouse_id,quantity,status,owner,expires_at)
                VALUES (:project,:bom,:position,:site,:quantity,'ACTIVE',:owner,:expiry)
                """).param("project",project.id()).param("bom",line.id()).param("position",input.positionId())
                .param("site",site).param("quantity",input.quantity()).param("owner",actor)
                .param("expiry",sqlTime(expiry)).update(generated,"id");
        var current = find(project.id(),generated.getKey().longValue());
        event(current.id(),"CREATE",actor,BigDecimal.ZERO,current.quantity(),null,current.expiresAt());
        remember(current,actor,key,signature);
        return current;
    }

    Reservation change(ProjectController.Project project, long id, String actor, List<Long> sites, UUID key, Change input) {
        String signature = "UPDATE|" + id + "|" + input.version() + "|" + amount(input.quantity()) + "|" + input.expiresAt();
        var replay = replay(project.id(),actor,key,signature,sites);
        if (replay.isPresent()) return replay.get();
        requireOpen(project);
        var current = visible(project.id(),id,sites);
        checkActive(current,input.version());
        if (!current.expiresAt().isAfter(Instant.now())) throw conflict("This reservation has reached its expiry.");
        var expiry = input.expiresAt() == null ? current.expiresAt() : validateExpiry(input.expiresAt());
        if (input.quantity().compareTo(allocated(current.id())) < 0) {
            throw conflict("Cancel the open allocation before reducing the reservation below its allocated quantity.");
        }
        var delta = input.quantity().subtract(current.quantity());
        checkQuantity(line(project.id(),current.bomId()),input.quantity(),delta);
        inventory.lockWarehouses(List.of(current.warehouseId()),delta.signum() > 0);
        inventory.adjust(current.positionId(),delta,actor);
        adjustLine(current.bomId(),delta);
        db.sql("""
                UPDATE stock_reservations SET quantity=:quantity,expires_at=:expiry,
                    updated_at=UTC_TIMESTAMP(6),version=version+1 WHERE id=:id
                """).param("quantity",input.quantity()).param("expiry",sqlTime(expiry)).param("id",id).update();
        event(id,"UPDATE",actor,current.quantity(),input.quantity(),current.expiresAt(),expiry);
        readiness.refreshProjectStatus(project.id());
        var result = find(project.id(),id);
        remember(result,actor,key,signature);
        return result;
    }

    Reservation release(long project, long id, String actor, List<Long> sites, UUID key, Release input) {
        String signature = "RELEASE|" + id + "|" + input.version();
        var replay = replay(project,actor,key,signature,sites);
        if (replay.isPresent()) return replay.get();
        var current = visible(project,id,sites);
        checkActive(current,input.version());
        inventory.lockWarehouses(List.of(current.warehouseId()),false);
        close(current,State.RELEASED,actor);
        var result = find(project,id);
        remember(result,actor,key,signature);
        return result;
    }

    void cancelProject(long project, String actor) {
        var active = db.sql(SELECT + " WHERE r.project_id=:project AND r.status='ACTIVE' ORDER BY r.warehouse_id,r.position_id,r.id")
                .param("project",project).query(RESERVATION).list();
        inventory.lockWarehouses(active.stream().map(Reservation::warehouseId).distinct().toList(),false);
        for (var reservation : active) close(reservation,State.CANCELLED,actor);
    }

    void expire(long project, long id) {
        // All project reservation writes and BOM edits serialize on this row.
        db.sql("SELECT id FROM projects WHERE id=:id FOR UPDATE").param("id",project).query(Long.class).single();
        var current = find(project,id);
        if (current.status() == State.ACTIVE && !current.expiresAt().isAfter(Instant.now())) {
            inventory.lockWarehouses(List.of(current.warehouseId()),false);
            close(current,State.EXPIRED,"system");
        }
    }

    Line line(long project, long id) {
        return db.sql("""
                SELECT b.id,b.variant_id,v.sku,v.inventory_unit AS unit,b.required_quantity AS required,
                    b.reserved_quantity AS reserved,b.dispatched_quantity AS dispatched
                FROM project_bom b JOIN product_variants v ON v.id=b.variant_id
                WHERE b.project_id=:project AND b.id=:id
                """).param("project",project).param("id",id).query(Line.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"BOM item not found."));
    }

    BigDecimal allocated(long reservation) {
        return db.sql("""
                SELECT COALESCE(SUM(quantity-dispatched_quantity),0) FROM material_allocations
                WHERE active_reservation_id=:id
                """).param("id",reservation).query(BigDecimal.class).single();
    }

    void consume(Reservation reservation, BigDecimal quantity, String actor, String reference) {
        if (reservation.status() != State.ACTIVE || !reservation.expiresAt().isAfter(Instant.now())
                || quantity.compareTo(reservation.quantity()) > 0) {
            throw conflict("The allocation no longer has enough active reserved stock.");
        }
        inventory.dispatch(reservation.positionId(),quantity,reference,actor);
        int changed = db.sql("""
                UPDATE project_bom SET reserved_quantity=reserved_quantity-:quantity,
                    dispatched_quantity=dispatched_quantity+:quantity,version=version+1
                WHERE id=:bom AND reserved_quantity>=:quantity
                """).param("quantity",quantity).param("bom",reservation.bomId()).update();
        if (changed != 1) throw conflict("The BOM no longer has enough reserved stock.");

        var remainder = reservation.quantity().subtract(quantity);
        if (remainder.signum() == 0) {
            db.sql("UPDATE stock_reservations SET status='CONSUMED',updated_at=UTC_TIMESTAMP(6),version=version+1 WHERE id=:id")
                    .param("id",reservation.id()).update();
        } else {
            db.sql("UPDATE stock_reservations SET quantity=:quantity,updated_at=UTC_TIMESTAMP(6),version=version+1 WHERE id=:id")
                    .param("quantity",remainder).param("id",reservation.id()).update();
        }
        event(reservation.id(),"DISPATCH",actor,reservation.quantity(),remainder,reservation.expiresAt(),reservation.expiresAt());
    }

    private void close(Reservation current, State state, String actor) {
        db.sql("""
                UPDATE material_allocations SET status='CANCELLED',cancelled_by=:actor,
                    cancelled_at=UTC_TIMESTAMP(6),cancellation_reason=:reason WHERE active_reservation_id=:id
                """).param("actor",actor).param("reason","Reservation " + state.name().toLowerCase(java.util.Locale.ROOT))
                .param("id",current.id()).update();
        var delta = current.quantity().negate();
        inventory.adjust(current.positionId(),delta,actor);
        adjustLine(current.bomId(),delta);
        db.sql("UPDATE stock_reservations SET status=:status,updated_at=UTC_TIMESTAMP(6),version=version+1 WHERE id=:id")
                .param("status",state.name()).param("id",current.id()).update();
        event(current.id(),state.name(),actor,current.quantity(),BigDecimal.ZERO,current.expiresAt(),current.expiresAt());
        readiness.refreshProjectStatus(current.projectId());
    }

    private Reservation find(long project, long id) {
        return db.sql(SELECT + " WHERE r.project_id=:project AND r.id=:id").param("project",project).param("id",id)
                .query(RESERVATION).optional().orElseThrow(ReservationService::missing);
    }

    private void adjustLine(long bomId, BigDecimal delta) {
        if (delta.signum() == 0) return;
        int updated = db.sql("""
                UPDATE project_bom SET reserved_quantity=reserved_quantity+:delta,version=version+1
                WHERE id=:bom AND reserved_quantity+:delta BETWEEN 0 AND required_quantity-dispatched_quantity
                """).param("delta",delta).param("bom",bomId).update();
        if (updated != 1) throw conflict("The BOM quantity changed. Reload the project and try again.");
    }

    private void event(long id, String action, String actor, BigDecimal before, BigDecimal after, Instant oldExpiry, Instant expiry) {
        db.sql("""
                INSERT INTO project_reservation_events (reservation_id,action,actor,previous_quantity,active_quantity,previous_expiry,expires_at)
                VALUES (:id,:action,:actor,:before,:after,:oldExpiry,:expiry)
                """).param("id",id).param("action",action).param("actor",actor).param("before",before).param("after",after)
                .param("oldExpiry",sqlTime(oldExpiry)).param("expiry",sqlTime(expiry)).update();
    }

    private Optional<Reservation> replay(long project, String actor, UUID key, String signature, List<Long> sites) {
        return db.sql("""
                SELECT actor,signature,reservation_id FROM project_reservation_requests
                WHERE project_id=:project AND request_key=:key
                """).param("project",project).param("key",key.toString()).query((row,i) -> {
                    if (!actor.equals(row.getString("actor")) || !signature.equals(row.getString("signature"))) {
                        throw conflict("This request key was already used for a different operation.");
                    }
                    return row.getLong("reservation_id");
                }).optional().map(id -> visible(project,id,sites));
    }

    private void remember(Reservation reservation, String actor, UUID key, String signature) {
        db.sql("""
                INSERT INTO project_reservation_requests (project_id,request_key,actor,signature,reservation_id)
                VALUES (:project,:key,:actor,:signature,:id)
                """).param("project",reservation.projectId()).param("key",key.toString()).param("actor",actor)
                .param("signature",signature).param("id",reservation.id()).update();
    }

    private static void requireOpen(ProjectController.Project project) {
        if (project.status() == ProjectController.Status.CANCELLED || project.status() == ProjectController.Status.COMPLETED) {
            throw conflict("Only open projects can add or update reservations.");
        }
    }

    private static void checkActive(Reservation current, long version) {
        if (current.status() != State.ACTIVE || current.version() != version) {
            throw conflict("The reservation has changed or closed. Reload and try again.");
        }
    }

    private static void checkQuantity(Line line, BigDecimal amount, BigDecimal increase) {
        if ("each".equalsIgnoreCase(line.unit()) && amount.stripTrailingZeros().scale() > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Materials measured in each require whole units.");
        }
        if (increase.compareTo(line.outstanding()) > 0) {
            throw conflict("The reservation exceeds the unreserved project requirement.");
        }
    }

    private static Instant validateExpiry(Instant expiry) {
        Instant stored = expiry.truncatedTo(ChronoUnit.MICROS);
        if (!stored.isAfter(Instant.now()) || stored.isAfter(Instant.parse("9999-12-31T23:59:59Z"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Choose a future reservation expiry.");
        }
        return stored;
    }

    private static LocalDateTime sqlTime(Instant value) {
        return value == null ? null : LocalDateTime.ofInstant(value,ZoneOffset.UTC);
    }

    private static Instant utc(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    private static String amount(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    private static ResponseStatusException conflict(String detail) { return new ResponseStatusException(HttpStatus.CONFLICT,detail); }
    private static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND,"Reservation not found."); }
}

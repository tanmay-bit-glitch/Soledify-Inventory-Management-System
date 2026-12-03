package com.soledify.warehouse;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

// This adapter and transfers use the same position balance and conditional stock update.
@Repository
public class ProjectReservationInventory {
    public record Position(long id, long warehouseId, String warehouse, String bin, BigDecimal available) {}

    private final JdbcClient db;

    ProjectReservationInventory(JdbcClient db) {
        this.db = db;
    }

    public List<Long> visibleWarehouseIds(JwtAuthenticationToken auth) {
        if (auth.getAuthorities().stream().noneMatch(a ->
                List.of("warehouse.read", "warehouse.manage").contains(a.getAuthority()))) {
            return List.of();
        }
        var scope = WarehouseScope.from(auth);
        return db.sql("SELECT id FROM warehouses WHERE " + scope.condition("id"))
                .params(scope.parameters()).query(Long.class).list();
    }

    public List<Position> positions(long variantId, List<Long> sites, String search) {
        if (sites.isEmpty()) return List.of();
        return db.sql("""
                SELECT s.id,s.warehouse_id,w.name AS warehouse,b.code AS bin,
                    s.physical-s.unavailable-s.reserved AS available
                FROM warehouse_inventory_positions s JOIN warehouses w ON w.id=s.warehouse_id
                JOIN warehouse_locations b ON b.id=s.location_id
                WHERE s.variant_id=:variant AND w.id IN (:sites) AND w.active
                    AND LOCATE(:search,CONCAT_WS(' ',w.code,w.name,b.code))>0
                    AND s.physical-s.unavailable-s.reserved>0
                ORDER BY available DESC,w.name,b.code,s.id LIMIT 100
                """).param("variant",variantId).param("sites",sites).param("search",search).query(Position.class).list();
    }

    public long warehouseFor(long positionId, long variantId, List<Long> sites) {
        if (sites.isEmpty()) throw positionUnavailable();
        return db.sql("""
                SELECT warehouse_id FROM warehouse_inventory_positions
                WHERE id=:position AND variant_id=:variant AND warehouse_id IN (:sites)
                """).param("position",positionId).param("variant",variantId).param("sites",sites)
                .query(Long.class).optional().orElseThrow(ProjectReservationInventory::positionUnavailable);
    }

    public void lockWarehouses(List<Long> ids, boolean mustBeActive) {
        if (ids.isEmpty()) return;
        var active = db.sql("SELECT active FROM warehouses WHERE id IN (:ids) ORDER BY id FOR UPDATE")
                .param("ids",ids).query(Boolean.class).list();
        if (mustBeActive && active.stream().anyMatch(value -> !value)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"The stock warehouse is inactive.");
        }
    }

    public void adjust(long positionId, BigDecimal delta) {
        if (delta.signum() == 0) return;
        int updated = db.sql("""
                UPDATE warehouse_inventory_positions SET reserved=reserved+:delta WHERE id=:position
                    AND reserved+:delta BETWEEN 0 AND physical-unavailable
                """).param("position",positionId).param("delta",delta).update();
        if (updated != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"The stock position does not have enough available stock for this change.");
        }
    }

    public void dispatch(long positionId, BigDecimal quantity, String reference, String actor) {
        int changed = db.sql("""
                UPDATE warehouse_inventory_positions SET physical=physical-:quantity,reserved=reserved-:quantity
                WHERE id=:position AND reserved>=:quantity AND physical-unavailable>=:quantity
                """).param("position",positionId).param("quantity",quantity).update();
        if (changed != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"The bin no longer has enough eligible reserved stock.");
        }
        db.sql("""
                INSERT INTO warehouse_stock_movements (position_id,movement_type,quantity_delta,reference,actor)
                VALUES (:position,'PROJECT_DISPATCH',:delta,:reference,:actor)
                """).param("position",positionId).param("delta",quantity.negate()).param("reference",reference)
                .param("actor",actor).update();
    }

    private static ResponseStatusException positionUnavailable() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,"Choose a stock position for this SKU within your warehouse scope.");
    }
}

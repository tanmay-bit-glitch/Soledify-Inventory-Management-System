package com.soledify.warehouse;

import com.soledify.inventory.InventoryModels;
import com.soledify.inventory.InventoryStockService;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

// Delegates project stock reservations and dispatches to Member 1's shared inventory service.
@Repository
public class ProjectReservationInventory {
    public record Position(long id, long warehouseId, String warehouse, String bin, BigDecimal available) {}

    private final JdbcClient db;
    private final InventoryStockService stockService;

    ProjectReservationInventory(JdbcClient db, InventoryStockService stockService) {
        this.db = db;
        this.stockService = stockService;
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

    public void adjust(long positionId, BigDecimal delta, String actor) {
        if (delta.signum() == 0) return;
        stockService.reserveStock(new InventoryModels.ReserveCommand(positionId, delta, actor));
    }

    public void dispatch(long positionId, BigDecimal quantity, String reference, String actor) {
        stockService.consumeReservedStock(new InventoryModels.ConsumeReservedCommand(
                positionId, quantity, InventoryModels.MovementType.PROJECT_DISPATCH, reference, actor));
    }

    private static ResponseStatusException positionUnavailable() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,"Choose a stock position for this SKU within your warehouse scope.");
    }
}

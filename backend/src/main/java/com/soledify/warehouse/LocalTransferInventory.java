package com.soledify.warehouse;

import java.math.BigDecimal;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

@Repository
class LocalTransferInventory implements TransferInventory {
    private record Availability(BigDecimal quantity, String unit) {}
    private final JdbcClient db;

    LocalTransferInventory(JdbcClient db) {
        this.db = db;
    }

    @Override
    public void checkAvailable(long sourceId, long positionId, BigDecimal quantity) {
        var available = db.sql("""
                SELECT stock.physical - stock.unavailable - stock.reserved, variant.inventory_unit
                FROM warehouse_inventory_positions stock JOIN product_variants variant ON stock.variant_id = variant.id
                WHERE stock.warehouse_id = :sourceId AND stock.id = :id FOR UPDATE
                """).param("sourceId", sourceId).param("id", positionId)
                .query((row, index) -> new Availability(row.getBigDecimal(1), row.getString(2))).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select a source stock position at the source warehouse."));
        if ("each".equalsIgnoreCase(available.unit()) && quantity.stripTrailingZeros().scale() > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Materials measured in each must use whole units.");
        }
        if (quantity.compareTo(available.quantity()) > 0) {
            throw conflict("Insufficient available stock at source position " + positionId + ".");
        }
    }

    @Override
    public void reserve(long positionId, BigDecimal quantity) {
        change("""
                UPDATE warehouse_inventory_positions SET reserved = reserved + :quantity, outgoing = outgoing + :quantity
                WHERE id = :id AND physical - unavailable - reserved >= :quantity
                """, positionId, quantity);
    }

    @Override
    public void release(long positionId, BigDecimal quantity) {
        change("""
                UPDATE warehouse_inventory_positions SET reserved = reserved - :quantity, outgoing = outgoing - :quantity
                WHERE id = :id AND reserved >= :quantity AND outgoing >= :quantity
                """, positionId, quantity);
    }

    @Override
    public void dispatch(long positionId, long destinationId, long destinationBinId, BigDecimal quantity,
            String reference, String actor) {
        change("""
                UPDATE warehouse_inventory_positions SET physical = physical - :quantity,
                    reserved = reserved - :quantity, outgoing = outgoing - :quantity
                WHERE id = :id AND reserved >= :quantity AND outgoing >= :quantity
                """, positionId, quantity);
        db.sql("""
                INSERT INTO warehouse_inventory_positions (warehouse_id, location_id, variant_id, incoming, unit_cost)
                SELECT :warehouse, :bin, source.variant_id, :quantity, source.unit_cost
                FROM warehouse_inventory_positions source WHERE source.id = :id
                ON DUPLICATE KEY UPDATE incoming = warehouse_inventory_positions.incoming + :quantity
                """).param("warehouse", destinationId).param("bin", destinationBinId)
                .param("quantity", quantity).param("id", positionId).update();
        movement(positionId, "TRANSFER_OUT", quantity.negate(), reference, actor);
    }

    @Override
    public void receive(long positionId, long destinationId, long destinationBinId, TransferModels.ReceiptLine line,
            String reference, String actor) {
        long destinationPosition = db.sql("""
                SELECT destination.id FROM warehouse_inventory_positions destination
                JOIN warehouse_inventory_positions source ON source.variant_id = destination.variant_id
                WHERE source.id = :sourcePosition AND destination.warehouse_id = :warehouse AND destination.location_id = :bin
                """).param("sourcePosition", positionId).param("warehouse", destinationId)
                .param("bin", destinationBinId).query(Long.class).single();
        BigDecimal physical = line.received().add(line.damaged());
        int changed = db.sql("""
                UPDATE warehouse_inventory_positions SET incoming = incoming - :total,
                    physical = physical + :physical, unavailable = unavailable + :damaged
                WHERE id = :id AND incoming >= :total
                """).param("total", line.total()).param("physical", physical).param("damaged", line.damaged())
                .param("id", destinationPosition).update();
        if (changed != 1) {
            throw conflict("The destination no longer has the expected in-transit stock.");
        }
        movement(destinationPosition, "TRANSFER_IN", line.received(), reference, actor);
        movement(destinationPosition, "TRANSFER_DAMAGED", line.damaged(), reference, actor);
    }

    private void change(String sql, long positionId, BigDecimal quantity) {
        if (db.sql(sql).param("id", positionId).param("quantity", quantity).update() != 1) {
            throw conflict("Insufficient stock or a changed reservation at source position " + positionId + ".");
        }
    }

    private void movement(long position, String type, BigDecimal quantity, String reference, String actor) {
        if (quantity.signum() != 0) {
            db.sql("""
                    INSERT INTO warehouse_stock_movements (position_id, movement_type, quantity_delta, reference, actor)
                    VALUES (:position, :type, :quantity, :reference, :actor)
                    """).param("position", position).param("type", type).param("quantity", quantity)
                    .param("reference", reference).param("actor", actor).update();
        }
    }

    private ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}

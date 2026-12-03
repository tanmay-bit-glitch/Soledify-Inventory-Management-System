package com.soledify.warehouse;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Repository;

// Reads Member 1's local inventory projection using the same scope as the warehouse API.
@Repository
public class ProjectStock {
    public record Site(long id, String code, String name) {}
    public record Availability(long id, String code, String name, BigDecimal available, BigDecimal incoming) {}
    private final JdbcClient db;

    ProjectStock(JdbcClient db) {
        this.db = db;
    }

    public List<Site> sites(JwtAuthenticationToken auth) {
        var scope = scope(auth);
        return db.sql("SELECT id,code,name FROM warehouses WHERE active AND " + scope.condition("id") + " ORDER BY name,id")
                .params(scope.parameters()).query(Site.class).list();
    }

    public List<Availability> availability(JwtAuthenticationToken auth, long variantId) {
        var scope = scope(auth);
        return db.sql("""
                SELECT w.id,w.code,w.name,COALESCE(SUM(s.physical-s.unavailable-s.reserved),0) available, COALESCE(SUM(s.incoming),0) incoming
                FROM warehouses w LEFT JOIN warehouse_inventory_positions s
                    ON s.warehouse_id=w.id AND s.variant_id=:variantId
                WHERE w.active AND
                """ + scope.condition("w.id") + " GROUP BY w.id,w.code,w.name ORDER BY available DESC,w.name,w.id")
                .params(scope.parameters()).param("variantId",variantId).query(Availability.class).list();
    }

    public Map<Long,List<Availability>> availability(JwtAuthenticationToken auth, List<Long> variants) {
        if (variants.isEmpty()) return Map.of();
        var scope = scope(auth);
        record VariantSite(long variant, Availability availability) {}
        return db.sql("""
                SELECT s.variant_id,w.id,w.code,w.name,SUM(s.physical-s.unavailable-s.reserved) AS available,
                    SUM(s.incoming) AS incoming
                FROM warehouse_inventory_positions s JOIN warehouses w ON w.id=s.warehouse_id
                WHERE w.active AND s.variant_id IN (:variants) AND
                """ + scope.condition("w.id") + " GROUP BY s.variant_id,w.id,w.code,w.name "
                + "HAVING available>0 ORDER BY available DESC,w.name,w.id")
                .params(scope.parameters()).param("variants",variants)
                .query((row,index) -> new VariantSite(row.getLong("variant_id"),new Availability(row.getLong("id"),
                        row.getString("code"),row.getString("name"),row.getBigDecimal("available"),row.getBigDecimal("incoming"))))
                .list().stream().collect(Collectors.groupingBy(VariantSite::variant,
                        Collectors.mapping(VariantSite::availability,Collectors.toList())));
    }

    public record PendingTransfer(long id, String source, String destination, String status, BigDecimal quantity) {}

    public List<PendingTransfer> pendingTransfers(JwtAuthenticationToken auth, long variantId, Long destinationId) {
        var scope = scope(auth);
        return db.sql("""
                SELECT t.id,src.name AS source,dst.name AS destination,t.status,
                    SUM(i.quantity-i.received-i.damaged-i.missing) AS quantity
                FROM stock_transfers t JOIN stock_transfer_items i ON i.transfer_id=t.id
                JOIN warehouse_inventory_positions s ON s.id=i.source_position_id
                JOIN warehouses src ON src.id=t.source_id JOIN warehouses dst ON dst.id=t.destination_id
                WHERE s.variant_id=:variant AND (:destination IS NULL OR t.destination_id=:destination)
                    AND t.status IN ('PENDING_APPROVAL','APPROVED','DISPATCHED','IN_TRANSIT')
                    AND i.quantity>i.received+i.damaged+i.missing AND
                """ + scope.condition("t.source_id") + " AND " + scope.condition("t.destination_id")
                + " GROUP BY t.id,src.name,dst.name,t.status ORDER BY t.id DESC LIMIT 100")
                .params(scope.parameters()).param("variant",variantId).param("destination",destinationId)
                .query(PendingTransfer.class).list();
    }

    private WarehouseScope scope(JwtAuthenticationToken auth) {
        boolean warehouseRead = auth.getAuthorities().stream().anyMatch(a ->
                List.of("warehouse.read","warehouse.manage").contains(a.getAuthority()));
        return warehouseRead ? WarehouseScope.from(auth) : new WarehouseScope(false,false,List.of(),auth.getName());
    }
}

package com.soledify.warehouse;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Repository;

// Reads Member 1's local inventory projection using the same scope as the warehouse API.
@Repository
public class ProjectStock {
    public record Site(long id, String code, String name) {}
    public record Availability(long id, String code, String name, BigDecimal available) {}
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
                SELECT w.id,w.code,w.name,COALESCE(SUM(s.physical-s.unavailable-s.reserved),0) available
                FROM warehouses w LEFT JOIN warehouse_inventory_positions s
                    ON s.warehouse_id=w.id AND s.variant_id=:variantId
                WHERE w.active AND
                """ + scope.condition("w.id") + " GROUP BY w.id,w.code,w.name ORDER BY available DESC,w.name,w.id")
                .params(scope.parameters()).param("variantId",variantId).query(Availability.class).list();
    }

    private WarehouseScope scope(JwtAuthenticationToken auth) {
        boolean warehouseRead = auth.getAuthorities().stream().anyMatch(a ->
                List.of("warehouse.read","warehouse.manage").contains(a.getAuthority()));
        return warehouseRead ? WarehouseScope.from(auth) : new WarehouseScope(false,false,List.of(),auth.getName());
    }
}

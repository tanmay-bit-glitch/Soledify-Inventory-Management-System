package com.soledify.warehouse;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

record WarehouseScope(boolean all, boolean manages, List<Long> ids, String actor) {
    static WarehouseScope from(JwtAuthenticationToken authentication) {
        return new WarehouseScope(
                hasPermission(authentication, "warehouse.all"),
                hasPermission(authentication, "warehouse.manage"),
                WarehouseSecurity.claims(authentication.getToken(), "warehouse_ids").stream()
                        .filter(value -> value instanceof Integer || value instanceof Long)
                        .map(value -> ((Number) value).longValue())
                        .filter(id -> id > 0)
                        .distinct()
                        .toList(),
                authentication.getName());
    }

    boolean canAccess(long warehouseId) {
        return all || ids.contains(warehouseId);
    }

    String condition(String column) {
        if (all) {
            return "1 = 1";
        }
        return ids.isEmpty() ? "1 = 0" : column + " IN (:warehouseIds)";
    }

    Map<String, Object> parameters() {
        return all || ids.isEmpty() ? Map.of() : Map.of("warehouseIds", ids);
    }

    void requireAccess(long warehouseId) {
        if (!canAccess(warehouseId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Warehouse not found.");
        }
    }

    void requireCreation() {
        if (!all) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Creating a warehouse requires access to all warehouses.");
        }
    }

    private static boolean hasPermission(JwtAuthenticationToken authentication, String permission) {
        return authentication.getAuthorities().stream().anyMatch(authority -> permission.equals(authority.getAuthority()));
    }
}

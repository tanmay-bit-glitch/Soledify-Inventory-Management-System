package com.soledify.warehouse;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

public record WarehouseScope(boolean all, boolean manages, boolean canCreate, boolean canViewCost, List<Long> ids, String actor) {
    public WarehouseScope(boolean all, boolean manages, List<Long> ids, String actor) {
        this(all, manages, false, false, ids, actor);
    }

    public WarehouseScope(boolean all, boolean manages, boolean canViewCost, List<Long> ids, String actor) {
        this(all, manages, false, canViewCost, ids, actor);
    }

    public static WarehouseScope from(JwtAuthenticationToken authentication) {
        return new WarehouseScope(
                hasPermission(authentication, "warehouse.all"),
                hasPermission(authentication, "warehouse.manage"),
                hasPermission(authentication, "warehouse.create"),
                hasPermission(authentication, "inventory.cost.read"),
                WarehouseSecurity.claims(authentication.getToken(), "warehouse_ids").stream()
                        .filter(value -> value instanceof Integer || value instanceof Long)
                        .map(value -> ((Number) value).longValue())
                        .filter(id -> id > 0)
                        .distinct()
                        .toList(),
                authentication.getName());
    }

    public boolean canAccess(long warehouseId) {
        return all || ids.contains(warehouseId);
    }

    public String condition(String column) {
        if (all) {
            return "1 = 1";
        }
        return ids.isEmpty() ? "1 = 0" : column + " IN (:warehouseIds)";
    }

    public Map<String, Object> parameters() {
        return all || ids.isEmpty() ? Map.of() : Map.of("warehouseIds", ids);
    }

    public void requireAccess(long warehouseId) {
        if (!canAccess(warehouseId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Warehouse not found.");
        }
    }

    public void requireNullableAccess(Long warehouseId, String notFoundMessage) {
        if (warehouseId != null) {
            requireAccess(warehouseId);
        } else if (!all) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, notFoundMessage);
        }
    }

    public void requireCreation() {
        if (!canCreate) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Creating a warehouse requires the warehouse.create permission.");
        }
    }

    private static boolean hasPermission(JwtAuthenticationToken authentication, String permission) {
        return authentication.getAuthorities().stream().anyMatch(authority -> permission.equals(authority.getAuthority()));
    }
}

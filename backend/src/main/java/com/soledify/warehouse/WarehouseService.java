package com.soledify.warehouse;

import static com.soledify.warehouse.WarehouseModels.*;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

@Service
class WarehouseService {
    private static final RowMapper<Warehouse> WAREHOUSE = (row, index) -> {
        String unit = row.getString("capacity_unit");
        return new Warehouse(row.getLong("id"), row.getString("code"), row.getString("name"),
                row.getString("address"), row.getString("city"), row.getString("region"), row.getString("postal_code"),
                row.getString("country"), row.getString("contact_name"), row.getString("contact_email"),
                row.getString("contact_phone"), row.getString("manager_subject"), row.getString("manager_name"),
                unit == null ? null : CapacityUnit.valueOf(unit), row.getBigDecimal("capacity"),
                row.getBigDecimal("used_capacity"), row.getBoolean("active"), row.getLong("version"),
                row.getTimestamp("created_at").toInstant(), row.getTimestamp("updated_at").toInstant());
    };
    private static final RowMapper<Location> LOCATION = (row, index) -> new Location(row.getLong("id"),
            row.getObject("parent_id", Long.class), row.getString("code"), row.getString("name"),
            LocationKind.valueOf(row.getString("kind")), row.getTimestamp("created_at").toInstant());
    private static final String ACTIVITIES = " FROM warehouse_activity WHERE warehouse_id = :warehouseId";
    private final JdbcClient db;
    private final WarehouseInventory inventory;
    private final String currency;
    private final boolean developmentData;

    WarehouseService(JdbcClient db, WarehouseInventory inventory, @Value("${soledify.warehouse.currency}") String currency,
            Environment environment) {
        this.db = db;
        this.inventory = inventory;
        this.currency = Currency.getInstance(currency).getCurrencyCode();
        this.developmentData = environment.acceptsProfiles(Profiles.of("dev"));
    }

    @Transactional(readOnly = true)
    Overview overview(WarehouseScope scope) {
        var summary = db.sql("""
                SELECT COUNT(*) AS total, COUNT(CASE WHEN active THEN 1 END) AS active_count,
                    ROUND(AVG(CASE WHEN active THEN used_capacity / capacity * 100 END), 1) AS utilization,
                    COUNT(CASE WHEN active AND capacity IS NOT NULL THEN 1 END) AS measured
                FROM warehouses WHERE
                """ + scope.condition("id"))
                .params(scope.parameters())
                .query((row, index) -> new SiteSummary(row.getLong("total"), row.getLong("active_count"),
                        row.getBigDecimal("utilization"), row.getLong("measured")))
                .single();
        return new Overview(summary.total(), summary.active(), summary.utilization(), summary.measured(), currency,
                inventory.summary(scope), scope.manages(), scope.canCreate(), developmentData);
    }

    private record SiteSummary(long total, long active, BigDecimal utilization, long measured) {}

    @Transactional(readOnly = true)
    Page<Warehouse> list(WarehouseScope scope, String search, Boolean active, PageRequest page) {
        String filter = " FROM warehouses WHERE " + scope.condition("id") + """
                 AND LOCATE(:search, CONCAT_WS(' ', code, name, city, manager_name)) > 0
                 AND (:active IS NULL OR active = :active)
                """;
        var parameters = new HashMap<>(scope.parameters());
        parameters.put("search", search.strip());
        parameters.put("active", active);
        long count = db.sql("SELECT COUNT(*)" + filter).params(parameters).query(Long.class).single();
        var rows = db.sql("SELECT *" + filter + " ORDER BY name, id LIMIT :size OFFSET :offset")
                .params(parameters).param("size", page.size()).param("offset", page.offset()).query(WAREHOUSE).list();
        return new Page<>(rows, count, page.page(), page.size());
    }

    Warehouse get(WarehouseScope scope, long id) {
        scope.requireAccess(id);
        return find(id, false);
    }

    @Transactional
    Warehouse create(WarehouseScope scope, WarehouseInput input) {
        scope.requireCreation();
        var params = warehouseParameters(input);
        var key = new GeneratedKeyHolder();
        try {
            db.sql("""
                    INSERT INTO warehouses (code, name, address, city, region, postal_code, country, contact_name,
                        contact_email, contact_phone, manager_subject, manager_name, capacity_unit, capacity, used_capacity)
                    VALUES (:code, :name, :address, :city, :region, :postalCode, :country, :contactName, :contactEmail,
                        :contactPhone, :managerSubject, :managerName, :capacityUnit, :capacity, :usedCapacity)
                    """).params(params).update(key, "id");
        } catch (DuplicateKeyException error) {
            throw conflict("That warehouse code is already in use.");
        }
        long id = key.getKey().longValue();
        assignCreatorScope(id, scope.actor());
        audit(id, "WAREHOUSE_CREATED", scope.actor(), "Created " + params.get("code") + ".");
        return find(id, false);
    }

    private void assignCreatorScope(long warehouseId, String actor) {
        if (!StringUtils.hasText(actor)) {
            return;
        }
        db.sql("""
                INSERT IGNORE INTO user_warehouse_scopes (user_id, warehouse_id, assigned_by, assigned_at)
                SELECT id, :warehouseId, :actor, UTC_TIMESTAMP(6)
                FROM users
                WHERE subject = :actor
                """)
                .param("warehouseId", warehouseId)
                .param("actor", actor.strip())
                .update();
    }

    @Transactional
    Warehouse update(WarehouseScope scope, long id, WarehouseInput input) {
        scope.requireAccess(id);
        var current = find(id, true);
        if (input.version() == null) {
            throw badRequest("The warehouse version is required for edits.");
        }
        if (current.version() != input.version()) {
            throw conflict("The warehouse changed. Reload the record and try again.");
        }
        var params = warehouseParameters(input);
        try {
            db.sql("""
                    UPDATE warehouses SET code = :code, name = :name, address = :address, city = :city,
                        region = :region, postal_code = :postalCode, country = :country, contact_name = :contactName,
                        contact_email = :contactEmail, contact_phone = :contactPhone, manager_subject = :managerSubject,
                        manager_name = :managerName, capacity_unit = :capacityUnit, capacity = :capacity,
                        used_capacity = :usedCapacity, version = version + 1
                    WHERE id = :id
                    """).params(params).param("id", id).update();
        } catch (DuplicateKeyException error) {
            throw conflict("That warehouse code is already in use.");
        }
        audit(id, "WAREHOUSE_UPDATED", scope.actor(), "Updated " + params.get("code") + ".");
        return find(id, false);
    }

    @Transactional
    Warehouse deactivate(WarehouseScope scope, long id) {
        scope.requireAccess(id);
        var current = find(id, true);
        if (current.active()) {
            boolean hasActiveTransfers = db.sql("""
                    SELECT EXISTS (SELECT 1 FROM stock_transfers WHERE (source_id = :id OR destination_id = :id)
                        AND status IN ('APPROVED', 'DISPATCHED', 'IN_TRANSIT'))
                    """).param("id", id).query(Boolean.class).single();
            if (hasActiveTransfers) {
                throw conflict("Resolve the warehouse's approved and in-transit transfers before deactivating it.");
            }
            boolean hasReservations = db.sql("""
                    SELECT EXISTS (SELECT 1 FROM stock_reservations WHERE warehouse_id=:id AND status='ACTIVE')
                    """).param("id",id).query(Boolean.class).single();
            if (hasReservations) throw conflict("Release this warehouse's project reservations before deactivating it.");
            db.sql("UPDATE warehouses SET active = FALSE, version = version + 1 WHERE id = :id")
                    .param("id", id).update();
            audit(id, "WAREHOUSE_DEACTIVATED", scope.actor(), "Deactivated " + current.code() + ".");
        }
        return find(id, false);
    }

    List<Location> locations(WarehouseScope scope, long id) {
        get(scope, id);
        return db.sql("""
                SELECT * FROM warehouse_locations WHERE warehouse_id = :id
                ORDER BY FIELD(kind, 'ZONE', 'RACK', 'BIN'), code
                """).param("id", id).query(LOCATION).list();
    }

    @Transactional
    Location createLocation(WarehouseScope scope, long warehouseId, LocationInput input) {
        scope.requireAccess(warehouseId);
        if (!find(warehouseId, true).active()) {
            throw conflict("Locations can only be added to active warehouses.");
        }
        validateParent(warehouseId, input);
        String code = input.code().toUpperCase(Locale.ROOT);
        var key = new GeneratedKeyHolder();
        try {
            db.sql("""
                    INSERT INTO warehouse_locations (warehouse_id, parent_id, code, name, kind)
                    VALUES (:warehouseId, :parentId, :code, :name, :kind)
                    """).param("warehouseId", warehouseId).param("parentId", input.parentId()).param("code", code)
                    .param("name", input.name().strip()).param("kind", input.kind().name()).update(key, "id");
        } catch (DuplicateKeyException error) {
            throw conflict("That location code is already in use at this warehouse.");
        }
        audit(warehouseId, "LOCATION_CREATED", scope.actor(), "Added " + input.kind().name().toLowerCase(Locale.ROOT) + " " + code + ".");
        return db.sql("SELECT * FROM warehouse_locations WHERE id = :id")
                .param("id", key.getKey().longValue()).query(LOCATION).single();
    }

    @Transactional(readOnly = true)
    Page<Activity> activity(WarehouseScope scope, long warehouseId, PageRequest page) {
        get(scope, warehouseId);
        long count = db.sql("SELECT COUNT(*)" + ACTIVITIES).param("warehouseId", warehouseId).query(Long.class).single();
        var rows = db.sql("SELECT *" + ACTIVITIES + " ORDER BY occurred_at DESC, id DESC LIMIT :size OFFSET :offset")
                .param("warehouseId", warehouseId).param("size", page.size()).param("offset", page.offset())
                .query((row, index) -> new Activity(row.getLong("id"), row.getString("action"),
                        row.getString("actor"), row.getString("detail"), row.getTimestamp("occurred_at").toInstant()))
                .list();
        return new Page<>(rows, count, page.page(), page.size());
    }

    private Warehouse find(long id, boolean lock) {
        String query = "SELECT * FROM warehouses WHERE id = :id";
        return db.sql(lock ? query + " FOR UPDATE" : query).param("id", id).query(WAREHOUSE).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Warehouse not found."));
    }

    private void validateParent(long warehouseId, LocationInput input) {
        LocationKind parentKind = input.kind().parentKind();
        if (parentKind == null) {
            if (input.parentId() != null) {
                throw badRequest("A zone cannot have a parent location.");
            }
            return;
        }
        String actualKind = db.sql("SELECT kind FROM warehouse_locations WHERE warehouse_id = :warehouseId AND id = :id")
                .param("warehouseId", warehouseId).param("id", input.parentId()).query(String.class).optional().orElse(null);
        if (!parentKind.name().equals(actualKind)) {
            throw badRequest("Select a " + parentKind.name().toLowerCase(Locale.ROOT) + " in this warehouse as the parent.");
        }
    }

    private static Map<String, Object> warehouseParameters(WarehouseInput input) {
        validateCapacity(input);
        String managerSubject = optionalText(input.managerSubject());
        String managerName = optionalText(input.managerName());
        if ((managerSubject == null) != (managerName == null)) {
            throw badRequest("Provide both the manager's user ID and display name.");
        }
        Map<String, Object> result = new HashMap<>();
        result.put("code", input.code().toUpperCase(Locale.ROOT));
        result.put("name", input.name().strip());
        result.put("address", input.address().strip());
        result.put("city", input.city().strip());
        result.put("region", input.region().strip());
        result.put("postalCode", input.postalCode().strip());
        result.put("country", input.country().strip());
        result.put("contactName", optionalText(input.contactName()));
        result.put("contactEmail", optionalText(input.contactEmail()));
        result.put("contactPhone", optionalText(input.contactPhone()));
        result.put("managerSubject", managerSubject);
        result.put("managerName", managerName);
        result.put("capacityUnit", input.capacityUnit() == null ? null : input.capacityUnit().name());
        result.put("capacity", input.capacity());
        result.put("usedCapacity", input.usedCapacity());
        return result;
    }

    static void validateCapacity(WarehouseInput input) {
        BigDecimal capacity = input.capacity();
        BigDecimal used = input.usedCapacity();
        if (input.capacityUnit() == null && capacity == null && used == null) {
            return;
        }
        if (input.capacityUnit() == null || capacity == null || used == null || used.compareTo(capacity) > 0) {
            throw badRequest("Provide a capacity unit and both amounts. Used capacity cannot exceed total capacity.");
        }
        if (input.capacityUnit() == CapacityUnit.PALLET_POSITIONS
                && (capacity.stripTrailingZeros().scale() > 0 || used.stripTrailingZeros().scale() > 0)) {
            throw badRequest("Pallet positions must be counted in whole numbers.");
        }
    }

    private void audit(long id, String action, String actor, String detail) {
        db.sql("""
                INSERT INTO warehouse_activity (warehouse_id, action, actor, detail)
                VALUES (:id, :action, :actor, :detail)
                """).param("id", id).param("action", action).param("actor", actor).param("detail", detail).update();
    }

    private static String optionalText(String value) {
        return StringUtils.hasText(value) ? value.strip() : null;
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}

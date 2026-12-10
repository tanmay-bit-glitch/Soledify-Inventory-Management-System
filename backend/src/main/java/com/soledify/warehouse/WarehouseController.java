package com.soledify.warehouse;

import static com.soledify.warehouse.WarehouseModels.*;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@RestController
@RequestMapping("/api/warehouses")
@Tag(name = "Warehouses")
@SecurityScheme(name = "warehouseBearer", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
@SecurityRequirement(name = "warehouseBearer")
class WarehouseController {
    private final WarehouseService warehouses;
    private final WarehouseInventory inventory;
    private final String currency;

    WarehouseController(WarehouseService warehouses, WarehouseInventory inventory,
            @Value("${soledify.warehouse.currency}") String currency) {
        this.warehouses = warehouses;
        this.inventory = inventory;
        this.currency = currency;
    }

    @GetMapping("/overview")
    Overview overview(JwtAuthenticationToken auth) {
        return warehouses.overview(WarehouseScope.from(auth));
    }

    @GetMapping
    Page<Warehouse> list(JwtAuthenticationToken auth, @RequestParam(defaultValue = "") @Size(max = 120) String search,
            @RequestParam(required = false) Boolean active, @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return warehouses.list(WarehouseScope.from(auth), search, active, new PageRequest(page, size));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Warehouse> create(JwtAuthenticationToken auth, @Valid @RequestBody WarehouseInput input) {
        var warehouse = warehouses.create(WarehouseScope.from(auth), input);
        return ResponseEntity.created(URI.create("/api/warehouses/" + warehouse.id())).body(warehouse);
    }

    @GetMapping("/{id}")
    Warehouse warehouse(JwtAuthenticationToken auth, @PathVariable @Positive long id) {
        return warehouses.get(WarehouseScope.from(auth), id);
    }

    @PutMapping(value = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    Warehouse update(JwtAuthenticationToken auth, @PathVariable @Positive long id, @Valid @RequestBody WarehouseInput input) {
        return warehouses.update(WarehouseScope.from(auth), id, input);
    }

    @PostMapping("/{id}/deactivate")
    Warehouse deactivate(JwtAuthenticationToken auth, @PathVariable @Positive long id) {
        return warehouses.deactivate(WarehouseScope.from(auth), id);
    }

    @GetMapping("/{id}/locations")
    List<Location> locations(JwtAuthenticationToken auth, @PathVariable @Positive long id) {
        return warehouses.locations(WarehouseScope.from(auth), id);
    }

    @PostMapping(value = "/{id}/locations", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Location> createLocation(JwtAuthenticationToken auth, @PathVariable @Positive long id,
            @Valid @RequestBody LocationInput input) {
        var location = warehouses.createLocation(WarehouseScope.from(auth), id, input);
        return ResponseEntity.status(201).body(location);
    }

    @GetMapping("/{id}/inventory")
    Page<StockPosition> stock(JwtAuthenticationToken auth, @PathVariable @Positive long id,
            @RequestParam(defaultValue = "") @Size(max = 120) String search,
            @RequestParam(defaultValue = "") @Size(max = 120) String category,
            @RequestParam(required = false) @Positive Long locationId,
            @RequestParam(defaultValue = "false") boolean shortageOnly,
            @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        var scope = WarehouseScope.from(auth);
        warehouses.get(scope, id);
        return inventory.positions(id, new InventoryFilter(search, category, locationId, shortageOnly),
                new PageRequest(page, size), scope.canViewCost());
    }

    @GetMapping("/{id}/inventory/categories")
    List<String> categories(JwtAuthenticationToken auth, @PathVariable @Positive long id) {
        warehouses.get(WarehouseScope.from(auth), id);
        return inventory.categories(id);
    }

    @GetMapping(value = "/{id}/inventory/export", produces = "text/csv")
    ResponseEntity<StreamingResponseBody> export(JwtAuthenticationToken auth, @PathVariable @Positive long id,
            @RequestParam(defaultValue = "") @Size(max = 120) String search,
            @RequestParam(defaultValue = "") @Size(max = 120) String category,
            @RequestParam(required = false) @Positive Long locationId, @RequestParam(defaultValue = "false") boolean shortageOnly) {
        var scope = WarehouseScope.from(auth);
        var warehouse = warehouses.get(scope, id);
        var filter = new InventoryFilter(search, category, locationId, shortageOnly);
        boolean includeCost = scope.canViewCost();
        StreamingResponseBody csv = output -> {
            try (var rows = inventory.export(id, filter, includeCost)) {
                InventoryCsv.write(output, rows, currency, includeCost);
            }
        };
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + warehouse.code() + "-inventory.csv\"")
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8")).body(csv);
    }

    @GetMapping("/{id}/movements")
    Page<Movement> movements(JwtAuthenticationToken auth, @PathVariable @Positive long id,
            @RequestParam(defaultValue = "") @Size(max = 120) String search, @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        warehouses.get(WarehouseScope.from(auth), id);
        return inventory.movements(id, search, new PageRequest(page, size));
    }

    @GetMapping("/{id}/activity")
    Page<Activity> activity(JwtAuthenticationToken auth, @PathVariable @Positive long id,
            @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return warehouses.activity(WarehouseScope.from(auth), id, new PageRequest(page, size));
    }
}

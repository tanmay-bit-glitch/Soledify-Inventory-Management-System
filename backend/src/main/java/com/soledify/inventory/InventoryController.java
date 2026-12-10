package com.soledify.inventory;

import static com.soledify.inventory.InventoryModels.*;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Read-only inventory balance and stock movement APIs enforced by {@code inventory.read},
 * row-level warehouse scope, and explicit {@code inventory.cost.read} gating.
 * Adjustment/receipt/issue mutation routes remain withheld pending DEC-01 and DEC-03 (M2).
 */
@RestController
@Validated
@RequestMapping("/api/inventory")
@Tag(name = "Core Inventory & Movements")
@SecurityRequirement(name = "warehouseBearer")
public class InventoryController {
    private final InventoryService service;

    InventoryController(InventoryService service) {
        this.service = service;
    }

    @GetMapping("/warehouses")
    List<PermittedWarehouse> permittedWarehouses(JwtAuthenticationToken auth) {
        requireRead(auth);
        return service.permittedWarehouses(InventoryService.Scope.from(auth));
    }

    @GetMapping("/summary")
    InventorySummaryView summary(
            JwtAuthenticationToken auth,
            @RequestParam(required = false) @Positive Long warehouseId) {
        requireRead(auth);
        return service.summary(InventoryService.Scope.from(auth), warehouseId);
    }

    @GetMapping("/positions")
    Page<InventoryPositionView> positions(
            JwtAuthenticationToken auth,
            @RequestParam(required = false) @Positive Long warehouseId,
            @RequestParam(required = false) @Positive Long locationId,
            @RequestParam(required = false) @Positive Long variantId,
            @RequestParam(required = false) @Positive Long categoryId,
            @RequestParam(defaultValue = "") @Size(max = 120) String search,
            @RequestParam(defaultValue = "false") boolean lowStockOnly,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        requireRead(auth);
        return service.listPositions(
                InventoryService.Scope.from(auth),
                warehouseId,
                locationId,
                variantId,
                categoryId,
                search,
                lowStockOnly,
                page,
                size);
    }

    @GetMapping("/positions/warehouses/{warehouseId}")
    Page<InventoryPositionView> warehousePositions(
            JwtAuthenticationToken auth,
            @PathVariable @Positive long warehouseId,
            @RequestParam(required = false) @Positive Long locationId,
            @RequestParam(defaultValue = "") @Size(max = 120) String search,
            @RequestParam(defaultValue = "false") boolean lowStockOnly,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        requireRead(auth);
        return service.listPositions(
                InventoryService.Scope.from(auth),
                warehouseId,
                locationId,
                null,
                null,
                search,
                lowStockOnly,
                page,
                size);
    }

    @GetMapping("/positions/locations/{locationId}")
    Page<InventoryPositionView> locationPositions(
            JwtAuthenticationToken auth,
            @PathVariable @Positive long locationId,
            @RequestParam(defaultValue = "") @Size(max = 120) String search,
            @RequestParam(defaultValue = "false") boolean lowStockOnly,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        requireRead(auth);
        return service.listPositions(
                InventoryService.Scope.from(auth),
                null,
                locationId,
                null,
                null,
                search,
                lowStockOnly,
                page,
                size);
    }

    @GetMapping("/positions/low-stock")
    Page<InventoryPositionView> lowStock(
            JwtAuthenticationToken auth,
            @RequestParam(required = false) @Positive Long warehouseId,
            @RequestParam(defaultValue = "") @Size(max = 120) String search,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        requireRead(auth);
        return service.listPositions(
                InventoryService.Scope.from(auth),
                warehouseId,
                null,
                null,
                null,
                search,
                true,
                page,
                size);
    }

    @GetMapping("/positions/variants/{variantId}")
    VariantAvailabilitySummary variantAvailability(
            JwtAuthenticationToken auth,
            @PathVariable @Positive long variantId) {
        requireRead(auth);
        return service.variantAvailability(InventoryService.Scope.from(auth), variantId);
    }

    @GetMapping("/movements")
    Page<StockMovementView> movements(
            JwtAuthenticationToken auth,
            @RequestParam(required = false) @Positive Long warehouseId,
            @RequestParam(required = false) @Positive Long locationId,
            @RequestParam(required = false) @Positive Long variantId,
            @RequestParam(defaultValue = "") @Size(max = 20) String movementType,
            @RequestParam(defaultValue = "") @Size(max = 120) String search,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        requireRead(auth);
        return service.listMovements(
                InventoryService.Scope.from(auth),
                warehouseId,
                locationId,
                variantId,
                movementType,
                search,
                fromDate,
                toDate,
                page,
                size);
    }

    private static void requireRead(JwtAuthenticationToken auth) {
        boolean ok = auth.getAuthorities().stream().anyMatch(a -> "inventory.read".equals(a.getAuthority()));
        if (!ok) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have permission to view inventory.");
        }
    }
}

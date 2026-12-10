package com.soledify.grn;

import static com.soledify.grn.GrnModels.*;

import com.soledify.shared.Authz;
import com.soledify.warehouse.WarehouseScope;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/grns")
@Tag(name = "Goods Receipt Notes")
@SecurityRequirement(name = "warehouseBearer")
class GrnController {

    private final GrnService service;

    GrnController(GrnService service) {
        this.service = service;
    }

    @GetMapping
    List<Grn> list(
            @RequestParam(defaultValue = "") String search,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long purchaseOrderId,
            @RequestParam(required = false) Long warehouseId,
            JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "GRN read permission is required.", "grn.read", "grn.manage", "purchase_order.read", "purchase_order.manage");
        return service.list(search, status, purchaseOrderId, warehouseId, WarehouseScope.from(auth));
    }

    @GetMapping("/pending-orders")
    List<PendingPo> pendingOrders(JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "GRN permission is required.", "grn.read", "grn.manage", "purchase_order.read", "purchase_order.manage");
        return service.pendingPurchaseOrders(WarehouseScope.from(auth));
    }

    @GetMapping("/warehouses")
    List<WarehouseWithBins> warehouses(JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "GRN permission is required.", "grn.read", "grn.manage", "purchase_order.read", "purchase_order.manage");
        return service.warehousesWithBins(WarehouseScope.from(auth));
    }

    @GetMapping("/{id}")
    Grn get(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "GRN read permission is required.", "grn.read", "grn.manage", "purchase_order.read", "purchase_order.manage");
        return service.get(id, WarehouseScope.from(auth));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Grn create(@Valid @RequestBody GrnInput input, JwtAuthenticationToken auth) {
        Authz.require(auth, "grn.manage");
        return service.create(input, WarehouseScope.from(auth));
    }

    @PostMapping("/{id}/post")
    Grn post(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.require(auth, "grn.manage");
        return service.post(id, WarehouseScope.from(auth));
    }

    @PostMapping("/{id}/cancel")
    Grn cancel(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.require(auth, "grn.manage");
        return service.cancel(id, WarehouseScope.from(auth));
    }

    @GetMapping("/{id}/export/pdf")
    ResponseEntity<byte[]> exportPdf(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "GRN read permission is required.", "grn.read", "grn.manage", "purchase_order.read", "purchase_order.manage");
        return service.exportPdf(id, WarehouseScope.from(auth));
    }

    @GetMapping("/{id}/export/excel")
    ResponseEntity<byte[]> exportExcel(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "GRN read permission is required.", "grn.read", "grn.manage", "purchase_order.read", "purchase_order.manage");
        return service.exportExcel(id, WarehouseScope.from(auth));
    }

    @GetMapping("/export/excel")
    ResponseEntity<byte[]> exportRegisterExcel(
            @RequestParam(defaultValue = "") String search,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long purchaseOrderId,
            @RequestParam(required = false) Long warehouseId,
            JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "GRN read permission is required.", "grn.read", "grn.manage", "purchase_order.read", "purchase_order.manage");
        return service.exportRegisterExcel(search, status, purchaseOrderId, warehouseId, WarehouseScope.from(auth));
    }
}

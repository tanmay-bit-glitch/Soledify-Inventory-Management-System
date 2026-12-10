package com.soledify.purchase;

import static com.soledify.purchase.PurchaseOrderModels.*;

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
@RequestMapping("/api/purchase-orders")
@Tag(name = "Purchase Orders")
@SecurityRequirement(name = "warehouseBearer")
class PurchaseOrderController {

    private final PurchaseOrderService service;

    PurchaseOrderController(PurchaseOrderService service) {
        this.service = service;
    }

    @GetMapping("/variants")
    List<CatalogVariant> variants(
            @RequestParam(defaultValue = "") String search,
            JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Purchase order permission is required.", "purchase_order.read", "purchase_order.manage");
        return service.variants(search);
    }

    @GetMapping("/warehouses")
    List<WarehouseOption> warehouses(JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Purchase order permission is required.", "purchase_order.read", "purchase_order.manage", "purchase_order.approve");
        return service.warehouses(WarehouseScope.from(auth));
    }

    @GetMapping
    List<PurchaseOrder> list(
            @RequestParam(defaultValue = "") String search,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long supplierId,
            JwtAuthenticationToken auth) {
        Authz.requireAny(
                auth,
                "Purchase order permission is required.",
                "purchase_order.read",
                "purchase_order.manage",
                "purchase_order.approve"
        );
        return service.list(search, status, supplierId, WarehouseScope.from(auth));
    }

    @GetMapping("/{id}")
    PurchaseOrder get(
            @PathVariable long id,
            JwtAuthenticationToken auth) {
        Authz.requireAny(
                auth,
                "Purchase order permission is required.",
                "purchase_order.read",
                "purchase_order.manage",
                "purchase_order.approve"
        );
        return service.get(id, WarehouseScope.from(auth));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    PurchaseOrder create(
            @Valid @RequestBody PurchaseOrderInput input,
            JwtAuthenticationToken auth) {
        Authz.require(auth, "purchase_order.manage");
        return service.create(input, WarehouseScope.from(auth));
    }

    @PutMapping("/{id}")
    PurchaseOrder update(
            @PathVariable long id,
            @Valid @RequestBody PurchaseOrderInput input,
            JwtAuthenticationToken auth) {
        Authz.require(auth, "purchase_order.manage");
        return service.update(id, input, WarehouseScope.from(auth));
    }

    @PostMapping("/{id}/submit")
    PurchaseOrder submit(
            @PathVariable long id,
            JwtAuthenticationToken auth) {
        Authz.require(auth, "purchase_order.manage");
        return service.submit(id, WarehouseScope.from(auth));
    }

    @PostMapping("/{id}/approve")
    PurchaseOrder approve(
            @PathVariable long id,
            JwtAuthenticationToken auth) {
        Authz.require(auth, "purchase_order.approve");
        return service.approve(id, WarehouseScope.from(auth));
    }

    @PostMapping("/{id}/cancel")
    PurchaseOrder cancel(
            @PathVariable long id,
            JwtAuthenticationToken auth) {
        Authz.require(auth, "purchase_order.manage");
        return service.cancel(id, WarehouseScope.from(auth));
    }

    @GetMapping("/{id}/export/pdf")
    ResponseEntity<byte[]> exportPdf(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Purchase order permission is required.", "purchase_order.read", "purchase_order.manage", "purchase_order.approve");
        return service.exportPdf(id, WarehouseScope.from(auth));
    }

    @GetMapping("/{id}/export/excel")
    ResponseEntity<byte[]> exportExcel(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Purchase order permission is required.", "purchase_order.read", "purchase_order.manage", "purchase_order.approve");
        return service.exportExcel(id, WarehouseScope.from(auth));
    }

    @GetMapping("/export/pdf")
    ResponseEntity<byte[]> exportRegisterPdf(
            @RequestParam(defaultValue = "") String search,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long supplierId,
            JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Purchase order permission is required.", "purchase_order.read", "purchase_order.manage", "purchase_order.approve");
        return service.exportRegisterPdf(search, status, supplierId, WarehouseScope.from(auth));
    }

    @GetMapping("/export/excel")
    ResponseEntity<byte[]> exportRegisterExcel(
            @RequestParam(defaultValue = "") String search,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long supplierId,
            JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Purchase order permission is required.", "purchase_order.read", "purchase_order.manage", "purchase_order.approve");
        return service.exportRegisterExcel(search, status, supplierId, WarehouseScope.from(auth));
    }
}

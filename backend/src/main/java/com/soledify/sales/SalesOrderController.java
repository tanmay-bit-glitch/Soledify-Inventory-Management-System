package com.soledify.sales;

import static com.soledify.sales.SalesModels.*;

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
@RequestMapping("/api/sales-orders")
@Tag(name = "Sales Orders")
@SecurityRequirement(name = "warehouseBearer")
class SalesOrderController {

    private final SalesOrderService service;
    private final QuotationService quotations;

    SalesOrderController(SalesOrderService service, QuotationService quotations) {
        this.service = service;
        this.quotations = quotations;
    }

    @GetMapping("/variants")
    List<CatalogVariant> variants(
            @RequestParam(defaultValue = "") String search,
            @RequestParam(required = false) Long warehouseId,
            JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Sales order permission is required.", "sales_order.read", "sales_order.manage");
        return quotations.variants(search, warehouseId, WarehouseScope.from(auth));
    }

    @GetMapping("/warehouses")
    List<WarehouseOption> warehouses(JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Sales order permission is required.", "sales_order.read", "sales_order.manage");
        return quotations.warehouses(WarehouseScope.from(auth));
    }

    @GetMapping("/customers")
    List<CustomerOption> customers(JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Sales order permission is required.", "sales_order.read", "sales_order.manage");
        return quotations.customers();
    }

    @GetMapping("/employees")
    List<SalesOrderService.EmployeeOption> employees(JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Sales order permission is required.", "sales_order.read", "sales_order.manage");
        return service.employees();
    }

    @GetMapping
    List<SalesOrder> list(
            @RequestParam(defaultValue = "") String search,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long customerId,
            @RequestParam(required = false) Long warehouseId,
            JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Sales order permission is required.", "sales_order.read", "sales_order.manage");
        return service.list(search, status, customerId, warehouseId, WarehouseScope.from(auth));
    }

    @GetMapping("/{id}")
    SalesOrder get(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Sales order permission is required.", "sales_order.read", "sales_order.manage");
        return service.get(id, WarehouseScope.from(auth));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    SalesOrder create(@Valid @RequestBody SalesOrderInput input, JwtAuthenticationToken auth) {
        Authz.require(auth, "sales_order.manage");
        return service.create(input, WarehouseScope.from(auth));
    }

    @PutMapping("/{id}")
    SalesOrder update(@PathVariable long id, @Valid @RequestBody SalesOrderInput input, JwtAuthenticationToken auth) {
        Authz.require(auth, "sales_order.manage");
        return service.update(id, input, WarehouseScope.from(auth));
    }

    @PostMapping("/{id}/confirm")
    SalesOrder confirm(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.require(auth, "sales_order.manage");
        return service.confirm(id, WarehouseScope.from(auth));
    }

    @PostMapping("/{id}/ship")
    SalesOrder ship(@PathVariable long id, @Valid @RequestBody ShipInput input, JwtAuthenticationToken auth) {
        Authz.require(auth, "sales_order.manage");
        return service.ship(id, input, WarehouseScope.from(auth));
    }

    @PostMapping("/{id}/deliver")
    SalesOrder deliver(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.require(auth, "sales_order.manage");
        return service.deliver(id, WarehouseScope.from(auth));
    }

    @PostMapping("/{id}/cancel")
    SalesOrder cancel(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.require(auth, "sales_order.manage");
        return service.cancel(id, WarehouseScope.from(auth));
    }

    @GetMapping("/{id}/export/pdf")
    ResponseEntity<byte[]> exportPdf(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Sales order permission is required.", "sales_order.read", "sales_order.manage");
        return service.exportPdf(id, WarehouseScope.from(auth));
    }

    @GetMapping("/{id}/export/excel")
    ResponseEntity<byte[]> exportExcel(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Sales order permission is required.", "sales_order.read", "sales_order.manage");
        return service.exportExcel(id, WarehouseScope.from(auth));
    }

    @GetMapping("/export/pdf")
    ResponseEntity<byte[]> exportRegisterPdf(
            @RequestParam(defaultValue = "") String search,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long customerId,
            @RequestParam(required = false) Long warehouseId,
            JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Sales order permission is required.", "sales_order.read", "sales_order.manage");
        return service.exportRegisterPdf(search, status, customerId, warehouseId, WarehouseScope.from(auth));
    }

    @GetMapping("/export/excel")
    ResponseEntity<byte[]> exportRegisterExcel(
            @RequestParam(defaultValue = "") String search,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long customerId,
            @RequestParam(required = false) Long warehouseId,
            JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Sales order permission is required.", "sales_order.read", "sales_order.manage");
        return service.exportRegisterExcel(search, status, customerId, warehouseId, WarehouseScope.from(auth));
    }
}

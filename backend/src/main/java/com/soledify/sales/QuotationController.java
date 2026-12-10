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
@RequestMapping("/api/quotations")
@Tag(name = "Quotations")
@SecurityRequirement(name = "warehouseBearer")
class QuotationController {

    private final QuotationService service;

    QuotationController(QuotationService service) {
        this.service = service;
    }

    @GetMapping("/variants")
    List<CatalogVariant> variants(
            @RequestParam(defaultValue = "") String search,
            @RequestParam(required = false) Long warehouseId,
            JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Quotation permission is required.", "quotation.read", "quotation.manage");
        return service.variants(search, warehouseId, WarehouseScope.from(auth));
    }

    @GetMapping("/warehouses")
    List<WarehouseOption> warehouses(JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Quotation permission is required.", "quotation.read", "quotation.manage");
        return service.warehouses(WarehouseScope.from(auth));
    }

    @GetMapping("/customers")
    List<CustomerOption> customers(JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Quotation permission is required.", "quotation.read", "quotation.manage");
        return service.customers();
    }

    @GetMapping
    List<Quotation> list(
            @RequestParam(defaultValue = "") String search,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long customerId,
            JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Quotation permission is required.", "quotation.read", "quotation.manage");
        return service.list(search, status, customerId, WarehouseScope.from(auth));
    }

    @GetMapping("/{id}")
    Quotation get(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Quotation permission is required.", "quotation.read", "quotation.manage");
        return service.get(id, WarehouseScope.from(auth));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Quotation create(@Valid @RequestBody QuotationInput input, JwtAuthenticationToken auth) {
        Authz.require(auth, "quotation.manage");
        return service.create(input, WarehouseScope.from(auth));
    }

    @PutMapping("/{id}")
    Quotation update(@PathVariable long id, @Valid @RequestBody QuotationInput input, JwtAuthenticationToken auth) {
        Authz.require(auth, "quotation.manage");
        return service.update(id, input, WarehouseScope.from(auth));
    }

    @PostMapping("/{id}/send")
    Quotation send(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.require(auth, "quotation.manage");
        return service.send(id, WarehouseScope.from(auth));
    }

    @PostMapping("/{id}/accept")
    Quotation accept(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.require(auth, "quotation.manage");
        return service.accept(id, WarehouseScope.from(auth));
    }

    @PostMapping("/{id}/reject")
    Quotation reject(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.require(auth, "quotation.manage");
        return service.reject(id, WarehouseScope.from(auth));
    }

    @PostMapping("/{id}/convert")
    @ResponseStatus(HttpStatus.CREATED)
    SalesOrder convert(
            @PathVariable long id,
            @RequestBody(required = false) ConvertInput input,
            JwtAuthenticationToken auth) {
        Authz.require(auth, "quotation.manage");
        return service.convertToSalesOrder(id, input, WarehouseScope.from(auth));
    }

    @GetMapping("/{id}/export/pdf")
    ResponseEntity<byte[]> exportPdf(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Quotation permission is required.", "quotation.read", "quotation.manage");
        return service.exportPdf(id, WarehouseScope.from(auth));
    }

    @GetMapping("/{id}/export/excel")
    ResponseEntity<byte[]> exportExcel(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Quotation permission is required.", "quotation.read", "quotation.manage");
        return service.exportExcel(id, WarehouseScope.from(auth));
    }

    @GetMapping("/export/excel")
    ResponseEntity<byte[]> exportRegisterExcel(
            @RequestParam(defaultValue = "") String search,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long customerId,
            JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Quotation permission is required.", "quotation.read", "quotation.manage");
        return service.exportRegisterExcel(search, status, customerId, WarehouseScope.from(auth));
    }
}

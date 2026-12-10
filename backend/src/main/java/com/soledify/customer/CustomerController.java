package com.soledify.customer;

import static com.soledify.customer.CustomerModels.*;

import com.soledify.shared.Authz;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/customers")
@Tag(name = "Customers")
@SecurityRequirement(name = "warehouseBearer")
class CustomerController {

    private final CustomerService service;

    CustomerController(CustomerService service) {
        this.service = service;
    }

    @GetMapping
    List<Customer> list(
            @RequestParam(defaultValue = "") String search,
            @RequestParam(required = false) String status,
            JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Customer read permission is required.",
                "customer.read", "customer.manage", "quotation.manage", "sales_order.manage", "project.manage");
        return service.list(search, status);
    }

    @GetMapping("/{id}")
    Customer get(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Customer read permission is required.",
                "customer.read", "customer.manage", "quotation.manage", "sales_order.manage", "project.manage");
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Customer create(@Valid @RequestBody CustomerInput input, JwtAuthenticationToken auth) {
        Authz.require(auth, "customer.manage");
        return service.create(input, auth.getName());
    }

    @PutMapping("/{id}")
    Customer update(
            @PathVariable long id,
            @Valid @RequestBody CustomerInput input,
            JwtAuthenticationToken auth) {
        Authz.require(auth, "customer.manage");
        return service.update(id, input, auth.getName());
    }

    @PostMapping("/{id}/deactivate")
    Customer deactivate(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.require(auth, "customer.manage");
        return service.deactivate(id, auth.getName());
    }

    @PostMapping("/{id}/reactivate")
    Customer reactivate(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.require(auth, "customer.manage");
        return service.reactivate(id, auth.getName());
    }

    @GetMapping("/export/pdf")
    ResponseEntity<byte[]> exportPdf(
            @RequestParam(defaultValue = "") String search,
            @RequestParam(required = false) String status,
            JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Customer read permission is required.",
                "customer.read", "customer.manage", "quotation.manage", "sales_order.manage");
        return service.exportPdf(search, status);
    }

    @GetMapping("/export/excel")
    ResponseEntity<byte[]> exportExcel(
            @RequestParam(defaultValue = "") String search,
            @RequestParam(required = false) String status,
            JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Customer read permission is required.",
                "customer.read", "customer.manage", "quotation.manage", "sales_order.manage");
        return service.exportExcel(search, status);
    }
}

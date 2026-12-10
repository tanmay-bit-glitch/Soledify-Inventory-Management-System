
package com.soledify.supplier;

import static com.soledify.supplier.SupplierModels.*;

import com.soledify.shared.Authz;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

import com.soledify.supplier.SupplierModels.Supplier;
import com.soledify.supplier.SupplierModels.SupplierInput;

@RestController
@RequestMapping("/api/suppliers")
@Tag(name = "Suppliers")
@SecurityRequirement(name = "warehouseBearer")
class SupplierController {

    private final SupplierService service;

    SupplierController(SupplierService service) {
        this.service = service;
    }

    @GetMapping
    List<Supplier> list(JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Supplier read permission is required.",
                "supplier.read", "supplier.manage", "purchase_order.manage");
        return service.list();
    }

    @GetMapping("/{id}")
    Supplier get(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.requireAny(auth, "Supplier read permission is required.",
                "supplier.read", "supplier.manage", "purchase_order.manage");
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Supplier create(@Valid @RequestBody SupplierInput input, JwtAuthenticationToken auth) {
        Authz.require(auth, "supplier.manage");
        return service.create(input, auth.getName());
    }

    @PutMapping("/{id}")
    Supplier update(
            @PathVariable long id,
            @Valid @RequestBody SupplierInput input,
            JwtAuthenticationToken auth) {
        Authz.require(auth, "supplier.manage");
        return service.update(id, input, auth.getName());
    }

    @PostMapping("/{id}/deactivate")
    Supplier deactivate(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.require(auth, "supplier.manage");
        return service.deactivate(id, auth.getName());
    }
    @PostMapping("/{id}/reactivate")
    Supplier reactivate(@PathVariable long id, JwtAuthenticationToken auth) {
        Authz.require(auth, "supplier.manage");
        return service.reactivate(id, auth.getName());
    }
}

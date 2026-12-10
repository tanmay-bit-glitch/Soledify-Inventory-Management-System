
package com.soledify.supplier;

import static com.soledify.supplier.SupplierModels.*;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import com.soledify.supplier.SupplierModels.Supplier;
import com.soledify.supplier.SupplierModels.SupplierInput;

@RestController
@RequestMapping("/api/suppliers")
class SupplierController {

    private final SupplierService service;

    SupplierController(SupplierService service) {
        this.service = service;
    }

    @GetMapping
    List<Supplier> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    Supplier get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Supplier create(@Valid @RequestBody SupplierInput input) {
        return service.create(input);
    }

    @PutMapping("/{id}")
    Supplier update(
            @PathVariable long id,
            @Valid @RequestBody SupplierInput input) {
        return service.update(id, input);
    }

    @PostMapping("/{id}/deactivate")
    Supplier deactivate(@PathVariable long id) {
        return service.deactivate(id);
    }
    @PostMapping("/{id}/reactivate")
    Supplier reactivate(@PathVariable long id) {
        return service.reactivate(id);
    }
}

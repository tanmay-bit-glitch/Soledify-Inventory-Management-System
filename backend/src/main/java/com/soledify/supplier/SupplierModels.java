
package com.soledify.supplier;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;

final class SupplierModels {
    private SupplierModels() {}

    record SupplierInput(
            @NotBlank @Size(max = 160) String companyName,
            @NotBlank @Size(max = 120) String contactPerson,
            @NotBlank @Email @Size(max = 160) String email,
            @NotBlank @Pattern(regexp = "[0-9+() .-]{7,32}") String phone,
            @NotBlank @Size(max = 240) String address
    ) {}

    record Supplier(
            long id,
            String companyName,
            String contactPerson,
            String email,
            String phone,
            String address,
            String status,
            Instant createdAt,
            Instant updatedAt
    ) {}
}

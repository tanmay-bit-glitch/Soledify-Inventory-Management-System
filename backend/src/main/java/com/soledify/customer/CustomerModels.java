package com.soledify.customer;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;

final class CustomerModels {
    private CustomerModels() {}

    record CustomerInput(
            @Size(max = 32) String code,
            @NotBlank @Size(max = 160) String companyName,
            @NotBlank @Size(max = 120) String contactPerson,
            @NotBlank @Email @Size(max = 160) String email,
            @NotBlank @Pattern(regexp = "[0-9+() .-]{7,32}") String phone,
            @NotBlank @Size(max = 240) String address,
            @Size(max = 80) String city,
            @Size(max = 80) String region,
            @Size(max = 20) String postalCode,
            @Size(max = 80) String country,
            @Size(max = 40) String taxId,
            @DecimalMin("0.00") BigDecimal creditLimit
    ) {}

    record Customer(
            long id,
            String code,
            String companyName,
            String contactPerson,
            String email,
            String phone,
            String address,
            String city,
            String region,
            String postalCode,
            String country,
            String taxId,
            BigDecimal creditLimit,
            String status,
            long quotationCount,
            long salesOrderCount,
            BigDecimal totalSalesValue,
            Instant createdAt,
            Instant updatedAt
    ) {}
}

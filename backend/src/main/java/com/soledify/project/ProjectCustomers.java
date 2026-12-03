package com.soledify.project;

import java.util.List;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

interface ProjectCustomers {
    record Customer(String id, String name) {}
    List<Customer> choices();
}

// Replace with Member 2's customer directory when the shared API is available.
@Component
class DevelopmentProjectCustomers implements ProjectCustomers {
    private final List<Customer> customers;

    DevelopmentProjectCustomers(Environment environment) {
        customers = environment.acceptsProfiles(Profiles.of("dev"))
                ? List.of(new Customer("DEMO-C01", "Example Solar Cooperative"),
                          new Customer("DEMO-C02", "Example Industrial Park"))
                : List.of();
    }

    public List<Customer> choices() {
        return customers;
    }
}

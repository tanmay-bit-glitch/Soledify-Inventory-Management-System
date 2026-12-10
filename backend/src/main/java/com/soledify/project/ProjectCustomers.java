package com.soledify.project;

import java.util.List;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

interface ProjectCustomers {
    record Customer(String id, String name) {}
    List<Customer> choices();
}

@Component
class DevelopmentProjectCustomers implements ProjectCustomers {
    private static final List<Customer> DEV_FALLBACK = List.of(
            new Customer("DEMO-C01", "Example Solar Cooperative"),
            new Customer("DEMO-C02", "Example Industrial Park")
    );
    private final JdbcClient db;
    private final boolean dev;

    DevelopmentProjectCustomers(JdbcClient db, Environment environment) {
        this.db = db;
        this.dev = environment.acceptsProfiles(Profiles.of("dev"));
    }

    @Override
    public List<Customer> choices() {
        try {
            var rows = db.sql("SELECT code, company_name FROM customers WHERE status = 'ACTIVE' ORDER BY company_name, id")
                    .query((r, i) -> new Customer(r.getString("code"), r.getString("company_name")))
                    .list();
            if (!rows.isEmpty()) {
                return rows;
            }
        } catch (DataAccessException ignored) {
            // Fall back cleanly during pre-V20 schema tests or before customer tables exist.
        }
        return dev ? DEV_FALLBACK : List.of();
    }
}

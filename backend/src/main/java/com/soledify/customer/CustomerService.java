package com.soledify.customer;

import static com.soledify.customer.CustomerModels.*;

import com.soledify.audit.AuditEventPublisher;
import com.soledify.audit.SecurityAuditEvent;
import com.soledify.export.DocumentExportService;
import com.soledify.export.DocumentExportService.MetaField;
import com.soledify.export.DocumentExportService.ReportDocument;
import com.soledify.export.DocumentExportService.SummaryLine;
import com.soledify.export.DocumentExportService.TableSpec;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class CustomerService {

    private final JdbcClient db;
    private final DocumentExportService exports;
    private final AuditEventPublisher audit;

    CustomerService(JdbcClient db, DocumentExportService exports, AuditEventPublisher audit) {
        this.db = db;
        this.exports = exports;
        this.audit = audit;
    }

    private static final String SELECT_CUSTOMERS = """
            SELECT c.*,
                   (SELECT COUNT(*) FROM quotations q WHERE q.customer_id = c.id) AS quotation_count,
                   (SELECT COUNT(*) FROM sales_orders so WHERE so.customer_id = c.id) AS sales_order_count,
                   (SELECT COALESCE(SUM(so.total_amount), 0)
                    FROM sales_orders so
                    WHERE so.customer_id = c.id AND so.status <> 'CANCELLED') AS total_sales_value
            FROM customers c
            """;

    private static final RowMapper<Customer> MAPPER = (row, idx) -> new Customer(
            row.getLong("id"),
            row.getString("code"),
            row.getString("company_name"),
            row.getString("contact_person"),
            row.getString("email"),
            row.getString("phone"),
            row.getString("address"),
            row.getString("city"),
            row.getString("region"),
            row.getString("postal_code"),
            row.getString("country"),
            row.getString("tax_id"),
            row.getBigDecimal("credit_limit"),
            row.getString("status"),
            row.getLong("quotation_count"),
            row.getLong("sales_order_count"),
            row.getBigDecimal("total_sales_value"),
            row.getTimestamp("created_at").toInstant(),
            row.getTimestamp("updated_at").toInstant()
    );

    @Transactional(readOnly = true)
    List<Customer> list(String search, String status) {
        var params = new HashMap<String, Object>();
        params.put("search", search == null ? "" : search.strip());
        params.put("status", (status == null || status.isBlank()) ? null : status.strip().toUpperCase());
        return db.sql(SELECT_CUSTOMERS + """
                WHERE (:status IS NULL OR c.status = :status)
                  AND LOCATE(:search, CONCAT_WS(' ', c.code, c.company_name, c.contact_person, c.email, c.phone, c.city)) > 0
                ORDER BY c.company_name, c.id
                """)
                .params(params)
                .query(MAPPER)
                .list();
    }

    @Transactional(readOnly = true)
    Customer get(long id) {
        return find(id);
    }

    @Transactional
    Customer create(CustomerInput input, String actor) {
        var key = new GeneratedKeyHolder();
        String code = (input.code() == null || input.code().isBlank())
                ? "CUST-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase()
                : input.code().strip().toUpperCase();
        BigDecimal credit = input.creditLimit() == null ? BigDecimal.ZERO : input.creditLimit().setScale(2, RoundingMode.HALF_UP);

        try {
            db.sql("""
                    INSERT INTO customers
                        (code, company_name, contact_person, email, phone, address, city, region, postal_code, country, tax_id, credit_limit)
                    VALUES
                        (:code, :companyName, :contactPerson, :email, :phone, :address, :city, :region, :postalCode, :country, :taxId, :creditLimit)
                    """)
                    .param("code", code)
                    .param("companyName", input.companyName().strip())
                    .param("contactPerson", input.contactPerson().strip())
                    .param("email", input.email().strip())
                    .param("phone", input.phone().strip())
                    .param("address", input.address().strip())
                    .param("city", cleanDefault(input.city(), ""))
                    .param("region", cleanDefault(input.region(), ""))
                    .param("postalCode", cleanDefault(input.postalCode(), ""))
                    .param("country", cleanDefault(input.country(), "India"))
                    .param("taxId", cleanNull(input.taxId()))
                    .param("creditLimit", credit)
                    .update(key, "id");
        } catch (DuplicateKeyException error) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "A customer with this code or email already exists."
            );
        }
        long id = key.getKey().longValue();
        Customer created = find(id);
        audit.publish(SecurityAuditEvent.of(
                actor, "SALES", "CUSTOMER_CREATED", "CUSTOMER", Long.toString(id), "SUCCESS",
                "Created customer " + created.code() + ".", Map.of("code", created.code())));
        return created;
    }

    @Transactional
    Customer update(long id, CustomerInput input, String actor) {
        Customer existing = find(id);
        String code = (input.code() == null || input.code().isBlank())
                ? existing.code()
                : input.code().strip().toUpperCase();
        BigDecimal credit = input.creditLimit() == null ? existing.creditLimit() : input.creditLimit().setScale(2, RoundingMode.HALF_UP);

        try {
            db.sql("""
                    UPDATE customers
                    SET code = :code,
                        company_name = :companyName,
                        contact_person = :contactPerson,
                        email = :email,
                        phone = :phone,
                        address = :address,
                        city = :city,
                        region = :region,
                        postal_code = :postalCode,
                        country = :country,
                        tax_id = :taxId,
                        credit_limit = :creditLimit
                    WHERE id = :id
                    """)
                    .param("code", code)
                    .param("companyName", input.companyName().strip())
                    .param("contactPerson", input.contactPerson().strip())
                    .param("email", input.email().strip())
                    .param("phone", input.phone().strip())
                    .param("address", input.address().strip())
                    .param("city", cleanDefault(input.city(), ""))
                    .param("region", cleanDefault(input.region(), ""))
                    .param("postalCode", cleanDefault(input.postalCode(), ""))
                    .param("country", cleanDefault(input.country(), "India"))
                    .param("taxId", cleanNull(input.taxId()))
                    .param("creditLimit", credit)
                    .param("id", id)
                    .update();
        } catch (DuplicateKeyException error) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "A customer with this code or email already exists."
            );
        }
        Customer updated = find(id);
        audit.publish(SecurityAuditEvent.of(
                actor, "SALES", "CUSTOMER_UPDATED", "CUSTOMER", Long.toString(id), "SUCCESS",
                "Updated customer " + updated.code() + ".", Map.of("code", updated.code())));
        return updated;
    }

    @Transactional
    Customer deactivate(long id, String actor) {
        Customer existing = find(id);
        db.sql("UPDATE customers SET status = 'INACTIVE' WHERE id = :id").param("id", id).update();
        audit.publish(SecurityAuditEvent.of(
                actor, "SALES", "CUSTOMER_DEACTIVATED", "CUSTOMER", Long.toString(id), "SUCCESS",
                "Deactivated customer " + existing.code() + ".", Map.of("code", existing.code())));
        return find(id);
    }

    @Transactional
    Customer reactivate(long id, String actor) {
        Customer existing = find(id);
        db.sql("UPDATE customers SET status = 'ACTIVE' WHERE id = :id").param("id", id).update();
        audit.publish(SecurityAuditEvent.of(
                actor, "SALES", "CUSTOMER_REACTIVATED", "CUSTOMER", Long.toString(id), "SUCCESS",
                "Reactivated customer " + existing.code() + ".", Map.of("code", existing.code())));
        return find(id);
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportPdf(String search, String status) {
        return exports.pdfResponse("customers-directory.pdf", buildDoc(list(search, status)), true);
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportExcel(String search, String status) {
        return exports.excelResponse("customers-directory.xlsx", "Customers", buildDoc(list(search, status)));
    }

    private ReportDocument buildDoc(List<Customer> customers) {
        var rows = new ArrayList<List<Object>>();
        BigDecimal totalSales = BigDecimal.ZERO;
        for (Customer c : customers) {
            totalSales = totalSales.add(c.totalSalesValue());
            rows.add(List.of(
                    c.code(),
                    c.companyName(),
                    c.contactPerson(),
                    c.email(),
                    c.city().isBlank() ? "—" : c.city(),
                    c.status(),
                    c.salesOrderCount(),
                    c.totalSalesValue()
            ));
        }
        return new ReportDocument(
                "Customer Directory",
                "Commercial customer accounts & order volume",
                List.of(new MetaField("Total Customers", String.valueOf(customers.size()))),
                new TableSpec(
                        List.of("Code", "Company", "Contact", "Email", "City", "Status", "Orders", "Sales Value (INR)"),
                        rows
                ),
                List.of(new SummaryLine("Cumulative Sales (INR)", totalSales.setScale(2, RoundingMode.HALF_UP).toPlainString())),
                null
        );
    }

    private Customer find(long id) {
        return db.sql(SELECT_CUSTOMERS + " WHERE c.id = :id")
                .param("id", id)
                .query(MAPPER)
                .optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Customer not found."));
    }

    private static String cleanNull(String v) {
        return (v == null || v.isBlank()) ? null : v.strip();
    }

    private static String cleanDefault(String v, String fallback) {
        return (v == null || v.isBlank()) ? fallback : v.strip();
    }
}

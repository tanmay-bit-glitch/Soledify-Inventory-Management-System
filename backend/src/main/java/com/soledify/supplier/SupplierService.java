
package com.soledify.supplier;

import static com.soledify.supplier.SupplierModels.*;

import com.soledify.audit.AuditEventPublisher;
import com.soledify.audit.SecurityAuditEvent;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.soledify.supplier.SupplierModels.Supplier;
import com.soledify.supplier.SupplierModels.SupplierInput;

@Service
class SupplierService {

    private final JdbcClient db;
    private final AuditEventPublisher audit;

    SupplierService(JdbcClient db, AuditEventPublisher audit) {
        this.db = db;
        this.audit = audit;
    }

    private static final RowMapper<Supplier> SUPPLIER = (row, index) ->
            new Supplier(
                    row.getLong("id"),
                    row.getString("company_name"),
                    row.getString("contact_person"),
                    row.getString("email"),
                    row.getString("phone"),
                    row.getString("address"),
                    row.getString("status"),
                    row.getTimestamp("created_at").toInstant(),
                    row.getTimestamp("updated_at").toInstant()
            );

    @Transactional(readOnly = true)
    List<Supplier> list() {
        return db.sql("SELECT * FROM suppliers ORDER BY company_name")
                .query(SUPPLIER)
                .list();
    }

    @Transactional(readOnly = true)
    Supplier get(long id) {
        return find(id);
    }

    @Transactional
    Supplier create(SupplierInput input, String actor) {
        var key = new GeneratedKeyHolder();

        try {
            db.sql("""
                    INSERT INTO suppliers
                    (company_name, contact_person, email, phone, address)
                    VALUES
                    (:companyName, :contactPerson, :email, :phone, :address)
                    """)
                    .param("companyName", input.companyName().strip())
                    .param("contactPerson", input.contactPerson().strip())
                    .param("email", input.email().strip())
                    .param("phone", input.phone().strip())
                    .param("address", input.address().strip())
                    .update(key, "id");

        } catch (DuplicateKeyException error) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "A supplier with this email already exists."
            );
        }

        long id = key.getKey().longValue();
        Supplier created = find(id);
        audit.publish(SecurityAuditEvent.of(
                actor, "PROCUREMENT", "SUPPLIER_CREATED", "SUPPLIER", Long.toString(id), "SUCCESS",
                "Created supplier " + created.companyName() + ".", Map.of("companyName", created.companyName())));
        return created;
    }

    @Transactional
    Supplier update(long id, SupplierInput input, String actor) {
        find(id);

        try {
            db.sql("""
                    UPDATE suppliers
                    SET company_name = :companyName,
                        contact_person = :contactPerson,
                        email = :email,
                        phone = :phone,
                        address = :address
                    WHERE id = :id
                    """)
                    .param("companyName", input.companyName().strip())
                    .param("contactPerson", input.contactPerson().strip())
                    .param("email", input.email().strip())
                    .param("phone", input.phone().strip())
                    .param("address", input.address().strip())
                    .param("id", id)
                    .update();

        } catch (DuplicateKeyException error) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "A supplier with this email already exists."
            );
        }

        Supplier updated = find(id);
        audit.publish(SecurityAuditEvent.of(
                actor, "PROCUREMENT", "SUPPLIER_UPDATED", "SUPPLIER", Long.toString(id), "SUCCESS",
                "Updated supplier " + updated.companyName() + ".", Map.of("companyName", updated.companyName())));
        return updated;
    }

    @Transactional
    Supplier deactivate(long id, String actor) {
        Supplier supplier = find(id);

        if ("ACTIVE".equals(supplier.status())) {
            db.sql("""
                    UPDATE suppliers
                    SET status = 'INACTIVE'
                    WHERE id = :id
                    """)
                    .param("id", id)
                    .update();
            audit.publish(SecurityAuditEvent.of(
                    actor, "PROCUREMENT", "SUPPLIER_DEACTIVATED", "SUPPLIER", Long.toString(id), "SUCCESS",
                    "Deactivated supplier " + supplier.companyName() + ".", Map.of()));
        }

        return find(id);
    }

    @Transactional
    Supplier reactivate(long id, String actor) {
        Supplier existing = find(id);

        db.sql("""
                UPDATE suppliers
                SET status = 'ACTIVE'
                WHERE id = :id
                """)
                .param("id", id)
                .update();

        audit.publish(SecurityAuditEvent.of(
                actor, "PROCUREMENT", "SUPPLIER_REACTIVATED", "SUPPLIER", Long.toString(id), "SUCCESS",
                "Reactivated supplier " + existing.companyName() + ".", Map.of()));
        return find(id);
    }

    private Supplier find(long id) {
        return db.sql("SELECT * FROM suppliers WHERE id = :id")
                .param("id", id)
                .query(SUPPLIER)
                .optional()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Supplier not found."
                ));
    }
}

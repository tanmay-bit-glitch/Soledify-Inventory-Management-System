package com.soledify.portal;

import static com.soledify.portal.PortalModels.*;

import com.soledify.export.DocumentExportService;
import com.soledify.export.DocumentExportService.MetaField;
import com.soledify.export.DocumentExportService.ReportDocument;
import com.soledify.export.DocumentExportService.SummaryLine;
import com.soledify.export.DocumentExportService.TableSpec;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class PortalService {

    private final JdbcClient db;
    private final DocumentExportService exports;
    private final boolean devProfile;

    PortalService(JdbcClient db, DocumentExportService exports, Environment environment) {
        this.db = db;
        this.exports = exports;
        this.devProfile = environment.acceptsProfiles(Profiles.of("dev"));
    }

    // ---------------- SUPPLIER PORTAL ----------------

    @Transactional(readOnly = true)
    SupplierDashboard supplierDashboard(Long requestedSupplierId, Long claimSupplierId, boolean allowPreview) {
        long supplierId = resolveSupplierId(requestedSupplierId, claimSupplierId, allowPreview);
        List<PartnerOption> options = claimSupplierId != null
                ? db.sql("SELECT id, CONCAT('SUP-', id) AS code, company_name AS name FROM suppliers WHERE id = :id")
                        .param("id", claimSupplierId).query(PartnerOption.class).list()
                : db.sql("SELECT id, CONCAT('SUP-', id) AS code, company_name AS name FROM suppliers ORDER BY company_name, id")
                        .query(PartnerOption.class).list();

        SupplierProfile profile = db.sql("""
                SELECT id, company_name, contact_person, email, phone, address, status
                FROM suppliers WHERE id = :id
                """).param("id", supplierId).query(SupplierProfile.class).optional()
                .orElseThrow(() -> notFound("Supplier not found."));

        record PoRow(
                long id, String status, String warehouseName, BigDecimal totalAmount,
                Date expectedDeliveryDate, Timestamp supplierAcknowledgedAt,
                Date supplierPromisedDate, String supplierNotes, Timestamp createdAt
        ) {}

        var poRows = db.sql("""
                SELECT po.id, po.status, w.name AS warehouse_name, po.total_amount,
                       po.expected_delivery_date, po.supplier_acknowledged_at,
                       po.supplier_promised_date, po.supplier_notes, po.created_at
                FROM purchase_orders po
                LEFT JOIN warehouses w ON w.id = po.warehouse_id
                WHERE po.supplier_id = :supplierId AND po.status <> 'DRAFT'
                ORDER BY po.created_at DESC, po.id DESC
                """).param("supplierId", supplierId).query(PoRow.class).list();

        var pos = poRows.stream().map(r -> {
            var lines = db.sql("""
                    SELECT poi.id, pv.sku, p.name AS product_name, pv.inventory_unit AS unit,
                           poi.quantity, poi.received_quantity, poi.unit_price
                    FROM purchase_order_items poi
                    JOIN product_variants pv ON pv.id = poi.variant_id
                    JOIN products p ON p.id = pv.product_id
                    WHERE poi.purchase_order_id = :poId
                    ORDER BY poi.id
                    """).param("poId", r.id()).query((row, idx) -> {
                BigDecimal qty = row.getBigDecimal("quantity");
                BigDecimal price = row.getBigDecimal("unit_price");
                return new SupplierPoLine(
                        row.getLong("id"),
                        row.getString("sku"),
                        row.getString("product_name"),
                        row.getString("unit"),
                        qty,
                        row.getBigDecimal("received_quantity"),
                        price,
                        qty.multiply(price).setScale(2, RoundingMode.HALF_UP)
                );
            }).list();
            return new SupplierPo(
                    r.id(),
                    "PO-" + r.id(),
                    r.status(),
                    r.warehouseName(),
                    r.totalAmount(),
                    r.expectedDeliveryDate() == null ? null : r.expectedDeliveryDate().toLocalDate(),
                    r.supplierAcknowledgedAt() == null ? null : r.supplierAcknowledgedAt().toInstant(),
                    r.supplierPromisedDate() == null ? null : r.supplierPromisedDate().toLocalDate(),
                    r.supplierNotes(),
                    r.createdAt().toInstant(),
                    lines
            );
        }).toList();

        var grns = db.sql("""
                SELECT g.id, g.grn_number, CONCAT('PO-', g.purchase_order_id) AS po_number,
                       w.name AS warehouse_name, g.received_date, g.status, g.supplier_invoice_no,
                       COALESCE((
                           SELECT SUM((gi.received_quantity + gi.damaged_quantity) * gi.unit_price)
                           FROM goods_receipt_note_items gi WHERE gi.grn_id = g.id
                       ), 0) AS total_accepted_value
                FROM goods_receipt_notes g
                JOIN warehouses w ON w.id = g.warehouse_id
                WHERE g.supplier_id = :supplierId
                ORDER BY g.received_date DESC, g.id DESC
                """).param("supplierId", supplierId).query((row, idx) -> new SupplierGrn(
                row.getLong("id"),
                row.getString("grn_number"),
                row.getString("po_number"),
                row.getString("warehouse_name"),
                row.getDate("received_date").toLocalDate(),
                row.getString("status"),
                row.getString("supplier_invoice_no"),
                row.getBigDecimal("total_accepted_value").setScale(2, RoundingMode.HALF_UP)
        )).list();

        long openOrders = pos.stream().filter(p -> List.of("SUBMITTED", "APPROVED", "PARTIALLY_RECEIVED").contains(p.status())).count();
        long completedOrders = pos.stream().filter(p -> "RECEIVED".equals(p.status())).count();
        BigDecimal totalValue = pos.stream().filter(p -> !"CANCELLED".equals(p.status()))
                .map(SupplierPo::totalAmount).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);

        return new SupplierDashboard(
                claimSupplierId != null,
                options,
                profile,
                new SupplierStats(openOrders, completedOrders, grns.size(), totalValue),
                pos,
                grns,
                interactions("SUPPLIER", supplierId)
        );
    }

    @Transactional
    SupplierPo acknowledgePo(long poId, Long requestedSupplierId, Long claimSupplierId, boolean allowPreview, AcknowledgeInput input, String actor) {
        long supplierId = resolveSupplierId(requestedSupplierId, claimSupplierId, allowPreview);
        record PoScope(long id, long supplierId, String status) {}
        PoScope po = db.sql("SELECT id, supplier_id, status FROM purchase_orders WHERE id = :id FOR UPDATE")
                .param("id", poId).query(PoScope.class).optional()
                .orElseThrow(() -> notFound("Purchase order not found."));
        if (po.supplierId() != supplierId) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This purchase order does not belong to the selected supplier.");
        }
        if (!List.of("SUBMITTED", "APPROVED", "PARTIALLY_RECEIVED").contains(po.status())) {
            throw conflict("Only SUBMITTED, APPROVED, or PARTIALLY_RECEIVED orders can be acknowledged.");
        }

        String note = (input.note() == null || input.note().isBlank()) ? null : input.note().strip();
        db.sql("""
                UPDATE purchase_orders
                SET supplier_acknowledged_at = CURRENT_TIMESTAMP(6),
                    supplier_promised_date = :promisedDate,
                    supplier_notes = COALESCE(:note, supplier_notes),
                    updated_by = :actor
                WHERE id = :id
                """)
                .param("promisedDate", input.promisedDeliveryDate())
                .param("note", note)
                .param("actor", actor)
                .param("id", poId)
                .update();

        String msg = "Promised delivery " + input.promisedDeliveryDate() + (note == null ? "" : " · " + note);
        logInteraction("SUPPLIER", supplierId, "PURCHASE_ORDER", poId, "PO_ACKNOWLEDGED", msg, actor);

        return supplierDashboard(supplierId, claimSupplierId, allowPreview).purchaseOrders().stream()
                .filter(p -> p.id() == poId)
                .findFirst()
                .orElseThrow(() -> notFound("Purchase order not found."));
    }

    @Transactional
    PortalInteraction postSupplierMessage(long poId, Long requestedSupplierId, Long claimSupplierId, boolean allowPreview, MessageInput input, String actor) {
        long supplierId = resolveSupplierId(requestedSupplierId, claimSupplierId, allowPreview);
        Long poSupplier = db.sql("SELECT supplier_id FROM purchase_orders WHERE id = :id")
                .param("id", poId).query(Long.class).optional()
                .orElseThrow(() -> notFound("Purchase order not found."));
        if (poSupplier != supplierId) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This purchase order does not belong to the selected supplier.");
        }
        String msg = input.message().strip();
        db.sql("UPDATE purchase_orders SET supplier_notes = :note WHERE id = :id")
                .param("note", msg).param("id", poId).update();
        logInteraction("SUPPLIER", supplierId, "PURCHASE_ORDER", poId, "SUPPLIER_NOTE", msg, actor);
        return interactions("SUPPLIER", supplierId).get(0);
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportSupplierPoPdf(long poId, Long requestedSupplierId, Long claimSupplierId, boolean allowPreview) {
        long supplierId = resolveSupplierId(requestedSupplierId, claimSupplierId, allowPreview);
        SupplierDashboard dash = supplierDashboard(supplierId, claimSupplierId, allowPreview);
        SupplierPo po = dash.purchaseOrders().stream()
                .filter(p -> p.id() == poId)
                .findFirst()
                .orElseThrow(() -> notFound("Purchase order not found for this supplier."));
        var rows = new ArrayList<List<Object>>();
        for (SupplierPoLine l : po.items()) {
            rows.add(List.of(l.sku(), l.productName(), l.unit(), l.quantity(), l.receivedQuantity(), l.unitPrice(), l.lineTotal()));
        }
        var doc = new ReportDocument(
                "Supplier Purchase Order " + po.poNumber(),
                "Supplier Portal Copy · " + dash.supplier().companyName(),
                List.of(
                        new MetaField("Supplier", dash.supplier().companyName()),
                        new MetaField("PO Number", po.poNumber()),
                        new MetaField("Status", po.status()),
                        new MetaField("Promised Delivery", po.supplierPromisedDate() == null ? "—" : po.supplierPromisedDate().toString())
                ),
                new TableSpec(List.of("SKU", "Material", "Unit", "Ordered", "Received", "Unit Price", "Line Total (INR)"), rows),
                List.of(new SummaryLine("Order Total (INR)", po.totalAmount().toPlainString())),
                po.supplierNotes()
        );
        return exports.pdfResponse("supplier-" + po.poNumber() + ".pdf", doc, false);
    }

    // ---------------- CUSTOMER PORTAL ----------------

    @Transactional(readOnly = true)
    CustomerDashboard customerDashboard(Long requestedCustomerId, Long claimCustomerId, boolean allowPreview) {
        long customerId = resolveCustomerId(requestedCustomerId, claimCustomerId, allowPreview);
        List<PartnerOption> options = claimCustomerId != null
                ? db.sql("SELECT id, code, company_name AS name FROM customers WHERE id = :id")
                        .param("id", claimCustomerId).query(PartnerOption.class).list()
                : db.sql("SELECT id, code, company_name AS name FROM customers ORDER BY company_name, id")
                        .query(PartnerOption.class).list();

        CustomerProfile profile = db.sql("""
                SELECT id, code, company_name, contact_person, email, phone, address, city, tax_id, credit_limit, status
                FROM customers WHERE id = :id
                """).param("id", customerId).query(CustomerProfile.class).optional()
                .orElseThrow(() -> notFound("Customer not found."));

        record QuoteRow(long id, String quoteNumber, String status, Date validUntil, BigDecimal totalAmount, String notes, Timestamp createdAt) {}
        var quoteRows = db.sql("""
                SELECT id, quote_number, status, valid_until, total_amount, notes, created_at
                FROM quotations
                WHERE customer_id = :customerId AND status <> 'DRAFT'
                ORDER BY created_at DESC, id DESC
                """).param("customerId", customerId).query(QuoteRow.class).list();

        var quotes = quoteRows.stream().map(q -> {
            var items = db.sql("""
                    SELECT qi.id, pv.sku, p.name AS product_name, pv.inventory_unit AS unit,
                           qi.quantity, 0.000 AS fulfilled_quantity, qi.unit_price,
                           qi.discount_percent, qi.tax_percent, qi.line_total
                    FROM quotation_items qi
                    JOIN product_variants pv ON pv.id = qi.variant_id
                    JOIN products p ON p.id = pv.product_id
                    WHERE qi.quotation_id = :qId
                    ORDER BY qi.id
                    """).param("qId", q.id()).query(CustomerItemLine.class).list();
            return new CustomerQuotation(
                    q.id(), q.quoteNumber(), q.status(),
                    q.validUntil().toLocalDate(), q.totalAmount(), q.notes(),
                    q.createdAt().toInstant(), items
            );
        }).toList();

        record OrderRow(long id, String orderNumber, String status, String warehouseName,
                       Date orderDate, Date expectedDeliveryDate, BigDecimal totalAmount,
                       String shippingAddress, String notes) {}
        var orderRows = db.sql("""
                SELECT so.id, so.order_number, so.status, w.name AS warehouse_name,
                       so.order_date, so.expected_delivery_date, so.total_amount,
                       so.shipping_address, so.notes
                FROM sales_orders so
                JOIN warehouses w ON w.id = so.warehouse_id
                WHERE so.customer_id = :customerId AND so.status <> 'DRAFT'
                ORDER BY so.order_date DESC, so.id DESC
                """).param("customerId", customerId).query(OrderRow.class).list();

        var orders = orderRows.stream().map(o -> {
            var items = db.sql("""
                    SELECT soi.id, pv.sku, p.name AS product_name, pv.inventory_unit AS unit,
                           soi.quantity, soi.fulfilled_quantity, soi.unit_price,
                           soi.discount_percent, soi.tax_percent, soi.line_total
                    FROM sales_order_items soi
                    JOIN product_variants pv ON pv.id = soi.variant_id
                    JOIN products p ON p.id = pv.product_id
                    WHERE soi.sales_order_id = :oId
                    ORDER BY soi.id
                    """).param("oId", o.id()).query(CustomerItemLine.class).list();
            return new CustomerSalesOrder(
                    o.id(), o.orderNumber(), o.status(), o.warehouseName(),
                    o.orderDate().toLocalDate(),
                    o.expectedDeliveryDate() == null ? null : o.expectedDeliveryDate().toLocalDate(),
                    o.totalAmount(), o.shippingAddress(), o.notes(), items
            );
        }).toList();

        long openQuotes = quotes.stream().filter(q -> "SENT".equals(q.status())).count();
        long activeOrders = orders.stream().filter(o -> List.of("CONFIRMED", "PARTIALLY_SHIPPED", "SHIPPED").contains(o.status())).count();
        long deliveredOrders = orders.stream().filter(o -> "DELIVERED".equals(o.status())).count();
        BigDecimal totalSpend = orders.stream().filter(o -> !"CANCELLED".equals(o.status()))
                .map(CustomerSalesOrder::totalAmount).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);

        return new CustomerDashboard(
                claimCustomerId != null,
                options,
                profile,
                new CustomerStats(openQuotes, activeOrders, deliveredOrders, totalSpend),
                quotes,
                orders,
                interactions("CUSTOMER", customerId)
        );
    }

    @Transactional
    CustomerQuotation respondToQuotation(long quoteId, Long requestedCustomerId, Long claimCustomerId, boolean allowPreview,
                                           QuoteResponseInput input, String actor) {
        long customerId = resolveCustomerId(requestedCustomerId, claimCustomerId, allowPreview);
        record QState(long id, long customerId, String quoteNumber, String status) {}
        QState q = db.sql("SELECT id, customer_id, quote_number, status FROM quotations WHERE id = :id FOR UPDATE")
                .param("id", quoteId).query(QState.class).optional()
                .orElseThrow(() -> notFound("Quotation not found."));
        if (q.customerId() != customerId) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This quotation does not belong to the selected customer.");
        }
        if (!"SENT".equals(q.status())) {
            throw conflict("Only SENT quotations can be accepted or rejected.");
        }

        String nextStatus = Boolean.TRUE.equals(input.accept()) ? "ACCEPTED" : "REJECTED";
        db.sql("UPDATE quotations SET status = :status, updated_by = :actor WHERE id = :id")
                .param("status", nextStatus).param("actor", actor).param("id", quoteId).update();

        String note = (input.note() == null || input.note().isBlank()) ? "" : " · " + input.note().strip();
        logInteraction("CUSTOMER", customerId, "QUOTATION", quoteId,
                Boolean.TRUE.equals(input.accept()) ? "QUOTE_ACCEPTED" : "QUOTE_REJECTED",
                q.quoteNumber() + " marked " + nextStatus + note, actor);

        return customerDashboard(customerId, claimCustomerId, allowPreview).quotations().stream()
                .filter(item -> item.id() == quoteId)
                .findFirst()
                .orElseThrow(() -> notFound("Quotation not found."));
    }

    @Transactional
    PortalInteraction submitOrderInquiry(long orderId, Long requestedCustomerId, Long claimCustomerId, boolean allowPreview,
                                           MessageInput input, String actor) {
        long customerId = resolveCustomerId(requestedCustomerId, claimCustomerId, allowPreview);
        record OState(long id, long customerId, String orderNumber) {}
        OState order = db.sql("SELECT id, customer_id, order_number FROM sales_orders WHERE id = :id")
                .param("id", orderId).query(OState.class).optional()
                .orElseThrow(() -> notFound("Sales order not found."));
        if (order.customerId() != customerId) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This sales order does not belong to the selected customer.");
        }
        logInteraction("CUSTOMER", customerId, "SALES_ORDER", orderId, "ORDER_INQUIRY",
                order.orderNumber() + ": " + input.message().strip(), actor);
        return interactions("CUSTOMER", customerId).get(0);
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportCustomerQuotationPdf(long quoteId, Long requestedCustomerId, Long claimCustomerId, boolean allowPreview) {
        long customerId = resolveCustomerId(requestedCustomerId, claimCustomerId, allowPreview);
        CustomerDashboard dash = customerDashboard(customerId, claimCustomerId, allowPreview);
        CustomerQuotation q = dash.quotations().stream()
                .filter(item -> item.id() == quoteId).findFirst()
                .orElseThrow(() -> notFound("Quotation not found for this customer."));
        var rows = new ArrayList<List<Object>>();
        for (CustomerItemLine l : q.items()) {
            rows.add(List.of(l.sku(), l.productName(), l.quantity(), l.unitPrice(), l.discountPercent(), l.taxPercent(), l.lineTotal()));
        }
        var doc = new ReportDocument(
                "Quotation " + q.quoteNumber(),
                "Customer Portal Copy · " + dash.customer().companyName(),
                List.of(
                        new MetaField("Customer", dash.customer().companyName()),
                        new MetaField("Quote No", q.quoteNumber()),
                        new MetaField("Status", q.status()),
                        new MetaField("Valid Until", q.validUntil().toString())
                ),
                new TableSpec(List.of("SKU", "Material", "Qty", "Unit Price", "Disc %", "Tax %", "Total (INR)"), rows),
                List.of(new SummaryLine("Grand Total (INR)", q.totalAmount().toPlainString())),
                q.notes()
        );
        return exports.pdfResponse("customer-" + q.quoteNumber() + ".pdf", doc, false);
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportCustomerOrderPdf(long orderId, Long requestedCustomerId, Long claimCustomerId, boolean allowPreview) {
        long customerId = resolveCustomerId(requestedCustomerId, claimCustomerId, allowPreview);
        CustomerDashboard dash = customerDashboard(customerId, claimCustomerId, allowPreview);
        CustomerSalesOrder o = dash.salesOrders().stream()
                .filter(item -> item.id() == orderId).findFirst()
                .orElseThrow(() -> notFound("Sales order not found for this customer."));
        var rows = new ArrayList<List<Object>>();
        for (CustomerItemLine l : o.items()) {
            rows.add(List.of(l.sku(), l.productName(), l.quantity(), l.fulfilledQuantity(), l.unitPrice(), l.lineTotal()));
        }
        var doc = new ReportDocument(
                "Sales Order " + o.orderNumber(),
                "Customer Portal Copy · " + dash.customer().companyName(),
                List.of(
                        new MetaField("Customer", dash.customer().companyName()),
                        new MetaField("Order No", o.orderNumber()),
                        new MetaField("Status", o.status()),
                        new MetaField("Order Date", o.orderDate().toString())
                ),
                new TableSpec(List.of("SKU", "Material", "Ordered", "Shipped", "Unit Price", "Total (INR)"), rows),
                List.of(new SummaryLine("Order Total (INR)", o.totalAmount().toPlainString())),
                o.notes()
        );
        return exports.pdfResponse("customer-" + o.orderNumber() + ".pdf", doc, false);
    }

    private long resolveSupplierId(Long requestedId, Long claimId, boolean allowPreview) {
        if (claimId != null) {
            if (requestedId != null && !requestedId.equals(claimId)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Portal token is scoped to supplier #" + claimId + ".");
            }
            return claimId;
        }
        if (!(devProfile && allowPreview)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Supplier portal access requires a scoped supplier_id claim.");
        }
        if (requestedId != null) return requestedId;
        return db.sql("SELECT id FROM suppliers WHERE status = 'ACTIVE' ORDER BY id LIMIT 1")
                .query(Long.class).optional()
                .orElseThrow(() -> notFound("No active suppliers available."));
    }

    private long resolveCustomerId(Long requestedId, Long claimId, boolean allowPreview) {
        if (claimId != null) {
            if (requestedId != null && !requestedId.equals(claimId)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Portal token is scoped to customer #" + claimId + ".");
            }
            return claimId;
        }
        if (!(devProfile && allowPreview)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Customer portal access requires a scoped customer_id claim.");
        }
        if (requestedId != null) return requestedId;
        return db.sql("SELECT id FROM customers WHERE status = 'ACTIVE' ORDER BY id LIMIT 1")
                .query(Long.class).optional()
                .orElseThrow(() -> notFound("No active customers available."));
    }

    private List<PortalInteraction> interactions(String portalType, long partnerId) {
        return db.sql("""
                SELECT id, portal_type, partner_id, entity_type, entity_id, action, message, actor, created_at
                FROM portal_interactions
                WHERE portal_type = :type AND partner_id = :partnerId
                ORDER BY created_at DESC, id DESC
                LIMIT 25
                """)
                .param("type", portalType)
                .param("partnerId", partnerId)
                .query((r, i) -> new PortalInteraction(
                        r.getLong("id"),
                        r.getString("portal_type"),
                        r.getLong("partner_id"),
                        r.getString("entity_type"),
                        r.getLong("entity_id"),
                        r.getString("action"),
                        r.getString("message"),
                        r.getString("actor"),
                        r.getTimestamp("created_at").toInstant()
                )).list();
    }

    private void logInteraction(String portalType, long partnerId, String entityType, long entityId,
                                String action, String message, String actor) {
        db.sql("""
                INSERT INTO portal_interactions (portal_type, partner_id, entity_type, entity_id, action, message, actor)
                VALUES (:type, :partnerId, :entityType, :entityId, :action, :message, :actor)
                """)
                .param("type", portalType)
                .param("partnerId", partnerId)
                .param("entityType", entityType)
                .param("entityId", entityId)
                .param("action", action)
                .param("message", message.length() > 500 ? message.substring(0, 500) : message)
                .param("actor", actor)
                .update();
    }

    private static ResponseStatusException notFound(String msg) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, msg);
    }

    private static ResponseStatusException conflict(String msg) {
        return new ResponseStatusException(HttpStatus.CONFLICT, msg);
    }
}

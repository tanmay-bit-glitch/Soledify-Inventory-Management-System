package com.soledify.sales;

import static com.soledify.sales.SalesModels.*;

import com.soledify.audit.AuditEventPublisher;
import com.soledify.audit.SecurityAuditEvent;
import com.soledify.export.DocumentExportService;
import com.soledify.export.DocumentExportService.MetaField;
import com.soledify.export.DocumentExportService.ReportDocument;
import com.soledify.export.DocumentExportService.SummaryLine;
import com.soledify.export.DocumentExportService.TableSpec;
import com.soledify.warehouse.WarehouseScope;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class QuotationService {

    private final JdbcClient db;
    private final DocumentExportService exports;
    private final SalesOrderService salesOrders;
    private final AuditEventPublisher audit;

    QuotationService(
            JdbcClient db,
            DocumentExportService exports,
            SalesOrderService salesOrders,
            AuditEventPublisher audit) {
        this.db = db;
        this.exports = exports;
        this.salesOrders = salesOrders;
        this.audit = audit;
    }

    private record QuoteHeader(
            long id,
            String quoteNumber,
            long customerId,
            String customerCode,
            String customerName,
            Long warehouseId,
            String warehouseName,
            QuotationStatus status,
            LocalDate validUntil,
            BigDecimal subtotal,
            BigDecimal discountAmount,
            BigDecimal taxAmount,
            BigDecimal totalAmount,
            String notes,
            String createdBy,
            Timestamp createdAt,
            Timestamp updatedAt
    ) {}

    private static final String SELECT_HEADER = """
            SELECT q.id, q.quote_number, q.customer_id, c.code AS customer_code, c.company_name AS customer_name,
                   q.warehouse_id, w.name AS warehouse_name, q.status, q.valid_until,
                   q.subtotal, q.discount_amount, q.tax_amount, q.total_amount, q.notes,
                   q.created_by, q.created_at, q.updated_at
            FROM quotations q
            JOIN customers c ON c.id = q.customer_id
            LEFT JOIN warehouses w ON w.id = q.warehouse_id
            """;

    private static final RowMapper<QuoteHeader> HEADER_MAPPER = (row, idx) -> new QuoteHeader(
            row.getLong("id"),
            row.getString("quote_number"),
            row.getLong("customer_id"),
            row.getString("customer_code"),
            row.getString("customer_name"),
            row.getObject("warehouse_id", Long.class),
            row.getString("warehouse_name"),
            QuotationStatus.valueOf(row.getString("status")),
            row.getDate("valid_until").toLocalDate(),
            row.getBigDecimal("subtotal"),
            row.getBigDecimal("discount_amount"),
            row.getBigDecimal("tax_amount"),
            row.getBigDecimal("total_amount"),
            row.getString("notes"),
            row.getString("created_by"),
            row.getTimestamp("created_at"),
            row.getTimestamp("updated_at")
    );

    private static final RowMapper<QuoteLine> LINE_MAPPER = (row, idx) -> new QuoteLine(
            row.getLong("id"),
            row.getLong("variant_id"),
            row.getString("sku"),
            row.getString("product_name"),
            row.getString("inventory_unit"),
            row.getBigDecimal("quantity"),
            row.getBigDecimal("unit_price"),
            row.getBigDecimal("discount_percent"),
            row.getBigDecimal("tax_percent"),
            row.getBigDecimal("line_total")
    );

    @Transactional(readOnly = true)
    List<CatalogVariant> variants(String search, Long warehouseId, WarehouseScope scope) {
        if (warehouseId != null) {
            scope.requireAccess(warehouseId);
        }
        String suggestedPriceSql = scope.canViewCost()
                ? """
                  COALESCE(
                      (SELECT ptp.unit_price FROM product_technical_profiles ptp WHERE ptp.variant_id = pv.id LIMIT 1),
                      (SELECT MAX(pos.unit_cost) FROM warehouse_inventory_positions pos WHERE pos.variant_id = pv.id AND %s),
                      0.00
                  ) AS suggested_price,
                  """.formatted(scope.condition("pos.warehouse_id"))
                : """
                  COALESCE(
                      (SELECT ptp.unit_price FROM product_technical_profiles ptp WHERE ptp.variant_id = pv.id LIMIT 1),
                      0.00
                  ) AS suggested_price,
                  """;

        var params = new HashMap<String, Object>(scope.parameters());
        params.put("search", search == null ? "" : search.strip());
        params.put("whId", warehouseId);

        return db.sql("""
                SELECT pv.id, pv.sku, p.name AS product_name, pv.inventory_unit,
                """ + suggestedPriceSql + """
                       COALESCE(
                           (SELECT SUM(pos.physical - pos.unavailable - pos.reserved)
                            FROM warehouse_inventory_positions pos
                            WHERE pos.variant_id = pv.id
                              AND (:whId IS NULL OR pos.warehouse_id = :whId)
                              AND %s),
                           0.000
                       ) AS available_stock
                FROM product_variants pv
                JOIN products p ON p.id = pv.product_id
                JOIN categories c ON c.id = p.category_id
                WHERE pv.active = TRUE
                  AND p.active = TRUE
                  AND c.active = TRUE
                  AND LOCATE(:search, CONCAT_WS(' ', pv.sku, p.name)) > 0
                ORDER BY p.name, pv.sku
                LIMIT 100
                """.formatted(scope.condition("pos.warehouse_id")))
                .params(params)
                .query(CatalogVariant.class)
                .list();
    }

    @Transactional(readOnly = true)
    List<WarehouseOption> warehouses(WarehouseScope scope) {
        return db.sql("SELECT id, code, name FROM warehouses WHERE active = TRUE AND "
                        + scope.condition("id") + " ORDER BY name, id")
                .params(scope.parameters())
                .query(WarehouseOption.class).list();
    }

    @Transactional(readOnly = true)
    List<CustomerOption> customers() {
        return db.sql("SELECT id, code, company_name, address, status FROM customers ORDER BY company_name, id")
                .query(CustomerOption.class).list();
    }

    @Transactional(readOnly = true)
    List<Quotation> list(String search, String status, Long customerId, WarehouseScope scope) {
        var params = new HashMap<String, Object>(scope.parameters());
        params.put("search", search == null ? "" : search.strip());
        params.put("status", (status == null || status.isBlank()) ? null : status.strip().toUpperCase());
        params.put("customerId", customerId);
        return db.sql(SELECT_HEADER + """
                WHERE %s
                  AND (:status IS NULL OR q.status = :status)
                  AND (:customerId IS NULL OR q.customer_id = :customerId)
                  AND LOCATE(:search, CONCAT_WS(' ', q.quote_number, c.code, c.company_name, COALESCE(q.notes, ''))) > 0
                ORDER BY q.created_at DESC, q.id DESC
                """.formatted(scope.condition("q.warehouse_id")))
                .params(params)
                .query(HEADER_MAPPER)
                .list()
                .stream()
                .map(this::assemble)
                .toList();
    }

    @Transactional(readOnly = true)
    Quotation get(long id, WarehouseScope scope) {
        QuoteHeader header = findHeader(id);
        requireOptionalWarehouseAccess(scope, header.warehouseId());
        return assemble(header);
    }

    @Transactional
    Quotation create(QuotationInput input, WarehouseScope scope) {
        String actor = scope.actor();
        requireWritableWarehouseAccess(scope, input.warehouseId());
        requireActiveCustomer(input.customerId());
        requireActiveWarehouse(input.warehouseId());
        validateItems(input.items());

        SalesMath.Totals totals = SalesMath.totals(input.items());
        var key = new GeneratedKeyHolder();
        String temp = "QT-TMP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        db.sql("""
                INSERT INTO quotations
                    (quote_number, customer_id, warehouse_id, status, valid_until,
                     subtotal, discount_amount, tax_amount, total_amount, notes, created_by, updated_by)
                VALUES
                    (:num, :customerId, :whId, 'DRAFT', :validUntil,
                     :subtotal, :discount, :tax, :total, :notes, :actor, :actor)
                """)
                .param("num", temp)
                .param("customerId", input.customerId())
                .param("whId", input.warehouseId())
                .param("validUntil", input.validUntil())
                .param("subtotal", totals.subtotal())
                .param("discount", totals.discountAmount())
                .param("tax", totals.taxAmount())
                .param("total", totals.totalAmount())
                .param("notes", clean(input.notes()))
                .param("actor", actor)
                .update(key, "id");

        long id = key.getKey().longValue();
        String quoteNumber = String.format("QT-%05d", id);
        db.sql("UPDATE quotations SET quote_number = :num WHERE id = :id")
                .param("num", quoteNumber)
                .param("id", id)
                .update();

        insertItems(id, input.items());
        var meta = new HashMap<String, Object>();
        meta.put("customerId", input.customerId());
        meta.put("quoteNumber", quoteNumber);
        if (input.warehouseId() != null) {
            meta.put("warehouseId", input.warehouseId());
        }
        audit.publish(SecurityAuditEvent.of(
                actor, "SALES", "QUOTATION_CREATED", "QUOTATION", Long.toString(id), "SUCCESS",
                "Created quotation " + quoteNumber + ".", meta));
        return assemble(findHeader(id));
    }

    @Transactional
    Quotation update(long id, QuotationInput input, WarehouseScope scope) {
        String actor = scope.actor();
        QuoteHeader current = lockHeader(id);
        requireOptionalWarehouseAccess(scope, current.warehouseId());
        requireWritableWarehouseAccess(scope, input.warehouseId());
        if (current.status() != QuotationStatus.DRAFT) {
            throw conflict("Only DRAFT quotations can be edited.");
        }
        requireActiveCustomer(input.customerId());
        requireActiveWarehouse(input.warehouseId());
        validateItems(input.items());

        SalesMath.Totals totals = SalesMath.totals(input.items());
        db.sql("""
                UPDATE quotations
                SET customer_id = :customerId, warehouse_id = :whId, valid_until = :validUntil,
                    subtotal = :subtotal, discount_amount = :discount, tax_amount = :tax,
                    total_amount = :total, notes = :notes, updated_by = :actor
                WHERE id = :id
                """)
                .param("customerId", input.customerId())
                .param("whId", input.warehouseId())
                .param("validUntil", input.validUntil())
                .param("subtotal", totals.subtotal())
                .param("discount", totals.discountAmount())
                .param("tax", totals.taxAmount())
                .param("total", totals.totalAmount())
                .param("notes", clean(input.notes()))
                .param("actor", actor)
                .param("id", id)
                .update();

        db.sql("DELETE FROM quotation_items WHERE quotation_id = :id").param("id", id).update();
        insertItems(id, input.items());
        var meta = new HashMap<String, Object>();
        meta.put("quoteNumber", current.quoteNumber());
        if (input.warehouseId() != null) {
            meta.put("warehouseId", input.warehouseId());
        }
        audit.publish(SecurityAuditEvent.of(
                actor, "SALES", "QUOTATION_UPDATED", "QUOTATION", Long.toString(id), "SUCCESS",
                "Updated draft quotation " + current.quoteNumber() + ".", meta));
        return assemble(findHeader(id));
    }

    @Transactional
    Quotation send(long id, WarehouseScope scope) {
        QuoteHeader current = lockHeader(id);
        requireOptionalWarehouseAccess(scope, current.warehouseId());
        if (current.status() != QuotationStatus.DRAFT) {
            throw conflict("Only a DRAFT quotation can be sent.");
        }
        Quotation updated = transition(id, QuotationStatus.SENT, scope.actor());
        audit.publish(SecurityAuditEvent.of(
                scope.actor(), "SALES", "QUOTATION_SENT", "QUOTATION", Long.toString(id), "SUCCESS",
                "Sent quotation " + current.quoteNumber() + ".",
                current.warehouseId() != null ? Map.of("warehouseId", current.warehouseId()) : Map.of()));
        return updated;
    }

    @Transactional
    Quotation accept(long id, WarehouseScope scope) {
        QuoteHeader current = lockHeader(id);
        requireOptionalWarehouseAccess(scope, current.warehouseId());
        if (current.status() != QuotationStatus.SENT) {
            throw conflict("Only a SENT quotation can be accepted.");
        }
        Quotation updated = transition(id, QuotationStatus.ACCEPTED, scope.actor());
        audit.publish(SecurityAuditEvent.of(
                scope.actor(), "SALES", "QUOTATION_ACCEPTED", "QUOTATION", Long.toString(id), "SUCCESS",
                "Accepted quotation " + current.quoteNumber() + ".",
                current.warehouseId() != null ? Map.of("warehouseId", current.warehouseId()) : Map.of()));
        return updated;
    }

    @Transactional
    Quotation reject(long id, WarehouseScope scope) {
        QuoteHeader current = lockHeader(id);
        requireOptionalWarehouseAccess(scope, current.warehouseId());
        if (current.status() != QuotationStatus.SENT) {
            throw conflict("Only a SENT quotation can be rejected.");
        }
        Quotation updated = transition(id, QuotationStatus.REJECTED, scope.actor());
        audit.publish(SecurityAuditEvent.of(
                scope.actor(), "SALES", "QUOTATION_REJECTED", "QUOTATION", Long.toString(id), "SUCCESS",
                "Rejected quotation " + current.quoteNumber() + ".",
                current.warehouseId() != null ? Map.of("warehouseId", current.warehouseId()) : Map.of()));
        return updated;
    }

    @Transactional
    SalesOrder convertToSalesOrder(long id, ConvertInput convertInput, WarehouseScope scope) {
        String actor = scope.actor();
        QuoteHeader current = lockHeader(id);
        requireOptionalWarehouseAccess(scope, current.warehouseId());
        if (current.status() != QuotationStatus.ACCEPTED && current.status() != QuotationStatus.SENT) {
            throw conflict("Only SENT or ACCEPTED quotations can be converted to a sales order.");
        }
        Long warehouseId = (convertInput != null && convertInput.warehouseId() != null)
                ? convertInput.warehouseId()
                : current.warehouseId();
        if (warehouseId == null) {
            throw badRequest("Select a fulfillment warehouse to convert this quotation into a sales order.");
        }
        scope.requireAccess(warehouseId);

        List<QuoteLine> lines = fetchLines(id);
        List<LineInput> orderLines = lines.stream()
                .map(l -> new LineInput(l.variantId(), l.quantity(), l.unitPrice(), l.discountPercent(), l.taxPercent()))
                .toList();

        String customerAddress = db.sql("SELECT address FROM customers WHERE id = :id")
                .param("id", current.customerId()).query(String.class).single();
        String shippingAddress = (convertInput != null && convertInput.shippingAddress() != null && !convertInput.shippingAddress().isBlank())
                ? convertInput.shippingAddress().strip()
                : customerAddress;

        var orderInput = new SalesOrderInput(
                current.customerId(),
                warehouseId,
                LocalDate.now(),
                convertInput == null ? null : convertInput.expectedDeliveryDate(),
                shippingAddress,
                "Converted from " + current.quoteNumber(),
                actor,
                actor,
                orderLines
        );

        SalesOrder order = salesOrders.createFromQuotation(orderInput, id, actor);
        transition(id, QuotationStatus.CONVERTED, actor);
        audit.publish(SecurityAuditEvent.of(
                actor, "SALES", "QUOTATION_CONVERTED", "QUOTATION", Long.toString(id), "SUCCESS",
                "Converted " + current.quoteNumber() + " to " + order.orderNumber() + ".",
                Map.of("warehouseId", warehouseId, "salesOrderId", order.id(), "orderNumber", order.orderNumber())));
        return order;
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportPdf(long id, WarehouseScope scope) {
        Quotation q = get(id, scope);
        return exports.pdfResponse(q.quoteNumber() + ".pdf", buildDoc(q), false);
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportExcel(long id, WarehouseScope scope) {
        Quotation q = get(id, scope);
        return exports.excelResponse(q.quoteNumber() + ".xlsx", q.quoteNumber(), buildDoc(q));
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportRegisterExcel(String search, String status, Long customerId, WarehouseScope scope) {
        var list = list(search, status, customerId, scope);
        var rows = new ArrayList<List<Object>>();
        BigDecimal total = BigDecimal.ZERO;
        for (Quotation q : list) {
            total = total.add(q.totalAmount());
            rows.add(List.of(
                    q.quoteNumber(),
                    q.customerName(),
                    q.status().name(),
                    q.validUntil().toString(),
                    q.items().size(),
                    q.subtotal(),
                    q.discountAmount(),
                    q.taxAmount(),
                    q.totalAmount()
            ));
        }
        var doc = new ReportDocument(
                "Quotations Register",
                "Commercial sales proposals",
                List.of(new MetaField("Total Quotations", String.valueOf(list.size()))),
                new TableSpec(
                        List.of("Quote No", "Customer", "Status", "Valid Until", "Lines", "Subtotal (INR)", "Discount", "Tax", "Total (INR)"),
                        rows
                ),
                List.of(new SummaryLine("Combined Quote Value (INR)", total.setScale(2, RoundingMode.HALF_UP).toPlainString())),
                null
        );
        return exports.excelResponse("quotations-register.xlsx", "Quotations", doc);
    }

    private ReportDocument buildDoc(Quotation q) {
        var meta = List.of(
                new MetaField("Quote Number", q.quoteNumber()),
                new MetaField("Customer", q.customerName() + " (" + q.customerCode() + ")"),
                new MetaField("Status", q.status().name()),
                new MetaField("Valid Until", q.validUntil().toString()),
                new MetaField("Warehouse", q.warehouseName() == null ? "—" : q.warehouseName()),
                new MetaField("Prepared By", q.createdBy())
        );
        var rows = new ArrayList<List<Object>>();
        for (QuoteLine line : q.items()) {
            rows.add(List.of(
                    line.sku(),
                    line.productName(),
                    line.quantity(),
                    line.unitPrice(),
                    line.discountPercent(),
                    line.taxPercent(),
                    line.lineTotal()
            ));
        }
        return new ReportDocument(
                "Sales Quotation " + q.quoteNumber(),
                "Commercial proposal for solar materials",
                meta,
                new TableSpec(
                        List.of("SKU", "Material", "Qty", "Unit Price (INR)", "Disc %", "Tax %", "Line Total (INR)"),
                        rows,
                        new float[]{1.2f, 2.4f, 0.8f, 1.2f, 0.8f, 0.8f, 1.3f},
                        new boolean[]{false, false, true, true, true, true, true}
                ),
                List.of(
                        new SummaryLine("Subtotal (INR)", q.subtotal().toPlainString()),
                        new SummaryLine("Discount (INR)", q.discountAmount().toPlainString()),
                        new SummaryLine("Tax (INR)", q.taxAmount().toPlainString()),
                        new SummaryLine("Grand Total (INR)", q.totalAmount().toPlainString())
                ),
                q.notes()
        );
    }

    private Quotation transition(long id, QuotationStatus status, String actor) {
        db.sql("UPDATE quotations SET status = :status, updated_by = :actor WHERE id = :id")
                .param("status", status.name())
                .param("actor", actor)
                .param("id", id)
                .update();
        return assemble(findHeader(id));
    }

    private Quotation assemble(QuoteHeader h) {
        return new Quotation(
                h.id(),
                h.quoteNumber(),
                h.customerId(),
                h.customerCode(),
                h.customerName(),
                h.warehouseId(),
                h.warehouseName(),
                h.status(),
                h.validUntil(),
                h.subtotal(),
                h.discountAmount(),
                h.taxAmount(),
                h.totalAmount(),
                h.notes(),
                h.createdBy(),
                h.createdAt().toInstant(),
                h.updatedAt().toInstant(),
                fetchLines(h.id())
        );
    }

    private List<QuoteLine> fetchLines(long id) {
        return db.sql("""
                SELECT qi.id, qi.variant_id, pv.sku, p.name AS product_name, pv.inventory_unit,
                       qi.quantity, qi.unit_price, qi.discount_percent, qi.tax_percent, qi.line_total
                FROM quotation_items qi
                JOIN product_variants pv ON pv.id = qi.variant_id
                JOIN products p ON p.id = pv.product_id
                WHERE qi.quotation_id = :id
                ORDER BY qi.id
                """).param("id", id).query(LINE_MAPPER).list();
    }

    private static void requireOptionalWarehouseAccess(WarehouseScope scope, Long warehouseId) {
        scope.requireNullableAccess(warehouseId, "Quotation not found.");
    }

    private static void requireWritableWarehouseAccess(WarehouseScope scope, Long warehouseId) {
        if (warehouseId != null) {
            scope.requireAccess(warehouseId);
        } else if (!scope.all()) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Select an assigned warehouse (unassigned quotations require warehouse.all).");
        }
    }

    private QuoteHeader findHeader(long id) {
        return db.sql(SELECT_HEADER + " WHERE q.id = :id")
                .param("id", id).query(HEADER_MAPPER).optional()
                .orElseThrow(() -> notFound("Quotation not found."));
    }

    private QuoteHeader lockHeader(long id) {
        return db.sql(SELECT_HEADER + " WHERE q.id = :id FOR UPDATE")
                .param("id", id).query(HEADER_MAPPER).optional()
                .orElseThrow(() -> notFound("Quotation not found."));
    }

    private void requireActiveCustomer(long customerId) {
        String status = db.sql("SELECT status FROM customers WHERE id = :id")
                .param("id", customerId).query(String.class).optional()
                .orElseThrow(() -> notFound("Customer not found."));
        if (!"ACTIVE".equals(status)) {
            throw conflict("Quotations can only be created for active customers.");
        }
    }

    private void requireActiveWarehouse(Long warehouseId) {
        if (warehouseId == null) return;
        Boolean active = db.sql("SELECT active FROM warehouses WHERE id = :id")
                .param("id", warehouseId).query(Boolean.class).optional()
                .orElseThrow(() -> badRequest("Selected warehouse does not exist."));
        if (!Boolean.TRUE.equals(active)) {
            throw conflict("Selected warehouse must be active.");
        }
    }

    private void validateItems(List<LineInput> items) {
        var seen = new HashSet<Long>();
        for (LineInput item : items) {
            if (!seen.add(item.variantId())) {
                throw badRequest("Each product variant can only appear once in a quotation.");
            }
            Boolean active = db.sql("""
                    SELECT (pv.active AND p.active AND c.active)
                    FROM product_variants pv
                    JOIN products p ON p.id = pv.product_id
                    JOIN categories c ON c.id = p.category_id
                    WHERE pv.id = :id
                    """)
                    .param("id", item.variantId())
                    .query(Boolean.class)
                    .optional()
                    .orElseThrow(() -> badRequest("Product variant " + item.variantId() + " does not exist."));
            if (!Boolean.TRUE.equals(active)) {
                throw conflict("Product variant " + item.variantId() + " is deactivated and cannot be quoted.");
            }
        }
    }

    private void insertItems(long quoteId, List<LineInput> items) {
        for (LineInput item : items) {
            SalesMath.LineBreakdown b = SalesMath.line(item);
            db.sql("""
                    INSERT INTO quotation_items
                        (quotation_id, variant_id, quantity, unit_price, discount_percent, tax_percent, line_total)
                    VALUES
                        (:quoteId, :variantId, :qty, :price, :disc, :tax, :total)
                    """)
                    .param("quoteId", quoteId)
                    .param("variantId", item.variantId())
                    .param("qty", item.quantity())
                    .param("price", item.unitPrice())
                    .param("disc", b.discountPercent())
                    .param("tax", b.taxPercent())
                    .param("total", b.lineTotal())
                    .update();
        }
    }

    private static String clean(String v) {
        return (v == null || v.isBlank()) ? null : v.strip();
    }

    private static ResponseStatusException notFound(String msg) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, msg);
    }

    private static ResponseStatusException badRequest(String msg) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, msg);
    }

    private static ResponseStatusException conflict(String msg) {
        return new ResponseStatusException(HttpStatus.CONFLICT, msg);
    }
}

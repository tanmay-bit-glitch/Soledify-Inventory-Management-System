package com.soledify.purchase;

import static com.soledify.purchase.PurchaseOrderModels.*;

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
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
class PurchaseOrderService {

    private final JdbcClient db;
    private final DocumentExportService exports;
    private final AuditEventPublisher audit;

    PurchaseOrderService(JdbcClient db, DocumentExportService exports, AuditEventPublisher audit) {
        this.db = db;
        this.exports = exports;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    List<CatalogVariant> variants(String search) {
        return db.sql("""
                SELECT pv.id, pv.sku, p.name AS product_name,
                       pv.inventory_unit, pv.size_system,
                       pv.shoe_size, pv.colour
                FROM product_variants pv
                JOIN products p ON p.id = pv.product_id
                JOIN categories c ON c.id = p.category_id
                WHERE pv.active = TRUE
                  AND p.active = TRUE
                  AND c.active = TRUE
                  AND LOCATE(
                    :search,
                    CONCAT_WS(' ', pv.sku, p.name, pv.size_system,
                              pv.shoe_size, pv.colour)
                ) > 0
                ORDER BY p.name, pv.sku
                LIMIT 100
                """)
                .param("search", search == null ? "" : search.strip())
                .query((row, index) -> new CatalogVariant(
                        row.getLong("id"),
                        row.getString("sku"),
                        row.getString("product_name"),
                        row.getString("inventory_unit"),
                        row.getString("size_system"),
                        row.getString("shoe_size"),
                        row.getString("colour")
                ))
                .list();
    }

    @Transactional(readOnly = true)
    List<WarehouseOption> warehouses(WarehouseScope scope) {
        return db.sql("""
                SELECT id, code, name
                FROM warehouses
                WHERE active = TRUE
                  AND %s
                ORDER BY name, id
                """.formatted(scope.condition("id")))
                .params(scope.parameters())
                .query((row, index) -> new WarehouseOption(
                        row.getLong("id"),
                        row.getString("code"),
                        row.getString("name")
                ))
                .list();
    }

    private record Header(
            long id,
            long supplierId,
            String supplierName,
            Long warehouseId,
            String warehouseName,
            String createdBy,
            String submittedBy,
            String approvedBy,
            String cancelledBy,
            Status status,
            BigDecimal totalAmount,
            LocalDate expectedDeliveryDate,
            String notes,
            Timestamp supplierAcknowledgedAt,
            LocalDate supplierPromisedDate,
            String supplierNotes,
            Timestamp createdAt,
            Timestamp updatedAt
    ) {}

    private static final String SELECT_HEADER = """
            SELECT po.id, po.supplier_id, s.company_name AS supplier_name,
                   po.warehouse_id, w.name AS warehouse_name,
                   po.created_by, po.submitted_by, po.approved_by, po.cancelled_by,
                   po.status, po.total_amount, po.expected_delivery_date, po.notes,
                   po.supplier_acknowledged_at, po.supplier_promised_date, po.supplier_notes,
                   po.created_at, po.updated_at
            FROM purchase_orders po
            JOIN suppliers s ON s.id = po.supplier_id
            LEFT JOIN warehouses w ON w.id = po.warehouse_id
            """;

    private static final RowMapper<Header> HEADER = (row, index) -> {
        Long whId = row.getObject("warehouse_id", Long.class);
        Date expected = row.getDate("expected_delivery_date");
        Date promised = row.getDate("supplier_promised_date");
        return new Header(
                row.getLong("id"),
                row.getLong("supplier_id"),
                row.getString("supplier_name"),
                whId,
                row.getString("warehouse_name"),
                row.getString("created_by"),
                row.getString("submitted_by"),
                row.getString("approved_by"),
                row.getString("cancelled_by"),
                Status.valueOf(row.getString("status")),
                row.getBigDecimal("total_amount"),
                expected == null ? null : expected.toLocalDate(),
                row.getString("notes"),
                row.getTimestamp("supplier_acknowledged_at"),
                promised == null ? null : promised.toLocalDate(),
                row.getString("supplier_notes"),
                row.getTimestamp("created_at"),
                row.getTimestamp("updated_at")
        );
    };

    private static final RowMapper<Line> LINE = (row, index) -> {
        BigDecimal quantity = row.getBigDecimal("quantity");
        BigDecimal received = row.getBigDecimal("received_quantity");
        BigDecimal unitPrice = row.getBigDecimal("unit_price");
        BigDecimal remaining = quantity.subtract(received).max(BigDecimal.ZERO);

        return new Line(
                row.getLong("id"),
                row.getLong("variant_id"),
                row.getString("sku"),
                row.getString("product_name"),
                row.getString("inventory_unit"),
                row.getString("size_system"),
                row.getString("shoe_size"),
                row.getString("colour"),
                quantity,
                received,
                remaining,
                unitPrice,
                quantity.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP)
        );
    };

    @Transactional(readOnly = true)
    List<PurchaseOrder> list(String search, String status, Long supplierId, WarehouseScope scope) {
        var params = new HashMap<String, Object>(scope.parameters());
        params.put("search", search == null ? "" : search.strip());
        params.put("status", (status == null || status.isBlank()) ? null : status.strip().toUpperCase());
        params.put("supplierId", supplierId);

        return db.sql(SELECT_HEADER + """
                WHERE %s
                  AND (:status IS NULL OR po.status = :status)
                  AND (:supplierId IS NULL OR po.supplier_id = :supplierId)
                  AND LOCATE(:search, CONCAT_WS(' ', CONCAT('PO-', po.id), s.company_name, COALESCE(w.name, ''), COALESCE(po.notes, ''))) > 0
                ORDER BY po.created_at DESC, po.id DESC
                """.formatted(scope.condition("po.warehouse_id")))
                .params(params)
                .query(HEADER)
                .list()
                .stream()
                .map(this::assemble)
                .toList();
    }

    @Transactional(readOnly = true)
    PurchaseOrder get(long id, WarehouseScope scope) {
        Header header = findHeader(id);
        requireOptionalWarehouseAccess(scope, header.warehouseId());
        return assemble(header);
    }

    @Transactional
    PurchaseOrder create(PurchaseOrderInput input, WarehouseScope scope) {
        String actor = scope.actor();
        requireWritableWarehouseAccess(scope, input.warehouseId());
        requireActiveSupplier(input.supplierId());
        requireActiveWarehouse(input.warehouseId());
        validateItems(input.items());

        BigDecimal total = calculateTotal(input.items());
        GeneratedKeyHolder key = new GeneratedKeyHolder();

        db.sql("""
                INSERT INTO purchase_orders
                    (supplier_id, warehouse_id, status, total_amount, expected_delivery_date, notes, created_by, updated_by)
                VALUES
                    (:supplierId, :warehouseId, 'DRAFT', :total, :expectedDate, :notes, :actor, :actor)
                """)
                .param("supplierId", input.supplierId())
                .param("warehouseId", input.warehouseId())
                .param("total", total)
                .param("expectedDate", input.expectedDeliveryDate())
                .param("notes", cleanNote(input.notes()))
                .param("actor", actor)
                .update(key, "id");

        Long id = key.getKey().longValue();

        insertItems(id, input.items());

        var meta = new HashMap<String, Object>();
        meta.put("supplierId", input.supplierId());
        if (input.warehouseId() != null) {
            meta.put("warehouseId", input.warehouseId());
        }
        audit.publish(SecurityAuditEvent.of(
                actor, "PROCUREMENT", "PO_CREATED", "PURCHASE_ORDER", Long.toString(id), "SUCCESS",
                "Created PO-" + id + ".", meta));

        return assemble(findHeader(id));
    }

    @Transactional
    PurchaseOrder update(long id, PurchaseOrderInput input, WarehouseScope scope) {
        String actor = scope.actor();
        Header current = lockHeader(id);
        requireOptionalWarehouseAccess(scope, current.warehouseId());
        requireWritableWarehouseAccess(scope, input.warehouseId());
        requireDraft(current);

        requireActiveSupplier(input.supplierId());
        requireActiveWarehouse(input.warehouseId());
        validateItems(input.items());

        BigDecimal total = calculateTotal(input.items());

        db.sql("""
                UPDATE purchase_orders
                SET supplier_id = :supplierId,
                    warehouse_id = :warehouseId,
                    total_amount = :total,
                    expected_delivery_date = :expectedDate,
                    notes = :notes,
                    updated_by = :actor
                WHERE id = :id AND status = 'DRAFT'
                """)
                .param("supplierId", input.supplierId())
                .param("warehouseId", input.warehouseId())
                .param("total", total)
                .param("expectedDate", input.expectedDeliveryDate())
                .param("notes", cleanNote(input.notes()))
                .param("actor", actor)
                .param("id", id)
                .update();

        db.sql("""
                DELETE FROM purchase_order_items
                WHERE purchase_order_id = :id
                """)
                .param("id", id)
                .update();

        insertItems(id, input.items());

        var meta = new HashMap<String, Object>();
        if (input.warehouseId() != null) {
            meta.put("warehouseId", input.warehouseId());
        }
        audit.publish(SecurityAuditEvent.of(
                actor, "PROCUREMENT", "PO_UPDATED", "PURCHASE_ORDER", Long.toString(id), "SUCCESS",
                "Updated draft PO-" + id + ".", meta));

        return assemble(findHeader(id));
    }

    @Transactional
    PurchaseOrder submit(long id, WarehouseScope scope) {
        String actor = scope.actor();
        Header current = lockHeader(id);
        requireOptionalWarehouseAccess(scope, current.warehouseId());

        if (current.status() != Status.DRAFT) {
            throw conflict("Only a DRAFT purchase order can be submitted.");
        }

        db.sql("""
                UPDATE purchase_orders
                SET status = 'SUBMITTED',
                    submitted_by = :actor,
                    updated_by = :actor
                WHERE id = :id AND status = 'DRAFT'
                """)
                .param("actor", actor)
                .param("id", id)
                .update();

        audit.publish(SecurityAuditEvent.of(
                actor, "PROCUREMENT", "PO_SUBMITTED", "PURCHASE_ORDER", Long.toString(id), "SUCCESS",
                "Submitted PO-" + id + " for approval.",
                current.warehouseId() != null ? Map.of("warehouseId", current.warehouseId()) : Map.of()));

        return assemble(findHeader(id));
    }

    @Transactional
    PurchaseOrder approve(long id, WarehouseScope scope) {
        String actor = scope.actor();
        Header current = lockHeader(id);
        requireOptionalWarehouseAccess(scope, current.warehouseId());

        if (current.status() != Status.SUBMITTED) {
            throw conflict("Only a SUBMITTED purchase order can be approved.");
        }

        if (actor == null || actor.equals(current.createdBy())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "The creator cannot approve their own purchase order."
            );
        }

        db.sql("""
                UPDATE purchase_orders
                SET status = 'APPROVED',
                    approved_by = :actor,
                    updated_by = :actor
                WHERE id = :id AND status = 'SUBMITTED'
                """)
                .param("actor", actor)
                .param("id", id)
                .update();

        audit.publish(SecurityAuditEvent.of(
                actor, "PROCUREMENT", "PO_APPROVED", "PURCHASE_ORDER", Long.toString(id), "SUCCESS",
                "Approved PO-" + id + ".",
                current.warehouseId() != null ? Map.of("warehouseId", current.warehouseId()) : Map.of()));

        return assemble(findHeader(id));
    }

    @Transactional
    PurchaseOrder cancel(long id, WarehouseScope scope) {
        String actor = scope.actor();
        Header current = lockHeader(id);
        requireOptionalWarehouseAccess(scope, current.warehouseId());

        if (current.status() != Status.DRAFT
                && current.status() != Status.SUBMITTED
                && current.status() != Status.APPROVED) {
            throw conflict(
                    "Only DRAFT, SUBMITTED or APPROVED orders can be cancelled."
            );
        }

        db.sql("""
                UPDATE purchase_orders
                SET status = 'CANCELLED',
                    cancelled_by = :actor,
                    updated_by = :actor
                WHERE id = :id
                """)
                .param("actor", actor)
                .param("id", id)
                .update();

        audit.publish(SecurityAuditEvent.of(
                actor, "PROCUREMENT", "PO_CANCELLED", "PURCHASE_ORDER", Long.toString(id), "SUCCESS",
                "Cancelled PO-" + id + ".",
                current.warehouseId() != null ? Map.of("warehouseId", current.warehouseId()) : Map.of()));

        return assemble(findHeader(id));
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportPdf(long id, WarehouseScope scope) {
        PurchaseOrder order = get(id, scope);
        return exports.pdfResponse("PO-" + id + ".pdf", buildOrderDoc(order), false);
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportExcel(long id, WarehouseScope scope) {
        PurchaseOrder order = get(id, scope);
        return exports.excelResponse("PO-" + id + ".xlsx", "PO-" + id, buildOrderDoc(order));
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportRegisterPdf(String search, String status, Long supplierId, WarehouseScope scope) {
        var orders = list(search, status, supplierId, scope);
        return exports.pdfResponse("purchase-orders-register.pdf", buildRegisterDoc(orders), true);
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportRegisterExcel(String search, String status, Long supplierId, WarehouseScope scope) {
        var orders = list(search, status, supplierId, scope);
        return exports.excelResponse("purchase-orders-register.xlsx", "Purchase Orders", buildRegisterDoc(orders));
    }

    private static void requireOptionalWarehouseAccess(WarehouseScope scope, Long warehouseId) {
        scope.requireNullableAccess(warehouseId, "Purchase order not found.");
    }

    private static void requireWritableWarehouseAccess(WarehouseScope scope, Long warehouseId) {
        if (warehouseId != null) {
            scope.requireAccess(warehouseId);
        } else if (!scope.all()) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Select an assigned warehouse (unassigned orders require warehouse.all).");
        }
    }

    private ReportDocument buildOrderDoc(PurchaseOrder order) {
        var meta = List.of(
                new MetaField("PO Number", "PO-" + order.id()),
                new MetaField("Supplier", order.supplierName()),
                new MetaField("Status", order.status().name().replace('_', ' ')),
                new MetaField("Destination Warehouse", order.warehouseName() == null ? "Unspecified" : order.warehouseName()),
                new MetaField("Expected Delivery", order.expectedDeliveryDate() == null ? "—" : order.expectedDeliveryDate().toString()),
                new MetaField("Created By", order.createdBy()),
                new MetaField("Approved By", order.approvedBy() == null ? "Pending" : order.approvedBy()),
                new MetaField("Promised Date", order.supplierPromisedDate() == null ? "—" : order.supplierPromisedDate().toString())
        );

        var rows = new ArrayList<List<Object>>();
        for (Line line : order.items()) {
            rows.add(List.of(
                    line.sku(),
                    line.productName(),
                    line.inventoryUnit(),
                    line.quantity(),
                    line.receivedQuantity(),
                    line.unitPrice(),
                    line.lineTotal()
            ));
        }

        var table = new TableSpec(
                List.of("SKU", "Material", "Unit", "Ordered", "Received", "Unit Price (INR)", "Line Total (INR)"),
                rows,
                new float[]{1.4f, 2.5f, 0.8f, 1.0f, 1.0f, 1.2f, 1.3f},
                new boolean[]{false, false, false, true, true, true, true}
        );

        var summary = List.of(
                new SummaryLine("Line Count", String.valueOf(order.items().size())),
                new SummaryLine("Order Total (INR)", order.totalAmount().setScale(2, RoundingMode.HALF_UP).toPlainString())
        );

        return new ReportDocument(
                "Purchase Order PO-" + order.id(),
                "Supplier procurement document",
                meta,
                table,
                summary,
                order.notes()
        );
    }

    private ReportDocument buildRegisterDoc(List<PurchaseOrder> orders) {
        var rows = new ArrayList<List<Object>>();
        BigDecimal total = BigDecimal.ZERO;
        for (PurchaseOrder o : orders) {
            total = total.add(o.totalAmount());
            rows.add(List.of(
                    "PO-" + o.id(),
                    o.supplierName(),
                    o.warehouseName() == null ? "—" : o.warehouseName(),
                    o.status().name().replace('_', ' '),
                    o.items().size(),
                    o.expectedDeliveryDate() == null ? "—" : o.expectedDeliveryDate().toString(),
                    o.totalAmount()
            ));
        }
        return new ReportDocument(
                "Purchase Orders Register",
                "Procurement order summary",
                List.of(new MetaField("Total Orders", String.valueOf(orders.size()))),
                new TableSpec(
                        List.of("PO Number", "Supplier", "Warehouse", "Status", "Items", "Expected Delivery", "Total (INR)"),
                        rows,
                        new float[]{1.0f, 2.2f, 1.6f, 1.3f, 0.7f, 1.2f, 1.3f},
                        new boolean[]{false, false, false, false, true, false, true}
                ),
                List.of(new SummaryLine("Combined Value (INR)", total.setScale(2, RoundingMode.HALF_UP).toPlainString())),
                null
        );
    }

    private PurchaseOrder assemble(Header header) {
        List<Line> items = db.sql("""
                SELECT poi.id, poi.variant_id,
                       poi.quantity, poi.received_quantity, poi.unit_price,
                       pv.sku, pv.size_system, pv.shoe_size,
                       pv.colour, pv.inventory_unit,
                       p.name AS product_name
                FROM purchase_order_items poi
                JOIN product_variants pv ON pv.id = poi.variant_id
                JOIN products p ON p.id = pv.product_id
                WHERE poi.purchase_order_id = :id
                ORDER BY poi.id
                """)
                .param("id", header.id())
                .query(LINE)
                .list();

        return new PurchaseOrder(
                header.id(),
                header.supplierId(),
                header.supplierName(),
                header.warehouseId(),
                header.warehouseName(),
                header.status(),
                header.totalAmount(),
                header.expectedDeliveryDate(),
                header.notes(),
                header.createdBy(),
                header.submittedBy(),
                header.approvedBy(),
                header.cancelledBy(),
                header.supplierAcknowledgedAt() == null ? null : header.supplierAcknowledgedAt().toInstant(),
                header.supplierPromisedDate(),
                header.supplierNotes(),
                header.createdAt().toInstant(),
                header.updatedAt().toInstant(),
                items
        );
    }

    private Header findHeader(long id) {
        return db.sql(SELECT_HEADER + " WHERE po.id = :id")
                .param("id", id)
                .query(HEADER)
                .optional()
                .orElseThrow(() -> notFound("Purchase order not found."));
    }

    private Header lockHeader(long id) {
        return db.sql(SELECT_HEADER + " WHERE po.id = :id FOR UPDATE")
                .param("id", id)
                .query(HEADER)
                .optional()
                .orElseThrow(() -> notFound("Purchase order not found."));
    }

    private void requireActiveSupplier(long supplierId) {
        String status = db.sql("SELECT status FROM suppliers WHERE id = :id")
                .param("id", supplierId)
                .query(String.class)
                .optional()
                .orElseThrow(() -> notFound("Supplier not found."));

        if (!"ACTIVE".equals(status)) {
            throw conflict("Purchase orders can only be created for active suppliers.");
        }
    }

    private void requireActiveWarehouse(Long warehouseId) {
        if (warehouseId == null) {
            return;
        }
        Boolean active = db.sql("SELECT active FROM warehouses WHERE id = :id")
                .param("id", warehouseId)
                .query(Boolean.class)
                .optional()
                .orElseThrow(() -> badRequest("Selected warehouse does not exist."));
        if (!Boolean.TRUE.equals(active)) {
            throw conflict("Purchase orders can only target active warehouses.");
        }
    }

    private void validateItems(List<LineInput> items) {
        Set<Long> variantIds = new HashSet<>();

        for (LineInput item : items) {
            if (!variantIds.add(item.variantId())) {
                throw badRequest("A product variant cannot appear more than once in an order.");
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
                throw conflict("Product variant " + item.variantId() + " is deactivated and cannot be added to a purchase order.");
            }
        }
    }

    private void insertItems(long orderId, List<LineInput> items) {
        for (LineInput item : items) {
            try {
                db.sql("""
                        INSERT INTO purchase_order_items
                            (purchase_order_id, variant_id, quantity, unit_price)
                        VALUES
                            (:orderId, :variantId, :quantity, :unitPrice)
                        """)
                        .param("orderId", orderId)
                        .param("variantId", item.variantId())
                        .param("quantity", item.quantity())
                        .param("unitPrice", item.unitPrice())
                        .update();

            } catch (DuplicateKeyException error) {
                throw conflict("A duplicate product variant was supplied.");
            }
        }
    }

    static BigDecimal calculateTotal(List<LineInput> items) {
        return items.stream()
                .map(item -> item.quantity().multiply(item.unitPrice()))
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
    }

    private static String cleanNote(String notes) {
        return (notes == null || notes.isBlank()) ? null : notes.strip();
    }

    private void requireDraft(Header header) {
        if (header.status() != Status.DRAFT) {
            throw conflict("Only DRAFT purchase orders can be edited.");
        }
    }

    private static ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}

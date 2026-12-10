package com.soledify.grn;

import static com.soledify.grn.GrnModels.*;

import com.soledify.audit.AuditEventPublisher;
import com.soledify.audit.SecurityAuditEvent;
import com.soledify.export.DocumentExportService;
import com.soledify.export.DocumentExportService.MetaField;
import com.soledify.export.DocumentExportService.ReportDocument;
import com.soledify.export.DocumentExportService.SummaryLine;
import com.soledify.export.DocumentExportService.TableSpec;
import com.soledify.inventory.InventoryModels;
import com.soledify.inventory.InventoryStockService;
import com.soledify.warehouse.WarehouseScope;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class GrnService {

    private final JdbcClient db;
    private final DocumentExportService exports;
    private final InventoryStockService stockService;
    private final AuditEventPublisher audit;

    GrnService(
            JdbcClient db,
            DocumentExportService exports,
            InventoryStockService stockService,
            AuditEventPublisher audit) {
        this.db = db;
        this.exports = exports;
        this.stockService = stockService;
        this.audit = audit;
    }

    private record GrnHeader(
            long id,
            String grnNumber,
            long purchaseOrderId,
            long warehouseId,
            String warehouseCode,
            String warehouseName,
            long locationId,
            String binCode,
            long supplierId,
            String supplierName,
            String supplierInvoiceNo,
            LocalDate receivedDate,
            Status status,
            String notes,
            String receivedBy,
            String postedBy,
            Timestamp postedAt,
            Timestamp createdAt
    ) {}

    private static final String SELECT_HEADER = """
            SELECT g.id, g.grn_number, g.purchase_order_id,
                   g.warehouse_id, w.code AS warehouse_code, w.name AS warehouse_name,
                   g.location_id, l.code AS bin_code,
                   g.supplier_id, s.company_name AS supplier_name,
                   g.supplier_invoice_no, g.received_date, g.status, g.notes,
                   g.received_by, g.posted_by, g.posted_at, g.created_at
            FROM goods_receipt_notes g
            JOIN warehouses w ON w.id = g.warehouse_id
            JOIN warehouse_locations l ON l.warehouse_id = g.warehouse_id AND l.id = g.location_id
            JOIN suppliers s ON s.id = g.supplier_id
            """;

    private static final RowMapper<GrnHeader> HEADER_MAPPER = (row, idx) -> new GrnHeader(
            row.getLong("id"),
            row.getString("grn_number"),
            row.getLong("purchase_order_id"),
            row.getLong("warehouse_id"),
            row.getString("warehouse_code"),
            row.getString("warehouse_name"),
            row.getLong("location_id"),
            row.getString("bin_code"),
            row.getLong("supplier_id"),
            row.getString("supplier_name"),
            row.getString("supplier_invoice_no"),
            row.getDate("received_date").toLocalDate(),
            Status.valueOf(row.getString("status")),
            row.getString("notes"),
            row.getString("received_by"),
            row.getString("posted_by"),
            row.getTimestamp("posted_at"),
            row.getTimestamp("created_at")
    );

    private static final RowMapper<GrnLine> LINE_MAPPER = (row, idx) -> {
        BigDecimal received = row.getBigDecimal("received_quantity");
        BigDecimal damaged = row.getBigDecimal("damaged_quantity");
        BigDecimal unitPrice = row.getBigDecimal("unit_price");
        BigDecimal accepted = received.add(damaged);
        return new GrnLine(
                row.getLong("id"),
                row.getLong("po_item_id"),
                row.getLong("variant_id"),
                row.getString("sku"),
                row.getString("product_name"),
                row.getString("inventory_unit"),
                row.getBigDecimal("ordered_quantity"),
                received,
                damaged,
                row.getBigDecimal("rejected_quantity"),
                unitPrice,
                accepted.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP),
                row.getString("remarks")
        );
    };

    @Transactional(readOnly = true)
    List<Grn> list(String search, String status, Long purchaseOrderId, Long warehouseId, WarehouseScope scope) {
        if (warehouseId != null) {
            scope.requireAccess(warehouseId);
        }
        var params = new HashMap<String, Object>(scope.parameters());
        params.put("search", search == null ? "" : search.strip());
        params.put("status", (status == null || status.isBlank()) ? null : status.strip().toUpperCase());
        params.put("poId", purchaseOrderId);
        params.put("warehouseId", warehouseId);

        return db.sql(SELECT_HEADER + """
                WHERE %s
                  AND (:status IS NULL OR g.status = :status)
                  AND (:poId IS NULL OR g.purchase_order_id = :poId)
                  AND (:warehouseId IS NULL OR g.warehouse_id = :warehouseId)
                  AND LOCATE(:search, CONCAT_WS(' ', g.grn_number, CONCAT('PO-', g.purchase_order_id), s.company_name, w.name, COALESCE(g.supplier_invoice_no, ''))) > 0
                ORDER BY g.created_at DESC, g.id DESC
                """.formatted(scope.condition("g.warehouse_id")))
                .params(params)
                .query(HEADER_MAPPER)
                .list()
                .stream()
                .map(this::assemble)
                .toList();
    }

    @Transactional(readOnly = true)
    Grn get(long id, WarehouseScope scope) {
        GrnHeader header = findHeader(id);
        scope.requireAccess(header.warehouseId());
        return assemble(header);
    }

    @Transactional(readOnly = true)
    List<WarehouseWithBins> warehousesWithBins(WarehouseScope scope) {
        record WhRow(long id, String code, String name) {}
        record BinRow(long warehouseId, long id, String code, String name) {}

        var warehouses = db.sql("SELECT id, code, name FROM warehouses WHERE active = TRUE AND "
                        + scope.condition("id") + " ORDER BY name, id")
                .params(scope.parameters())
                .query(WhRow.class).list();
        var binsByWh = db.sql("""
                SELECT warehouse_id, id, code, name
                FROM warehouse_locations
                WHERE kind = 'BIN'
                ORDER BY code, id
                """).query(BinRow.class).list().stream()
                .collect(Collectors.groupingBy(BinRow::warehouseId,
                        Collectors.mapping(b -> new BinOption(b.id(), b.code(), b.name()), Collectors.toList())));

        return warehouses.stream()
                .map(w -> new WarehouseWithBins(w.id(), w.code(), w.name(), binsByWh.getOrDefault(w.id(), List.of())))
                .toList();
    }

    @Transactional(readOnly = true)
    List<PendingPo> pendingPurchaseOrders(WarehouseScope scope) {
        record PoRow(long id, long supplierId, String supplierName, Long warehouseId, String status,
                     LocalDate expectedDeliveryDate, BigDecimal totalAmount) {}

        var pos = db.sql("""
                SELECT po.id, po.supplier_id, s.company_name AS supplier_name, po.warehouse_id,
                       po.status, po.expected_delivery_date, po.total_amount
                FROM purchase_orders po
                JOIN suppliers s ON s.id = po.supplier_id
                WHERE po.status IN ('APPROVED', 'PARTIALLY_RECEIVED')
                  AND %s
                ORDER BY po.id DESC
                """.formatted(scope.condition("po.warehouse_id")))
                .params(scope.parameters())
                .query((r, i) -> {
            var exp = r.getDate("expected_delivery_date");
            return new PoRow(
                    r.getLong("id"),
                    r.getLong("supplier_id"),
                    r.getString("supplier_name"),
                    r.getObject("warehouse_id", Long.class),
                    r.getString("status"),
                    exp == null ? null : exp.toLocalDate(),
                    r.getBigDecimal("total_amount")
            );
        }).list();

        return pos.stream().map(po -> {
            var lines = db.sql("""
                    SELECT poi.id AS po_item_id, poi.variant_id, pv.sku, p.name AS product_name,
                           pv.inventory_unit, poi.quantity, poi.received_quantity, poi.unit_price
                    FROM purchase_order_items poi
                    JOIN product_variants pv ON pv.id = poi.variant_id
                    JOIN products p ON p.id = pv.product_id
                    WHERE poi.purchase_order_id = :poId
                      AND poi.quantity > poi.received_quantity
                    ORDER BY poi.id
                    """).param("poId", po.id()).query((r, i) -> {
                BigDecimal ordered = r.getBigDecimal("quantity");
                BigDecimal received = r.getBigDecimal("received_quantity");
                return new PendingPoLine(
                        r.getLong("po_item_id"),
                        r.getLong("variant_id"),
                        r.getString("sku"),
                        r.getString("product_name"),
                        r.getString("inventory_unit"),
                        ordered,
                        received,
                        ordered.subtract(received),
                        r.getBigDecimal("unit_price")
                );
            }).list();
            return new PendingPo(
                    po.id(),
                    "PO-" + po.id(),
                    po.supplierId(),
                    po.supplierName(),
                    po.warehouseId(),
                    po.status(),
                    po.expectedDeliveryDate(),
                    po.totalAmount(),
                    lines
            );
        }).filter(po -> !po.items().isEmpty()).toList();
    }

    private record PoState(long id, long supplierId, Long warehouseId, String status) {}
    private record PoLineState(long id, long variantId, String unit, BigDecimal quantity,
                               BigDecimal receivedQuantity, BigDecimal unitPrice) {}

    @Transactional
    Grn create(GrnInput input, WarehouseScope scope) {
        String actor = scope.actor();
        scope.requireAccess(input.warehouseId());

        PoState po = db.sql("SELECT id, supplier_id, warehouse_id, status FROM purchase_orders WHERE id = :id FOR UPDATE")
                .param("id", input.purchaseOrderId())
                .query(PoState.class)
                .optional()
                .orElseThrow(() -> notFound("Purchase order not found."));
        scope.requireNullableAccess(po.warehouseId(), "Purchase order not found.");

        if (!"APPROVED".equals(po.status()) && !"PARTIALLY_RECEIVED".equals(po.status())) {
            throw conflict("GRNs can only be recorded against APPROVED or PARTIALLY_RECEIVED purchase orders.");
        }

        Boolean warehouseActive = db.sql("SELECT active FROM warehouses WHERE id = :id FOR UPDATE")
                .param("id", input.warehouseId())
                .query(Boolean.class)
                .optional()
                .orElseThrow(() -> badRequest("Selected warehouse does not exist."));
        if (!Boolean.TRUE.equals(warehouseActive)) {
            throw conflict("Receiving warehouse must be active.");
        }

        boolean validBin = db.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM warehouse_locations
                    WHERE warehouse_id = :whId AND id = :binId AND kind = 'BIN'
                )
                """).param("whId", input.warehouseId()).param("binId", input.locationId()).query(Boolean.class).single();
        if (!validBin) {
            throw badRequest("Choose a valid BIN location inside the receiving warehouse.");
        }

        var poLines = db.sql("""
                SELECT poi.id, poi.variant_id, pv.inventory_unit AS unit,
                       poi.quantity, poi.received_quantity, poi.unit_price
                FROM purchase_order_items poi
                JOIN product_variants pv ON pv.id = poi.variant_id
                WHERE poi.purchase_order_id = :poId
                FOR UPDATE
                """).param("poId", po.id()).query(PoLineState.class).list().stream()
                .collect(Collectors.toMap(PoLineState::id, l -> l));

        var seenPoItems = new HashSet<Long>();
        for (GrnLineInput line : input.items()) {
            if (!seenPoItems.add(line.poItemId())) {
                throw badRequest("Each purchase order item can only appear once in a GRN.");
            }
            PoLineState poLine = poLines.get(line.poItemId());
            if (poLine == null) {
                throw badRequest("Purchase order item " + line.poItemId() + " does not belong to this purchase order.");
            }
            BigDecimal totalAction = line.receivedQuantity().add(line.damagedQuantity()).add(line.rejectedQuantity());
            if (totalAction.signum() <= 0) {
                throw badRequest("Enter a positive received, damaged or rejected quantity for every GRN line.");
            }
            if ("each".equalsIgnoreCase(poLine.unit()) && (isFractional(line.receivedQuantity())
                    || isFractional(line.damagedQuantity()) || isFractional(line.rejectedQuantity()))) {
                throw badRequest("Materials measured in each must use whole units.");
            }
            BigDecimal accepted = line.receivedQuantity().add(line.damagedQuantity());
            BigDecimal remaining = poLine.quantity().subtract(poLine.receivedQuantity());
            if (accepted.compareTo(remaining) > 0) {
                throw conflict("Accepted quantity exceeds remaining open quantity for PO item " + line.poItemId() + ".");
            }
        }

        var key = new GeneratedKeyHolder();
        String tempNumber = "GRN-TMP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        db.sql("""
                INSERT INTO goods_receipt_notes
                    (grn_number, purchase_order_id, warehouse_id, location_id, supplier_id,
                     supplier_invoice_no, received_date, status, notes, received_by)
                VALUES
                    (:grnNumber, :poId, :whId, :locId, :supplierId,
                     :invoiceNo, :receivedDate, 'DRAFT', :notes, :actor)
                """)
                .param("grnNumber", tempNumber)
                .param("poId", po.id())
                .param("whId", input.warehouseId())
                .param("locId", input.locationId())
                .param("supplierId", po.supplierId())
                .param("invoiceNo", clean(input.supplierInvoiceNo()))
                .param("receivedDate", input.receivedDate())
                .param("notes", clean(input.notes()))
                .param("actor", actor)
                .update(key, "id");

        long grnId = key.getKey().longValue();
        String grnNumber = String.format("GRN-%05d", grnId);
        db.sql("UPDATE goods_receipt_notes SET grn_number = :num WHERE id = :id")
                .param("num", grnNumber).param("id", grnId).update();

        for (GrnLineInput line : input.items()) {
            PoLineState poLine = poLines.get(line.poItemId());
            db.sql("""
                    INSERT INTO goods_receipt_note_items
                        (grn_id, po_item_id, variant_id, ordered_quantity, received_quantity,
                         damaged_quantity, rejected_quantity, unit_price, remarks)
                    VALUES
                        (:grnId, :poItemId, :variantId, :ordered, :received, :damaged, :rejected, :unitPrice, :remarks)
                    """)
                    .param("grnId", grnId)
                    .param("poItemId", line.poItemId())
                    .param("variantId", poLine.variantId())
                    .param("ordered", poLine.quantity())
                    .param("received", line.receivedQuantity())
                    .param("damaged", line.damagedQuantity())
                    .param("rejected", line.rejectedQuantity())
                    .param("unitPrice", poLine.unitPrice())
                    .param("remarks", clean(line.remarks()))
                    .update();
        }

        boolean postNow = input.postImmediately() == null || input.postImmediately();
        if (postNow) {
            return post(grnId, scope);
        }
        audit.publish(SecurityAuditEvent.of(
                actor, "PROCUREMENT", "GRN_CREATED", "GRN", Long.toString(grnId), "SUCCESS",
                "Created draft GRN " + grnNumber + ".",
                Map.of("warehouseId", input.warehouseId(), "purchaseOrderId", po.id(), "grnNumber", grnNumber)));
        return assemble(findHeader(grnId));
    }

    @Transactional
    Grn post(long id, WarehouseScope scope) {
        String actor = scope.actor();
        GrnHeader grn = db.sql(SELECT_HEADER + " WHERE g.id = :id FOR UPDATE")
                .param("id", id)
                .query(HEADER_MAPPER)
                .optional()
                .orElseThrow(() -> notFound("GRN not found."));

        scope.requireAccess(grn.warehouseId());

        if (grn.status() != Status.DRAFT) {
            throw conflict("Only a DRAFT GRN can be posted.");
        }

        PoState po = db.sql("SELECT id, supplier_id, warehouse_id, status FROM purchase_orders WHERE id = :id FOR UPDATE")
                .param("id", grn.purchaseOrderId())
                .query(PoState.class)
                .single();

        if (!"APPROVED".equals(po.status()) && !"PARTIALLY_RECEIVED".equals(po.status())) {
            throw conflict("Purchase order is no longer open for receiving.");
        }

        Boolean warehouseActive = db.sql("SELECT active FROM warehouses WHERE id = :id FOR UPDATE")
                .param("id", grn.warehouseId())
                .query(Boolean.class)
                .optional()
                .orElseThrow(() -> badRequest("Receiving warehouse does not exist."));
        if (!Boolean.TRUE.equals(warehouseActive)) {
            throw conflict("Receiving warehouse must be active.");
        }

        boolean validBin = db.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM warehouse_locations
                    WHERE warehouse_id = :whId AND id = :binId AND kind = 'BIN'
                )
                """).param("whId", grn.warehouseId()).param("binId", grn.locationId()).query(Boolean.class).single();
        if (!validBin) {
            throw badRequest("Choose a valid BIN location inside the receiving warehouse.");
        }

        var poLines = db.sql("""
                SELECT poi.id, poi.variant_id, pv.inventory_unit AS unit,
                       poi.quantity, poi.received_quantity, poi.unit_price
                FROM purchase_order_items poi
                JOIN product_variants pv ON pv.id = poi.variant_id
                WHERE poi.purchase_order_id = :poId
                FOR UPDATE
                """).param("poId", po.id()).query(PoLineState.class).list().stream()
                .collect(Collectors.toMap(PoLineState::id, l -> l));

        List<GrnLine> items = fetchItems(id).stream()
                .sorted(Comparator.comparingLong(GrnLine::variantId).thenComparingLong(GrnLine::poItemId))
                .toList();
        for (GrnLine line : items) {
            PoLineState poLine = poLines.get(line.poItemId());
            if (poLine == null) {
                throw conflict("PO item " + line.poItemId() + " no longer exists on PO-" + po.id() + ".");
            }
            BigDecimal accepted = line.receivedQuantity().add(line.damagedQuantity());
            BigDecimal remaining = poLine.quantity().subtract(poLine.receivedQuantity());
            if (accepted.compareTo(remaining) > 0) {
                throw conflict("GRN exceeds remaining open quantity on PO item " + line.poItemId() + ".");
            }

            if (accepted.signum() > 0) {
                db.sql("""
                        UPDATE purchase_order_items
                        SET received_quantity = received_quantity + :accepted
                        WHERE id = :id
                        """)
                        .param("accepted", accepted)
                        .param("id", line.poItemId())
                        .update();

                // Delegate authoritative position initialization, locking, balances, and RECEIPT / GRN_DAMAGED movements to M1.
                stockService.receiveStock(new InventoryModels.ReceiptCommand(
                        grn.warehouseId(),
                        grn.locationId(),
                        line.variantId(),
                        line.receivedQuantity(),
                        line.damagedQuantity(),
                        InventoryModels.MovementType.RECEIPT,
                        line.unitPrice(),
                        BigDecimal.ZERO,
                        grn.grnNumber(),
                        actor,
                        "GRN",
                        grn.grnNumber(),
                        null,
                        "GRN:" + id + ":LINE:" + line.id()
                ));
            }
        }

        // Update PO status based on updated PO items
        Integer openLines = db.sql("""
                SELECT COUNT(*) FROM purchase_order_items
                WHERE purchase_order_id = :poId AND received_quantity < quantity
                """).param("poId", po.id()).query(Integer.class).single();
        Integer anyReceived = db.sql("""
                SELECT COUNT(*) FROM purchase_order_items
                WHERE purchase_order_id = :poId AND received_quantity > 0
                """).param("poId", po.id()).query(Integer.class).single();

        if (openLines == 0) {
            db.sql("UPDATE purchase_orders SET status = 'RECEIVED', updated_by = :actor WHERE id = :poId")
                    .param("actor", actor).param("poId", po.id()).update();
        } else if (anyReceived > 0) {
            db.sql("UPDATE purchase_orders SET status = 'PARTIALLY_RECEIVED', updated_by = :actor WHERE id = :poId")
                    .param("actor", actor).param("poId", po.id()).update();
        }

        db.sql("""
                UPDATE goods_receipt_notes
                SET status = 'POSTED', posted_by = :actor, posted_at = CURRENT_TIMESTAMP(6)
                WHERE id = :id
                """).param("actor", actor).param("id", id).update();

        db.sql("""
                INSERT INTO warehouse_activity (warehouse_id, action, actor, detail)
                VALUES (:whId, 'GRN_POSTED', :actor, :detail)
                """)
                .param("whId", grn.warehouseId())
                .param("actor", actor)
                .param("detail", "Posted " + grn.grnNumber() + " against PO-" + grn.purchaseOrderId() + ".")
                .update();

        audit.publish(SecurityAuditEvent.of(
                actor, "PROCUREMENT", "GRN_POSTED", "GRN", Long.toString(id), "SUCCESS",
                "Posted " + grn.grnNumber() + " against PO-" + grn.purchaseOrderId() + ".",
                Map.of("warehouseId", grn.warehouseId(), "purchaseOrderId", grn.purchaseOrderId(),
                        "grnNumber", grn.grnNumber(), "lineCount", items.size())));

        return assemble(findHeader(id));
    }

    @Transactional
    Grn cancel(long id, WarehouseScope scope) {
        String actor = scope.actor();
        GrnHeader grn = db.sql(SELECT_HEADER + " WHERE g.id = :id FOR UPDATE")
                .param("id", id)
                .query(HEADER_MAPPER)
                .optional()
                .orElseThrow(() -> notFound("GRN not found."));
        scope.requireAccess(grn.warehouseId());
        if (grn.status() != Status.DRAFT) {
            throw conflict("Only a DRAFT GRN can be cancelled.");
        }
        db.sql("UPDATE goods_receipt_notes SET status = 'CANCELLED' WHERE id = :id").param("id", id).update();
        audit.publish(SecurityAuditEvent.of(
                actor, "PROCUREMENT", "GRN_CANCELLED", "GRN", Long.toString(id), "SUCCESS",
                "Cancelled draft GRN " + grn.grnNumber() + ".",
                Map.of("warehouseId", grn.warehouseId(), "grnNumber", grn.grnNumber())));
        return assemble(findHeader(id));
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportPdf(long id, WarehouseScope scope) {
        Grn grn = get(id, scope);
        return exports.pdfResponse(grn.grnNumber() + ".pdf", buildDoc(grn), false);
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportExcel(long id, WarehouseScope scope) {
        Grn grn = get(id, scope);
        return exports.excelResponse(grn.grnNumber() + ".xlsx", grn.grnNumber(), buildDoc(grn));
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportRegisterExcel(String search, String status, Long poId, Long warehouseId, WarehouseScope scope) {
        var list = list(search, status, poId, warehouseId, scope);
        var rows = new ArrayList<List<Object>>();
        BigDecimal total = BigDecimal.ZERO;
        for (Grn g : list) {
            total = total.add(g.totalAcceptedValue());
            rows.add(List.of(
                    g.grnNumber(),
                    g.poNumber(),
                    g.supplierName(),
                    g.warehouseCode() + " · " + g.binCode(),
                    g.receivedDate().toString(),
                    g.status().name(),
                    g.supplierInvoiceNo() == null ? "—" : g.supplierInvoiceNo(),
                    g.totalAcceptedValue()
            ));
        }
        var doc = new ReportDocument(
                "Goods Receipt Notes Register",
                "Inbound procurement receiving log",
                List.of(new MetaField("GRN Count", String.valueOf(list.size()))),
                new TableSpec(
                        List.of("GRN Number", "PO Number", "Supplier", "Warehouse / Bin", "Received Date", "Status", "Supplier Invoice", "Accepted Value (INR)"),
                        rows
                ),
                List.of(new SummaryLine("Total Accepted Value (INR)", total.setScale(2, RoundingMode.HALF_UP).toPlainString())),
                null
        );
        return exports.excelResponse("grn-register.xlsx", "Goods Receipts", doc);
    }

    private ReportDocument buildDoc(Grn grn) {
        var meta = List.of(
                new MetaField("GRN Number", grn.grnNumber()),
                new MetaField("Purchase Order", grn.poNumber()),
                new MetaField("Supplier", grn.supplierName()),
                new MetaField("Warehouse & Bin", grn.warehouseName() + " (" + grn.binCode() + ")"),
                new MetaField("Received Date", grn.receivedDate().toString()),
                new MetaField("Status", grn.status().name()),
                new MetaField("Supplier Invoice", grn.supplierInvoiceNo() == null ? "—" : grn.supplierInvoiceNo()),
                new MetaField("Received By", grn.receivedBy())
        );
        var rows = new ArrayList<List<Object>>();
        for (GrnLine line : grn.items()) {
            rows.add(List.of(
                    line.sku(),
                    line.productName(),
                    line.orderedQuantity(),
                    line.receivedQuantity(),
                    line.damagedQuantity(),
                    line.rejectedQuantity(),
                    line.unitPrice(),
                    line.lineTotal()
            ));
        }
        return new ReportDocument(
                "Goods Receipt Note " + grn.grnNumber(),
                "Warehouse inbound inspection & stock receipt",
                meta,
                new TableSpec(
                        List.of("SKU", "Material", "Ordered", "Good", "Damaged", "Rejected", "Unit Price (INR)", "Accepted Value (INR)"),
                        rows,
                        new float[]{1.2f, 2.2f, 0.9f, 0.9f, 0.9f, 0.9f, 1.2f, 1.3f},
                        new boolean[]{false, false, true, true, true, true, true, true}
                ),
                List.of(new SummaryLine("Accepted Stock Value (INR)", grn.totalAcceptedValue().setScale(2, RoundingMode.HALF_UP).toPlainString())),
                grn.notes()
        );
    }

    private Grn assemble(GrnHeader h) {
        List<GrnLine> items = fetchItems(h.id());
        BigDecimal totalValue = items.stream()
                .map(GrnLine::lineTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        return new Grn(
                h.id(),
                h.grnNumber(),
                h.purchaseOrderId(),
                "PO-" + h.purchaseOrderId(),
                h.warehouseId(),
                h.warehouseCode(),
                h.warehouseName(),
                h.locationId(),
                h.binCode(),
                h.supplierId(),
                h.supplierName(),
                h.supplierInvoiceNo(),
                h.receivedDate(),
                h.status(),
                h.notes(),
                h.receivedBy(),
                h.postedBy(),
                h.postedAt() == null ? null : h.postedAt().toInstant(),
                h.createdAt().toInstant(),
                totalValue,
                items
        );
    }

    private List<GrnLine> fetchItems(long grnId) {
        return db.sql("""
                SELECT gi.id, gi.po_item_id, gi.variant_id, pv.sku, p.name AS product_name,
                       pv.inventory_unit, gi.ordered_quantity, gi.received_quantity,
                       gi.damaged_quantity, gi.rejected_quantity, gi.unit_price, gi.remarks
                FROM goods_receipt_note_items gi
                JOIN product_variants pv ON pv.id = gi.variant_id
                JOIN products p ON p.id = pv.product_id
                WHERE gi.grn_id = :grnId
                ORDER BY gi.id
                """).param("grnId", grnId).query(LINE_MAPPER).list();
    }

    private GrnHeader findHeader(long id) {
        return db.sql(SELECT_HEADER + " WHERE g.id = :id")
                .param("id", id)
                .query(HEADER_MAPPER)
                .optional()
                .orElseThrow(() -> notFound("GRN not found."));
    }

    private static boolean isFractional(BigDecimal value) {
        return value.stripTrailingZeros().scale() > 0;
    }

    private static String clean(String text) {
        return (text == null || text.isBlank()) ? null : text.strip();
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

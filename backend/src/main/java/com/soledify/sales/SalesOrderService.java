package com.soledify.sales;

import static com.soledify.sales.SalesModels.*;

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
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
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
class SalesOrderService {

    private final JdbcClient db;
    private final DocumentExportService exports;
    private final InventoryStockService stockService;
    private final AuditEventPublisher audit;

    SalesOrderService(
            JdbcClient db,
            DocumentExportService exports,
            InventoryStockService stockService,
            AuditEventPublisher audit) {
        this.db = db;
        this.exports = exports;
        this.stockService = stockService;
        this.audit = audit;
    }

    record EmployeeOption(String subject, String fullName, String department, String roleTitle) {}

    private record OrderHeader(
            long id,
            String orderNumber,
            long customerId,
            String customerCode,
            String customerName,
            Long quotationId,
            String quoteNumber,
            long warehouseId,
            String warehouseCode,
            String warehouseName,
            SalesOrderStatus status,
            LocalDate orderDate,
            LocalDate expectedDeliveryDate,
            BigDecimal subtotal,
            BigDecimal discountAmount,
            BigDecimal taxAmount,
            BigDecimal totalAmount,
            String shippingAddress,
            String notes,
            String salespersonSubject,
            String salespersonName,
            String confirmedBy,
            String cancelledBy,
            String createdBy,
            Timestamp createdAt,
            Timestamp updatedAt
    ) {}

    private static final String SELECT_HEADER = """
            SELECT so.id, so.order_number, so.customer_id, c.code AS customer_code, c.company_name AS customer_name,
                   so.quotation_id, q.quote_number,
                   so.warehouse_id, w.code AS warehouse_code, w.name AS warehouse_name,
                   so.status, so.order_date, so.expected_delivery_date,
                   so.subtotal, so.discount_amount, so.tax_amount, so.total_amount,
                   so.shipping_address, so.notes,
                   so.salesperson_subject, so.salesperson_name,
                   so.confirmed_by, so.cancelled_by, so.created_by,
                   so.created_at, so.updated_at
            FROM sales_orders so
            JOIN customers c ON c.id = so.customer_id
            LEFT JOIN quotations q ON q.id = so.quotation_id
            JOIN warehouses w ON w.id = so.warehouse_id
            """;

    private static final RowMapper<OrderHeader> HEADER_MAPPER = (row, idx) -> {
        Date exp = row.getDate("expected_delivery_date");
        return new OrderHeader(
                row.getLong("id"),
                row.getString("order_number"),
                row.getLong("customer_id"),
                row.getString("customer_code"),
                row.getString("customer_name"),
                row.getObject("quotation_id", Long.class),
                row.getString("quote_number"),
                row.getLong("warehouse_id"),
                row.getString("warehouse_code"),
                row.getString("warehouse_name"),
                SalesOrderStatus.valueOf(row.getString("status")),
                row.getDate("order_date").toLocalDate(),
                exp == null ? null : exp.toLocalDate(),
                row.getBigDecimal("subtotal"),
                row.getBigDecimal("discount_amount"),
                row.getBigDecimal("tax_amount"),
                row.getBigDecimal("total_amount"),
                row.getString("shipping_address"),
                row.getString("notes"),
                row.getString("salesperson_subject"),
                row.getString("salesperson_name"),
                row.getString("confirmed_by"),
                row.getString("cancelled_by"),
                row.getString("created_by"),
                row.getTimestamp("created_at"),
                row.getTimestamp("updated_at")
        );
    };

    private static final RowMapper<SalesOrderLine> LINE_MAPPER = (row, idx) -> {
        BigDecimal qty = row.getBigDecimal("quantity");
        BigDecimal fulfilled = row.getBigDecimal("fulfilled_quantity");
        return new SalesOrderLine(
                row.getLong("id"),
                row.getLong("variant_id"),
                row.getString("sku"),
                row.getString("product_name"),
                row.getString("inventory_unit"),
                qty,
                fulfilled,
                qty.subtract(fulfilled).max(BigDecimal.ZERO),
                row.getBigDecimal("unit_price"),
                row.getBigDecimal("discount_percent"),
                row.getBigDecimal("tax_percent"),
                row.getBigDecimal("line_total")
        );
    };

    @Transactional(readOnly = true)
    List<EmployeeOption> employees() {
        return db.sql("""
                SELECT e.subject,
                       COALESCE(u.display_name, e.full_name) AS full_name,
                       e.department,
                       e.role_title
                FROM employees e
                LEFT JOIN users u ON u.id = e.user_id
                WHERE COALESCE(u.active, e.active) = TRUE
                ORDER BY full_name
                """).query(EmployeeOption.class).list();
    }

    @Transactional(readOnly = true)
    List<SalesOrder> list(String search, String status, Long customerId, Long warehouseId, WarehouseScope scope) {
        if (warehouseId != null) {
            scope.requireAccess(warehouseId);
        }
        var params = new HashMap<String, Object>(scope.parameters());
        params.put("search", search == null ? "" : search.strip());
        params.put("status", (status == null || status.isBlank()) ? null : status.strip().toUpperCase());
        params.put("customerId", customerId);
        params.put("warehouseId", warehouseId);
        return db.sql(SELECT_HEADER + """
                WHERE %s
                  AND (:status IS NULL OR so.status = :status)
                  AND (:customerId IS NULL OR so.customer_id = :customerId)
                  AND (:warehouseId IS NULL OR so.warehouse_id = :warehouseId)
                  AND LOCATE(:search, CONCAT_WS(' ', so.order_number, c.code, c.company_name, w.name, so.salesperson_name, COALESCE(so.notes, ''))) > 0
                ORDER BY so.created_at DESC, so.id DESC
                """.formatted(scope.condition("so.warehouse_id")))
                .params(params)
                .query(HEADER_MAPPER)
                .list()
                .stream()
                .map(this::assemble)
                .toList();
    }

    @Transactional(readOnly = true)
    SalesOrder get(long id, WarehouseScope scope) {
        OrderHeader header = findHeader(id);
        scope.requireAccess(header.warehouseId());
        return assemble(header);
    }

    @Transactional
    SalesOrder create(SalesOrderInput input, WarehouseScope scope) {
        scope.requireAccess(input.warehouseId());
        return createInternal(input, null, scope.actor());
    }

    @Transactional
    SalesOrder createFromQuotation(SalesOrderInput input, long quotationId, String actor) {
        return createInternal(input, quotationId, actor);
    }

    private SalesOrder createInternal(SalesOrderInput input, Long quotationId, String actor) {
        requireActiveCustomer(input.customerId());
        requireActiveWarehouse(input.warehouseId());
        validateItems(input.items());

        SalesMath.Totals totals = SalesMath.totals(input.items());
        var key = new GeneratedKeyHolder();
        String temp = "SO-TMP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String salespersonSubject = (input.salespersonSubject() == null || input.salespersonSubject().isBlank())
                ? actor : input.salespersonSubject().strip();
        String salespersonName = resolveSalespersonName(salespersonSubject, input.salespersonName());

        db.sql("""
                INSERT INTO sales_orders
                    (order_number, customer_id, quotation_id, warehouse_id, status, order_date,
                     expected_delivery_date, subtotal, discount_amount, tax_amount, total_amount,
                     shipping_address, notes, salesperson_subject, salesperson_name, created_by, updated_by)
                VALUES
                    (:num, :customerId, :quoteId, :whId, 'DRAFT', :orderDate,
                     :expDate, :subtotal, :discount, :tax, :total,
                     :address, :notes, :spSub, :spName, :actor, :actor)
                """)
                .param("num", temp)
                .param("customerId", input.customerId())
                .param("quoteId", quotationId)
                .param("whId", input.warehouseId())
                .param("orderDate", input.orderDate())
                .param("expDate", input.expectedDeliveryDate())
                .param("subtotal", totals.subtotal())
                .param("discount", totals.discountAmount())
                .param("tax", totals.taxAmount())
                .param("total", totals.totalAmount())
                .param("address", clean(input.shippingAddress()))
                .param("notes", clean(input.notes()))
                .param("spSub", salespersonSubject)
                .param("spName", salespersonName)
                .param("actor", actor)
                .update(key, "id");

        long id = key.getKey().longValue();
        String orderNumber = String.format("SO-%05d", id);
        db.sql("UPDATE sales_orders SET order_number = :num WHERE id = :id")
                .param("num", orderNumber)
                .param("id", id)
                .update();

        insertItems(id, input.items());
        audit.publish(SecurityAuditEvent.of(
                actor, "SALES", "SALES_ORDER_CREATED", "SALES_ORDER", Long.toString(id), "SUCCESS",
                "Created sales order " + orderNumber + ".",
                Map.of("warehouseId", input.warehouseId(), "customerId", input.customerId(), "orderNumber", orderNumber)));
        return assemble(findHeader(id));
    }

    @Transactional
    SalesOrder update(long id, SalesOrderInput input, WarehouseScope scope) {
        String actor = scope.actor();
        OrderHeader current = lockHeader(id);
        scope.requireAccess(current.warehouseId());
        scope.requireAccess(input.warehouseId());
        if (current.status() != SalesOrderStatus.DRAFT) {
            throw conflict("Only DRAFT sales orders can be edited.");
        }
        requireActiveCustomer(input.customerId());
        requireActiveWarehouse(input.warehouseId());
        validateItems(input.items());

        SalesMath.Totals totals = SalesMath.totals(input.items());
        String salespersonSubject = (input.salespersonSubject() == null || input.salespersonSubject().isBlank())
                ? current.salespersonSubject() : input.salespersonSubject().strip();
        String salespersonName = resolveSalespersonName(salespersonSubject, input.salespersonName());

        db.sql("""
                UPDATE sales_orders
                SET customer_id = :customerId, warehouse_id = :whId, order_date = :orderDate,
                    expected_delivery_date = :expDate, subtotal = :subtotal, discount_amount = :discount,
                    tax_amount = :tax, total_amount = :total, shipping_address = :address, notes = :notes,
                    salesperson_subject = :spSub, salesperson_name = :spName, updated_by = :actor
                WHERE id = :id
                """)
                .param("customerId", input.customerId())
                .param("whId", input.warehouseId())
                .param("orderDate", input.orderDate())
                .param("expDate", input.expectedDeliveryDate())
                .param("subtotal", totals.subtotal())
                .param("discount", totals.discountAmount())
                .param("tax", totals.taxAmount())
                .param("total", totals.totalAmount())
                .param("address", clean(input.shippingAddress()))
                .param("notes", clean(input.notes()))
                .param("spSub", salespersonSubject)
                .param("spName", salespersonName)
                .param("actor", actor)
                .param("id", id)
                .update();

        db.sql("DELETE FROM sales_order_items WHERE sales_order_id = :id").param("id", id).update();
        insertItems(id, input.items());
        audit.publish(SecurityAuditEvent.of(
                actor, "SALES", "SALES_ORDER_UPDATED", "SALES_ORDER", Long.toString(id), "SUCCESS",
                "Updated draft sales order " + current.orderNumber() + ".",
                Map.of("warehouseId", input.warehouseId(), "orderNumber", current.orderNumber())));
        return assemble(findHeader(id));
    }

    private record PosStock(long id, BigDecimal available) {}

    @Transactional
    SalesOrder confirm(long id, WarehouseScope scope) {
        String actor = scope.actor();
        OrderHeader order = lockHeader(id);
        scope.requireAccess(order.warehouseId());
        if (order.status() != SalesOrderStatus.DRAFT) {
            throw conflict("Only DRAFT sales orders can be confirmed.");
        }
        requireActiveWarehouseForUpdate(order.warehouseId());

        List<SalesOrderLine> lines = fetchLinesForUpdate(id);
        List<Long> variantIds = lines.stream().map(SalesOrderLine::variantId).distinct().sorted().toList();
        if (!variantIds.isEmpty()) {
            // Acquire all candidate inventory position locks in strictly ascending id order after the warehouse lock.
            db.sql("""
                    SELECT id
                    FROM warehouse_inventory_positions
                    WHERE warehouse_id = :whId
                      AND variant_id IN (:variantIds)
                      AND (physical - unavailable - reserved) > 0
                    ORDER BY id ASC
                    FOR UPDATE
                    """)
                    .param("whId", order.warehouseId())
                    .param("variantIds", variantIds)
                    .query(Long.class)
                    .list();
        }

        for (SalesOrderLine line : lines) {
            if ("each".equalsIgnoreCase(line.inventoryUnit()) && line.quantity().stripTrailingZeros().scale() > 0) {
                throw badRequest("SKU " + line.sku() + " is measured in each and requires whole units.");
            }
            var positions = db.sql("""
                    SELECT id, (physical - unavailable - reserved) AS available
                    FROM warehouse_inventory_positions
                    WHERE warehouse_id = :whId AND variant_id = :variantId
                      AND (physical - unavailable - reserved) > 0
                    ORDER BY id ASC
                    FOR UPDATE
                    """)
                    .param("whId", order.warehouseId())
                    .param("variantId", line.variantId())
                    .query(PosStock.class)
                    .list();

            BigDecimal totalAvailable = positions.stream()
                    .map(PosStock::available)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            if (totalAvailable.compareTo(line.quantity()) < 0) {
                throw conflict("Insufficient available stock in " + order.warehouseName() + " for "
                        + line.sku() + " (needed " + line.quantity() + ", available " + totalAvailable + ").");
            }

            BigDecimal remaining = line.quantity();
            for (PosStock pos : positions) {
                if (remaining.signum() <= 0) break;
                BigDecimal take = remaining.min(pos.available());
                // M2 commercial sales orders reserve stock via M1 InventoryStockService without inflating outgoing.
                stockService.reserveStock(new InventoryModels.ReserveCommand(pos.id(), take, actor));
                db.sql("""
                        INSERT INTO sales_order_allocations (sales_order_item_id, position_id, quantity, shipped_quantity)
                        VALUES (:itemId, :posId, :qty, 0)
                        """)
                        .param("itemId", line.id())
                        .param("posId", pos.id())
                        .param("qty", take)
                        .update();
                remaining = remaining.subtract(take);
            }
        }

        db.sql("""
                UPDATE sales_orders
                SET status = 'CONFIRMED', confirmed_by = :actor, updated_by = :actor
                WHERE id = :id
                """).param("actor", actor).param("id", id).update();

        audit.publish(SecurityAuditEvent.of(
                actor, "SALES", "SALES_ORDER_CONFIRMED", "SALES_ORDER", Long.toString(id), "SUCCESS",
                "Confirmed sales order " + order.orderNumber() + " and reserved stock.",
                Map.of("warehouseId", order.warehouseId(), "orderNumber", order.orderNumber())));

        return assemble(findHeader(id));
    }

    private record AllocRow(long id, long positionId, BigDecimal quantity, BigDecimal shippedQuantity) {}

    @Transactional
    SalesOrder ship(long id, ShipInput input, WarehouseScope scope) {
        String actor = scope.actor();
        OrderHeader order = lockHeader(id);
        scope.requireAccess(order.warehouseId());
        if (order.status() != SalesOrderStatus.CONFIRMED && order.status() != SalesOrderStatus.PARTIALLY_SHIPPED) {
            throw conflict("Only CONFIRMED or PARTIALLY_SHIPPED sales orders can be shipped.");
        }
        requireActiveWarehouseForUpdate(order.warehouseId());

        var linesById = fetchLinesForUpdate(id).stream()
                .collect(Collectors.toMap(SalesOrderLine::id, l -> l));

        var seenItems = new HashSet<Long>();
        for (ShipLineInput reqLine : input.items()) {
            if (!seenItems.add(reqLine.salesOrderItemId())) {
                throw badRequest("Each sales order item can only appear once in a shipment.");
            }
            SalesOrderLine item = linesById.get(reqLine.salesOrderItemId());
            if (item == null) {
                throw badRequest("Sales order item " + reqLine.salesOrderItemId() + " does not belong to this order.");
            }
            if ("each".equalsIgnoreCase(item.inventoryUnit()) && reqLine.quantity().stripTrailingZeros().scale() > 0) {
                throw badRequest("SKU " + item.sku() + " is measured in each and requires whole units.");
            }
            if (reqLine.quantity().compareTo(item.remainingQuantity()) > 0) {
                throw conflict("Shipment quantity exceeds remaining quantity for SKU " + item.sku() + ".");
            }
        }

        // Pre-lock open allocations and their inventory positions in ascending position_id order to prevent deadlocks.
        var preLockedPosIds = db.sql("""
                SELECT DISTINCT a.position_id
                FROM sales_order_allocations a
                JOIN sales_order_items soi ON soi.id = a.sales_order_item_id
                WHERE soi.sales_order_id = :orderId AND a.quantity > a.shipped_quantity
                ORDER BY a.position_id ASC
                """).param("orderId", id).query(Long.class).list();
        if (!preLockedPosIds.isEmpty()) {
            db.sql("""
                    SELECT id
                    FROM warehouse_inventory_positions
                    WHERE warehouse_id = :whId AND id IN (:posIds)
                    ORDER BY id ASC
                    FOR UPDATE
                    """)
                    .param("whId", order.warehouseId())
                    .param("posIds", preLockedPosIds)
                    .query(Long.class)
                    .list();
        }

        String ref = (input.reference() == null || input.reference().isBlank())
                ? order.orderNumber()
                : order.orderNumber() + " · " + input.reference().strip();
        if (ref.length() > 120) {
            ref = ref.substring(0, 120);
        }

        for (ShipLineInput reqLine : input.items()) {
            BigDecimal toShip = reqLine.quantity();
            var allocations = db.sql("""
                    SELECT id, position_id, quantity, shipped_quantity
                    FROM sales_order_allocations
                    WHERE sales_order_item_id = :itemId AND quantity > shipped_quantity
                    ORDER BY position_id ASC, id ASC
                    FOR UPDATE
                    """).param("itemId", reqLine.salesOrderItemId()).query(AllocRow.class).list();

            BigDecimal remainingToShip = toShip;
            for (AllocRow alloc : allocations) {
                if (remainingToShip.signum() <= 0) break;
                BigDecimal allocRemaining = alloc.quantity().subtract(alloc.shippedQuantity());
                BigDecimal take = remainingToShip.min(allocRemaining);

                stockService.consumeReservedStock(new InventoryModels.ConsumeReservedCommand(
                        alloc.positionId(),
                        take,
                        InventoryModels.MovementType.SALE,
                        ref,
                        actor
                ));

                db.sql("""
                        UPDATE sales_order_allocations
                        SET shipped_quantity = shipped_quantity + :qty
                        WHERE id = :allocId
                        """).param("qty", take).param("allocId", alloc.id()).update();

                remainingToShip = remainingToShip.subtract(take);
            }

            if (remainingToShip.signum() > 0) {
                throw conflict("Reserved allocation is insufficient to complete shipment.");
            }

            db.sql("""
                    UPDATE sales_order_items
                    SET fulfilled_quantity = fulfilled_quantity + :qty
                    WHERE id = :itemId
                    """).param("qty", toShip).param("itemId", reqLine.salesOrderItemId()).update();
        }

        Integer unfulfilled = db.sql("""
                SELECT COUNT(*) FROM sales_order_items
                WHERE sales_order_id = :id AND fulfilled_quantity < quantity
                """).param("id", id).query(Integer.class).single();

        SalesOrderStatus nextStatus = (unfulfilled == 0) ? SalesOrderStatus.SHIPPED : SalesOrderStatus.PARTIALLY_SHIPPED;
        db.sql("UPDATE sales_orders SET status = :status, updated_by = :actor WHERE id = :id")
                .param("status", nextStatus.name())
                .param("actor", actor)
                .param("id", id)
                .update();

        db.sql("""
                INSERT INTO warehouse_activity (warehouse_id, action, actor, detail)
                VALUES (:whId, 'SALES_ORDER_SHIPPED', :actor, :detail)
                """)
                .param("whId", order.warehouseId())
                .param("actor", actor)
                .param("detail", "Shipped items for " + order.orderNumber() + " (" + nextStatus.name() + ").")
                .update();

        audit.publish(SecurityAuditEvent.of(
                actor, "SALES", "SALES_ORDER_SHIPPED", "SALES_ORDER", Long.toString(id), "SUCCESS",
                "Shipped " + order.orderNumber() + " -> " + nextStatus.name() + ".",
                Map.of("warehouseId", order.warehouseId(), "orderNumber", order.orderNumber(),
                        "status", nextStatus.name(), "reference", ref)));

        return assemble(findHeader(id));
    }

    @Transactional
    SalesOrder deliver(long id, WarehouseScope scope) {
        String actor = scope.actor();
        OrderHeader order = lockHeader(id);
        scope.requireAccess(order.warehouseId());
        if (order.status() != SalesOrderStatus.SHIPPED) {
            throw conflict("Only a fully SHIPPED sales order can be marked DELIVERED.");
        }
        db.sql("UPDATE sales_orders SET status = 'DELIVERED', updated_by = :actor WHERE id = :id")
                .param("actor", actor).param("id", id).update();
        audit.publish(SecurityAuditEvent.of(
                actor, "SALES", "SALES_ORDER_DELIVERED", "SALES_ORDER", Long.toString(id), "SUCCESS",
                "Marked sales order " + order.orderNumber() + " as DELIVERED.",
                Map.of("warehouseId", order.warehouseId(), "orderNumber", order.orderNumber())));
        return assemble(findHeader(id));
    }

    @Transactional
    SalesOrder cancel(long id, WarehouseScope scope) {
        String actor = scope.actor();
        OrderHeader order = lockHeader(id);
        scope.requireAccess(order.warehouseId());
        if (order.status() != SalesOrderStatus.DRAFT
                && order.status() != SalesOrderStatus.CONFIRMED
                && order.status() != SalesOrderStatus.PARTIALLY_SHIPPED) {
            throw conflict("Only DRAFT, CONFIRMED, or PARTIALLY_SHIPPED sales orders can be cancelled.");
        }

        if (order.status() == SalesOrderStatus.CONFIRMED || order.status() == SalesOrderStatus.PARTIALLY_SHIPPED) {
            // Lock warehouse first (without requiring active) to keep warehouse->position lock order consistent.
            db.sql("SELECT id FROM warehouses WHERE id = :id FOR UPDATE")
                    .param("id", order.warehouseId()).query(Long.class).optional();
            var allocs = db.sql("""
                    SELECT a.id, a.position_id, a.quantity, a.shipped_quantity
                    FROM sales_order_allocations a
                    JOIN sales_order_items soi ON soi.id = a.sales_order_item_id
                    WHERE soi.sales_order_id = :orderId
                    ORDER BY a.position_id ASC, a.id ASC
                    FOR UPDATE
                    """).param("orderId", id).query(AllocRow.class).list();

            for (AllocRow alloc : allocs) {
                BigDecimal release = alloc.quantity().subtract(alloc.shippedQuantity());
                if (release.signum() > 0) {
                    stockService.reserveStock(new InventoryModels.ReserveCommand(
                            alloc.positionId(),
                            release.negate(),
                            actor
                    ));
                }
            }

            // Preserve already-shipped allocation rows while releasing all remaining unshipped allocations.
            db.sql("""
                    UPDATE sales_order_allocations a
                    JOIN sales_order_items soi ON soi.id = a.sales_order_item_id
                    SET a.quantity = a.shipped_quantity
                    WHERE soi.sales_order_id = :orderId AND a.shipped_quantity > 0
                    """).param("orderId", id).update();
            db.sql("""
                    DELETE a FROM sales_order_allocations a
                    JOIN sales_order_items soi ON soi.id = a.sales_order_item_id
                    WHERE soi.sales_order_id = :orderId AND a.shipped_quantity = 0
                    """).param("orderId", id).update();
        }

        db.sql("""
                UPDATE sales_orders
                SET status = 'CANCELLED', cancelled_by = :actor, updated_by = :actor
                WHERE id = :id
                """).param("actor", actor).param("id", id).update();

        audit.publish(SecurityAuditEvent.of(
                actor, "SALES", "SALES_ORDER_CANCELLED", "SALES_ORDER", Long.toString(id), "SUCCESS",
                "Cancelled sales order " + order.orderNumber() + ".",
                Map.of("warehouseId", order.warehouseId(), "orderNumber", order.orderNumber())));

        return assemble(findHeader(id));
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportPdf(long id, WarehouseScope scope) {
        SalesOrder o = get(id, scope);
        return exports.pdfResponse(o.orderNumber() + ".pdf", buildDoc(o), false);
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportExcel(long id, WarehouseScope scope) {
        SalesOrder o = get(id, scope);
        return exports.excelResponse(o.orderNumber() + ".xlsx", o.orderNumber(), buildDoc(o));
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportRegisterPdf(
            String search, String status, Long customerId, Long warehouseId, WarehouseScope scope) {
        return exports.pdfResponse("sales-orders-register.pdf",
                buildRegisterDoc(list(search, status, customerId, warehouseId, scope)), true);
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportRegisterExcel(
            String search, String status, Long customerId, Long warehouseId, WarehouseScope scope) {
        return exports.excelResponse("sales-orders-register.xlsx", "Sales Orders",
                buildRegisterDoc(list(search, status, customerId, warehouseId, scope)));
    }

    private ReportDocument buildDoc(SalesOrder o) {
        var meta = List.of(
                new MetaField("Order Number", o.orderNumber()),
                new MetaField("Customer", o.customerName() + " (" + o.customerCode() + ")"),
                new MetaField("Warehouse", o.warehouseName() + " (" + o.warehouseCode() + ")"),
                new MetaField("Status", o.status().name().replace('_', ' ')),
                new MetaField("Order Date", o.orderDate().toString()),
                new MetaField("Expected Delivery", o.expectedDeliveryDate() == null ? "—" : o.expectedDeliveryDate().toString()),
                new MetaField("Salesperson", o.salespersonName()),
                new MetaField("Shipping Address", o.shippingAddress() == null ? "—" : o.shippingAddress())
        );
        var rows = new ArrayList<List<Object>>();
        for (SalesOrderLine line : o.items()) {
            rows.add(List.of(
                    line.sku(),
                    line.productName(),
                    line.quantity(),
                    line.fulfilledQuantity(),
                    line.unitPrice(),
                    line.discountPercent(),
                    line.taxPercent(),
                    line.lineTotal()
            ));
        }
        return new ReportDocument(
                "Sales Order " + o.orderNumber(),
                "Commercial customer order & fulfillment summary",
                meta,
                new TableSpec(
                        List.of("SKU", "Material", "Ordered", "Shipped", "Unit Price", "Disc %", "Tax %", "Line Total (INR)"),
                        rows,
                        new float[]{1.1f, 2.2f, 0.8f, 0.8f, 1.1f, 0.7f, 0.7f, 1.3f},
                        new boolean[]{false, false, true, true, true, true, true, true}
                ),
                List.of(
                        new SummaryLine("Subtotal (INR)", o.subtotal().toPlainString()),
                        new SummaryLine("Discount (INR)", o.discountAmount().toPlainString()),
                        new SummaryLine("Tax (INR)", o.taxAmount().toPlainString()),
                        new SummaryLine("Order Total (INR)", o.totalAmount().toPlainString())
                ),
                o.notes()
        );
    }

    private ReportDocument buildRegisterDoc(List<SalesOrder> orders) {
        var rows = new ArrayList<List<Object>>();
        BigDecimal total = BigDecimal.ZERO;
        for (SalesOrder o : orders) {
            total = total.add(o.totalAmount());
            rows.add(List.of(
                    o.orderNumber(),
                    o.customerName(),
                    o.warehouseCode(),
                    o.salespersonName(),
                    o.orderDate().toString(),
                    o.status().name().replace('_', ' '),
                    o.totalAmount()
            ));
        }
        return new ReportDocument(
                "Sales Orders Register",
                "Commercial sales orders overview",
                List.of(new MetaField("Total Orders", String.valueOf(orders.size()))),
                new TableSpec(
                        List.of("Order No", "Customer", "Warehouse", "Salesperson", "Order Date", "Status", "Total (INR)"),
                        rows
                ),
                List.of(new SummaryLine("Combined Sales Value (INR)", total.setScale(2, RoundingMode.HALF_UP).toPlainString())),
                null
        );
    }

    private SalesOrder assemble(OrderHeader h) {
        return new SalesOrder(
                h.id(),
                h.orderNumber(),
                h.customerId(),
                h.customerCode(),
                h.customerName(),
                h.quotationId(),
                h.quoteNumber(),
                h.warehouseId(),
                h.warehouseCode(),
                h.warehouseName(),
                h.status(),
                h.orderDate(),
                h.expectedDeliveryDate(),
                h.subtotal(),
                h.discountAmount(),
                h.taxAmount(),
                h.totalAmount(),
                h.shippingAddress(),
                h.notes(),
                h.salespersonSubject(),
                h.salespersonName(),
                h.confirmedBy(),
                h.cancelledBy(),
                h.createdBy(),
                h.createdAt().toInstant(),
                h.updatedAt().toInstant(),
                fetchLines(h.id())
        );
    }

    private List<SalesOrderLine> fetchLines(long id) {
        return db.sql("""
                SELECT soi.id, soi.variant_id, pv.sku, p.name AS product_name, pv.inventory_unit,
                       soi.quantity, soi.fulfilled_quantity, soi.unit_price,
                       soi.discount_percent, soi.tax_percent, soi.line_total
                FROM sales_order_items soi
                JOIN product_variants pv ON pv.id = soi.variant_id
                JOIN products p ON p.id = pv.product_id
                WHERE soi.sales_order_id = :id
                ORDER BY soi.id
                """).param("id", id).query(LINE_MAPPER).list();
    }

    private List<SalesOrderLine> fetchLinesForUpdate(long id) {
        return db.sql("""
                SELECT soi.id, soi.variant_id, pv.sku, p.name AS product_name, pv.inventory_unit,
                       soi.quantity, soi.fulfilled_quantity, soi.unit_price,
                       soi.discount_percent, soi.tax_percent, soi.line_total
                FROM sales_order_items soi
                JOIN product_variants pv ON pv.id = soi.variant_id
                JOIN products p ON p.id = pv.product_id
                WHERE soi.sales_order_id = :id
                ORDER BY soi.id
                FOR UPDATE
                """).param("id", id).query(LINE_MAPPER).list();
    }

    private OrderHeader findHeader(long id) {
        return db.sql(SELECT_HEADER + " WHERE so.id = :id")
                .param("id", id).query(HEADER_MAPPER).optional()
                .orElseThrow(() -> notFound("Sales order not found."));
    }

    private OrderHeader lockHeader(long id) {
        return db.sql(SELECT_HEADER + " WHERE so.id = :id FOR UPDATE")
                .param("id", id).query(HEADER_MAPPER).optional()
                .orElseThrow(() -> notFound("Sales order not found."));
    }

    private void requireActiveCustomer(long customerId) {
        String status = db.sql("SELECT status FROM customers WHERE id = :id")
                .param("id", customerId).query(String.class).optional()
                .orElseThrow(() -> notFound("Customer not found."));
        if (!"ACTIVE".equals(status)) {
            throw conflict("Sales orders can only be created for active customers.");
        }
    }

    private void requireActiveWarehouse(long warehouseId) {
        Boolean active = db.sql("SELECT active FROM warehouses WHERE id = :id")
                .param("id", warehouseId).query(Boolean.class).optional()
                .orElseThrow(() -> badRequest("Selected warehouse does not exist."));
        if (!Boolean.TRUE.equals(active)) {
            throw conflict("Selected warehouse must be active.");
        }
    }

    private void requireActiveWarehouseForUpdate(long warehouseId) {
        Boolean active = db.sql("SELECT active FROM warehouses WHERE id = :id FOR UPDATE")
                .param("id", warehouseId).query(Boolean.class).optional()
                .orElseThrow(() -> notFound("Warehouse not found."));
        if (!Boolean.TRUE.equals(active)) {
            throw conflict("Warehouse must be active.");
        }
    }

    private String resolveSalespersonName(String subject, String explicitName) {
        if (explicitName != null && !explicitName.isBlank()) {
            return explicitName.strip();
        }
        return db.sql("""
                SELECT COALESCE(u.display_name, e.full_name)
                FROM employees e
                LEFT JOIN users u ON u.id = e.user_id
                WHERE e.subject = :sub
                """)
                .param("sub", subject)
                .query(String.class)
                .optional()
                .orElse(subject);
    }

    private void validateItems(List<LineInput> items) {
        var seen = new HashSet<Long>();
        for (LineInput item : items) {
            if (!seen.add(item.variantId())) {
                throw badRequest("Each product variant can only appear once in a sales order.");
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
                throw conflict("Product variant " + item.variantId() + " is deactivated and cannot be ordered.");
            }
        }
    }

    private void insertItems(long orderId, List<LineInput> items) {
        for (LineInput item : items) {
            SalesMath.LineBreakdown b = SalesMath.line(item);
            db.sql("""
                    INSERT INTO sales_order_items
                        (sales_order_id, variant_id, quantity, unit_price, discount_percent, tax_percent, line_total)
                    VALUES
                        (:orderId, :variantId, :qty, :price, :disc, :tax, :total)
                    """)
                    .param("orderId", orderId)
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

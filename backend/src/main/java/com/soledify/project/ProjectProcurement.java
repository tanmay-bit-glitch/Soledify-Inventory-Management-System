package com.soledify.project;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class ProjectProcurement {
    private static final String DELIVERY_DATE = "COALESCE(po.supplier_promised_date, po.expected_delivery_date)";
    private static final String OPEN_DELIVERIES = """
            po.status IN ('APPROVED', 'PARTIALLY_RECEIVED')
            AND item.quantity > item.received_quantity
            AND po.warehouse_id IN (:sites)
            AND
            """ + DELIVERY_DATE + " IS NOT NULL";

    record Delivery(long orderId, String warehouseCode, String warehouseName,
            LocalDate deliveryDate, BigDecimal outstanding) {}

    private final JdbcClient db;

    ProjectProcurement(JdbcClient db) {
        this.db = db;
    }

    List<Delivery> deliveries(long variantId, Long warehouseId, List<Long> sites) {
        if (sites.isEmpty()) return List.of();
        return db.sql("""
                SELECT po.id AS order_id, w.code AS warehouse_code, w.name AS warehouse_name,
                    %s AS delivery_date, SUM(item.quantity-item.received_quantity) AS outstanding
                FROM purchase_orders po
                JOIN purchase_order_items item ON item.purchase_order_id=po.id
                JOIN warehouses w ON w.id=po.warehouse_id
                WHERE %s AND item.variant_id=:variant
                    AND (:warehouse IS NULL OR po.warehouse_id=:warehouse)
                GROUP BY po.id, w.code, w.name, delivery_date
                ORDER BY delivery_date, po.id
                LIMIT 100
                """.formatted(DELIVERY_DATE, OPEN_DELIVERIES))
                .param("variant",variantId).param("warehouse",warehouseId).param("sites",sites)
                .query(Delivery.class).list();
    }

    long pendingOrders(long projectId, List<Long> sites) {
        return db.sql("""
                SELECT COUNT(DISTINCT po.id)
                FROM purchase_orders po
                JOIN purchase_order_items item ON item.purchase_order_id=po.id
                JOIN project_material_coverage c ON c.variant_id=item.variant_id
                    AND (c.preferred_warehouse_id IS NULL OR c.preferred_warehouse_id=po.warehouse_id)
                WHERE %s AND c.project_id=:project AND c.shortage>0
                """.formatted(OPEN_DELIVERIES))
                .param("project",projectId).param("sites",sites).query(Long.class).single();
    }
}

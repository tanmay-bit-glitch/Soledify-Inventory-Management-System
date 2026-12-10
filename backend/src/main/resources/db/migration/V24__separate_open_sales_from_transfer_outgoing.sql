-- Published sales and transfers both increased outgoing. The shared inventory service
-- keeps sales in reserved and uses outgoing for approved, unshipped transfers.
UPDATE warehouse_inventory_positions p
JOIN (
    SELECT a.position_id, SUM(a.quantity - a.shipped_quantity) AS outstanding
    FROM sales_order_allocations a
    JOIN sales_order_items item ON item.id = a.sales_order_item_id
    JOIN sales_orders sale ON sale.id = item.sales_order_id
    WHERE sale.status IN ('CONFIRMED', 'PARTIALLY_SHIPPED')
      AND a.quantity > a.shipped_quantity
    GROUP BY a.position_id
) sales ON sales.position_id = p.id
LEFT JOIN (
    SELECT i.source_position_id, SUM(i.quantity) AS outgoing
    FROM stock_transfer_items i
    JOIN stock_transfers t ON t.id = i.transfer_id
    WHERE t.status = 'APPROVED'
    GROUP BY i.source_position_id
) transfers ON transfers.source_position_id = p.id
SET p.outgoing = p.outgoing - LEAST(sales.outstanding, GREATEST(0, p.outgoing - COALESCE(transfers.outgoing, 0)));

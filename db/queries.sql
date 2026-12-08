-- Order card and measurements for the demonstration order.
SELECT o.order_id, c.full_name, g.name AS model, o.status, o.due_date, m.name, m.value_cm
FROM orders o
JOIN customers c ON c.customer_id = o.customer_id
JOIN garment_models g ON g.model_id = o.model_id
LEFT JOIN measurements m ON m.order_id = o.order_id
WHERE o.order_id = 1001
ORDER BY m.measurement_id;

-- Algorithm 1. Aggregate repeated lines before comparing against stock.
SELECT om.order_id, m.name, SUM(om.quantity) AS required_quantity, m.stock_quantity,
       SUM(om.quantity) <= m.stock_quantity AS covered
FROM order_materials om JOIN materials m ON m.material_id = om.material_id
WHERE om.order_id IN (1001, 1003)
GROUP BY om.order_id, m.material_id, m.name, m.stock_quantity
ORDER BY om.order_id, m.material_id;

-- Algorithm 2. Add independent subtotals to avoid multiplying rows in a join.
WITH amounts AS (
    SELECT order_id, SUM(quantity * unit_price_kopecks) AS materials_kopecks, 0 AS work_kopecks
    FROM order_materials GROUP BY order_id
    UNION ALL
    SELECT order_id, 0, SUM(quantity * unit_price_kopecks)
    FROM order_operations GROUP BY order_id
)
SELECT o.order_id, COALESCE(SUM(a.materials_kopecks), 0) AS materials_kopecks,
       COALESCE(SUM(a.work_kopecks), 0) AS work_kopecks,
       COALESCE(SUM(a.materials_kopecks + a.work_kopecks), 0) AS total_kopecks
FROM orders o LEFT JOIN amounts a ON a.order_id = o.order_id
GROUP BY o.order_id ORDER BY o.order_id;

-- Persisted result. The rejected orders 1002 and 1003 must have NULL task IDs.
SELECT o.order_id, t.task_id, t.issued_at, t.due_date, t.specification
FROM orders o LEFT JOIN production_tasks t ON t.order_id = o.order_id
ORDER BY o.order_id;

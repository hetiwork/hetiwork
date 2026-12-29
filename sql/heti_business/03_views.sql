
CREATE OR REPLACE VIEW v_customer_order_summary AS
SELECT c.customer_id, c.customer_name, c.region, c.credit_level,
       COUNT(DISTINCT o.order_id) AS order_count,
       COALESCE(SUM(o.total_amount), 0) AS total_order_amount,
       COALESCE(SUM(o.paid_amount), 0) AS total_paid_amount,
       CASE WHEN COALESCE(SUM(o.total_amount), 0) = 0 THEN 0
            ELSE ROUND(SUM(o.paid_amount) * 100.0 / SUM(o.total_amount), 2) END AS payment_rate_pct
FROM crm_customer c
LEFT JOIN sales_order o ON o.customer_id = c.customer_id AND o.status <> '已取消'
GROUP BY c.customer_id, c.customer_name, c.region, c.credit_level;

CREATE OR REPLACE VIEW v_order_payment_status AS
SELECT o.order_id, o.customer_id, c.customer_name, o.order_date, o.total_amount, o.paid_amount,
       (o.total_amount - o.paid_amount) AS outstanding_amount, o.status,
       CASE WHEN o.paid_amount >= o.total_amount THEN '已结清' ELSE '未结清' END AS settlement_status
FROM sales_order o LEFT JOIN crm_customer c ON c.customer_id = o.customer_id;

CREATE OR REPLACE VIEW v_inventory_alert AS
SELECT b.balance_id, b.material_code, m.material_name, m.unit, b.warehouse_code, w.warehouse_name,
       b.on_hand_qty, b.available_qty, m.safety_stock,
       CASE WHEN b.available_qty < m.safety_stock THEN '低于安全库存' ELSE '正常' END AS alert_status
FROM inv_stock_balance b
JOIN inv_material m ON m.material_code = b.material_code
JOIN inv_warehouse w ON w.warehouse_code = b.warehouse_code;

CREATE OR REPLACE VIEW v_work_order_progress AS
SELECT wo.work_order_id, wo.order_id, wo.product_code, p.product_name, wo.plan_qty, wo.completed_qty,
       CASE WHEN wo.plan_qty = 0 THEN 0 ELSE ROUND(wo.completed_qty * 100.0 / wo.plan_qty, 2) END AS completion_rate_pct,
       wo.workshop, wo.plan_end_date, wo.status
FROM prod_work_order wo LEFT JOIN prod_product p ON p.product_code = wo.product_code;

CREATE OR REPLACE VIEW v_supplier_reconciliation_diff AS
SELECT r.reconcile_id, r.supplier_id, s.supplier_name, r.order_id, r.period, r.invoice_amount,
       r.received_amount, r.diff_amount, r.status,
       CASE WHEN r.invoice_amount = 0 THEN 0 ELSE ROUND(ABS(r.diff_amount) * 100.0 / r.invoice_amount, 2) END AS diff_rate_pct
FROM pur_reconciliation r JOIN pur_supplier s ON s.supplier_id = r.supplier_id;

-- HeTi-Business enterprise schema (PostgreSQL)

-- CRM 客户主数据：客户基本信息、等级、信用额度与归属
DROP TABLE IF EXISTS crm_customer CASCADE;
CREATE TABLE crm_customer (
  customer_id VARCHAR(32) PRIMARY KEY,
  customer_name VARCHAR(128) NOT NULL,
  customer_type VARCHAR(32) NOT NULL,
  industry VARCHAR(64) NULL,
  region VARCHAR(32) NOT NULL,
  owner_name VARCHAR(64) NULL,
  credit_level VARCHAR(8) NOT NULL,
  credit_limit NUMERIC(14,2) NOT NULL,
  status VARCHAR(16) NOT NULL,
  created_at DATE NOT NULL,
  remark VARCHAR(255) NULL
);
COMMENT ON TABLE crm_customer IS 'CRM 客户主数据：客户基本信息、等级、信用额度与归属';
COMMENT ON COLUMN crm_customer.customer_id IS '客户唯一编码，如 C001';
COMMENT ON COLUMN crm_customer.customer_name IS '客户企业全称';
COMMENT ON COLUMN crm_customer.customer_type IS '客户类型：战略客户/重点客户/普通客户/潜在客户';
COMMENT ON COLUMN crm_customer.industry IS '所属行业';
COMMENT ON COLUMN crm_customer.region IS '所属销售大区：华东/华南/华北/西南/海外';
COMMENT ON COLUMN crm_customer.owner_name IS '客户归属销售负责人';
COMMENT ON COLUMN crm_customer.credit_level IS '信用等级：AAA/AA/A/B/C';
COMMENT ON COLUMN crm_customer.credit_limit IS '授信额度（元）';
COMMENT ON COLUMN crm_customer.status IS '客户状态：合作中/跟进中/暂停合作';
COMMENT ON COLUMN crm_customer.created_at IS '客户建档日期';
COMMENT ON COLUMN crm_customer.remark IS '备注';

-- CRM 联系人：客户侧关键联系人及联系方式
DROP TABLE IF EXISTS crm_contact CASCADE;
CREATE TABLE crm_contact (
  contact_id VARCHAR(32) PRIMARY KEY,
  customer_id VARCHAR(32) NOT NULL,
  contact_name VARCHAR(64) NOT NULL,
  position VARCHAR(64) NULL,
  phone VARCHAR(32) NOT NULL,
  email VARCHAR(128) NULL,
  is_primary BOOLEAN NOT NULL,
  created_at DATE NOT NULL
);
COMMENT ON TABLE crm_contact IS 'CRM 联系人：客户侧关键联系人及联系方式';
COMMENT ON COLUMN crm_contact.contact_id IS '联系人唯一编码';
COMMENT ON COLUMN crm_contact.customer_id IS '所属客户编码';
COMMENT ON COLUMN crm_contact.contact_name IS '联系人姓名';
COMMENT ON COLUMN crm_contact.position IS '联系人职务';
COMMENT ON COLUMN crm_contact.phone IS '联系电话（敏感）';
COMMENT ON COLUMN crm_contact.email IS '电子邮箱';
COMMENT ON COLUMN crm_contact.is_primary IS '是否主联系人';
COMMENT ON COLUMN crm_contact.created_at IS '创建日期';

-- CRM 商机：销售机会阶段、预计金额与赢单概率
DROP TABLE IF EXISTS crm_opportunity CASCADE;
CREATE TABLE crm_opportunity (
  opportunity_id VARCHAR(32) PRIMARY KEY,
  opportunity_name VARCHAR(128) NOT NULL,
  customer_id VARCHAR(32) NOT NULL,
  stage VARCHAR(32) NOT NULL,
  expected_amount NUMERIC(14,2) NOT NULL,
  win_rate INTEGER NOT NULL,
  expected_close_date DATE NULL,
  owner_name VARCHAR(64) NULL,
  status VARCHAR(16) NOT NULL,
  created_at DATE NOT NULL
);
COMMENT ON TABLE crm_opportunity IS 'CRM 商机：销售机会阶段、预计金额与赢单概率';
COMMENT ON COLUMN crm_opportunity.opportunity_id IS '商机编号';
COMMENT ON COLUMN crm_opportunity.opportunity_name IS '商机名称';
COMMENT ON COLUMN crm_opportunity.customer_id IS '所属客户编码';
COMMENT ON COLUMN crm_opportunity.stage IS '商机阶段：线索/初步接触/需求确认/方案报价/谈判/赢单/输单';
COMMENT ON COLUMN crm_opportunity.expected_amount IS '预计成交金额（元）';
COMMENT ON COLUMN crm_opportunity.win_rate IS '赢单概率（%）';
COMMENT ON COLUMN crm_opportunity.expected_close_date IS '预计成交日期';
COMMENT ON COLUMN crm_opportunity.owner_name IS '商机负责人';
COMMENT ON COLUMN crm_opportunity.status IS '商机状态：进行中/已赢单/已输单/暂停';
COMMENT ON COLUMN crm_opportunity.created_at IS '创建日期';

-- CRM 跟进记录：客户拜访、电话、邮件等跟进流水
DROP TABLE IF EXISTS crm_follow_up CASCADE;
CREATE TABLE crm_follow_up (
  follow_up_id VARCHAR(32) PRIMARY KEY,
  customer_id VARCHAR(32) NOT NULL,
  opportunity_id VARCHAR(32) NULL,
  follow_up_type VARCHAR(32) NOT NULL,
  content VARCHAR(500) NOT NULL,
  follow_up_at DATE NOT NULL,
  operator_name VARCHAR(64) NULL,
  next_plan VARCHAR(255) NULL
);
COMMENT ON TABLE crm_follow_up IS 'CRM 跟进记录：客户拜访、电话、邮件等跟进流水';
COMMENT ON COLUMN crm_follow_up.follow_up_id IS '跟进记录编号';
COMMENT ON COLUMN crm_follow_up.customer_id IS '客户编码';
COMMENT ON COLUMN crm_follow_up.opportunity_id IS '关联商机编号';
COMMENT ON COLUMN crm_follow_up.follow_up_type IS '跟进方式：拜访/电话/邮件/微信/会议';
COMMENT ON COLUMN crm_follow_up.content IS '跟进内容摘要';
COMMENT ON COLUMN crm_follow_up.follow_up_at IS '跟进日期';
COMMENT ON COLUMN crm_follow_up.operator_name IS '跟进人';
COMMENT ON COLUMN crm_follow_up.next_plan IS '下一步计划';

-- 销售订单主表：合同、金额与履约状态
DROP TABLE IF EXISTS sales_order CASCADE;
CREATE TABLE sales_order (
  order_id VARCHAR(32) PRIMARY KEY,
  customer_id VARCHAR(32) NOT NULL,
  contract_no VARCHAR(64) NOT NULL,
  order_date DATE NOT NULL,
  delivery_date DATE NULL,
  total_amount NUMERIC(14,2) NOT NULL,
  paid_amount NUMERIC(14,2) NOT NULL,
  status VARCHAR(16) NOT NULL,
  salesperson VARCHAR(64) NULL,
  region VARCHAR(32) NOT NULL
);
COMMENT ON TABLE sales_order IS '销售订单主表：合同、金额与履约状态';
COMMENT ON COLUMN sales_order.order_id IS '销售订单编号，如 SO2026001';
COMMENT ON COLUMN sales_order.customer_id IS '客户编码';
COMMENT ON COLUMN sales_order.contract_no IS '销售合同编号';
COMMENT ON COLUMN sales_order.order_date IS '下单日期';
COMMENT ON COLUMN sales_order.delivery_date IS '约定交付日期';
COMMENT ON COLUMN sales_order.total_amount IS '订单含税总金额（元）';
COMMENT ON COLUMN sales_order.paid_amount IS '已回款金额（元）';
COMMENT ON COLUMN sales_order.status IS '订单状态：待确认/生产中/待发货/已发货/已完成/已取消';
COMMENT ON COLUMN sales_order.salesperson IS '销售负责人';
COMMENT ON COLUMN sales_order.region IS '所属销售大区';

-- 销售订单明细：产品、数量、单价与行金额
DROP TABLE IF EXISTS sales_order_item CASCADE;
CREATE TABLE sales_order_item (
  item_id VARCHAR(32) PRIMARY KEY,
  order_id VARCHAR(32) NOT NULL,
  product_code VARCHAR(32) NOT NULL,
  product_name VARCHAR(128) NOT NULL,
  quantity INTEGER NOT NULL,
  unit_price NUMERIC(14,2) NOT NULL,
  amount NUMERIC(14,2) NOT NULL
);
COMMENT ON TABLE sales_order_item IS '销售订单明细：产品、数量、单价与行金额';
COMMENT ON COLUMN sales_order_item.item_id IS '订单明细行号';
COMMENT ON COLUMN sales_order_item.order_id IS '销售订单编号';
COMMENT ON COLUMN sales_order_item.product_code IS '产品编码';
COMMENT ON COLUMN sales_order_item.product_name IS '产品名称';
COMMENT ON COLUMN sales_order_item.quantity IS '订购数量';
COMMENT ON COLUMN sales_order_item.unit_price IS '含税单价（元）';
COMMENT ON COLUMN sales_order_item.amount IS '行金额（元）= 数量 × 单价';

-- 销售发货单：订单发货、物流与签收
DROP TABLE IF EXISTS sales_delivery CASCADE;
CREATE TABLE sales_delivery (
  delivery_id VARCHAR(32) PRIMARY KEY,
  order_id VARCHAR(32) NOT NULL,
  delivery_date DATE NOT NULL,
  logistics_no VARCHAR(64) NULL,
  quantity INTEGER NOT NULL,
  status VARCHAR(16) NOT NULL,
  receiver VARCHAR(64) NULL
);
COMMENT ON TABLE sales_delivery IS '销售发货单：订单发货、物流与签收';
COMMENT ON COLUMN sales_delivery.delivery_id IS '发货单号';
COMMENT ON COLUMN sales_delivery.order_id IS '销售订单编号';
COMMENT ON COLUMN sales_delivery.delivery_date IS '发货日期';
COMMENT ON COLUMN sales_delivery.logistics_no IS '物流运单号';
COMMENT ON COLUMN sales_delivery.quantity IS '本次发货数量';
COMMENT ON COLUMN sales_delivery.status IS '发货状态：待发货/运输中/已签收';
COMMENT ON COLUMN sales_delivery.receiver IS '收货人';

-- 销售回款记录：订单回款、方式与开票
DROP TABLE IF EXISTS sales_payment CASCADE;
CREATE TABLE sales_payment (
  payment_id VARCHAR(32) PRIMARY KEY,
  order_id VARCHAR(32) NOT NULL,
  payment_date DATE NOT NULL,
  payment_amount NUMERIC(14,2) NOT NULL,
  payment_method VARCHAR(32) NOT NULL,
  status VARCHAR(16) NOT NULL,
  invoice_no VARCHAR(64) NULL
);
COMMENT ON TABLE sales_payment IS '销售回款记录：订单回款、方式与开票';
COMMENT ON COLUMN sales_payment.payment_id IS '回款记录编号';
COMMENT ON COLUMN sales_payment.order_id IS '销售订单编号';
COMMENT ON COLUMN sales_payment.payment_date IS '回款日期';
COMMENT ON COLUMN sales_payment.payment_amount IS '回款金额（元，敏感）';
COMMENT ON COLUMN sales_payment.payment_method IS '回款方式：银行转账/承兑汇票/现金';
COMMENT ON COLUMN sales_payment.status IS '回款状态：已到账/待核销/已核销';
COMMENT ON COLUMN sales_payment.invoice_no IS '发票号码';

-- 财务凭证主表：记账凭证与借贷金额
DROP TABLE IF EXISTS fin_voucher CASCADE;
CREATE TABLE fin_voucher (
  voucher_id VARCHAR(32) PRIMARY KEY,
  voucher_no VARCHAR(32) NOT NULL,
  voucher_date DATE NOT NULL,
  period VARCHAR(8) NOT NULL,
  voucher_type VARCHAR(32) NOT NULL,
  summary VARCHAR(255) NOT NULL,
  debit_amount NUMERIC(14,2) NOT NULL,
  credit_amount NUMERIC(14,2) NOT NULL,
  status VARCHAR(16) NOT NULL,
  prepared_by VARCHAR(64) NULL
);
COMMENT ON TABLE fin_voucher IS '财务凭证主表：记账凭证与借贷金额';
COMMENT ON COLUMN fin_voucher.voucher_id IS '凭证唯一编号';
COMMENT ON COLUMN fin_voucher.voucher_no IS '凭证字号';
COMMENT ON COLUMN fin_voucher.voucher_date IS '记账日期';
COMMENT ON COLUMN fin_voucher.period IS '会计期间，如 2026-12';
COMMENT ON COLUMN fin_voucher.voucher_type IS '凭证类型：记/收/付/转';
COMMENT ON COLUMN fin_voucher.summary IS '凭证摘要';
COMMENT ON COLUMN fin_voucher.debit_amount IS '借方金额（元）';
COMMENT ON COLUMN fin_voucher.credit_amount IS '贷方金额（元）';
COMMENT ON COLUMN fin_voucher.status IS '凭证状态：草稿/已审核/已过账';
COMMENT ON COLUMN fin_voucher.prepared_by IS '制单人';

-- 应收账款：按客户/订单的应收与逾期情况
DROP TABLE IF EXISTS fin_receivable CASCADE;
CREATE TABLE fin_receivable (
  receivable_id VARCHAR(32) PRIMARY KEY,
  customer_id VARCHAR(32) NOT NULL,
  order_id VARCHAR(32) NOT NULL,
  due_date DATE NOT NULL,
  receivable_amount NUMERIC(14,2) NOT NULL,
  received_amount NUMERIC(14,2) NOT NULL,
  overdue_days INTEGER NOT NULL,
  status VARCHAR(16) NOT NULL
);
COMMENT ON TABLE fin_receivable IS '应收账款：按客户/订单的应收与逾期情况';
COMMENT ON COLUMN fin_receivable.receivable_id IS '应收单号';
COMMENT ON COLUMN fin_receivable.customer_id IS '客户编码';
COMMENT ON COLUMN fin_receivable.order_id IS '销售订单编号';
COMMENT ON COLUMN fin_receivable.due_date IS '应收到期日';
COMMENT ON COLUMN fin_receivable.receivable_amount IS '应收金额（元）';
COMMENT ON COLUMN fin_receivable.received_amount IS '已收金额（元）';
COMMENT ON COLUMN fin_receivable.overdue_days IS '逾期天数，0 表示未逾期';
COMMENT ON COLUMN fin_receivable.status IS '应收状态：未到期/部分回款/已回款/逾期';

-- 应付账款：按供应商/采购单的应付与付款情况
DROP TABLE IF EXISTS fin_payable CASCADE;
CREATE TABLE fin_payable (
  payable_id VARCHAR(32) PRIMARY KEY,
  supplier_id VARCHAR(32) NOT NULL,
  order_id VARCHAR(32) NOT NULL,
  due_date DATE NOT NULL,
  payable_amount NUMERIC(14,2) NOT NULL,
  paid_amount NUMERIC(14,2) NOT NULL,
  overdue_days INTEGER NOT NULL,
  status VARCHAR(16) NOT NULL
);
COMMENT ON TABLE fin_payable IS '应付账款：按供应商/采购单的应付与付款情况';
COMMENT ON COLUMN fin_payable.payable_id IS '应付单号';
COMMENT ON COLUMN fin_payable.supplier_id IS '供应商编码';
COMMENT ON COLUMN fin_payable.order_id IS '采购订单编号';
COMMENT ON COLUMN fin_payable.due_date IS '应付到期日';
COMMENT ON COLUMN fin_payable.payable_amount IS '应付金额（元）';
COMMENT ON COLUMN fin_payable.paid_amount IS '已付金额（元）';
COMMENT ON COLUMN fin_payable.overdue_days IS '逾期天数';
COMMENT ON COLUMN fin_payable.status IS '应付状态：未到期/部分付款/已付款/逾期';

-- 费用报销单：员工差旅、招待、办公等报销
DROP TABLE IF EXISTS fin_expense_claim CASCADE;
CREATE TABLE fin_expense_claim (
  claim_id VARCHAR(32) PRIMARY KEY,
  employee_name VARCHAR(64) NOT NULL,
  department VARCHAR(64) NOT NULL,
  claim_type VARCHAR(32) NOT NULL,
  claim_amount NUMERIC(14,2) NOT NULL,
  apply_date DATE NOT NULL,
  approve_status VARCHAR(16) NOT NULL,
  approver VARCHAR(64) NULL,
  cost_center VARCHAR(64) NULL
);
COMMENT ON TABLE fin_expense_claim IS '费用报销单：员工差旅、招待、办公等报销';
COMMENT ON COLUMN fin_expense_claim.claim_id IS '报销单号';
COMMENT ON COLUMN fin_expense_claim.employee_name IS '报销人';
COMMENT ON COLUMN fin_expense_claim.department IS '所属部门';
COMMENT ON COLUMN fin_expense_claim.claim_type IS '费用类型：差旅费/业务招待费/办公费/交通费/培训费';
COMMENT ON COLUMN fin_expense_claim.claim_amount IS '报销金额（元）';
COMMENT ON COLUMN fin_expense_claim.apply_date IS '申请日期';
COMMENT ON COLUMN fin_expense_claim.approve_status IS '审批状态：待审批/已通过/已驳回/已付款';
COMMENT ON COLUMN fin_expense_claim.approver IS '审批人';
COMMENT ON COLUMN fin_expense_claim.cost_center IS '成本中心';

-- 部门预算：年度预算编制与执行
DROP TABLE IF EXISTS fin_budget CASCADE;
CREATE TABLE fin_budget (
  budget_id VARCHAR(32) PRIMARY KEY,
  budget_year INTEGER NOT NULL,
  department VARCHAR(64) NOT NULL,
  subject VARCHAR(64) NOT NULL,
  budget_amount NUMERIC(14,2) NOT NULL,
  used_amount NUMERIC(14,2) NOT NULL,
  frozen_amount NUMERIC(14,2) NOT NULL,
  status VARCHAR(16) NOT NULL
);
COMMENT ON TABLE fin_budget IS '部门预算：年度预算编制与执行';
COMMENT ON COLUMN fin_budget.budget_id IS '预算编号';
COMMENT ON COLUMN fin_budget.budget_year IS '预算年度';
COMMENT ON COLUMN fin_budget.department IS '预算归属部门';
COMMENT ON COLUMN fin_budget.subject IS '预算科目，如 销售收入/采购成本/研发费用';
COMMENT ON COLUMN fin_budget.budget_amount IS '预算金额（元）';
COMMENT ON COLUMN fin_budget.used_amount IS '已执行金额（元）';
COMMENT ON COLUMN fin_budget.frozen_amount IS '冻结金额（元）';
COMMENT ON COLUMN fin_budget.status IS '预算状态：编制中/已审批/执行中/已关闭';

-- 供应商主数据：准入、分类与信用等级
DROP TABLE IF EXISTS pur_supplier CASCADE;
CREATE TABLE pur_supplier (
  supplier_id VARCHAR(32) PRIMARY KEY,
  supplier_name VARCHAR(128) NOT NULL,
  category VARCHAR(64) NOT NULL,
  contact_name VARCHAR(64) NULL,
  phone VARCHAR(32) NULL,
  tax_no VARCHAR(64) NOT NULL,
  credit_level VARCHAR(8) NOT NULL,
  status VARCHAR(16) NOT NULL,
  created_at DATE NOT NULL
);
COMMENT ON TABLE pur_supplier IS '供应商主数据：准入、分类与信用等级';
COMMENT ON COLUMN pur_supplier.supplier_id IS '供应商编码';
COMMENT ON COLUMN pur_supplier.supplier_name IS '供应商名称';
COMMENT ON COLUMN pur_supplier.category IS '供应类别：原材料/标准件/外协加工/设备/服务';
COMMENT ON COLUMN pur_supplier.contact_name IS '联系人';
COMMENT ON COLUMN pur_supplier.phone IS '联系电话';
COMMENT ON COLUMN pur_supplier.tax_no IS '纳税人识别号（敏感）';
COMMENT ON COLUMN pur_supplier.credit_level IS '供应商等级：A/B/C/D';
COMMENT ON COLUMN pur_supplier.status IS '准入状态：合格/考察中/暂停/淘汰';
COMMENT ON COLUMN pur_supplier.created_at IS '准入日期';

-- 采购订单：供应商采购下单与金额
DROP TABLE IF EXISTS pur_order CASCADE;
CREATE TABLE pur_order (
  order_id VARCHAR(32) PRIMARY KEY,
  supplier_id VARCHAR(32) NOT NULL,
  order_date DATE NOT NULL,
  expected_date DATE NULL,
  total_amount NUMERIC(14,2) NOT NULL,
  status VARCHAR(16) NOT NULL,
  buyer VARCHAR(64) NULL,
  contract_no VARCHAR(64) NULL
);
COMMENT ON TABLE pur_order IS '采购订单：供应商采购下单与金额';
COMMENT ON COLUMN pur_order.order_id IS '采购订单编号，如 PO2026001';
COMMENT ON COLUMN pur_order.supplier_id IS '供应商编码';
COMMENT ON COLUMN pur_order.order_date IS '采购下单日期';
COMMENT ON COLUMN pur_order.expected_date IS '约定到货日期';
COMMENT ON COLUMN pur_order.total_amount IS '采购含税总金额（元）';
COMMENT ON COLUMN pur_order.status IS '采购状态：待确认/已下单/部分到货/已入库/已关闭';
COMMENT ON COLUMN pur_order.buyer IS '采购员';
COMMENT ON COLUMN pur_order.contract_no IS '采购合同号';

-- 采购入库单：到货验收与入库
DROP TABLE IF EXISTS pur_receipt CASCADE;
CREATE TABLE pur_receipt (
  receipt_id VARCHAR(32) PRIMARY KEY,
  order_id VARCHAR(32) NOT NULL,
  supplier_id VARCHAR(32) NOT NULL,
  receipt_date DATE NOT NULL,
  received_amount NUMERIC(14,2) NOT NULL,
  warehouse VARCHAR(64) NOT NULL,
  status VARCHAR(16) NOT NULL,
  inspector VARCHAR(64) NULL
);
COMMENT ON TABLE pur_receipt IS '采购入库单：到货验收与入库';
COMMENT ON COLUMN pur_receipt.receipt_id IS '入库单号';
COMMENT ON COLUMN pur_receipt.order_id IS '采购订单编号';
COMMENT ON COLUMN pur_receipt.supplier_id IS '供应商编码';
COMMENT ON COLUMN pur_receipt.receipt_date IS '到货入库日期';
COMMENT ON COLUMN pur_receipt.received_amount IS '到货金额（元）';
COMMENT ON COLUMN pur_receipt.warehouse IS '入库仓库';
COMMENT ON COLUMN pur_receipt.status IS '入库状态：待检验/已入库/让步接收/退货';
COMMENT ON COLUMN pur_receipt.inspector IS '检验员';

-- 供应商对账：采购入库与发票差异核对
DROP TABLE IF EXISTS pur_reconciliation CASCADE;
CREATE TABLE pur_reconciliation (
  reconcile_id VARCHAR(32) PRIMARY KEY,
  supplier_id VARCHAR(32) NOT NULL,
  order_id VARCHAR(32) NOT NULL,
  period VARCHAR(8) NOT NULL,
  invoice_amount NUMERIC(14,2) NOT NULL,
  received_amount NUMERIC(14,2) NOT NULL,
  diff_amount NUMERIC(14,2) NOT NULL,
  status VARCHAR(16) NOT NULL,
  confirmed_at DATE NULL
);
COMMENT ON TABLE pur_reconciliation IS '供应商对账：采购入库与发票差异核对';
COMMENT ON COLUMN pur_reconciliation.reconcile_id IS '对账单号';
COMMENT ON COLUMN pur_reconciliation.supplier_id IS '供应商编码';
COMMENT ON COLUMN pur_reconciliation.order_id IS '采购订单编号';
COMMENT ON COLUMN pur_reconciliation.period IS '对账期间，如 2026-12';
COMMENT ON COLUMN pur_reconciliation.invoice_amount IS '发票金额（元）';
COMMENT ON COLUMN pur_reconciliation.received_amount IS '入库金额（元）';
COMMENT ON COLUMN pur_reconciliation.diff_amount IS '差异金额（元）= 发票金额 - 入库金额';
COMMENT ON COLUMN pur_reconciliation.status IS '对账状态：待对账/差异待确认/已确认';
COMMENT ON COLUMN pur_reconciliation.confirmed_at IS '确认日期';

-- 物料主数据：原材料、半成品、成品与备件
DROP TABLE IF EXISTS inv_material CASCADE;
CREATE TABLE inv_material (
  material_code VARCHAR(32) PRIMARY KEY,
  material_name VARCHAR(128) NOT NULL,
  category VARCHAR(64) NOT NULL,
  spec VARCHAR(128) NULL,
  unit VARCHAR(16) NOT NULL,
  safety_stock INTEGER NOT NULL,
  standard_cost NUMERIC(14,2) NOT NULL,
  status VARCHAR(16) NOT NULL
);
COMMENT ON TABLE inv_material IS '物料主数据：原材料、半成品、成品与备件';
COMMENT ON COLUMN inv_material.material_code IS '物料编码';
COMMENT ON COLUMN inv_material.material_name IS '物料名称';
COMMENT ON COLUMN inv_material.category IS '物料类别：原材料/标准件/半成品/成品/备件';
COMMENT ON COLUMN inv_material.spec IS '规格型号';
COMMENT ON COLUMN inv_material.unit IS '计量单位';
COMMENT ON COLUMN inv_material.safety_stock IS '安全库存数量';
COMMENT ON COLUMN inv_material.standard_cost IS '标准成本（元）';
COMMENT ON COLUMN inv_material.status IS '物料状态：启用/停用';

-- 仓库主数据：仓库位置与负责人
DROP TABLE IF EXISTS inv_warehouse CASCADE;
CREATE TABLE inv_warehouse (
  warehouse_code VARCHAR(32) PRIMARY KEY,
  warehouse_name VARCHAR(128) NOT NULL,
  location VARCHAR(128) NULL,
  manager VARCHAR(64) NULL,
  capacity INTEGER NOT NULL,
  status VARCHAR(16) NOT NULL
);
COMMENT ON TABLE inv_warehouse IS '仓库主数据：仓库位置与负责人';
COMMENT ON COLUMN inv_warehouse.warehouse_code IS '仓库编码';
COMMENT ON COLUMN inv_warehouse.warehouse_name IS '仓库名称';
COMMENT ON COLUMN inv_warehouse.location IS '仓库地址/区域';
COMMENT ON COLUMN inv_warehouse.manager IS '仓库负责人';
COMMENT ON COLUMN inv_warehouse.capacity IS '库容（托盘位）';
COMMENT ON COLUMN inv_warehouse.status IS '仓库状态：启用/停用';

-- 库存余额：物料在各仓库的现存与可用数量
DROP TABLE IF EXISTS inv_stock_balance CASCADE;
CREATE TABLE inv_stock_balance (
  balance_id VARCHAR(32) PRIMARY KEY,
  material_code VARCHAR(32) NOT NULL,
  warehouse_code VARCHAR(32) NOT NULL,
  on_hand_qty INTEGER NOT NULL,
  locked_qty INTEGER NOT NULL,
  available_qty INTEGER NOT NULL,
  last_updated DATE NOT NULL
);
COMMENT ON TABLE inv_stock_balance IS '库存余额：物料在各仓库的现存与可用数量';
COMMENT ON COLUMN inv_stock_balance.balance_id IS '库存余额编号';
COMMENT ON COLUMN inv_stock_balance.material_code IS '物料编码';
COMMENT ON COLUMN inv_stock_balance.warehouse_code IS '仓库编码';
COMMENT ON COLUMN inv_stock_balance.on_hand_qty IS '现存数量';
COMMENT ON COLUMN inv_stock_balance.locked_qty IS '锁定/占用数量';
COMMENT ON COLUMN inv_stock_balance.available_qty IS '可用数量 = 现存 - 锁定';
COMMENT ON COLUMN inv_stock_balance.last_updated IS '最后更新日期';

-- 出入库流水：采购入库、生产领料、销售出库等
DROP TABLE IF EXISTS inv_stock_txn CASCADE;
CREATE TABLE inv_stock_txn (
  txn_id VARCHAR(32) PRIMARY KEY,
  material_code VARCHAR(32) NOT NULL,
  warehouse_code VARCHAR(32) NOT NULL,
  txn_type VARCHAR(32) NOT NULL,
  quantity INTEGER NOT NULL,
  txn_date DATE NOT NULL,
  related_order VARCHAR(64) NULL,
  operator_name VARCHAR(64) NULL
);
COMMENT ON TABLE inv_stock_txn IS '出入库流水：采购入库、生产领料、销售出库等';
COMMENT ON COLUMN inv_stock_txn.txn_id IS '流水编号';
COMMENT ON COLUMN inv_stock_txn.material_code IS '物料编码';
COMMENT ON COLUMN inv_stock_txn.warehouse_code IS '仓库编码';
COMMENT ON COLUMN inv_stock_txn.txn_type IS '流水类型：采购入库/生产领料/销售出库/生产入库/盘点调整';
COMMENT ON COLUMN inv_stock_txn.quantity IS '变动数量，入库为正、出库为负';
COMMENT ON COLUMN inv_stock_txn.txn_date IS '业务日期';
COMMENT ON COLUMN inv_stock_txn.related_order IS '关联订单号或工单号';
COMMENT ON COLUMN inv_stock_txn.operator_name IS '经办人';

-- 产品主数据：产品型号、类别与标准价格
DROP TABLE IF EXISTS prod_product CASCADE;
CREATE TABLE prod_product (
  product_code VARCHAR(32) PRIMARY KEY,
  product_name VARCHAR(128) NOT NULL,
  model VARCHAR(64) NULL,
  category VARCHAR(64) NOT NULL,
  unit VARCHAR(16) NOT NULL,
  standard_price NUMERIC(14,2) NOT NULL,
  status VARCHAR(16) NOT NULL,
  created_at DATE NOT NULL
);
COMMENT ON TABLE prod_product IS '产品主数据：产品型号、类别与标准价格';
COMMENT ON COLUMN prod_product.product_code IS '产品编码';
COMMENT ON COLUMN prod_product.product_name IS '产品名称';
COMMENT ON COLUMN prod_product.model IS '产品型号';
COMMENT ON COLUMN prod_product.category IS '产品类别：精密轴套/液压阀/传动组件/传感器/电机组件';
COMMENT ON COLUMN prod_product.unit IS '计量单位';
COMMENT ON COLUMN prod_product.standard_price IS '标准售价（元）';
COMMENT ON COLUMN prod_product.status IS '产品状态：在产/试产/停产';
COMMENT ON COLUMN prod_product.created_at IS '创建日期';

-- 生产工单：销售订单对应的生产计划与完工进度
DROP TABLE IF EXISTS prod_work_order CASCADE;
CREATE TABLE prod_work_order (
  work_order_id VARCHAR(32) PRIMARY KEY,
  order_id VARCHAR(32) NULL,
  product_code VARCHAR(32) NOT NULL,
  plan_qty INTEGER NOT NULL,
  completed_qty INTEGER NOT NULL,
  workshop VARCHAR(64) NOT NULL,
  plan_start_date DATE NOT NULL,
  plan_end_date DATE NOT NULL,
  status VARCHAR(16) NOT NULL,
  priority VARCHAR(16) NOT NULL
);
COMMENT ON TABLE prod_work_order IS '生产工单：销售订单对应的生产计划与完工进度';
COMMENT ON COLUMN prod_work_order.work_order_id IS '生产工单号，如 WO2026001';
COMMENT ON COLUMN prod_work_order.order_id IS '关联销售订单号';
COMMENT ON COLUMN prod_work_order.product_code IS '产品编码';
COMMENT ON COLUMN prod_work_order.plan_qty IS '计划生产数量';
COMMENT ON COLUMN prod_work_order.completed_qty IS '已完工合格数量';
COMMENT ON COLUMN prod_work_order.workshop IS '生产车间';
COMMENT ON COLUMN prod_work_order.plan_start_date IS '计划开工日期';
COMMENT ON COLUMN prod_work_order.plan_end_date IS '计划完工日期';
COMMENT ON COLUMN prod_work_order.status IS '工单状态：待下达/生产中/已完成/已暂停';
COMMENT ON COLUMN prod_work_order.priority IS '优先级：高/中/低';

-- 工序报工：各工序完成数量、合格数与工时
DROP TABLE IF EXISTS prod_process_report CASCADE;
CREATE TABLE prod_process_report (
  report_id VARCHAR(32) PRIMARY KEY,
  work_order_id VARCHAR(32) NOT NULL,
  process_name VARCHAR(64) NOT NULL,
  worker_name VARCHAR(64) NULL,
  report_qty INTEGER NOT NULL,
  qualified_qty INTEGER NOT NULL,
  report_date DATE NOT NULL,
  hours NUMERIC(8,2) NOT NULL
);
COMMENT ON TABLE prod_process_report IS '工序报工：各工序完成数量、合格数与工时';
COMMENT ON COLUMN prod_process_report.report_id IS '报工记录编号';
COMMENT ON COLUMN prod_process_report.work_order_id IS '生产工单号';
COMMENT ON COLUMN prod_process_report.process_name IS '工序名称：下料/粗车/精车/铣削/磨削/装配/检验';
COMMENT ON COLUMN prod_process_report.worker_name IS '报工人员';
COMMENT ON COLUMN prod_process_report.report_qty IS '报工数量';
COMMENT ON COLUMN prod_process_report.qualified_qty IS '合格数量';
COMMENT ON COLUMN prod_process_report.report_date IS '报工日期';
COMMENT ON COLUMN prod_process_report.hours IS '耗用工时';

-- 生产设备：设备台账、状态与保养计划
DROP TABLE IF EXISTS prod_equipment CASCADE;
CREATE TABLE prod_equipment (
  equipment_id VARCHAR(32) PRIMARY KEY,
  equipment_name VARCHAR(128) NOT NULL,
  workshop VARCHAR(64) NOT NULL,
  model VARCHAR(64) NULL,
  status VARCHAR(16) NOT NULL,
  purchased_date DATE NULL,
  maintenance_due_date DATE NULL
);
COMMENT ON TABLE prod_equipment IS '生产设备：设备台账、状态与保养计划';
COMMENT ON COLUMN prod_equipment.equipment_id IS '设备编号';
COMMENT ON COLUMN prod_equipment.equipment_name IS '设备名称';
COMMENT ON COLUMN prod_equipment.workshop IS '所在车间';
COMMENT ON COLUMN prod_equipment.model IS '设备型号';
COMMENT ON COLUMN prod_equipment.status IS '设备状态：运行/待机/维修/停用';
COMMENT ON COLUMN prod_equipment.purchased_date IS '购置日期';
COMMENT ON COLUMN prod_equipment.maintenance_due_date IS '下次保养日期';

-- 质量检验单：来料/过程/成品检验结果
DROP TABLE IF EXISTS qa_inspection CASCADE;
CREATE TABLE qa_inspection (
  inspection_id VARCHAR(32) PRIMARY KEY,
  inspection_type VARCHAR(32) NOT NULL,
  work_order_id VARCHAR(32) NULL,
  product_code VARCHAR(32) NULL,
  batch_no VARCHAR(64) NOT NULL,
  inspect_qty INTEGER NOT NULL,
  qualified_qty INTEGER NOT NULL,
  defect_qty INTEGER NOT NULL,
  result VARCHAR(16) NOT NULL,
  inspector VARCHAR(64) NULL,
  inspect_date DATE NOT NULL
);
COMMENT ON TABLE qa_inspection IS '质量检验单：来料/过程/成品检验结果';
COMMENT ON COLUMN qa_inspection.inspection_id IS '检验单号';
COMMENT ON COLUMN qa_inspection.inspection_type IS '检验类型：IQC 来料检验/IPQC 过程检验/OQC 成品检验';
COMMENT ON COLUMN qa_inspection.work_order_id IS '关联生产工单号';
COMMENT ON COLUMN qa_inspection.product_code IS '产品或物料编码';
COMMENT ON COLUMN qa_inspection.batch_no IS '批次号';
COMMENT ON COLUMN qa_inspection.inspect_qty IS '检验数量';
COMMENT ON COLUMN qa_inspection.qualified_qty IS '合格数量';
COMMENT ON COLUMN qa_inspection.defect_qty IS '不良数量';
COMMENT ON COLUMN qa_inspection.result IS '检验结论：合格/让步接收/不合格';
COMMENT ON COLUMN qa_inspection.inspector IS '检验员';
COMMENT ON COLUMN qa_inspection.inspect_date IS '检验日期';

-- 不合格品记录：不良描述、等级与处置
DROP TABLE IF EXISTS qa_nonconformance CASCADE;
CREATE TABLE qa_nonconformance (
  nc_id VARCHAR(32) PRIMARY KEY,
  inspection_id VARCHAR(32) NOT NULL,
  product_code VARCHAR(32) NULL,
  batch_no VARCHAR(64) NOT NULL,
  defect_desc VARCHAR(255) NOT NULL,
  defect_level VARCHAR(16) NOT NULL,
  disposition VARCHAR(32) NOT NULL,
  responsible_dept VARCHAR(64) NULL,
  status VARCHAR(16) NOT NULL,
  created_at DATE NOT NULL
);
COMMENT ON TABLE qa_nonconformance IS '不合格品记录：不良描述、等级与处置';
COMMENT ON COLUMN qa_nonconformance.nc_id IS '不合格品记录编号';
COMMENT ON COLUMN qa_nonconformance.inspection_id IS '关联检验单号';
COMMENT ON COLUMN qa_nonconformance.product_code IS '产品/物料编码';
COMMENT ON COLUMN qa_nonconformance.batch_no IS '批次号';
COMMENT ON COLUMN qa_nonconformance.defect_desc IS '不良现象描述';
COMMENT ON COLUMN qa_nonconformance.defect_level IS '不良等级：轻微/一般/严重/致命';
COMMENT ON COLUMN qa_nonconformance.disposition IS '处置方式：返工/返修/让步接收/报废/退供应商';
COMMENT ON COLUMN qa_nonconformance.responsible_dept IS '责任部门';
COMMENT ON COLUMN qa_nonconformance.status IS '处理状态：待处理/处理中/已关闭';
COMMENT ON COLUMN qa_nonconformance.created_at IS '记录日期';

-- 质量纠正预防措施（CAPA）：原因分析与整改闭环
DROP TABLE IF EXISTS qa_capa CASCADE;
CREATE TABLE qa_capa (
  capa_id VARCHAR(32) PRIMARY KEY,
  nc_id VARCHAR(32) NULL,
  issue_desc VARCHAR(255) NOT NULL,
  root_cause VARCHAR(500) NULL,
  action_plan VARCHAR(500) NULL,
  owner_name VARCHAR(64) NULL,
  due_date DATE NULL,
  status VARCHAR(16) NOT NULL,
  closed_date DATE NULL
);
COMMENT ON TABLE qa_capa IS '质量纠正预防措施（CAPA）：原因分析与整改闭环';
COMMENT ON COLUMN qa_capa.capa_id IS '整改单号';
COMMENT ON COLUMN qa_capa.nc_id IS '关联不合格品记录编号';
COMMENT ON COLUMN qa_capa.issue_desc IS '问题描述';
COMMENT ON COLUMN qa_capa.root_cause IS '根因分析';
COMMENT ON COLUMN qa_capa.action_plan IS '纠正预防措施计划';
COMMENT ON COLUMN qa_capa.owner_name IS '整改负责人';
COMMENT ON COLUMN qa_capa.due_date IS '计划完成日期';
COMMENT ON COLUMN qa_capa.status IS '整改状态：待整改/整改中/待验证/已关闭';
COMMENT ON COLUMN qa_capa.closed_date IS '关闭日期';

-- PLM 产品工程主数据：版本与生命周期
DROP TABLE IF EXISTS plm_product CASCADE;
CREATE TABLE plm_product (
  product_code VARCHAR(32) PRIMARY KEY,
  product_name VARCHAR(128) NOT NULL,
  version VARCHAR(16) NOT NULL,
  category VARCHAR(64) NOT NULL,
  lifecycle_status VARCHAR(16) NOT NULL,
  owner_name VARCHAR(64) NULL,
  release_date DATE NULL,
  standard_cost NUMERIC(14,2) NOT NULL
);
COMMENT ON TABLE plm_product IS 'PLM 产品工程主数据：版本与生命周期';
COMMENT ON COLUMN plm_product.product_code IS '产品编码';
COMMENT ON COLUMN plm_product.product_name IS '产品名称';
COMMENT ON COLUMN plm_product.version IS '当前工程版本，如 V1.2';
COMMENT ON COLUMN plm_product.category IS '产品类别';
COMMENT ON COLUMN plm_product.lifecycle_status IS '生命周期状态：研发/试产/量产/停产';
COMMENT ON COLUMN plm_product.owner_name IS '产品负责人';
COMMENT ON COLUMN plm_product.release_date IS '量产发布日期';
COMMENT ON COLUMN plm_product.standard_cost IS '标准制造成本（元）';

-- 产品 BOM 版本：物料清单主表
DROP TABLE IF EXISTS plm_bom CASCADE;
CREATE TABLE plm_bom (
  bom_id VARCHAR(32) PRIMARY KEY,
  product_code VARCHAR(32) NOT NULL,
  version VARCHAR(16) NOT NULL,
  status VARCHAR(16) NOT NULL,
  effective_date DATE NULL,
  owner_name VARCHAR(64) NULL
);
COMMENT ON TABLE plm_bom IS '产品 BOM 版本：物料清单主表';
COMMENT ON COLUMN plm_bom.bom_id IS 'BOM 编号';
COMMENT ON COLUMN plm_bom.product_code IS '产品编码';
COMMENT ON COLUMN plm_bom.version IS 'BOM 版本号';
COMMENT ON COLUMN plm_bom.status IS 'BOM 状态：设计中/已发布/已停用';
COMMENT ON COLUMN plm_bom.effective_date IS '生效日期';
COMMENT ON COLUMN plm_bom.owner_name IS 'BOM 负责人';

-- BOM 明细：组成物料、用量与损耗率
DROP TABLE IF EXISTS plm_bom_item CASCADE;
CREATE TABLE plm_bom_item (
  bom_item_id VARCHAR(32) PRIMARY KEY,
  bom_id VARCHAR(32) NOT NULL,
  material_code VARCHAR(32) NOT NULL,
  material_name VARCHAR(128) NOT NULL,
  quantity NUMERIC(12,3) NOT NULL,
  unit VARCHAR(16) NOT NULL,
  loss_rate NUMERIC(6,4) NOT NULL
);
COMMENT ON TABLE plm_bom_item IS 'BOM 明细：组成物料、用量与损耗率';
COMMENT ON COLUMN plm_bom_item.bom_item_id IS 'BOM 明细行号';
COMMENT ON COLUMN plm_bom_item.bom_id IS 'BOM 编号';
COMMENT ON COLUMN plm_bom_item.material_code IS '物料编码';
COMMENT ON COLUMN plm_bom_item.material_name IS '物料名称';
COMMENT ON COLUMN plm_bom_item.quantity IS '单位用量';
COMMENT ON COLUMN plm_bom_item.unit IS '用量单位';
COMMENT ON COLUMN plm_bom_item.loss_rate IS '损耗率，如 0.0200 表示 2%';

-- 工艺路线：产品各工序、车间与标准工时
DROP TABLE IF EXISTS plm_routing CASCADE;
CREATE TABLE plm_routing (
  routing_id VARCHAR(32) PRIMARY KEY,
  product_code VARCHAR(32) NOT NULL,
  process_no INTEGER NOT NULL,
  process_name VARCHAR(64) NOT NULL,
  workshop VARCHAR(64) NOT NULL,
  standard_hours NUMERIC(8,2) NOT NULL,
  equipment_type VARCHAR(64) NULL
);
COMMENT ON TABLE plm_routing IS '工艺路线：产品各工序、车间与标准工时';
COMMENT ON COLUMN plm_routing.routing_id IS '工艺路线行号';
COMMENT ON COLUMN plm_routing.product_code IS '产品编码';
COMMENT ON COLUMN plm_routing.process_no IS '工序序号';
COMMENT ON COLUMN plm_routing.process_name IS '工序名称';
COMMENT ON COLUMN plm_routing.workshop IS '加工车间';
COMMENT ON COLUMN plm_routing.standard_hours IS '标准工时（小时/件）';
COMMENT ON COLUMN plm_routing.equipment_type IS '设备类型要求';

-- 售后服务工单：客户报修、派工与闭环
DROP TABLE IF EXISTS svc_service_order CASCADE;
CREATE TABLE svc_service_order (
  service_order_id VARCHAR(32) PRIMARY KEY,
  customer_id VARCHAR(32) NOT NULL,
  product_code VARCHAR(32) NOT NULL,
  problem_desc VARCHAR(500) NOT NULL,
  priority VARCHAR(16) NOT NULL,
  status VARCHAR(16) NOT NULL,
  assignee VARCHAR(64) NULL,
  created_at DATE NOT NULL,
  closed_at DATE NULL
);
COMMENT ON TABLE svc_service_order IS '售后服务工单：客户报修、派工与闭环';
COMMENT ON COLUMN svc_service_order.service_order_id IS '售后工单号';
COMMENT ON COLUMN svc_service_order.customer_id IS '客户编码';
COMMENT ON COLUMN svc_service_order.product_code IS '产品编码';
COMMENT ON COLUMN svc_service_order.problem_desc IS '故障/问题描述';
COMMENT ON COLUMN svc_service_order.priority IS '优先级：紧急/高/中/低';
COMMENT ON COLUMN svc_service_order.status IS '工单状态：待派工/处理中/待验收/已关闭';
COMMENT ON COLUMN svc_service_order.assignee IS '服务工程师';
COMMENT ON COLUMN svc_service_order.created_at IS '报修日期';
COMMENT ON COLUMN svc_service_order.closed_at IS '关闭日期';

-- 客户投诉：投诉类型、严重程度与处理闭环
DROP TABLE IF EXISTS svc_complaint CASCADE;
CREATE TABLE svc_complaint (
  complaint_id VARCHAR(32) PRIMARY KEY,
  customer_id VARCHAR(32) NOT NULL,
  service_order_id VARCHAR(32) NULL,
  complaint_type VARCHAR(32) NOT NULL,
  content VARCHAR(500) NOT NULL,
  severity VARCHAR(16) NOT NULL,
  status VARCHAR(16) NOT NULL,
  handler VARCHAR(64) NULL,
  created_at DATE NOT NULL,
  resolved_at DATE NULL
);
COMMENT ON TABLE svc_complaint IS '客户投诉：投诉类型、严重程度与处理闭环';
COMMENT ON COLUMN svc_complaint.complaint_id IS '投诉编号';
COMMENT ON COLUMN svc_complaint.customer_id IS '客户编码';
COMMENT ON COLUMN svc_complaint.service_order_id IS '关联售后工单号';
COMMENT ON COLUMN svc_complaint.complaint_type IS '投诉类型：产品质量/交付延迟/服务态度/备件供应/其他';
COMMENT ON COLUMN svc_complaint.content IS '投诉内容';
COMMENT ON COLUMN svc_complaint.severity IS '严重程度：高/中/低';
COMMENT ON COLUMN svc_complaint.status IS '处理状态：待处理/处理中/已解决/已关闭';
COMMENT ON COLUMN svc_complaint.handler IS '处理人';
COMMENT ON COLUMN svc_complaint.created_at IS '投诉日期';
COMMENT ON COLUMN svc_complaint.resolved_at IS '解决日期';

-- 售后备件领用：服务工单耗用的备件与成本
DROP TABLE IF EXISTS svc_spare_usage CASCADE;
CREATE TABLE svc_spare_usage (
  usage_id VARCHAR(32) PRIMARY KEY,
  service_order_id VARCHAR(32) NOT NULL,
  material_code VARCHAR(32) NOT NULL,
  quantity INTEGER NOT NULL,
  usage_date DATE NOT NULL,
  engineer_name VARCHAR(64) NULL,
  cost_amount NUMERIC(14,2) NOT NULL
);
COMMENT ON TABLE svc_spare_usage IS '售后备件领用：服务工单耗用的备件与成本';
COMMENT ON COLUMN svc_spare_usage.usage_id IS '备件领用编号';
COMMENT ON COLUMN svc_spare_usage.service_order_id IS '售后工单号';
COMMENT ON COLUMN svc_spare_usage.material_code IS '备件物料编码';
COMMENT ON COLUMN svc_spare_usage.quantity IS '领用数量';
COMMENT ON COLUMN svc_spare_usage.usage_date IS '领用日期';
COMMENT ON COLUMN svc_spare_usage.engineer_name IS '领用工程师';
COMMENT ON COLUMN svc_spare_usage.cost_amount IS '备件成本金额（元）';

-- 组织部门：部门层级、负责人与成本中心
DROP TABLE IF EXISTS hr_department CASCADE;
CREATE TABLE hr_department (
  dept_id VARCHAR(32) PRIMARY KEY,
  dept_name VARCHAR(128) NOT NULL,
  parent_dept VARCHAR(128) NULL,
  manager_name VARCHAR(64) NULL,
  location VARCHAR(128) NULL,
  cost_center VARCHAR(64) NULL
);
COMMENT ON TABLE hr_department IS '组织部门：部门层级、负责人与成本中心';
COMMENT ON COLUMN hr_department.dept_id IS '部门编码';
COMMENT ON COLUMN hr_department.dept_name IS '部门名称';
COMMENT ON COLUMN hr_department.parent_dept IS '上级部门名称';
COMMENT ON COLUMN hr_department.manager_name IS '部门负责人';
COMMENT ON COLUMN hr_department.location IS '办公地点';
COMMENT ON COLUMN hr_department.cost_center IS '成本中心编码';

-- 员工主数据：岗位、入职与薪酬基础信息
DROP TABLE IF EXISTS hr_employee CASCADE;
CREATE TABLE hr_employee (
  employee_id VARCHAR(32) PRIMARY KEY,
  employee_name VARCHAR(64) NOT NULL,
  dept_id VARCHAR(32) NOT NULL,
  position VARCHAR(64) NOT NULL,
  hire_date DATE NOT NULL,
  status VARCHAR(16) NOT NULL,
  phone VARCHAR(32) NULL,
  email VARCHAR(128) NULL,
  base_salary NUMERIC(14,2) NOT NULL
);
COMMENT ON TABLE hr_employee IS '员工主数据：岗位、入职与薪酬基础信息';
COMMENT ON COLUMN hr_employee.employee_id IS '员工工号';
COMMENT ON COLUMN hr_employee.employee_name IS '员工姓名（敏感）';
COMMENT ON COLUMN hr_employee.dept_id IS '所属部门编码';
COMMENT ON COLUMN hr_employee.position IS '岗位名称';
COMMENT ON COLUMN hr_employee.hire_date IS '入职日期';
COMMENT ON COLUMN hr_employee.status IS '在职状态：在职/试用/离职/休假';
COMMENT ON COLUMN hr_employee.phone IS '联系电话（敏感）';
COMMENT ON COLUMN hr_employee.email IS '企业邮箱';
COMMENT ON COLUMN hr_employee.base_salary IS '月基本工资（元，敏感）';

-- 考勤记录：每日打卡、出勤与加班
DROP TABLE IF EXISTS hr_attendance CASCADE;
CREATE TABLE hr_attendance (
  attendance_id VARCHAR(32) PRIMARY KEY,
  employee_id VARCHAR(32) NOT NULL,
  attend_date DATE NOT NULL,
  check_in VARCHAR(8) NULL,
  check_out VARCHAR(8) NULL,
  status VARCHAR(16) NOT NULL,
  work_hours NUMERIC(5,2) NOT NULL,
  overtime_hours NUMERIC(5,2) NOT NULL
);
COMMENT ON TABLE hr_attendance IS '考勤记录：每日打卡、出勤与加班';
COMMENT ON COLUMN hr_attendance.attendance_id IS '考勤记录编号';
COMMENT ON COLUMN hr_attendance.employee_id IS '员工工号';
COMMENT ON COLUMN hr_attendance.attend_date IS '考勤日期';
COMMENT ON COLUMN hr_attendance.check_in IS '上班打卡时间，如 08:28';
COMMENT ON COLUMN hr_attendance.check_out IS '下班打卡时间，如 17:35';
COMMENT ON COLUMN hr_attendance.status IS '考勤状态：正常/迟到/早退/请假/缺勤/出差';
COMMENT ON COLUMN hr_attendance.work_hours IS '工作时长（小时）';
COMMENT ON COLUMN hr_attendance.overtime_hours IS '加班时长（小时）';

-- 绩效考核：周期、得分、等级与评语
DROP TABLE IF EXISTS hr_performance CASCADE;
CREATE TABLE hr_performance (
  performance_id VARCHAR(32) PRIMARY KEY,
  employee_id VARCHAR(32) NOT NULL,
  period VARCHAR(16) NOT NULL,
  score NUMERIC(5,2) NOT NULL,
  grade VARCHAR(8) NOT NULL,
  reviewer VARCHAR(64) NULL,
  review_date DATE NOT NULL,
  remark VARCHAR(255) NULL
);
COMMENT ON TABLE hr_performance IS '绩效考核：周期、得分、等级与评语';
COMMENT ON COLUMN hr_performance.performance_id IS '绩效考核编号';
COMMENT ON COLUMN hr_performance.employee_id IS '员工工号';
COMMENT ON COLUMN hr_performance.period IS '考核周期，如 2026Q4';
COMMENT ON COLUMN hr_performance.score IS '绩效得分（0-100）';
COMMENT ON COLUMN hr_performance.grade IS '绩效等级：S/A/B/C/D';
COMMENT ON COLUMN hr_performance.reviewer IS '考核人';
COMMENT ON COLUMN hr_performance.review_date IS '考核日期';
COMMENT ON COLUMN hr_performance.remark IS '绩效评语';

CREATE INDEX idx_sales_order_customer ON sales_order(customer_id);
CREATE INDEX idx_sales_order_date ON sales_order(order_date);
CREATE INDEX idx_sales_payment_order ON sales_payment(order_id);
CREATE INDEX idx_fin_receivable_customer ON fin_receivable(customer_id);
CREATE INDEX idx_fin_payable_supplier ON fin_payable(supplier_id);
CREATE INDEX idx_pur_order_supplier ON pur_order(supplier_id);
CREATE INDEX idx_inv_stock_material ON inv_stock_balance(material_code);
CREATE INDEX idx_prod_wo_order ON prod_work_order(order_id);
CREATE INDEX idx_prod_wo_product ON prod_work_order(product_code);
CREATE INDEX idx_qa_inspection_wo ON qa_inspection(work_order_id);
CREATE INDEX idx_svc_order_customer ON svc_service_order(customer_id);
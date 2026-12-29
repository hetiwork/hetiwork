# -*- coding: utf-8 -*-
"""Generate HeTi-Business enterprise schema, seed data, views and platform ontology/docs/API SQL."""
from pathlib import Path
from datetime import date, timedelta
import json, random, hashlib

random.seed(20261229)
BASE = Path(__file__).parent

def q(v):
    if v is None: return "NULL"
    if isinstance(v, bool): return "TRUE" if v else "FALSE"
    if isinstance(v, (int, float)): return str(v)
    return "'" + str(v).replace("'", "''") + "'"

# table meta: list of (name, sqltype, pk, nullable, note)
T = {}
def table(name, desc, cols):
    T[name] = {"description": desc, "fields": []}
    for c in cols:
        cn, ct, pk, nullable, note = c
        T[name]["fields"].append({"name": cn, "type": ct, "primaryKey": pk, "nullable": nullable, "note": note})

table("crm_customer", "CRM 客户主数据：客户基本信息、等级、信用额度与归属", [
 ("customer_id","VARCHAR(32)",True,False,"客户唯一编码，如 C001"),
 ("customer_name","VARCHAR(128)",False,False,"客户企业全称"),
 ("customer_type","VARCHAR(32)",False,False,"客户类型：战略客户/重点客户/普通客户/潜在客户"),
 ("industry","VARCHAR(64)",False,True,"所属行业"),
 ("region","VARCHAR(32)",False,False,"所属销售大区：华东/华南/华北/西南/海外"),
 ("owner_name","VARCHAR(64)",False,True,"客户归属销售负责人"),
 ("credit_level","VARCHAR(8)",False,False,"信用等级：AAA/AA/A/B/C"),
 ("credit_limit","NUMERIC(14,2)",False,False,"授信额度（元）"),
 ("status","VARCHAR(16)",False,False,"客户状态：合作中/跟进中/暂停合作"),
 ("created_at","DATE",False,False,"客户建档日期"),
 ("remark","VARCHAR(255)",False,True,"备注"),
])
table("crm_contact", "CRM 联系人：客户侧关键联系人及联系方式", [
 ("contact_id","VARCHAR(32)",True,False,"联系人唯一编码"),
 ("customer_id","VARCHAR(32)",False,False,"所属客户编码"),
 ("contact_name","VARCHAR(64)",False,False,"联系人姓名"),
 ("position","VARCHAR(64)",False,True,"联系人职务"),
 ("phone","VARCHAR(32)",False,False,"联系电话（敏感）"),
 ("email","VARCHAR(128)",False,True,"电子邮箱"),
 ("is_primary","BOOLEAN",False,False,"是否主联系人"),
 ("created_at","DATE",False,False,"创建日期"),
])
table("crm_opportunity", "CRM 商机：销售机会阶段、预计金额与赢单概率", [
 ("opportunity_id","VARCHAR(32)",True,False,"商机编号"),
 ("opportunity_name","VARCHAR(128)",False,False,"商机名称"),
 ("customer_id","VARCHAR(32)",False,False,"所属客户编码"),
 ("stage","VARCHAR(32)",False,False,"商机阶段：线索/初步接触/需求确认/方案报价/谈判/赢单/输单"),
 ("expected_amount","NUMERIC(14,2)",False,False,"预计成交金额（元）"),
 ("win_rate","INTEGER",False,False,"赢单概率（%）"),
 ("expected_close_date","DATE",False,True,"预计成交日期"),
 ("owner_name","VARCHAR(64)",False,True,"商机负责人"),
 ("status","VARCHAR(16)",False,False,"商机状态：进行中/已赢单/已输单/暂停"),
 ("created_at","DATE",False,False,"创建日期"),
])
table("crm_follow_up", "CRM 跟进记录：客户拜访、电话、邮件等跟进流水", [
 ("follow_up_id","VARCHAR(32)",True,False,"跟进记录编号"),
 ("customer_id","VARCHAR(32)",False,False,"客户编码"),
 ("opportunity_id","VARCHAR(32)",False,True,"关联商机编号"),
 ("follow_up_type","VARCHAR(32)",False,False,"跟进方式：拜访/电话/邮件/微信/会议"),
 ("content","VARCHAR(500)",False,False,"跟进内容摘要"),
 ("follow_up_at","DATE",False,False,"跟进日期"),
 ("operator_name","VARCHAR(64)",False,True,"跟进人"),
 ("next_plan","VARCHAR(255)",False,True,"下一步计划"),
])
table("sales_order", "销售订单主表：合同、金额与履约状态", [
 ("order_id","VARCHAR(32)",True,False,"销售订单编号，如 SO2026001"),
 ("customer_id","VARCHAR(32)",False,False,"客户编码"),
 ("contract_no","VARCHAR(64)",False,False,"销售合同编号"),
 ("order_date","DATE",False,False,"下单日期"),
 ("delivery_date","DATE",False,True,"约定交付日期"),
 ("total_amount","NUMERIC(14,2)",False,False,"订单含税总金额（元）"),
 ("paid_amount","NUMERIC(14,2)",False,False,"已回款金额（元）"),
 ("status","VARCHAR(16)",False,False,"订单状态：待确认/生产中/待发货/已发货/已完成/已取消"),
 ("salesperson","VARCHAR(64)",False,True,"销售负责人"),
 ("region","VARCHAR(32)",False,False,"所属销售大区"),
])
table("sales_order_item", "销售订单明细：产品、数量、单价与行金额", [
 ("item_id","VARCHAR(32)",True,False,"订单明细行号"),
 ("order_id","VARCHAR(32)",False,False,"销售订单编号"),
 ("product_code","VARCHAR(32)",False,False,"产品编码"),
 ("product_name","VARCHAR(128)",False,False,"产品名称"),
 ("quantity","INTEGER",False,False,"订购数量"),
 ("unit_price","NUMERIC(14,2)",False,False,"含税单价（元）"),
 ("amount","NUMERIC(14,2)",False,False,"行金额（元）= 数量 × 单价"),
])
table("sales_delivery", "销售发货单：订单发货、物流与签收", [
 ("delivery_id","VARCHAR(32)",True,False,"发货单号"),
 ("order_id","VARCHAR(32)",False,False,"销售订单编号"),
 ("delivery_date","DATE",False,False,"发货日期"),
 ("logistics_no","VARCHAR(64)",False,True,"物流运单号"),
 ("quantity","INTEGER",False,False,"本次发货数量"),
 ("status","VARCHAR(16)",False,False,"发货状态：待发货/运输中/已签收"),
 ("receiver","VARCHAR(64)",False,True,"收货人"),
])
table("sales_payment", "销售回款记录：订单回款、方式与开票", [
 ("payment_id","VARCHAR(32)",True,False,"回款记录编号"),
 ("order_id","VARCHAR(32)",False,False,"销售订单编号"),
 ("payment_date","DATE",False,False,"回款日期"),
 ("payment_amount","NUMERIC(14,2)",False,False,"回款金额（元，敏感）"),
 ("payment_method","VARCHAR(32)",False,False,"回款方式：银行转账/承兑汇票/现金"),
 ("status","VARCHAR(16)",False,False,"回款状态：已到账/待核销/已核销"),
 ("invoice_no","VARCHAR(64)",False,True,"发票号码"),
])
table("fin_voucher", "财务凭证主表：记账凭证与借贷金额", [
 ("voucher_id","VARCHAR(32)",True,False,"凭证唯一编号"),
 ("voucher_no","VARCHAR(32)",False,False,"凭证字号"),
 ("voucher_date","DATE",False,False,"记账日期"),
 ("period","VARCHAR(8)",False,False,"会计期间，如 2026-12"),
 ("voucher_type","VARCHAR(32)",False,False,"凭证类型：记/收/付/转"),
 ("summary","VARCHAR(255)",False,False,"凭证摘要"),
 ("debit_amount","NUMERIC(14,2)",False,False,"借方金额（元）"),
 ("credit_amount","NUMERIC(14,2)",False,False,"贷方金额（元）"),
 ("status","VARCHAR(16)",False,False,"凭证状态：草稿/已审核/已过账"),
 ("prepared_by","VARCHAR(64)",False,True,"制单人"),
])
table("fin_receivable", "应收账款：按客户/订单的应收与逾期情况", [
 ("receivable_id","VARCHAR(32)",True,False,"应收单号"),
 ("customer_id","VARCHAR(32)",False,False,"客户编码"),
 ("order_id","VARCHAR(32)",False,False,"销售订单编号"),
 ("due_date","DATE",False,False,"应收到期日"),
 ("receivable_amount","NUMERIC(14,2)",False,False,"应收金额（元）"),
 ("received_amount","NUMERIC(14,2)",False,False,"已收金额（元）"),
 ("overdue_days","INTEGER",False,False,"逾期天数，0 表示未逾期"),
 ("status","VARCHAR(16)",False,False,"应收状态：未到期/部分回款/已回款/逾期"),
])
table("fin_payable", "应付账款：按供应商/采购单的应付与付款情况", [
 ("payable_id","VARCHAR(32)",True,False,"应付单号"),
 ("supplier_id","VARCHAR(32)",False,False,"供应商编码"),
 ("order_id","VARCHAR(32)",False,False,"采购订单编号"),
 ("due_date","DATE",False,False,"应付到期日"),
 ("payable_amount","NUMERIC(14,2)",False,False,"应付金额（元）"),
 ("paid_amount","NUMERIC(14,2)",False,False,"已付金额（元）"),
 ("overdue_days","INTEGER",False,False,"逾期天数"),
 ("status","VARCHAR(16)",False,False,"应付状态：未到期/部分付款/已付款/逾期"),
])
table("fin_expense_claim", "费用报销单：员工差旅、招待、办公等报销", [
 ("claim_id","VARCHAR(32)",True,False,"报销单号"),
 ("employee_name","VARCHAR(64)",False,False,"报销人"),
 ("department","VARCHAR(64)",False,False,"所属部门"),
 ("claim_type","VARCHAR(32)",False,False,"费用类型：差旅费/业务招待费/办公费/交通费/培训费"),
 ("claim_amount","NUMERIC(14,2)",False,False,"报销金额（元）"),
 ("apply_date","DATE",False,False,"申请日期"),
 ("approve_status","VARCHAR(16)",False,False,"审批状态：待审批/已通过/已驳回/已付款"),
 ("approver","VARCHAR(64)",False,True,"审批人"),
 ("cost_center","VARCHAR(64)",False,True,"成本中心"),
])
table("fin_budget", "部门预算：年度预算编制与执行", [
 ("budget_id","VARCHAR(32)",True,False,"预算编号"),
 ("budget_year","INTEGER",False,False,"预算年度"),
 ("department","VARCHAR(64)",False,False,"预算归属部门"),
 ("subject","VARCHAR(64)",False,False,"预算科目，如 销售收入/采购成本/研发费用"),
 ("budget_amount","NUMERIC(14,2)",False,False,"预算金额（元）"),
 ("used_amount","NUMERIC(14,2)",False,False,"已执行金额（元）"),
 ("frozen_amount","NUMERIC(14,2)",False,False,"冻结金额（元）"),
 ("status","VARCHAR(16)",False,False,"预算状态：编制中/已审批/执行中/已关闭"),
])
table("pur_supplier", "供应商主数据：准入、分类与信用等级", [
 ("supplier_id","VARCHAR(32)",True,False,"供应商编码"),
 ("supplier_name","VARCHAR(128)",False,False,"供应商名称"),
 ("category","VARCHAR(64)",False,False,"供应类别：原材料/标准件/外协加工/设备/服务"),
 ("contact_name","VARCHAR(64)",False,True,"联系人"),
 ("phone","VARCHAR(32)",False,True,"联系电话"),
 ("tax_no","VARCHAR(64)",False,False,"纳税人识别号（敏感）"),
 ("credit_level","VARCHAR(8)",False,False,"供应商等级：A/B/C/D"),
 ("status","VARCHAR(16)",False,False,"准入状态：合格/考察中/暂停/淘汰"),
 ("created_at","DATE",False,False,"准入日期"),
])
table("pur_order", "采购订单：供应商采购下单与金额", [
 ("order_id","VARCHAR(32)",True,False,"采购订单编号，如 PO2026001"),
 ("supplier_id","VARCHAR(32)",False,False,"供应商编码"),
 ("order_date","DATE",False,False,"采购下单日期"),
 ("expected_date","DATE",False,True,"约定到货日期"),
 ("total_amount","NUMERIC(14,2)",False,False,"采购含税总金额（元）"),
 ("status","VARCHAR(16)",False,False,"采购状态：待确认/已下单/部分到货/已入库/已关闭"),
 ("buyer","VARCHAR(64)",False,True,"采购员"),
 ("contract_no","VARCHAR(64)",False,True,"采购合同号"),
])
table("pur_receipt", "采购入库单：到货验收与入库", [
 ("receipt_id","VARCHAR(32)",True,False,"入库单号"),
 ("order_id","VARCHAR(32)",False,False,"采购订单编号"),
 ("supplier_id","VARCHAR(32)",False,False,"供应商编码"),
 ("receipt_date","DATE",False,False,"到货入库日期"),
 ("received_amount","NUMERIC(14,2)",False,False,"到货金额（元）"),
 ("warehouse","VARCHAR(64)",False,False,"入库仓库"),
 ("status","VARCHAR(16)",False,False,"入库状态：待检验/已入库/让步接收/退货"),
 ("inspector","VARCHAR(64)",False,True,"检验员"),
])
table("pur_reconciliation", "供应商对账：采购入库与发票差异核对", [
 ("reconcile_id","VARCHAR(32)",True,False,"对账单号"),
 ("supplier_id","VARCHAR(32)",False,False,"供应商编码"),
 ("order_id","VARCHAR(32)",False,False,"采购订单编号"),
 ("period","VARCHAR(8)",False,False,"对账期间，如 2026-12"),
 ("invoice_amount","NUMERIC(14,2)",False,False,"发票金额（元）"),
 ("received_amount","NUMERIC(14,2)",False,False,"入库金额（元）"),
 ("diff_amount","NUMERIC(14,2)",False,False,"差异金额（元）= 发票金额 - 入库金额"),
 ("status","VARCHAR(16)",False,False,"对账状态：待对账/差异待确认/已确认"),
 ("confirmed_at","DATE",False,True,"确认日期"),
])
table("inv_material", "物料主数据：原材料、半成品、成品与备件", [
 ("material_code","VARCHAR(32)",True,False,"物料编码"),
 ("material_name","VARCHAR(128)",False,False,"物料名称"),
 ("category","VARCHAR(64)",False,False,"物料类别：原材料/标准件/半成品/成品/备件"),
 ("spec","VARCHAR(128)",False,True,"规格型号"),
 ("unit","VARCHAR(16)",False,False,"计量单位"),
 ("safety_stock","INTEGER",False,False,"安全库存数量"),
 ("standard_cost","NUMERIC(14,2)",False,False,"标准成本（元）"),
 ("status","VARCHAR(16)",False,False,"物料状态：启用/停用"),
])
table("inv_warehouse", "仓库主数据：仓库位置与负责人", [
 ("warehouse_code","VARCHAR(32)",True,False,"仓库编码"),
 ("warehouse_name","VARCHAR(128)",False,False,"仓库名称"),
 ("location","VARCHAR(128)",False,True,"仓库地址/区域"),
 ("manager","VARCHAR(64)",False,True,"仓库负责人"),
 ("capacity","INTEGER",False,False,"库容（托盘位）"),
 ("status","VARCHAR(16)",False,False,"仓库状态：启用/停用"),
])
table("inv_stock_balance", "库存余额：物料在各仓库的现存与可用数量", [
 ("balance_id","VARCHAR(32)",True,False,"库存余额编号"),
 ("material_code","VARCHAR(32)",False,False,"物料编码"),
 ("warehouse_code","VARCHAR(32)",False,False,"仓库编码"),
 ("on_hand_qty","INTEGER",False,False,"现存数量"),
 ("locked_qty","INTEGER",False,False,"锁定/占用数量"),
 ("available_qty","INTEGER",False,False,"可用数量 = 现存 - 锁定"),
 ("last_updated","DATE",False,False,"最后更新日期"),
])
table("inv_stock_txn", "出入库流水：采购入库、生产领料、销售出库等", [
 ("txn_id","VARCHAR(32)",True,False,"流水编号"),
 ("material_code","VARCHAR(32)",False,False,"物料编码"),
 ("warehouse_code","VARCHAR(32)",False,False,"仓库编码"),
 ("txn_type","VARCHAR(32)",False,False,"流水类型：采购入库/生产领料/销售出库/生产入库/盘点调整"),
 ("quantity","INTEGER",False,False,"变动数量，入库为正、出库为负"),
 ("txn_date","DATE",False,False,"业务日期"),
 ("related_order","VARCHAR(64)",False,True,"关联订单号或工单号"),
 ("operator_name","VARCHAR(64)",False,True,"经办人"),
])
table("prod_product", "产品主数据：产品型号、类别与标准价格", [
 ("product_code","VARCHAR(32)",True,False,"产品编码"),
 ("product_name","VARCHAR(128)",False,False,"产品名称"),
 ("model","VARCHAR(64)",False,True,"产品型号"),
 ("category","VARCHAR(64)",False,False,"产品类别：精密轴套/液压阀/传动组件/传感器/电机组件"),
 ("unit","VARCHAR(16)",False,False,"计量单位"),
 ("standard_price","NUMERIC(14,2)",False,False,"标准售价（元）"),
 ("status","VARCHAR(16)",False,False,"产品状态：在产/试产/停产"),
 ("created_at","DATE",False,False,"创建日期"),
])
table("prod_work_order", "生产工单：销售订单对应的生产计划与完工进度", [
 ("work_order_id","VARCHAR(32)",True,False,"生产工单号，如 WO2026001"),
 ("order_id","VARCHAR(32)",False,True,"关联销售订单号"),
 ("product_code","VARCHAR(32)",False,False,"产品编码"),
 ("plan_qty","INTEGER",False,False,"计划生产数量"),
 ("completed_qty","INTEGER",False,False,"已完工合格数量"),
 ("workshop","VARCHAR(64)",False,False,"生产车间"),
 ("plan_start_date","DATE",False,False,"计划开工日期"),
 ("plan_end_date","DATE",False,False,"计划完工日期"),
 ("status","VARCHAR(16)",False,False,"工单状态：待下达/生产中/已完成/已暂停"),
 ("priority","VARCHAR(16)",False,False,"优先级：高/中/低"),
])
table("prod_process_report", "工序报工：各工序完成数量、合格数与工时", [
 ("report_id","VARCHAR(32)",True,False,"报工记录编号"),
 ("work_order_id","VARCHAR(32)",False,False,"生产工单号"),
 ("process_name","VARCHAR(64)",False,False,"工序名称：下料/粗车/精车/铣削/磨削/装配/检验"),
 ("worker_name","VARCHAR(64)",False,True,"报工人员"),
 ("report_qty","INTEGER",False,False,"报工数量"),
 ("qualified_qty","INTEGER",False,False,"合格数量"),
 ("report_date","DATE",False,False,"报工日期"),
 ("hours","NUMERIC(8,2)",False,False,"耗用工时"),
])
table("prod_equipment", "生产设备：设备台账、状态与保养计划", [
 ("equipment_id","VARCHAR(32)",True,False,"设备编号"),
 ("equipment_name","VARCHAR(128)",False,False,"设备名称"),
 ("workshop","VARCHAR(64)",False,False,"所在车间"),
 ("model","VARCHAR(64)",False,True,"设备型号"),
 ("status","VARCHAR(16)",False,False,"设备状态：运行/待机/维修/停用"),
 ("purchased_date","DATE",False,True,"购置日期"),
 ("maintenance_due_date","DATE",False,True,"下次保养日期"),
])
table("qa_inspection", "质量检验单：来料/过程/成品检验结果", [
 ("inspection_id","VARCHAR(32)",True,False,"检验单号"),
 ("inspection_type","VARCHAR(32)",False,False,"检验类型：IQC 来料检验/IPQC 过程检验/OQC 成品检验"),
 ("work_order_id","VARCHAR(32)",False,True,"关联生产工单号"),
 ("product_code","VARCHAR(32)",False,True,"产品或物料编码"),
 ("batch_no","VARCHAR(64)",False,False,"批次号"),
 ("inspect_qty","INTEGER",False,False,"检验数量"),
 ("qualified_qty","INTEGER",False,False,"合格数量"),
 ("defect_qty","INTEGER",False,False,"不良数量"),
 ("result","VARCHAR(16)",False,False,"检验结论：合格/让步接收/不合格"),
 ("inspector","VARCHAR(64)",False,True,"检验员"),
 ("inspect_date","DATE",False,False,"检验日期"),
])
table("qa_nonconformance", "不合格品记录：不良描述、等级与处置", [
 ("nc_id","VARCHAR(32)",True,False,"不合格品记录编号"),
 ("inspection_id","VARCHAR(32)",False,False,"关联检验单号"),
 ("product_code","VARCHAR(32)",False,True,"产品/物料编码"),
 ("batch_no","VARCHAR(64)",False,False,"批次号"),
 ("defect_desc","VARCHAR(255)",False,False,"不良现象描述"),
 ("defect_level","VARCHAR(16)",False,False,"不良等级：轻微/一般/严重/致命"),
 ("disposition","VARCHAR(32)",False,False,"处置方式：返工/返修/让步接收/报废/退供应商"),
 ("responsible_dept","VARCHAR(64)",False,True,"责任部门"),
 ("status","VARCHAR(16)",False,False,"处理状态：待处理/处理中/已关闭"),
 ("created_at","DATE",False,False,"记录日期"),
])
table("qa_capa", "质量纠正预防措施（CAPA）：原因分析与整改闭环", [
 ("capa_id","VARCHAR(32)",True,False,"整改单号"),
 ("nc_id","VARCHAR(32)",False,True,"关联不合格品记录编号"),
 ("issue_desc","VARCHAR(255)",False,False,"问题描述"),
 ("root_cause","VARCHAR(500)",False,True,"根因分析"),
 ("action_plan","VARCHAR(500)",False,True,"纠正预防措施计划"),
 ("owner_name","VARCHAR(64)",False,True,"整改负责人"),
 ("due_date","DATE",False,True,"计划完成日期"),
 ("status","VARCHAR(16)",False,False,"整改状态：待整改/整改中/待验证/已关闭"),
 ("closed_date","DATE",False,True,"关闭日期"),
])
table("plm_product", "PLM 产品工程主数据：版本与生命周期", [
 ("product_code","VARCHAR(32)",True,False,"产品编码"),
 ("product_name","VARCHAR(128)",False,False,"产品名称"),
 ("version","VARCHAR(16)",False,False,"当前工程版本，如 V1.2"),
 ("category","VARCHAR(64)",False,False,"产品类别"),
 ("lifecycle_status","VARCHAR(16)",False,False,"生命周期状态：研发/试产/量产/停产"),
 ("owner_name","VARCHAR(64)",False,True,"产品负责人"),
 ("release_date","DATE",False,True,"量产发布日期"),
 ("standard_cost","NUMERIC(14,2)",False,False,"标准制造成本（元）"),
])
table("plm_bom", "产品 BOM 版本：物料清单主表", [
 ("bom_id","VARCHAR(32)",True,False,"BOM 编号"),
 ("product_code","VARCHAR(32)",False,False,"产品编码"),
 ("version","VARCHAR(16)",False,False,"BOM 版本号"),
 ("status","VARCHAR(16)",False,False,"BOM 状态：设计中/已发布/已停用"),
 ("effective_date","DATE",False,True,"生效日期"),
 ("owner_name","VARCHAR(64)",False,True,"BOM 负责人"),
])
table("plm_bom_item", "BOM 明细：组成物料、用量与损耗率", [
 ("bom_item_id","VARCHAR(32)",True,False,"BOM 明细行号"),
 ("bom_id","VARCHAR(32)",False,False,"BOM 编号"),
 ("material_code","VARCHAR(32)",False,False,"物料编码"),
 ("material_name","VARCHAR(128)",False,False,"物料名称"),
 ("quantity","NUMERIC(12,3)",False,False,"单位用量"),
 ("unit","VARCHAR(16)",False,False,"用量单位"),
 ("loss_rate","NUMERIC(6,4)",False,False,"损耗率，如 0.0200 表示 2%"),
])
table("plm_routing", "工艺路线：产品各工序、车间与标准工时", [
 ("routing_id","VARCHAR(32)",True,False,"工艺路线行号"),
 ("product_code","VARCHAR(32)",False,False,"产品编码"),
 ("process_no","INTEGER",False,False,"工序序号"),
 ("process_name","VARCHAR(64)",False,False,"工序名称"),
 ("workshop","VARCHAR(64)",False,False,"加工车间"),
 ("standard_hours","NUMERIC(8,2)",False,False,"标准工时（小时/件）"),
 ("equipment_type","VARCHAR(64)",False,True,"设备类型要求"),
])
table("svc_service_order", "售后服务工单：客户报修、派工与闭环", [
 ("service_order_id","VARCHAR(32)",True,False,"售后工单号"),
 ("customer_id","VARCHAR(32)",False,False,"客户编码"),
 ("product_code","VARCHAR(32)",False,False,"产品编码"),
 ("problem_desc","VARCHAR(500)",False,False,"故障/问题描述"),
 ("priority","VARCHAR(16)",False,False,"优先级：紧急/高/中/低"),
 ("status","VARCHAR(16)",False,False,"工单状态：待派工/处理中/待验收/已关闭"),
 ("assignee","VARCHAR(64)",False,True,"服务工程师"),
 ("created_at","DATE",False,False,"报修日期"),
 ("closed_at","DATE",False,True,"关闭日期"),
])
table("svc_complaint", "客户投诉：投诉类型、严重程度与处理闭环", [
 ("complaint_id","VARCHAR(32)",True,False,"投诉编号"),
 ("customer_id","VARCHAR(32)",False,False,"客户编码"),
 ("service_order_id","VARCHAR(32)",False,True,"关联售后工单号"),
 ("complaint_type","VARCHAR(32)",False,False,"投诉类型：产品质量/交付延迟/服务态度/备件供应/其他"),
 ("content","VARCHAR(500)",False,False,"投诉内容"),
 ("severity","VARCHAR(16)",False,False,"严重程度：高/中/低"),
 ("status","VARCHAR(16)",False,False,"处理状态：待处理/处理中/已解决/已关闭"),
 ("handler","VARCHAR(64)",False,True,"处理人"),
 ("created_at","DATE",False,False,"投诉日期"),
 ("resolved_at","DATE",False,True,"解决日期"),
])
table("svc_spare_usage", "售后备件领用：服务工单耗用的备件与成本", [
 ("usage_id","VARCHAR(32)",True,False,"备件领用编号"),
 ("service_order_id","VARCHAR(32)",False,False,"售后工单号"),
 ("material_code","VARCHAR(32)",False,False,"备件物料编码"),
 ("quantity","INTEGER",False,False,"领用数量"),
 ("usage_date","DATE",False,False,"领用日期"),
 ("engineer_name","VARCHAR(64)",False,True,"领用工程师"),
 ("cost_amount","NUMERIC(14,2)",False,False,"备件成本金额（元）"),
])
table("hr_department", "组织部门：部门层级、负责人与成本中心", [
 ("dept_id","VARCHAR(32)",True,False,"部门编码"),
 ("dept_name","VARCHAR(128)",False,False,"部门名称"),
 ("parent_dept","VARCHAR(128)",False,True,"上级部门名称"),
 ("manager_name","VARCHAR(64)",False,True,"部门负责人"),
 ("location","VARCHAR(128)",False,True,"办公地点"),
 ("cost_center","VARCHAR(64)",False,True,"成本中心编码"),
])
table("hr_employee", "员工主数据：岗位、入职与薪酬基础信息", [
 ("employee_id","VARCHAR(32)",True,False,"员工工号"),
 ("employee_name","VARCHAR(64)",False,False,"员工姓名（敏感）"),
 ("dept_id","VARCHAR(32)",False,False,"所属部门编码"),
 ("position","VARCHAR(64)",False,False,"岗位名称"),
 ("hire_date","DATE",False,False,"入职日期"),
 ("status","VARCHAR(16)",False,False,"在职状态：在职/试用/离职/休假"),
 ("phone","VARCHAR(32)",False,True,"联系电话（敏感）"),
 ("email","VARCHAR(128)",False,True,"企业邮箱"),
 ("base_salary","NUMERIC(14,2)",False,False,"月基本工资（元，敏感）"),
])
table("hr_attendance", "考勤记录：每日打卡、出勤与加班", [
 ("attendance_id","VARCHAR(32)",True,False,"考勤记录编号"),
 ("employee_id","VARCHAR(32)",False,False,"员工工号"),
 ("attend_date","DATE",False,False,"考勤日期"),
 ("check_in","VARCHAR(8)",False,True,"上班打卡时间，如 08:28"),
 ("check_out","VARCHAR(8)",False,True,"下班打卡时间，如 17:35"),
 ("status","VARCHAR(16)",False,False,"考勤状态：正常/迟到/早退/请假/缺勤/出差"),
 ("work_hours","NUMERIC(5,2)",False,False,"工作时长（小时）"),
 ("overtime_hours","NUMERIC(5,2)",False,False,"加班时长（小时）"),
])
table("hr_performance", "绩效考核：周期、得分、等级与评语", [
 ("performance_id","VARCHAR(32)",True,False,"绩效考核编号"),
 ("employee_id","VARCHAR(32)",False,False,"员工工号"),
 ("period","VARCHAR(16)",False,False,"考核周期，如 2026Q4"),
 ("score","NUMERIC(5,2)",False,False,"绩效得分（0-100）"),
 ("grade","VARCHAR(8)",False,False,"绩效等级：S/A/B/C/D"),
 ("reviewer","VARCHAR(64)",False,True,"考核人"),
 ("review_date","DATE",False,False,"考核日期"),
 ("remark","VARCHAR(255)",False,True,"绩效评语"),
])

DDL = ["-- HeTi-Business enterprise schema (PostgreSQL)\n"]
for name, m in T.items():
    DDL.append(f"-- {m['description']}")
    defs = []
    for f in m["fields"]:
        if f["primaryKey"]:
            defs.append(f"  {f['name']} {f['type']} PRIMARY KEY")
        elif f["type"].startswith("VARCHAR"):
            ln = f["type"][f["type"].find("("):]
            if ln:
                defs.append(f"  {f['name']} {f['type']} {'NULL' if f['nullable'] else 'NOT NULL'}")
            else:
                defs.append(f"  {f['name']} {f['type']} {'NULL' if f['nullable'] else 'NOT NULL'}")
        else:
            defs.append(f"  {f['name']} {f['type']} {'NULL' if f['nullable'] else 'NOT NULL'}")
    DDL.append(f"DROP TABLE IF EXISTS {name} CASCADE;")
    DDL.append(f"CREATE TABLE {name} (\n" + ",\n".join(defs) + "\n);")
    DDL.append(f"COMMENT ON TABLE {name} IS {q(m['description'])};")
    for f in m["fields"]:
        DDL.append(f"COMMENT ON COLUMN {name}.{f['name']} IS {q(f['note'])};")
    DDL.append("")
DDL.append("CREATE INDEX idx_sales_order_customer ON sales_order(customer_id);")
DDL.append("CREATE INDEX idx_sales_order_date ON sales_order(order_date);")
DDL.append("CREATE INDEX idx_sales_payment_order ON sales_payment(order_id);")
DDL.append("CREATE INDEX idx_fin_receivable_customer ON fin_receivable(customer_id);")
DDL.append("CREATE INDEX idx_fin_payable_supplier ON fin_payable(supplier_id);")
DDL.append("CREATE INDEX idx_pur_order_supplier ON pur_order(supplier_id);")
DDL.append("CREATE INDEX idx_inv_stock_material ON inv_stock_balance(material_code);")
DDL.append("CREATE INDEX idx_prod_wo_order ON prod_work_order(order_id);")
DDL.append("CREATE INDEX idx_prod_wo_product ON prod_work_order(product_code);")
DDL.append("CREATE INDEX idx_qa_inspection_wo ON qa_inspection(work_order_id);")
DDL.append("CREATE INDEX idx_svc_order_customer ON svc_service_order(customer_id);")
(BASE / "01_schema.sql").write_text("\n".join(DDL), encoding="utf-8")
print("schema written", len(T), "tables")

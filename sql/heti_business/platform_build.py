# -*- coding: utf-8 -*-
import sys, json, subprocess, hashlib
from pathlib import Path
HERE = Path(__file__).parent
sys.path.insert(0, str(HERE))
from schema_seed import T, BASE, q

SUPER_ID = "c1e235e7-18a5-456c-8b90-a991d070527b"
NOW = 1798700000000
ORG_ID = None
DB_TPL_ID = "db-heti-business"

def camel(s):
    parts = s.split("_")
    return parts[0] + "".join(p[:1].upper() + p[1:] for p in parts[1:])

def sql_type_to_ont(t):
    tl = t.lower()
    if tl.startswith("varchar") or tl.startswith("text") or tl.startswith("date"): return "string"
    if tl.startswith("numeric") or tl.startswith("integer") or tl.startswith("bigint"): return "number"
    if tl.startswith("boolean"): return "boolean"
    return "string"

def ont_field(col):
    note = col["note"]
    return {
        "id": f"fld-{col['name']}", "name": camel(col["name"]), "type": sql_type_to_ont(col["type"]),
        "note": note, "nullable": col["nullable"], "primaryKey": col["primaryKey"], "sample": "",
        "rules": "主键/业务标识" if col["primaryKey"] else "",
        "enumValues": [], "min": "", "max": "",
        "synonym": "", "unit": "", "sensitive": ("敏感" in note), "sourceField": col["name"]
    }

def resource_node(table, x, y):
    m = T[table]
    return {
        "id": f"res-{table}", "kind": "db_table", "name": table, "note": m["description"],
        "sourceId": DB_TPL_ID, "sourceName": "企业经营数据仓（Heti-Business）", "sourceKind": "db",
        "sql": "", "x": x, "y": y,
        "fields": [{"id": f"rf-{c['name']}", "name": c["name"], "type": c["type"], "note": c["note"],
                    "nullable": c["nullable"], "primaryKey": c["primaryKey"], "sample": "", "rules": "",
                    "enumValues": [], "min": "", "max": ""} for c in m["fields"]],
        "sampleValues": {}
    }

def entity_node(table, eid, label, note, owner, x, y, synonyms=None):
    m = T[table]
    fields = [ont_field(c) for c in m["fields"]]
    sens = "confidential" if any(f["sensitive"] for f in fields) else "internal"
    return {
        "id": eid, "kind": "entity", "name": label, "entityCode": table, "note": note,
        "owner": owner, "sensitivity": sens, "synonyms": synonyms or [], "x": x, "y": y,
        "fields": fields, "sampleValues": {}
    }

# ---------------- policies ----------------
POLICIES = [
 ("crm", "客户分级与信用管理制度", "客户关系", "规范客户准入、分级、授信额度、商机阶段与跟进频次管理。",
  """# 客户分级与信用管理制度

## 第一章 总则
本制度适用于公司全部客户主数据、联系人、商机与跟进记录的管理，由销售部客户关系岗负责维护，财务部参与信用评审。

## 第二章 客户分级与授信
客户按照年度采购规模、合作年限与回款记录划分为战略客户、重点客户、普通客户、潜在客户四类；信用等级分为 AAA、AA、A、B、C 五档，对应授信额度上限分别为 500 万元、300 万元、200 万元、100 万元、50 万元。信用等级为 B 及以下的客户，新增订单需销售部负责人与财务部共同审批，不允许超授信下单。

## 第三章 商机阶段与赢单口径
商机阶段依次为线索、初步接触、需求确认、方案报价、谈判、赢单、输单。赢单概率低于 25% 的商机不得计入重点商机预测。商机赢单率 = 已赢单商机数量 / 已关闭商机数量（赢单 + 输单）× 100%。

## 第四章 客户跟进要求
战略客户与重点客户每周至少跟进一次，普通客户每月至少跟进一次，潜在客户每两周至少跟进一次。超过 30 天未跟进的合作中客户，系统应提醒客户负责人补充跟进记录。"""),
 ("sales", "销售合同与回款管理制度", "销售管理", "规范销售合同评审、订单履约、发货签收、回款核销与逾期催办。",
  """# 销售合同与回款管理制度

## 第一章 合同评审
销售合同签订前须完成价格、交期、付款条件与法律条款评审。单笔合同金额超过 100 万元或付款条件低于“30% 预付、验收后 60 天付清”的，须提交总经理办公室审批。

## 第二章 订单与发货
销售订单按待确认、生产中、待发货、已发货、已完成、已取消六个状态流转。订单发货须有对应发货单与物流运单号，客户签收后状态更新为已发货或已完成。订单金额以含税总金额为准，已取消订单不纳入销售额统计。

## 第三章 回款管理
回款率 = 已回款金额 / 订单含税总金额 × 100%。回款到账后应在 5 个工作日内完成核销并关联发票。订单逾期未回款超过 30 天的，销售负责人必须发起回款催办；超过 60 天的，移交财务部与法务共同处理，并暂停该客户新增授信。

## 第四章 订单履约跟踪
订单履约率 = 已完成或已发货订单数量 / 有效订单数量 × 100%。生产工单完工与发货单签收信息须与销售订单保持一致，交期变更须提前通知客户。"""),
 ("fin", "财务核算与费用报销制度", "财务管理", "规范会计凭证、应收应付、费用报销与付款审批。",
  """# 财务核算与费用报销制度

## 第一章 会计核算
记账凭证须做到借贷平衡，借方金额等于贷方金额。凭证状态分为草稿、已审核、已过账，已过账凭证不得直接修改，需通过红字冲销处理。会计期间按自然月划分，月度结账后 3 个工作日内完成凭证归档。

## 第二章 应收应付管理
应收单按销售订单与客户建立，付款到期日为订单日期后 30 天或 60 天（以合同约定为准）。应收逾期天数超过 30 天列为逾期，须由销售负责人提交回款计划。应付单按采购订单与供应商建立，对账确认后方可安排付款，付款须经财务负责人与总经理审批。

## 第三章 费用报销
费用类型包括差旅费、业务招待费、办公费、交通费、培训费。单笔报销金额超过 5000 元须部门负责人与财务负责人双重审批；超过 20000 元须提交总经理审批。报销须在费用发生后 30 天内提交，超期需说明原因。

## 第四章 付款审批
所有对外付款均须通过 OA 系统发起付款审批，审批通过后方可执行银行付款。财务部每月对应收、应付与预算执行情况进行复核，并出具月度财务分析报告。"""),
 ("budget", "全面预算管理制度", "财务管理", "规范部门年度预算编制、执行控制、调整审批与超支管理。",
  """# 全面预算管理制度

## 第一章 预算编制
公司实行全面预算管理，各部门按年度编制销售、成本、费用与人力预算，由财务部汇总平衡后提交总经理办公会审批。预算状态分为编制中、已审批、执行中、已关闭。

## 第二章 预算执行
预算执行率 = 已执行金额 / 预算金额 × 100%。预算金额 5% 作为冻结额度用于应急支出，冻结额度动用须财务负责人审批。执行率超过 90% 的预算科目，系统应提醒责任部门控制后续支出。

## 第三章 预算调整
累计支出超过预算 10% 或单笔超支超过 5 万元时，须通过 OA 提交预算调整申请，说明超支原因与资金来源，经财务负责人及总经理审批后方可执行。未审批的超支费用不予报销。

## 第四章 预算复盘
每季度末财务部组织预算执行复盘，分析偏差原因并形成改进措施。年度结束后 15 个工作日内完成预算关闭与结转。"""),
 ("pur", "采购与供应商管理制度", "采购管理", "规范供应商准入、分级考核、采购订单、到货验收与对账付款。",
  """# 采购与供应商管理制度

## 第一章 供应商准入与分级
供应商分为原材料、标准件、外协加工、设备、服务五类，准入状态分为合格、考察中、暂停、淘汰。供应商等级按交付准时率、质量合格率与价格竞争力评为 A、B、C、D 四级；D 级供应商应暂停新订单并限期整改。

## 第二章 采购订单
采购订单须明确供应商、物料、数量、单价、交期与质量标准，单笔采购金额超过 50 万元须招标或比价并经采购负责人审批。采购订单状态分为待确认、已下单、部分到货、已入库、已关闭。

## 第三章 到货验收
到货物料须经仓库与质量部联合验收，验收合格后办理入库并生成采购入库单，来料检验执行 IQC 流程。验收不合格的物料按退货或让步接收处理。

## 第四章 供应商对账
每月对采购入库金额与供应商发票金额进行对账。对账差异率 = 差异金额绝对值 / 发票金额 × 100%。差异率超过 1% 或差异金额超过 1000 元时，须通过 SRM 系统发起供应商对账确认，由采购负责人审批后调整。"""),
 ("inv", "库存盘点与仓储管理制度", "仓储物流", "规范物料主数据、仓库管理、库存余额监控、出入库流水与盘点。",
  """# 库存盘点与仓储管理制度

## 第一章 库存管理
物料按原材料、标准件、半成品、成品、备件分类管理。可用数量 = 现存数量 − 锁定数量。任一物料在任一仓库的可用数量低于安全库存时，系统应生成补货提醒。库存周转率按期间出库成本 / 平均库存成本计算。

## 第二章 出入库管理
所有物料变动必须登记出入库流水，流水类型包括采购入库、生产领料、销售出库、生产入库、盘点调整。入库数量为正、出库数量为负，流水须关联采购订单、生产工单或销售订单编号。

## 第三章 盘点管理
每月末对原材料仓、半成品仓与成品仓进行全面盘点，每季度对备件仓进行抽盘。盘点差异率超过 0.5% 时须查明原因并提交盘点调整审批。盘点任务通过 WMS 系统创建并派发至仓库负责人。

## 第四章 仓库安全
仓库须按物料特性分区存放，危险品与普通物料隔离；库存先进先出，超过 180 天未动用的呆滞物料须每月上报处理。"""),
 ("prod", "生产计划与工单管理制度", "生产管理", "规范生产工单下达、工序报工、完工入库与设备维护。",
  """# 生产计划与工单管理制度

## 第一章 生产计划
生产部依据销售订单与库存情况编制生产工单，明确产品、计划数量、车间、计划开工与完工日期。工单优先级分为高、中、低，紧急插单须生产部负责人审批。

## 第二章 工单执行与报工
工单状态分为待下达、生产中、已完成、已暂停。每道工序完成后须及时报工，记录报工数量、合格数量、耗用工时与操作人员。工单达成率 = 已完工合格数量 / 计划生产数量 × 100%。

## 第三章 生产异常
设备故障、物料短缺或质量异常导致工单暂停超过 4 小时的，车间须上报生产部并调整排产计划。生产领料与完工入库须在库存系统中登记流水。

## 第四章 设备管理
生产设备实行台账管理，状态分为运行、待机、维修、停用。设备须按保养计划执行点检与保养，保养到期前 7 天系统提醒设备管理员。设备稼动率按月统计并纳入车间考核。"""),
 ("qa", "质量检验控制程序", "质量管理", "规范来料、过程、成品检验，不合格品处置与纠正预防措施闭环。",
  """# 质量检验控制程序

## 第一章 检验分类
质量检验分为 IQC 来料检验、IPQC 过程检验、OQC 成品检验。检验单须记录批次号、检验数量、合格数量、不良数量与检验结论。检验结论分为合格、让步接收、不合格。

## 第二章 质量指标
一次检验合格率 = 合格批次数量 / 检验总批次数量 × 100%。不良率 = 不良数量 / 检验数量 × 100%。OQC 成品一次合格率低于 98% 时，质量部须组织专题分析。

## 第三章 不合格品处置
不合格品按缺陷等级分为轻微、一般、严重、致命。处置方式包括返工、返修、让步接收、报废、退供应商。轻微与一般不合格品由质量部处置；严重及致命不合格品须停产隔离，并经质量负责人评审。

## 第四章 纠正预防措施
严重或致命不合格品、重复发生的不合格项须在 3 个工作日内通过 QMS 系统发起纠正预防措施（CAPA），明确根因、整改计划、责任人与完成期限。CAPA 关闭前须完成有效性验证，并在月度质量例会上通报。"""),
 ("plm", "产品工程变更管理制度", "技术管理", "规范产品版本、BOM、工艺路线与工程变更发布。",
  """# 产品工程变更管理制度

## 第一章 产品与版本管理
产品生命周期状态分为研发、试产、量产、停产。产品工程版本按 V主.次 编号，量产产品变更须建立新版本并保留历史版本记录。产品负责人负责产品主数据与版本信息维护。

## 第二章 BOM 管理
BOM 状态分为设计中、已发布、已停用。已发布 BOM 明确了产品组成物料、单位用量与损耗率，是采购、生产与成本核算的唯一依据。BOM 变更须同步评估库存呆滞与在制品处理方案。

## 第三章 工艺路线
工艺路线须明确工序序号、工序名称、加工车间、标准工时与设备类型要求。标准工时每半年复核一次，工艺路线调整须经技术中心负责人审批。

## 第四章 工程变更（ECN）
产品结构、关键材料或工艺参数变更须通过 PLM 系统发起工程变更（ECN），经技术、生产、质量、采购四方评审后发布。涉及安全、法规或客户关键特性的变更须取得客户书面确认后方可量产。"""),
 ("svc", "客户投诉与售后服务规范", "售后服务", "规范售后工单派工、客户投诉响应、备件领用与闭环管理。",
  """# 客户投诉与售后服务规范

## 第一章 售后工单管理
客户报修须在 2 小时内创建售后工单，记录客户、产品、故障描述与优先级。工单优先级分为紧急、高、中、低，状态分为待派工、处理中、待验收、已关闭。紧急工单须在 4 小时内派工，高优先级 8 小时内，中优先级 24 小时内。

## 第二章 客户投诉处理
客户投诉按类型分为产品质量、交付延迟、服务态度、备件供应及其他，严重程度分为高、中、低。高严重度投诉须在 24 小时内上报售后服务部负责人，并同步质量管理部。投诉解决后须回访客户确认满意度，方可关闭。

## 第三章 客诉闭环指标
客诉闭环率 = 已解决或已关闭投诉数量 / 投诉总数 × 100%。售后平均处理时长按工单关闭日期与创建日期之差计算。客诉闭环率低于 95% 时，售后服务部须在月度例会提交改善计划。

## 第四章 备件管理
售后备件领用须关联售后工单，记录物料、数量、领用日期与工程师。备件成本计入售后服务成本，单笔领用金额超过 2 万元须售后服务部负责人审批。旧件须按返修或报废流程处理。"""),
 ("hr", "员工考勤与绩效管理制度", "人力资源", "规范组织部门、员工信息、考勤打卡与绩效考核。",
  """# 员工考勤与绩效管理制度

## 第一章 组织与员工信息
公司组织按部门与上级部门维护层级关系，每个部门明确负责人与成本中心。员工信息包括工号、姓名、部门、岗位、入职日期与在职状态。员工姓名、联系电话与工资属于敏感信息，仅人力资源部与员工本人可查询。

## 第二章 考勤管理
标准工作时间为 8:00 至 17:30，每月迟到累计超过 3 次或单次迟到超过 30 分钟按制度处理。考勤状态分为正常、迟到、早退、请假、缺勤、出差。加班须提前申请，工作日加班按 1.5 倍、休息日按 2 倍计算调休或加班费。

## 第三章 绩效考核
绩效考核按季度与年度开展，考核周期如 2026Q4。绩效得分 0-100 分，等级分为 S、A、B、C、D：S 为 95 分及以上，A 为 88 分及以上，B 为 75 分及以上，C 为 65 分及以上，其余为 D。年度绩效 D 级员工须制定绩效改进计划。

## 第四章 调岗与异动
员工调岗、晋升或降职须由部门负责人发起，经人力资源部审核与总经理审批后生效。调岗涉及薪酬调整的，须同步更新员工基础信息与成本中心归属。"""),
]

DOC_ID = {k: f"doc-hb-{k}" for k, *_ in POLICIES}
SECTIONS = {}
for key, title, cat, summ, md in POLICIES:
    md_path = HERE / "policies" / f"{key}.md"
    md_path.write_text(md, encoding="utf-8")
    # split into paragraphs; first line heading included as separate section
    paras = [p.strip() for p in md.split("\n\n") if p.strip()]
    secs = []
    for idx, para in enumerate(paras, 1):
        # strip leading # marks for content readability but keep heading_path
        plain = para.lstrip("# ").strip()
        first_line = plain.split("\n")[0][:60]
        sid = f"sec-hb-{key}-{idx:02d}"
        secs.append({
            "id": sid, "doc_id": DOC_ID[key], "version_id": f"ver-hb-{key}-1", "anchor": sid,
            "heading_path": f"{title} / 段落{idx}/{len(paras)} / {first_line}",
            "ord": idx - 1, "content": plain, "summary": plain[:120], "tokens": max(1, len(plain) // 2)
        })
    SECTIONS[key] = secs

# ---------------- API connectors ----------------
def endpoint(eid, name, method, path, desc, params, response):
    return {"id": eid, "name": name, "method": method, "path": path, "description": desc, "params": params, "response": response}

def p(name, where, typ, required, desc):
    return {"name": name, "in": where, "type": typ, "required": required, "description": desc}

APIS = [
 ("api-hb-crm", "CRM 客户管理系统（外部模拟）", "https://crm-mock.hengrun.local/api/v1", "none", [
   endpoint("ep-crm-1", "update_customer_level", "POST", "/customers/{customerId}/level", "更新客户信用/合作等级",
     [p("customerId","path","string",True,"客户编码"), p("creditLevel","body","string",True,"目标信用等级 AAA/AA/A/B/C"), p("reason","body","string",True,"调整原因")],
     {"code":0,"data":{"customerId":"C001","creditLevel":"AA","status":"updated"}}),
   endpoint("ep-crm-2", "create_follow_up", "POST", "/customers/{customerId}/follow-ups", "为客户创建跟进任务",
     [p("customerId","path","string",True,"客户编码"), p("followUpType","body","string",True,"跟进方式"), p("content","body","string",True,"跟进内容")],
     {"code":0,"data":{"followUpId":"FU9001","status":"created"}})]),
 ("api-hb-erp", "ERP 财务与订单系统（外部模拟）", "https://erp-mock.hengrun.local/api/v1", "none", [
   endpoint("ep-erp-1", "create_payment_reminder", "POST", "/payment-reminders", "对逾期订单创建回款催办任务",
     [p("orderId","body","string",True,"销售订单编号"), p("reason","body","string",True,"催办原因"), p("dueDate","body","string",False,"承诺回款日期")],
     {"code":0,"data":{"reminderId":"RM9001","orderId":"SO2026001","status":"created"}}),
   endpoint("ep-erp-2", "query_order_status", "GET", "/orders/{orderId}", "查询销售订单履约与回款状态",
     [p("orderId","path","string",True,"销售订单编号")], {"code":0,"data":{"orderId":"SO2026001","status":"生产中"}})]),
 ("api-hb-oa", "OA 协同审批系统（外部模拟）", "https://oa-mock.hengrun.local/openapi", "none", [
   endpoint("ep-oa-1", "start_approval", "POST", "/approvals", "发起付款、预算调整等审批流程",
     [p("type","body","string",True,"审批类型，如 付款审批/预算调整"), p("title","body","string",True,"审批标题"), p("amount","body","number",True,"涉及金额"), p("refId","body","string",True,"关联业务单据号"), p("reason","body","string",False,"申请说明")],
     {"code":0,"data":{"approvalNo":"OA-2026-9001","status":"pending"}}),
   endpoint("ep-oa-2", "query_approval", "GET", "/approvals/{approvalNo}", "查询审批状态",
     [p("approvalNo","path","string",True,"审批单号")], {"code":0,"data":{"approvalNo":"OA-2026-9001","status":"approved"}})]),
 ("api-hb-srm", "SRM 供应商协同系统（外部模拟）", "https://srm-mock.hengrun.local/api/v1", "none", [
   endpoint("ep-srm-1", "start_reconciliation", "POST", "/reconciliations", "发起供应商对账确认",
     [p("orderId","body","string",True,"采购订单编号"), p("supplierId","body","string",True,"供应商编码"), p("reason","body","string",True,"发起原因"), p("period","body","string",False,"对账期间")],
     {"code":0,"data":{"reconcileNo":"RC9001","status":"pending_supplier"}})]),
 ("api-hb-wms", "WMS 仓储管理系统（外部模拟）", "https://wms-mock.hengrun.local/api/v1", "none", [
   endpoint("ep-wms-1", "create_inventory_check", "POST", "/inventory-checks", "创建仓库盘点任务",
     [p("warehouseCode","body","string",True,"仓库编码"), p("planDate","body","string",True,"计划盘点日期"), p("checkType","body","string",False,"盘点类型，如 全盘/抽盘")],
     {"code":0,"data":{"checkId":"IC9001","status":"scheduled"}})]),
 ("api-hb-mes", "MES 制造执行系统（外部模拟）", "https://mes-mock.hengrun.local/api/v1", "none", [
   endpoint("ep-mes-1", "release_work_order", "POST", "/work-orders/{workOrderId}/release", "向车间下发生产工单",
     [p("workOrderId","path","string",True,"生产工单号"), p("workshop","body","string",True,"生产车间"), p("planStartDate","body","string",False,"计划开工日期")],
     {"code":0,"data":{"workOrderId":"WO2026001","status":"released"}})]),
 ("api-hb-qms", "QMS 质量管理系统（外部模拟）", "https://qms-mock.hengrun.local/api/v1", "none", [
   endpoint("ep-qms-1", "create_capa", "POST", "/capa", "发起纠正预防措施整改单",
     [p("ncId","body","string",True,"不合格品记录编号"), p("issueDesc","body","string",True,"问题描述"), p("ownerName","body","string",True,"整改负责人"), p("dueDate","body","string",True,"计划完成日期")],
     {"code":0,"data":{"capaId":"CAPA9001","status":"open"}})]),
 ("api-hb-plm", "PLM 产品生命周期系统（外部模拟）", "https://plm-mock.hengrun.local/api/v1", "none", [
   endpoint("ep-plm-1", "publish_ecn", "POST", "/ecn", "发布产品工程变更通知",
     [p("productCode","body","string",True,"产品编码"), p("bomId","body","string",True,"涉及 BOM 编号"), p("changeDesc","body","string",True,"变更内容描述")],
     {"code":0,"data":{"ecnNo":"ECN-2026-9001","status":"reviewing"}})]),
 ("api-hb-css", "CSS 客户服务系统（外部模拟）", "https://css-mock.hengrun.local/api/v1", "none", [
   endpoint("ep-css-1", "dispatch_service_order", "POST", "/service-orders/{serviceOrderId}/dispatch", "派发售后服务工单给工程师",
     [p("serviceOrderId","path","string",True,"售后工单号"), p("assignee","body","string",True,"服务工程师"), p("priority","body","string",True,"优先级 紧急/高/中/低")],
     {"code":0,"data":{"serviceOrderId":"SV001","assignee":"彭军","status":"assigned"}})]),
 ("api-hb-hr", "HR 人力资源系统（外部模拟）", "https://hr-mock.hengrun.local/api/v1", "none", [
   endpoint("ep-hr-1", "start_transfer_approval", "POST", "/transfers", "发起员工调岗审批",
     [p("employeeId","body","string",True,"员工工号"), p("targetDept","body","string",True,"目标部门编码"), p("reason","body","string",True,"调岗原因")],
     {"code":0,"data":{"approvalNo":"HR-2026-9001","status":"pending"}})]),
]

# 外部业务系统统一使用可访问的通用 Mock 端点（httpbin /anything），保证 Action 审批后可真实执行成功
APIS = [(cid, cname, "https://httpbin.org/anything", auth, eps) for cid, cname, base, auth, eps in APIS]

# ---------------- ontology definitions ----------------
# (key, name, desc, semantic, owner, docKey, docRuleText, docRuleKeyword, entities[(table, eid, label, note, owner, synonyms)], relations[(fromEid,toEid,label,desc,fromField,toField,card)], metric tuple, action dict)
ONTOS = [
 dict(key="crm", name="CRM 客户与商机管理业务模型本体",
  desc="覆盖客户主数据、联系人、商机与跟进记录，支持客户画像、商机转化与信用管理分析。",
  semantic="面向销售与客户关系场景：以客户(Customer)为核心实体，关联联系人、商机与跟进记录。客户信用等级与授信额度用于合同审批与风险提示；商机赢单率口径为已赢单数/已关闭商机数；跟进记录用于评估客户活跃度。数据来源于 Heti-Business 的 crm_* 表，AI 应先按客户编码过滤再关联商机与跟进；涉及更新客户等级的动作必须通过 CRM API 并经人工审批。",
  owner="销售部客户关系负责人", docKey="crm", docRuleText="客户信用等级分为 AAA/AA/A/B/C，对应授信上限 50万-500万元；B 级及以下新增订单需销售负责人与财务共同审批。", docRuleKeyword="信用等级",
  entities=[
   ("crm_customer","ent-crm-customer","客户","公司客户主数据，包含客户类型、区域、信用等级与授信额度。","销售部客户关系负责人",["客户","Customer","客户档案"]),
   ("crm_contact","ent-crm-contact","联系人","客户侧关键联系人及联系方式，支持按主联系人筛选。","销售部客户关系负责人",["联系人","Contact"]),
   ("crm_opportunity","ent-crm-opportunity","商机","销售机会及其阶段、预计金额、赢单概率与负责人。","销售部客户关系负责人",["销售机会","Opportunity"]),
   ("crm_follow_up","ent-crm-followup","客户跟进","客户拜访、电话、邮件等跟进记录与下一步计划。","销售部客户关系负责人",["跟进记录","FollowUp"]),
  ],
  relations=[
   ("ent-crm-contact","ent-crm-customer","所属客户","联系人通过 customer_id 归属客户","customerId","customerId","N:1"),
   ("ent-crm-opportunity","ent-crm-customer","商机客户","商机通过 customer_id 关联客户","customerId","customerId","N:1"),
   ("ent-crm-followup","ent-crm-customer","跟进客户","跟进记录通过 customer_id 关联客户","customerId","customerId","N:1"),
  ],
  metric=("ent-crm-opportunity","商机赢单率","opportunity_win_rate","已赢单商机数 / 已关闭商机数 × 100%","%","衡量商机转化能力，已关闭商机=赢单+输单",["ent-crm-opportunity"]),
  action=dict(key="update_customer_level", name="更新客户信用等级", note="调用 CRM 外部系统更新客户信用等级，需人工审批并记录审计。", connector="api-hb-crm", endpoint="update_customer_level", method="POST", path="/customers/{customerId}/level", risk="write", idem="customerId", audit=["customerId","creditLevel","reason"], fields=[("customerId","string","客户编码（必填）",True,"C001"),("creditLevel","string","目标信用等级（必填）",True,"AA"),("reason","string","调整原因（必填）",True,"年度复评")])),

 dict(key="sales", name="销售订单与回款业务模型本体",
  desc="覆盖销售订单、订单明细、发货签收与回款记录，支持回款率、履约率与逾期风险分析。",
  semantic="面向销售运营与财务回款场景：销售订单(SalesOrder)是核心实体，包含含税总金额、已回款金额与状态；订单明细提供产品、数量与单价；发货单记录物流签收；回款记录用于核销与逾期分析。回款率=SUM(回款金额)/SUM(订单金额)，逾期超过30天需走回款催办 Action。AI 查询时可按 customerId/orderId/region/status 过滤，跨订单与回款聚合使用 ontology_query 的 join 与 aggregate。",
  owner="销售部运营与财务回款负责人", docKey="sales", docRuleText="回款率 = 已回款金额 / 订单含税总金额 × 100%；订单逾期超过 30 天须发起回款催办，超过 60 天移交财务与法务。", docRuleKeyword="回款率",
  entities=[
   ("sales_order","ent-sales-order","销售订单","销售订单主表，记录客户、合同、金额、已回款与履约状态。","销售部运营负责人",["订单","SalesOrder"]),
   ("sales_order_item","ent-sales-item","销售订单明细","订单产品行明细，含数量、单价与行金额。","销售部运营负责人",["订单明细","OrderItem"]),
   ("sales_delivery","ent-sales-delivery","销售发货单","订单发货与签收信息，含物流运单号。","仓储物流部负责人",["发货单","Delivery"]),
   ("sales_payment","ent-sales-payment","销售回款","订单回款到账与核销记录。","财务部回款会计",["回款","Payment"]),
  ],
  relations=[
   ("ent-sales-item","ent-sales-order","订单明细","明细通过 order_id 关联订单","orderId","orderId","N:1"),
   ("ent-sales-delivery","ent-sales-order","发货订单","发货单通过 order_id 关联订单","orderId","orderId","N:1"),
   ("ent-sales-payment","ent-sales-order","回款订单","回款通过 order_id 关联订单","orderId","orderId","N:1"),
  ],
  metric=("ent-sales-order","销售回款率","sales_payment_rate","SUM(sales_payment.paymentAmount) / SUM(sales_order.totalAmount) × 100%","%","按客户/区域/时间统计回款完成比例",["ent-sales-order","ent-sales-payment"]),
  action=dict(key="create_payment_reminder", name="创建回款催办", note="对逾期订单在 ERP 中创建回款催办任务。", connector="api-hb-erp", endpoint="create_payment_reminder", method="POST", path="/payment-reminders", risk="write", idem="orderId", audit=["orderId","reason","dueDate"], fields=[("orderId","string","销售订单编号（必填）",True,"SO2026001"),("reason","string","催办原因（必填）",True,"逾期超过30天未回款"),("dueDate","string","承诺回款日期",False,"2027-01-15")])),

 dict(key="fin", name="财务核算与应收应付业务模型本体",
  desc="覆盖应收、应付、费用报销与销售/采购订单关联，支持账龄与费用结构分析。",
  semantic="面向财务核算与资金管理场景：应收单(Receivable)按客户与销售订单记录应收/已收/逾期天数；应付单(Payable)按供应商与采购订单记录应付/已付；费用报销单记录员工差旅、招待等费用。应收通过 orderId 关联销售订单，应付通过 orderId 关联采购订单。AI 可用于账龄分析、逾期客户识别与费用结构分析；对外付款必须走 OA 付款审批 Action，禁止直接写财务库。",
  owner="财务部核算负责人", docKey="fin", docRuleText="记账凭证须借贷平衡；应收逾期超过 30 天列为逾期并提交回款计划；单笔报销超 5000 元需双重审批。", docRuleKeyword="应收应付",
  entities=[
   ("fin_receivable","ent-fin-receivable","应收账款","按客户与销售订单记录应收、已收与逾期情况。","财务部核算负责人",["应收","Receivable"]),
   ("fin_payable","ent-fin-payable","应付账款","按供应商与采购订单记录应付、已付与逾期情况。","财务部核算负责人",["应付","Payable"]),
   ("fin_expense_claim","ent-fin-expense","费用报销单","员工费用报销申请、类型、金额与审批状态。","财务部费用会计",["报销","Expense"]),
   ("sales_order","ent-fin-sales-order","销售订单(财务视图)","用于应收核对的销售订单金额与状态。","财务部核算负责人",["销售订单","SalesOrder"]),
   ("pur_order","ent-fin-pur-order","采购订单(财务视图)","用于应付核对的采购订单金额与状态。","财务部核算负责人",["采购订单","PurchaseOrder"]),
  ],
  relations=[
   ("ent-fin-receivable","ent-fin-sales-order","应收对应订单","应收单通过 order_id 关联销售订单","orderId","orderId","N:1"),
   ("ent-fin-payable","ent-fin-pur-order","应付对应订单","应付单通过 order_id 关联采购订单","orderId","orderId","N:1"),
  ],
  metric=("ent-fin-receivable","应收逾期率","receivable_overdue_rate","逾期应收金额 / 应收总额 × 100%","%","衡量应收账款回收风险",["ent-fin-receivable"]),
  action=dict(key="start_approval", name="发起付款审批", note="通过 OA 发起对外付款审批流程，经审批后方可付款。", connector="api-hb-oa", endpoint="start_approval", method="POST", path="/approvals", risk="external", idem="refId", audit=["type","title","amount","refId","reason"], fields=[("type","string","审批类型（必填）",True,"付款审批"),("title","string","审批标题（必填）",True,"支付供应商货款"),("amount","number","涉及金额（必填）",True,"120000"),("refId","string","关联业务单据号（必填）",True,"AP001"),("reason","string","申请说明",False,"合同到期付款")])),

 dict(key="budget", name="全面预算与费用控制业务模型本体",
  desc="覆盖部门年度预算编制、执行与费用报销关联，支持预算执行率和超支预警。",
  semantic="面向财务预算场景：预算记录部门、年度、科目、预算/已执行/冻结金额；费用报销单按部门归集。预算与费用通过 department 关联，用于预算执行率分析和超支预警。预算执行率=已执行金额/预算金额；累计超支10%需通过 OA 发起预算调整审批。AI 回答预算执行问题时应优先按年度与部门过滤。",
  owner="财务部预算管理负责人", docKey="budget", docRuleText="预算执行率 = 已执行金额 / 预算金额 × 100%；累计支出超过预算 10% 或单笔超支超过 5 万元须通过 OA 提交预算调整申请。", docRuleKeyword="预算执行",
  entities=[
   ("fin_budget","ent-budget","部门预算","年度预算科目、预算金额、已执行与冻结金额。","财务部预算管理负责人",["预算","Budget"]),
   ("fin_expense_claim","ent-budget-expense","费用报销单","预算执行对应的费用报销申请。","财务部费用会计",["报销","Expense"]),
  ],
  relations=[
   ("ent-budget-expense","ent-budget","费用归属部门","费用报销单通过部门名称关联部门预算","department","department","N:1"),
  ],
  metric=("ent-budget","预算执行率","budget_execution_rate","SUM(usedAmount) / SUM(budgetAmount) × 100%","%","衡量部门预算执行进度",["ent-budget"]),
  action=dict(key="start_budget_adjust", name="发起预算调整审批", note="通过 OA 发起预算调整或追加审批。", connector="api-hb-oa", endpoint="start_approval", method="POST", path="/approvals", risk="external", idem="refId", audit=["type","title","amount","refId","reason"], fields=[("type","string","审批类型（必填）",True,"预算调整"),("title","string","审批标题（必填）",True,"2026年预算追加申请"),("amount","number","涉及金额（必填）",True,"200000"),("refId","string","预算编号（必填）",True,"BG001"),("reason","string","调整原因",False,"产能扩张导致费用增加")])),

 dict(key="pur", name="采购与供应商协同业务模型本体",
  desc="覆盖供应商主数据、采购订单、到货入库与供应商对账，支持准时交付率与对账差异分析。",
  semantic="面向采购与供应商管理场景：供应商(Supplier)记录类别、等级与准入状态；采购订单记录采购金额与状态；采购入库单记录到货验收；对账单核对发票金额与入库金额差异。供应商对账差异率=ABS(差异金额)/发票金额；差异超过1%或1000元需通过 SRM 发起对账确认。AI 可按供应商、采购类别、订单状态查询并关联对账差异。",
  owner="采购部供应商管理负责人", docKey="pur", docRuleText="对账差异率 = 差异金额绝对值 / 发票金额 × 100%；差异率超过 1% 或差异金额超过 1000 元须通过 SRM 发起供应商对账确认。", docRuleKeyword="供应商对账",
  entities=[
   ("pur_supplier","ent-pur-supplier","供应商","供应商主数据，包含类别、等级与准入状态。","采购部供应商管理负责人",["供应商","Supplier"]),
   ("pur_order","ent-pur-order","采购订单","向供应商下达的采购订单与金额。","采购部采购经理",["采购单","PurchaseOrder"]),
   ("pur_receipt","ent-pur-receipt","采购入库单","采购到货验收与入库记录。","仓储物流部采购收货岗",["入库单","Receipt"]),
   ("pur_reconciliation","ent-pur-recon","供应商对账","供应商发票与入库金额对账记录。","采购部对账会计",["对账","Reconciliation"]),
  ],
  relations=[
   ("ent-pur-order","ent-pur-supplier","采购供应商","采购订单通过 supplier_id 关联供应商","supplierId","supplierId","N:1"),
   ("ent-pur-receipt","ent-pur-order","入库订单","入库单通过 order_id 关联采购订单","orderId","orderId","N:1"),
   ("ent-pur-recon","ent-pur-order","对账订单","对账单通过 order_id 关联采购订单","orderId","orderId","N:1"),
   ("ent-pur-recon","ent-pur-supplier","对账供应商","对账单通过 supplier_id 关联供应商","supplierId","supplierId","N:1"),
  ],
  metric=("ent-pur-reconciliation","采购对账差异率","purchase_reconcile_diff_rate","ABS(invoiceAmount - receivedAmount) / invoiceAmount × 100%","%","衡量采购发票与入库金额差异比例",["ent-pur-reconciliation"]),
  action=dict(key="start_reconciliation", name="发起供应商对账", note="通过 SRM 外部系统发起供应商对账确认。", connector="api-hb-srm", endpoint="start_reconciliation", method="POST", path="/reconciliations", risk="external", idem="orderId", audit=["orderId","supplierId","reason","period"], fields=[("orderId","string","采购订单编号（必填）",True,"PO2026001"),("supplierId","string","供应商编码（必填）",True,"S001"),("reason","string","发起原因（必填）",True,"对账差异超阈值"),("period","string","对账期间",False,"2026-12")])),

 dict(key="inv", name="库存与仓储管理业务模型本体",
  desc="覆盖物料、仓库、库存余额与出入库流水，支持安全库存预警与库存周转分析。",
  semantic="面向仓储与物料管理场景：物料(Material)记录类别、规格、安全库存与标准成本；仓库记录库容与负责人；库存余额按物料+仓库记录现存、锁定与可用数量；出入库流水记录采购入库、生产领料、销售出库等变动。可用数量=现存-锁定，可用低于安全库存触发补货预警。AI 可按物料编码、仓库编码或物料类别查询库存并关联流水；盘点任务通过 WMS 创建。",
  owner="仓储物流部库存管理负责人", docKey="inv", docRuleText="可用数量 = 现存数量 − 锁定数量；可用数量低于安全库存时生成补货提醒；盘点差异率超过 0.5% 须查明原因。", docRuleKeyword="可用数量",
  entities=[
   ("inv_material","ent-inv-material","物料","物料主数据，包含类别、规格、安全库存与标准成本。","仓储物流部库存管理负责人",["物料","Material"]),
   ("inv_warehouse","ent-inv-warehouse","仓库","仓库主数据与负责人信息。","仓储物流部仓库主管",["仓库","Warehouse"]),
   ("inv_stock_balance","ent-inv-stock","库存余额","物料在各仓库的现存、锁定与可用数量。","仓储物流部库存管理负责人",["库存","StockBalance"]),
   ("inv_stock_txn","ent-inv-txn","出入库流水","物料出入库变动流水记录。","仓储物流部仓库主管",["库存流水","StockTxn"]),
  ],
  relations=[
   ("ent-inv-stock","ent-inv-material","库存物料","库存余额通过 material_code 关联物料","materialCode","materialCode","N:1"),
   ("ent-inv-stock","ent-inv-warehouse","库存仓库","库存余额通过 warehouse_code 关联仓库","warehouseCode","warehouseCode","N:1"),
   ("ent-inv-txn","ent-inv-material","流水物料","出入库流水通过 material_code 关联物料","materialCode","materialCode","N:1"),
  ],
  metric=("ent-inv-stock","安全库存达标率","safety_stock_rate","可用数量 >= 安全库存的物料数 / 物料总数 × 100%","%","衡量库存保障水平",["ent-inv-stock","ent-inv-material"]),
  action=dict(key="create_inventory_check", name="创建库存盘点任务", note="通过 WMS 创建盘点任务并派发给仓库负责人。", connector="api-hb-wms", endpoint="create_inventory_check", method="POST", path="/inventory-checks", risk="write", idem="warehouseCode", audit=["warehouseCode","planDate","checkType"], fields=[("warehouseCode","string","仓库编码（必填）",True,"WH01"),("planDate","string","计划盘点日期（必填）",True,"2026-12-31"),("checkType","string","盘点类型",False,"全盘")])),

 dict(key="prod", name="生产计划与工单执行业务模型本体",
  desc="覆盖产品、生产工单、工序报工与设备台账，支持工单达成率与生产进度分析。",
  semantic="面向生产计划与车间执行场景：产品(Product)记录型号、类别与标准售价；生产工单关联销售订单并按车间跟踪计划数量、完工数量与计划日期；工序报工记录各工序报工数量、合格数量与工时；设备台账记录车间、状态与保养计划。工单达成率=已完工合格数量/计划数量；工单下发通过 MES 外部系统执行。AI 可查询延期工单、车间负荷与工序合格率。",
  owner="生产部计划调度负责人", docKey="prod", docRuleText="生产工单状态分为待下达/生产中/已完成/已暂停；工单达成率 = 已完工合格数量 / 计划生产数量 × 100%；每道工序完成后须及时报工。", docRuleKeyword="工单",
  entities=[
   ("prod_product","ent-prod-product","产品","产品主数据，包含型号、类别、单位与标准售价。","生产部计划调度负责人",["产品","Product"]),
   ("prod_work_order","ent-prod-wo","生产工单","销售订单对应的生产计划、完工数量与状态。","生产部计划调度负责人",["工单","WorkOrder"]),
   ("prod_process_report","ent-prod-report","工序报工","各工序报工数量、合格数量与工时记录。","生产部车间主任",["报工","ProcessReport"]),
   ("prod_equipment","ent-prod-equipment","生产设备","设备台账、运行状态与保养计划。","生产部设备管理员",["设备","Equipment"]),
  ],
  relations=[
   ("ent-prod-wo","ent-prod-product","工单产品","生产工单通过 product_code 关联产品","productCode","productCode","N:1"),
   ("ent-prod-report","ent-prod-wo","报工工单","工序报工通过 work_order_id 关联生产工单","workOrderId","workOrderId","N:1"),
  ],
  metrics=None,
  metric=("ent-prod-wo","工单达成率","work_order_completion_rate","SUM(completedQty) / SUM(planQty) × 100%","%","衡量生产工单计划完成情况",["ent-prod-wo"]),
  action=dict(key="release_work_order", name="下发生产工单", note="通过 MES 将工单下发到生产车间。", connector="api-hb-mes", endpoint="release_work_order", method="POST", path="/work-orders/{workOrderId}/release", risk="write", idem="workOrderId", audit=["workOrderId","workshop","planStartDate"], fields=[("workOrderId","string","生产工单号（必填）",True,"WO2026017"),("workshop","string","生产车间（必填）",True,"机加工一车间"),("planStartDate","string","计划开工日期",False,"2027-01-05")])),

 dict(key="qa", name="质量管理与检验业务模型本体",
  desc="覆盖质量检验单、不合格品记录与纠正预防措施，支持一次合格率与质量闭环分析。",
  semantic="面向质量管理场景：检验单(Inspection)记录来料/过程/成品检验的数量、合格数、不良数与结论；不合格品记录描述不良现象、等级与处置方式；CAPA 记录根因分析、整改计划与关闭状态。一次检验合格率=合格数量/检验数量；严重及致命不合格品须通过 QMS 发起 CAPA 整改。AI 可分析不良类型分布、责任部门与整改进度。",
  owner="质量管理部体系负责人", docKey="qa", docRuleText="一次检验合格率 = 合格批次数量 / 检验总批次数量 × 100%；严重或致命不合格品须在 3 个工作日内通过 QMS 系统发起 CAPA 整改。", docRuleKeyword="纠正预防措施",
  entities=[
   ("qa_inspection","ent-qa-inspection","质量检验单","IQC/IPQC/OQC 检验记录、数量与结论。","质量管理部检验主管",["检验单","Inspection"]),
   ("qa_nonconformance","ent-qa-nc","不合格品记录","不良现象、缺陷等级、处置与责任部门。","质量管理部体系负责人",["不合格品","NCR"]),
   ("qa_capa","ent-qa-capa","纠正预防措施","CAPA 根因、整改计划与关闭状态。","质量管理部体系负责人",["CAPA","整改单"]),
  ],
  relations=[
   ("ent-qa-nc","ent-qa-inspection","不合格检验","不合格品记录通过 inspection_id 关联检验单","inspectionId","inspectionId","N:1"),
   ("ent-qa-capa","ent-qa-nc","整改不合格","CAPA 通过 nc_id 关联不合格品记录","ncId","ncId","N:1"),
  ],
  metric=("ent-qa-inspection","一次检验合格率","first_pass_yield","SUM(qualifiedQty) / SUM(inspectQty) × 100%","%","衡量检验批次一次合格水平",["ent-qa-inspection"]),
  action=dict(key="create_capa", name="发起质量整改单", note="通过 QMS 对严重不合格品发起 CAPA 整改。", connector="api-hb-qms", endpoint="create_capa", method="POST", path="/capa", risk="write", idem="ncId", audit=["ncId","issueDesc","ownerName","dueDate"], fields=[("ncId","string","不合格品记录编号（必填）",True,"NC005"),("issueDesc","string","问题描述（必填）",True,"密封面泄漏严重"),("ownerName","string","整改负责人（必填）",True,"高静"),("dueDate","string","计划完成日期（必填）",True,"2027-01-10")])),

 dict(key="plm", name="产品与BOM工程业务模型本体",
  desc="覆盖 PLM 产品版本、BOM、BOM 明细与工艺路线，支持产品结构与标准工时分析。",
  semantic="面向产品工程与工艺管理场景：PLM 产品记录工程版本、生命周期状态与标准成本；BOM 主表记录版本、状态与生效日期；BOM 明细记录组成物料、单位用量与损耗率；工艺路线记录工序、车间、标准工时与设备类型。产品结构变更须经 PLM 发起 ECN 工程变更。AI 可按产品编码查询 BOM 组成、物料用量与工艺路线。",
  owner="技术中心产品工程负责人", docKey="plm", docRuleText="BOM 状态分为设计中/已发布/已停用；已发布 BOM 是采购、生产与成本核算的唯一依据；产品结构或关键材料变更须通过 PLM 发起工程变更（ECN）。", docRuleKeyword="工程变更",
  entities=[
   ("plm_product","ent-plm-product","PLM 产品","产品工程版本、生命周期与标准制造成本。","技术中心产品工程负责人",["工程产品","Product"]),
   ("plm_bom","ent-plm-bom","BOM 版本","产品物料清单主表及生效状态。","技术中心工艺工程师",["BOM","物料清单"]),
   ("plm_bom_item","ent-plm-bom-item","BOM 明细","BOM 组成物料、用量与损耗率。","技术中心工艺工程师",["BOM明细","BOMItem"]),
   ("plm_routing","ent-plm-routing","工艺路线","产品工序顺序、车间与标准工时。","技术中心工艺工程师",["工艺","Routing"]),
  ],
  relations=[
   ("ent-plm-bom","ent-plm-product","产品BOM","BOM 通过 product_code 关联产品","productCode","productCode","N:1"),
   ("ent-plm-bom-item","ent-plm-bom","BOM明细","BOM 明细通过 bom_id 关联 BOM","bomId","bomId","N:1"),
   ("ent-plm-routing","ent-plm-product","产品工艺","工艺路线通过 product_code 关联产品","productCode","productCode","N:1"),
  ],
  metric=("ent-plm-bom-item","BOM物料项数","bom_item_count","COUNT(bom_item_id) GROUP BY bom_id","项","衡量产品 BOM 结构复杂度",["ent-plm-bom-item"]),
  action=dict(key="publish_ecn", name="发布工程变更通知", note="通过 PLM 发起工程变更 ECN 评审。", connector="api-hb-plm", endpoint="publish_ecn", method="POST", path="/ecn", risk="write", idem="productCode", audit=["productCode","bomId","changeDesc"], fields=[("productCode","string","产品编码（必填）",True,"P001"),("bomId","string","涉及 BOM 编号（必填）",True,"BOM001"),("changeDesc","string","变更内容描述（必填）",True,"更换密封圈材质")])),

 dict(key="svc", name="售后服务与客户投诉业务模型本体",
  desc="覆盖售后工单、客户投诉、备件领用与客户信息，支持客诉闭环率与售后响应分析。",
  semantic="面向售后服务与客户投诉场景：售后工单记录客户报修问题、优先级、处理人与关闭日期；投诉记录投诉类型、严重程度与解决状态；备件领用记录工单消耗的备件与成本；客户实体用于关联客户名称与区域。客诉闭环率=已解决/已关闭投诉数/投诉总数；紧急工单须 4 小时内派工，高严重度投诉须 24 小时内上报。派工动作通过 CSS 外部系统执行。",
  owner="售后服务部客户服务负责人", docKey="svc", docRuleText="紧急工单须 4 小时内派工；高严重度投诉 24 小时内上报；客诉闭环率 = 已解决或已关闭投诉数量 / 投诉总数 × 100%。", docRuleKeyword="客户投诉",
  entities=[
   ("svc_service_order","ent-svc-order","售后工单","客户报修、派工、处理与关闭记录。","售后服务部客户服务负责人",["售后工单","ServiceOrder"]),
   ("svc_complaint","ent-svc-complaint","客户投诉","客户投诉类型、严重程度与处理状态。","售后服务部客户服务负责人",["投诉","Complaint"]),
   ("svc_spare_usage","ent-svc-spare","备件领用","售后工单领用的备件与成本。","售后服务部备件管理员",["备件","SpareUsage"]),
   ("crm_customer","ent-svc-customer","客户","用于关联售后与投诉的客户主数据。","销售部客户关系负责人",["客户","Customer"]),
  ],
  relations=[
   ("ent-svc-order","ent-svc-customer","售后客户","售后工单通过 customer_id 关联客户","customerId","customerId","N:1"),
   ("ent-svc-complaint","ent-svc-order","投诉工单","投诉通过 service_order_id 关联售后工单","serviceOrderId","serviceOrderId","N:1"),
   ("ent-svc-complaint","ent-svc-customer","投诉客户","投诉通过 customer_id 关联客户","customerId","customerId","N:1"),
   ("ent-svc-spare","ent-svc-order","领用工单","备件领用通过 service_order_id 关联售后工单","serviceOrderId","serviceOrderId","N:1"),
  ],
  metric=("ent-svc-complaint","客诉闭环率","complaint_closure_rate","已解决或已关闭投诉数 / 投诉总数 × 100%","%","衡量客户投诉闭环处理能力",["ent-svc-complaint"]),
  action=dict(key="dispatch_service_order", name="派发售后工单", note="通过 CSS 外部系统把售后工单派发给服务工程师。", connector="api-hb-css", endpoint="dispatch_service_order", method="POST", path="/service-orders/{serviceOrderId}/dispatch", risk="write", idem="serviceOrderId", audit=["serviceOrderId","assignee","priority"], fields=[("serviceOrderId","string","售后工单号（必填）",True,"SV002"),("assignee","string","服务工程师（必填）",True,"彭军"),("priority","string","优先级（必填）",True,"高")])),

 dict(key="hr", name="人力与组织绩效业务模型本体",
  desc="覆盖部门、员工、考勤与绩效记录，支持人员结构、出勤与绩效分析。",
  semantic="面向人力资源场景：部门记录层级、负责人与成本中心；员工记录岗位、在职状态与基本工资（敏感字段，需按权限脱敏）；考勤记录每日打卡、出勤与加班；绩效记录周期、得分与等级。员工通过 dept_id 关联部门，考勤与绩效通过 employee_id 关联员工。平均绩效分与出勤率可按部门/周期聚合。调岗须通过 HR 系统发起审批。",
  owner="人力行政部人力资源负责人", docKey="hr", docRuleText="员工姓名、联系电话与工资属于敏感信息；绩效等级 S≥95、A≥88、B≥75、C≥65，其余为 D；调岗须经人力资源部与总经理审批。", docRuleKeyword="绩效考核",
  entities=[
   ("hr_department","ent-hr-dept","组织部门","部门层级、负责人与成本中心。","人力行政部人力资源负责人",["部门","Department"]),
   ("hr_employee","ent-hr-employee","员工","员工岗位、在职状态与薪酬基础信息。","人力行政部人力资源负责人",["员工","Employee"]),
   ("hr_attendance","ent-hr-attendance","考勤记录","员工每日打卡、出勤与加班记录。","人力行政部考勤专员",["考勤","Attendance"]),
   ("hr_performance","ent-hr-performance","绩效考核","员工周期绩效得分、等级与评语。","人力行政部绩效专员",["绩效","Performance"]),
  ],
  relations=[
   ("ent-hr-employee","ent-hr-dept","所属部门","员工通过 dept_id 关联部门","deptId","deptId","N:1"),
   ("ent-hr-attendance","ent-hr-employee","考勤员工","考勤通过 employee_id 关联员工","employeeId","employeeId","N:1"),
   ("ent-hr-performance","ent-hr-employee","绩效员工","绩效通过 employee_id 关联员工","employeeId","employeeId","N:1"),
  ],
  metric=("ent-hr-performance","平均绩效得分","avg_performance_score","AVG(score) GROUP BY period","分","衡量员工平均绩效水平",["ent-hr-performance"]),
  action=dict(key="start_transfer_approval", name="发起员工调岗审批", note="通过 HR 系统发起员工调岗审批流程。", connector="api-hb-hr", endpoint="start_transfer_approval", method="POST", path="/transfers", risk="external", idem="employeeId", audit=["employeeId","targetDept","reason"], fields=[("employeeId","string","员工工号（必填）",True,"E015"),("targetDept","string","目标部门编码（必填）",True,"D03"),("reason","string","调岗原因（必填）",True,"生产计划需要")])),
]

# remove stray metrics=None key? harmlessly overwritten by metric later in dict literal? in Python duplicate keyword 'metric' after 'metrics' okay.

def build_graph(o):
    nodes = []
    edges = []
    # grid entity positions
    ex0, ey0 = 60, 60
    for idx, (table, eid, label, note, owner, syn) in enumerate(o["entities"]):
        col = idx % 3
        row = idx // 3
        nodes.append(entity_node(table, eid, label, note, owner, ex0 + col * 360, ey0 + row * 300, syn))
    # resource nodes at lower rows
    for idx, (table, eid, label, note, owner, syn) in enumerate(o["entities"]):
        col = idx % 3
        row = idx // 3
        nodes.append(resource_node(table, ex0 + col * 360, 980 + row * 300))
        edges.append({
            "id": f"bind-{eid}", "from": eid, "to": f"res-{table}",
            "fromAnchor": "bl", "toAnchor": "tl", "cardinality": "1:1",
            "label": "资源绑定", "description": f"实体「{label}」绑定数据表 {table}",
            "relationType": "binding", "fromField": camel(T[table]["fields"][0]["name"]), "toField": T[table]["fields"][0]["name"],
            "joinType": "left", "idAlignment": ""
        })
    # business relations between entities (positions may overlap but okay)
    for idx, (a, b, label, desc, ff, tf, card) in enumerate(o["relations"]):
        edges.append({
            "id": f"rel-{o['key']}-{idx+1}", "from": a, "to": b,
            "fromAnchor": "r", "toAnchor": "l", "cardinality": card,
            "label": label, "description": desc, "relationType": "business",
            "fromField": ff, "toField": tf, "joinType": "left", "idAlignment": ""
        })
    # doc node + rule edge
    secs = SECTIONS[o["docKey"]]
    chosen = next((s for s in secs if o["docRuleKeyword"] in s["content"] or o["docRuleKeyword"] in s["heading_path"]), secs[1] if len(secs) > 1 else secs[0])
    doc_node = {
        "id": f"doc-{o['key']}", "kind": "doc_section", "name": f"{o['name'].replace('业务模型本体','')}制度口径",
        "note": "制度文件关键条款，AI 回答需引用该业务规则。",
        "sourceId": DOC_ID[o["docKey"]], "sourceName": next(t for k,t,*_ in POLICIES if k==o["docKey"]), "sourceKind": "doc",
        "sectionId": chosen["id"], "preview": chosen["content"][:200],
        "rulesText": o["docRuleText"], "rulesReviewed": True,
        "x": 1180, "y": 60,
        "fields": [{"id":"fld-content","name":"content","type":"text","note":"文档分片正文","nullable":False,"primaryKey":False,"sample":"","rules":"","enumValues":[],"min":"","max":""}],
        "sampleValues": {}
    }
    nodes.append(doc_node)
    edges.append({
        "id": f"rule-{o['key']}", "from": doc_node["id"], "to": o["entities"][0][1],
        "fromAnchor": "tl", "toAnchor": "tr", "cardinality": "1:N",
        "label": "规则口径", "description": o["docRuleText"],
        "relationType": "rule", "fromField": "", "toField": "", "joinType": "", "idAlignment": ""
    })
    # metric node
    src_eid, mname, mkey, formula, unit, mnote, srcs = o["metric"]
    metric_node = {
        "id": f"metric-{o['key']}", "kind": "metric", "name": mname, "metricKey": mkey,
        "formula": formula, "unit": unit, "note": mnote, "sourceEntities": srcs,
        "x": 1180, "y": 360, "fields": [], "sampleValues": {}
    }
    nodes.append(metric_node)
    # action node
    a = o["action"]
    afields = []
    for i, (fn, ft, fnote, req, sample) in enumerate(a["fields"]):
        afields.append({
            "id": f"af-{fn}", "name": fn, "type": ft, "note": fnote, "nullable": not req,
            "primaryKey": req and i == 0, "sample": sample, "rules": "必填" if req else "",
            "enumValues": [], "min": "", "max": "", "synonym": "", "unit": "", "sensitive": False, "sourceField": ""
        })
    action_node = {
        "id": f"action-{o['key']}", "kind": "action", "name": a["name"], "actionKey": a["key"],
        "note": a["note"], "sourceId": a["connector"], "sourceName": next(n for i,n,*_ in APIS if i==a["connector"]),
        "sourceKind": "api", "endpointName": a["endpoint"], "method": a["method"], "path": a["path"],
        "riskLevel": a["risk"], "requiresApproval": True, "idempotencyKey": a["idem"],
        "auditFields": a["audit"], "x": 1180, "y": 660, "fields": afields, "sampleValues": {}
    }
    nodes.append(action_node)
    return {"nodes": nodes, "edges": edges}

def governance_validate(o, graph):
    nodes = graph["nodes"]; edges = graph["edges"]
    by_id = {n["id"]: n for n in nodes}
    blockers = []; warnings = []
    entities = [n for n in nodes if n.get("kind") == "entity"]
    actions = [n for n in nodes if n.get("kind") == "action"]
    metrics = [n for n in nodes if n.get("kind") == "metric"]
    docs = [n for n in nodes if n.get("kind") == "doc_section"]
    if not o["semantic"].strip(): blockers.append("semantic_description")
    if not o["owner"].strip(): warnings.append("owner_missing")
    if not entities: blockers.append("no_entity")
    for e in entities:
        if not any(f.get("primaryKey") for f in e["fields"]): blockers.append(f"no_pk:{e['name']}")
        if not e.get("note"): warnings.append(f"no_note:{e['name']}")
        if not any(f.get("note") for f in e["fields"]): warnings.append(f"no_field_note:{e['name']}")
        if any(f.get("sensitive") for f in e["fields"]) and not e.get("sensitivity"): blockers.append(f"sensitive:{e['name']}")
        binds = [ed for ed in edges if ed.get("relationType") == "binding" and e["id"] in (ed["from"], ed["to"])]
        binds = [ed for ed in binds if any(by_id.get(x, {}).get("kind") in ("db_table","db_view","db_sql","api_endpoint","doc_section") and by_id.get(x,{}).get("sourceId") for x in (ed["from"], ed["to"]))]
        if not binds: warnings.append(f"unbound:{e['name']}")
    bedges = [ed for ed in edges if ed.get("relationType") != "binding" and by_id.get(ed["from"],{}).get("kind")=="entity" and by_id.get(ed["to"],{}).get("kind")=="entity"]
    for ed in bedges:
        if not ed.get("fromField") or not ed.get("toField"): blockers.append(f"join:{ed['id']}")
    if len(entities) > 1 and not bedges: warnings.append("no_relation")
    for a in actions:
        if not a.get("sourceId") or not a.get("endpointName"): blockers.append(f"action_api:{a['name']}")
        if a.get("riskLevel") not in ("read","write","external"): blockers.append(f"action_risk:{a['name']}")
        if not a.get("requiresApproval"): blockers.append(f"action_approval:{a['name']}")
        if not a.get("idempotencyKey"): blockers.append(f"action_idem:{a['name']}")
        if not a.get("fields"): warnings.append(f"action_fields:{a['name']}")
    for d in docs:
        if not d.get("rulesText") or not d.get("rulesReviewed"): warnings.append(f"doc_unreviewed:{d['name']}")
    for m in metrics:
        if not m.get("formula"): warnings.append(f"metric_formula:{m['name']}")
    # score checklist
    checklist = [
      bool(o["semantic"].strip()), bool(o["owner"].strip()), bool(entities),
      bool(entities) and all(any(f.get("primaryKey") for f in e["fields"]) for e in entities),
      bool(entities) and all(any(ed.get("relationType")=="binding" and any(by_id.get(x,{}).get("kind") in ("db_table","db_view","db_sql","api_endpoint","doc_section") and by_id.get(x,{}).get("sourceId") for x in (ed["from"],ed["to"])) for ed in edges if e["id"] in (ed["from"],ed["to"])) for e in entities),
      (not bedges) or all(ed.get("fromField") and ed.get("toField") for ed in bedges),
      bool(entities) and all(f.get("note") for e in entities for f in e["fields"]),
      (not docs) or all(d.get("rulesText") and d.get("rulesReviewed") for d in docs),
      (not actions) or all(a.get("sourceId") and a.get("endpointName") and a.get("riskLevel") in ("read","write","external") and a.get("requiresApproval") and a.get("idempotencyKey") for a in actions),
      not blockers
    ]
    return sum(1 for c in checklist if c) * 10, blockers, warnings

# ---------------- write platform SQL ----------------
lines = ["-- HeTi platform seed for HeTi-Business (run against Heti-Agent)", "BEGIN;"]
# db template semantic_json
semantic = {
  "generatedAt": NOW, "provider": "postgresql", "database": "Heti-Business",
  "tables": [{"name": name, "type": "table", "description": m["description"],
              "fields": [{"name": c["name"], "type": c["type"], "nullable": c["nullable"], "description": c["note"]} for c in m["fields"]],
              "relations": []} for name, m in T.items()],
  "customSql": [
    {"id":"hb-sql-customer-summary","name":"客户订单回款汇总","description":"按客户汇总有效订单数、订单金额、回款金额与回款率","sql":"SELECT customer_id, customer_name, region, credit_level, order_count, total_order_amount, total_paid_amount, payment_rate_pct FROM v_customer_order_summary ORDER BY total_order_amount DESC","fields":[{"id":"f1","name":"customer_id","type":"varchar","note":"客户编码","nullable":False,"primaryKey":True,"sample":"C001","rules":"","enumValues":[],"min":"","max":""},{"id":"f2","name":"customer_name","type":"varchar","note":"客户名称","nullable":False,"primaryKey":False,"sample":"","rules":"","enumValues":[],"min":"","max":""},{"id":"f3","name":"region","type":"varchar","note":"所属大区","nullable":False,"primaryKey":False,"sample":"","rules":"","enumValues":[],"min":"","max":""},{"id":"f4","name":"order_count","type":"int","note":"有效订单数","nullable":False,"primaryKey":False,"sample":"","rules":"","enumValues":[],"min":"","max":""},{"id":"f5","name":"total_order_amount","type":"numeric","note":"订单总金额","nullable":False,"primaryKey":False,"sample":"","rules":"","enumValues":[],"min":"","max":""},{"id":"f6","name":"total_paid_amount","type":"numeric","note":"已回款金额","nullable":False,"primaryKey":False,"sample":"","rules":"","enumValues":[],"min":"","max":""},{"id":"f7","name":"payment_rate_pct","type":"numeric","note":"回款率（%）","nullable":False,"primaryKey":False,"sample":"","rules":"","enumValues":[],"min":"","max":""}],"createdAt":NOW},
    {"id":"hb-sql-inventory-alert","name":"库存安全预警","description":"列出低于安全库存的物料与仓库","sql":"SELECT material_code, material_name, warehouse_code, warehouse_name, available_qty, safety_stock, alert_status FROM v_inventory_alert WHERE alert_status <> '正常'","fields":[{"id":"f1","name":"material_code","type":"varchar","note":"物料编码","nullable":False,"primaryKey":True,"sample":"MAT001","rules":"","enumValues":[],"min":"","max":""},{"id":"f2","name":"material_name","type":"varchar","note":"物料名称","nullable":False,"primaryKey":False,"sample":"","rules":"","enumValues":[],"min":"","max":""},{"id":"f3","name":"warehouse_code","type":"varchar","note":"仓库编码","nullable":False,"primaryKey":False,"sample":"","rules":"","enumValues":[],"min":"","max":""},{"id":"f4","name":"available_qty","type":"int","note":"可用数量","nullable":False,"primaryKey":False,"sample":"","rules":"","enumValues":[],"min":"","max":""},{"id":"f5","name":"safety_stock","type":"int","note":"安全库存","nullable":False,"primaryKey":False,"sample":"","rules":"","enumValues":[],"min":"","max":""}],"createdAt":NOW}
  ],
  "notes": "杭州市恒润精密制造有限公司企业经营数据仓，包含 CRM、销售、财务、采购、库存、生产、质量、PLM、售后与人力资源样例数据。"
}
enc = subprocess.check_output(["java", str(HERE/"../../var/folders/bj/fdk74dtn60x1_jvtcgdzq49h0000gn/T/deveco/CryptoHelper.java")] if False else ["java", "/var/folders/bj/fdk74dtn60x1_jvtcgdzq49h0000gn/T/deveco/CryptoHelper.java", "enc", "heti-dev-secret-change-in-production-9f3a2c", "tockdata888"]).decode().strip()
lines.append(f"DELETE FROM db_template WHERE id={q(DB_TPL_ID)};")
lines.append("INSERT INTO db_template(id,name,db_type,host,port,database_name,username,password_mask,password_enc,read_only,enabled,note,created_at,description,semantic_json,org_id) VALUES (" + ",".join([
 q(DB_TPL_ID), q("企业经营数据仓（Heti-Business）"), q("postgresql"), q("192.168.0.14"), "5432", q("Heti-Business"), q("postgres"),
 q("toc****888"), q(enc), "TRUE", "TRUE", q("覆盖 CRM、销售、财务、预算、采购、库存、生产、质量、PLM、售后与人力资源的企业经营样例库"),
 str(NOW), q("杭州恒润精密制造有限公司企业经营数据仓，作为业务模型本体的主要数据库来源。"), q(json.dumps(semantic, ensure_ascii=False)), "NULL"]) + ");")

# docs
for key, title, cat, summ, md in POLICIES:
    did = DOC_ID[key]
    vid = f"ver-hb-{key}-1"
    lines.append(f"DELETE FROM doc_section WHERE doc_id={q(did)};")
    lines.append(f"DELETE FROM doc_version WHERE doc_id={q(did)};")
    lines.append(f"DELETE FROM doc WHERE id={q(did)};")
    lines.append("INSERT INTO doc(id,title,category,summary,tags,status,current_version,org_id,created_by,created_at,updated_at) VALUES (" + ",".join([
        q(did), q(title), q(cat), q(summ), q("制度,业务模型本体,"+key), q("published"), q("v1.0"), q(ORG_ID), q(SUPER_ID), str(NOW), str(NOW)]) + ");")
    lines.append("INSERT INTO doc_version(id,doc_id,version,markdown,summary,source_name,source_mime,status,published_at,created_by,created_at) VALUES (" + ",".join([
        q(vid), q(did), q("v1.0"), q(md), q(summ), q(title+".md"), q("text/markdown"), q("published"), str(NOW), q(SUPER_ID), str(NOW)]) + ");")
    for s in SECTIONS[key]:
        lines.append("INSERT INTO doc_section(id,doc_id,version_id,anchor,heading_path,ord,content,summary,tokens) VALUES (" + ",".join([
            q(s["id"]), q(did), q(vid), q(s["anchor"]), q(s["heading_path"]), str(s["ord"]), q(s["content"]), q(s["summary"]), str(s["tokens"])]) + ");")

# api connectors
for cid, cname, base, auth, eps in APIS:
    lines.append(f"DELETE FROM api_connector WHERE id={q(cid)};")
    lines.append("INSERT INTO api_connector(id,name,base_url,auth_type,auth_mask,auth_config_enc,endpoints,enabled,created_at,org_id) VALUES (" + ",".join([
        q(cid), q(cname), q(base), q(auth), "NULL", "NULL", q(json.dumps(eps, ensure_ascii=False)), "TRUE", str(NOW), "NULL"]) + ");")

# ontologies
summary_rows = []
for o in ONTOS:
    graph = build_graph(o)
    score, blockers, warnings = governance_validate(o, graph)
    summary_rows.append((o["name"], score, blockers, warnings))
    oid = f"onto-hb-{o['key']}"
    version = "v1.0"
    lines.append(f"DELETE FROM ontology_version WHERE ontology_id={q(oid)};")
    lines.append(f"DELETE FROM model_ontology WHERE id={q(oid)};")
    lines.append("INSERT INTO model_ontology(id,name,description,semantic_description,graph_json,enabled,org_id,created_by,created_at,updated_at,owner,version,status,published_at,reviewed_at) VALUES (" + ",".join([
        q(oid), q(o["name"]), q(o["desc"]), q(o["semantic"]), q(json.dumps(graph, ensure_ascii=False)), "TRUE", q(ORG_ID), q(SUPER_ID),
        str(NOW), str(NOW), q(o["owner"]), q(version), q("published"), str(NOW), str(NOW)]) + ");")
    lines.append("INSERT INTO ontology_version(id,ontology_id,version,graph_json,note,published_by,published_at) VALUES (" + ",".join([
        q(f"ver-{oid}"), q(oid), q(version), q(json.dumps(graph, ensure_ascii=False)), q("初始发布：含实体绑定、关系连接条件、指标口径、制度规则与 API Action"), q(SUPER_ID), str(NOW)]) + ");")

lines.append("COMMIT;")
(BASE / "04_platform.sql").write_text("\n".join(lines), encoding="utf-8")
print("ontology validation:")
for name, score, blockers, warnings in summary_rows:
    print(f"  {name}: {score}/100 blockers={blockers} warnings={warnings}")
print("platform SQL written")

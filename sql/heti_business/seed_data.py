# -*- coding: utf-8 -*-
import sys
sys.path.insert(0, str(__import__('pathlib').Path(__file__).parent))
from schema_seed import T, q, BASE
from datetime import date, timedelta
import random, json
random.seed(20261229)

data = {k: [] for k in T}
def add(name, row):
    data[name].append({c["name"]: row[c["name"]] for c in T[name]["fields"]})

regions = ["华东", "华南", "华北", "西南", "海外"]
cities = ["杭州", "宁波", "苏州", "上海", "南京", "深圳", "广州", "成都", "青岛", "天津"]
cust_suffix = ["精密装备有限公司", "自动化科技有限公司", "机电制造有限公司", "智能装备股份有限公司", "液压系统有限公司", "传动科技有限公司"]
customers = []
for i in range(1, 26):
    cid = f"C{i:03d}"
    name = cities[(i-1) % len(cities)] + ["恒力", "锐达", "盛通", "科跃", "宏泰", "联创", "鑫源", "华辰"][i % 8] + cust_suffix[i % len(cust_suffix)]
    ctype = ["战略客户", "重点客户", "普通客户", "潜在客户"][i % 4]
    region = regions[i % len(regions)]
    owner = ["郑伟", "冯雪", "姜霞", "陶艳", "章磊明", "曹梦洁"][i % 6]
    level = ["AAA", "AA", "A", "B", "C"][i % 5]
    limit = [500, 300, 200, 100, 50][i % 5] * 10000
    status = "跟进中" if i % 6 == 0 else ("暂停合作" if i % 11 == 0 else "合作中")
    created = date(2024, 1, 1) + timedelta(days=i * 23)
    customers.append(cid)
    add("crm_customer", {"customer_id": cid, "customer_name": name, "customer_type": ctype, "industry": ["高端装备", "汽车零部件", "工程机械", "新能源", "医疗器械"][i % 5],
        "region": region, "owner_name": owner, "credit_level": level, "credit_limit": limit, "status": status, "created_at": created,
        "remark": ["长期合作客户", "重点开发客户", "需关注回款风险", "战略配套客户"][i % 4]})

for i in range(1, 41):
    cid = customers[(i-1) % len(customers)]
    add("crm_contact", {"contact_id": f"CT{i:03d}", "customer_id": cid, "contact_name": ["王经理", "李主管", "张总", "刘工", "陈采购"][i % 5] + str(i),
        "position": ["采购经理", "技术总监", "总经理", "设备工程师", "供应链主管"][i % 5], "phone": f"139{random.randint(10000000,99999999)}",
        "email": f"contact{i}@customer{i}.com", "is_primary": i % 3 == 1, "created_at": date(2025, 1, 1) + timedelta(days=i * 5)})

stages = ["线索", "初步接触", "需求确认", "方案报价", "谈判", "赢单", "输单"]
for i in range(1, 31):
    cid = customers[(i * 3) % len(customers)]
    stage = stages[i % len(stages)]
    status = "已赢单" if stage == "赢单" else ("已输单" if stage == "输单" else ("暂停" if i % 9 == 0 else "进行中"))
    add("crm_opportunity", {"opportunity_id": f"OP{i:03d}", "opportunity_name": f"{cities[i%len(cities)]}{['产线升级', '年度框架采购', '新项目配套', '备件集采', '智能化改造'][i%5]}商机{i}",
        "customer_id": cid, "stage": stage, "expected_amount": round(random.randint(15, 280) * 10000, 2), "win_rate": [10, 25, 45, 60, 80, 100, 0][i % 7],
        "expected_close_date": date(2026, 1, 1) + timedelta(days=(i % 10) * 25), "owner_name": ["郑伟", "冯雪", "姜霞", "陶艳"][i % 4],
        "status": status, "created_at": date(2025, 8, 1) + timedelta(days=i * 4)})

for i in range(1, 61):
    cid = customers[i % len(customers)]
    oid = f"OP{(i % 30) + 1:03d}" if i % 2 == 0 else None
    add("crm_follow_up", {"follow_up_id": f"FU{i:03d}", "customer_id": cid, "opportunity_id": oid,
        "follow_up_type": ["拜访", "电话", "邮件", "微信", "会议"][i % 5], "content": ["沟通年度采购计划与交期要求", "确认样品测试反馈与报价", "回访设备使用情况与售后需求", "介绍新品方案并安排技术交流", "跟进合同审批与付款节点"][i % 5],
        "follow_up_at": date(2026, 1, 1) + timedelta(days=i * 5), "operator_name": ["郑伟", "冯雪", "姜霞", "陶艳", "曹梦洁"][i % 5],
        "next_plan": ["下周提交正式报价", "安排技术工程师现场支持", "跟进客户内部审批", "寄送样品并确认测试结果"][i % 4]})

# products & materials
products = []
prod_cats = ["精密轴套", "液压阀", "传动组件", "传感器", "电机组件"]
for i in range(1, 13):
    pc = f"P{i:03d}"
    pname = ["精密轴套", "高压液压阀", "行星传动组件", "位移传感器", "伺服电机组件"][i % 5] + f"-{100 + i}"
    products.append(pc)
    add("prod_product", {"product_code": pc, "product_name": pname, "model": f"HR-{i:03d}{i%9}", "category": prod_cats[i % 5], "unit": "件",
        "standard_price": round(random.randint(180, 3200) + random.randint(0,99)/100, 2), "status": "试产" if i == 12 else "在产",
        "created_at": date(2024, 3, 1) + timedelta(days=i * 20)})

materials = []
mat_names = [("45号钢棒料", "原材料", "kg"), ("6061铝合金棒", "原材料", "kg"), ("不锈钢套筒", "半成品", "件"), ("深沟球轴承", "标准件", "件"),
    ("密封圈", "标准件", "件"), ("伺服电机", "标准件", "台"), ("精密齿轮", "半成品", "件"), ("位移传感器芯体", "半成品", "件"),
    ("液压阀体", "半成品", "件"), ("高强度螺栓", "标准件", "件"), ("包装木箱", "备件", "个"), ("润滑脂", "备件", "桶"),
    ("密封垫片", "备件", "件"), ("电机接线端子", "备件", "件"), ("轴承座", "半成品", "件")]
for i in range(1, 31):
    mc = f"MAT{i:03d}"
    materials.append(mc)
    nm, cat, unit = mat_names[(i-1) % len(mat_names)]
    add("inv_material", {"material_code": mc, "material_name": f"{nm} {['A', 'B', 'C', 'D'][i%4]}{i}", "category": cat,
        "spec": f"{['Φ20', 'Φ35', 'Φ50', 'M8', 'M12', '316L'][i%6]}-{i}", "unit": unit,
        "safety_stock": random.randint(50, 600), "standard_cost": round(random.randint(2, 380) + random.randint(0,99)/100, 2),
        "status": "停用" if i == 30 else "启用"})

warehouses = [("WH01", "杭州中心仓", "杭州余杭区", "林峰", 1200), ("WH02", "原材料仓", "杭州余杭区", "周敏", 800),
    ("WH03", "半成品仓", "杭州萧山区", "朱涛", 600), ("WH04", "成品仓", "杭州萧山区", "孙丽", 900),
    ("WH05", "备件仓", "杭州滨江区", "蒋晓峰", 400), ("WH06", "华东分拨仓", "苏州工业园区", "曹梦洁", 500)]
for wid, wn, loc, mgr, cap in warehouses:
    add("inv_warehouse", {"warehouse_code": wid, "warehouse_name": wn, "location": loc, "manager": mgr, "capacity": cap, "status": "启用"})

# sales orders & items etc
order_status = ["待确认", "生产中", "待发货", "已发货", "已完成", "已取消"]
sales_orders = []
for i in range(1, 61):
    oid = f"SO2026{i:03d}"
    cid = customers[i % len(customers)]
    pcs = [products[i % len(products)], products[(i + 3) % len(products)]]
    items = []
    total = 0
    for j, pc in enumerate(pcs):
        qty = random.randint(20, 300)
        p = next(x for x in data["prod_product"] if x["product_code"] == pc)
        price = round(p["standard_price"] * (1 if j == 0 else 0.97), 2)
        amt = round(qty * price, 2)
        total += amt
        items.append((f"IT{i:03d}{j+1}", oid, pc, p["product_name"], qty, price, amt))
    od = date(2026, 1, 2) + timedelta(days=i * 5)
    st = order_status[i % len(order_status)]
    paid = round(total * random.choice([0.0, 0.3, 0.6, 0.8, 1.0]), 2) if st != "已取消" else 0
    sales_orders.append((oid, cid, total, paid, od, st))
    add("sales_order", {"order_id": oid, "customer_id": cid, "contract_no": f"HT-2026-{i:04d}", "order_date": od,
        "delivery_date": od + timedelta(days=random.randint(7, 45)), "total_amount": total, "paid_amount": paid,
        "status": st, "salesperson": ["郑伟", "冯雪", "姜霞", "陶艳", "曹梦洁"][i % 5], "region": regions[i % len(regions)]})
    for it in items:
        add("sales_order_item", {"item_id": it[0], "order_id": it[1], "product_code": it[2], "product_name": it[3], "quantity": it[4], "unit_price": it[5], "amount": it[6]})
    if st in ("已发货", "已完成"):
        add("sales_delivery", {"delivery_id": f"DL{i:03d}", "order_id": oid, "delivery_date": od + timedelta(days=random.randint(5, 25)),
            "logistics_no": f"SF{random.randint(100000000,999999999)}", "quantity": sum(x[4] for x in items),
            "status": "已签收" if st == "已完成" else "运输中", "receiver": ["王经理", "李主管", "张总"][i % 3]})
    if paid > 0:
        add("sales_payment", {"payment_id": f"PAY{i:03d}", "order_id": oid, "payment_date": od + timedelta(days=random.randint(10, 90)),
            "payment_amount": paid, "payment_method": ["银行转账", "承兑汇票", "现金"][i % 3], "status": "已核销" if st == "已完成" else "已到账",
            "invoice_no": f"INV2026{i:04d}"})

# suppliers & purchase
sup_names = ["宁波恒达特钢有限公司", "苏州精工标准件厂", "上海智控电机有限公司", "杭州锐锋机械加工厂", "无锡华星轴承有限公司",
    "常州密封科技有限公司", "青岛海川铝业有限公司", "深圳微感科技有限公司", "嘉兴力拓紧固件厂", "南京金齿轮传动有限公司"]
suppliers = []
for i in range(1, 19):
    sid = f"S{i:03d}"
    suppliers.append(sid)
    nm = sup_names[(i-1) % len(sup_names)] + ("" if i <= 10 else "（二部）")
    add("pur_supplier", {"supplier_id": sid, "supplier_name": nm, "category": ["原材料", "标准件", "外协加工", "设备", "服务"][i % 5],
        "contact_name": ["李经理", "张主管", "王工", "陈总"][i % 4], "phone": f"138{random.randint(10000000,99999999)}",
        "tax_no": f"9133{random.randint(100000000,999999999)}X{i:02d}", "credit_level": ["A", "B", "C", "D"][i % 4],
        "status": "淘汰" if i == 18 else ("考察中" if i % 7 == 0 else "合格"), "created_at": date(2024, 2, 1) + timedelta(days=i * 17)})

pstatus = ["待确认", "已下单", "部分到货", "已入库", "已关闭"]
pur_orders = []
for i in range(1, 36):
    po = f"PO2026{i:03d}"
    sid = suppliers[i % len(suppliers)]
    od = date(2026, 1, 5) + timedelta(days=i * 7)
    amt = round(random.randint(8, 120) * 10000 + random.randint(0, 9999), 2)
    st = pstatus[i % len(pstatus)]
    pur_orders.append((po, sid, od, amt, st))
    add("pur_order", {"order_id": po, "supplier_id": sid, "order_date": od, "expected_date": od + timedelta(days=random.randint(5, 30)),
        "total_amount": amt, "status": st, "buyer": ["何军", "马凯", "花子豪", "方春燕"][i % 4], "contract_no": f"CG-2026-{i:04d}"})
    if st in ("部分到货", "已入库", "已关闭"):
        ramt = round(amt * (1 if st == "已入库" else 0.65), 2)
        add("pur_receipt", {"receipt_id": f"PR{i:03d}", "order_id": po, "supplier_id": sid, "receipt_date": od + timedelta(days=random.randint(4, 20)),
            "received_amount": ramt, "warehouse": ["WH01", "WH02", "WH05"][i % 3], "status": "已入库" if st != "部分到货" else "待检验", "inspector": ["曹晓东", "严勇刚"][i % 2]})
    if i % 3 == 0:
        inv = round(amt * random.uniform(0.97, 1.03), 2)
        rec = round(amt * random.uniform(0.97, 1.0), 2)
        add("pur_reconciliation", {"reconcile_id": f"RC{i:03d}", "supplier_id": sid, "order_id": po, "period": f"2026-{(i%12)+1:02d}",
            "invoice_amount": inv, "received_amount": rec, "diff_amount": round(inv - rec, 2),
            "status": "已确认" if abs(inv-rec) < amt * 0.01 else "差异待确认", "confirmed_at": od + timedelta(days=25) if abs(inv-rec) < amt * 0.01 else None})

# finance
for i in range(1, 41):
    amt = round(random.randint(1, 80) * 10000 + random.randint(0, 9999), 2)
    add("fin_voucher", {"voucher_id": f"V{i:04d}", "voucher_no": f"记-2026{i:04d}", "voucher_date": date(2026, 1, 3) + timedelta(days=i * 6),
        "period": f"2026-{min(12, (i % 12) + 1):02d}", "voucher_type": ["记", "收", "付", "转"][i % 4],
        "summary": ["确认销售收入", "采购入库暂估", "支付供应商货款", "报销费用入账", "计提折旧", "回款核销"][i % 6],
        "debit_amount": amt, "credit_amount": amt, "status": ["草稿", "已审核", "已过账"][i % 3], "prepared_by": ["周涛", "孙丽", "尤建华"][i % 3]})

for idx, (oid, cid, total, paid, od, st) in enumerate(sales_orders[:45], 1):
    due = od + timedelta(days=30 if idx % 3 else 60)
    today = date(2026, 12, 29)
    overdue = max(0, (today - due).days) if paid < total * 0.9 else 0
    stat = "已回款" if paid >= total * 0.99 else ("逾期" if overdue > 0 else ("部分回款" if paid > 0 else "未到期"))
    add("fin_receivable", {"receivable_id": f"AR{idx:03d}", "customer_id": cid, "order_id": oid, "due_date": due,
        "receivable_amount": total, "received_amount": paid, "overdue_days": overdue, "status": stat})

for idx, (po, sid, od, amt, st) in enumerate(pur_orders[:35], 1):
    due = od + timedelta(days=45)
    paid = round(amt * random.choice([0.0, 0.4, 0.7, 1.0]), 2)
    today = date(2026, 12, 29)
    overdue = max(0, (today - due).days) if paid < amt * 0.95 else 0
    stat = "已付款" if paid >= amt * 0.99 else ("逾期" if overdue > 0 else ("部分付款" if paid > 0 else "未到期"))
    add("fin_payable", {"payable_id": f"AP{idx:03d}", "supplier_id": sid, "order_id": po, "due_date": due,
        "payable_amount": amt, "paid_amount": paid, "overdue_days": overdue, "status": stat})

for i in range(1, 41):
    dept = ["销售部", "生产部", "技术中心", "采购部", "质量管理部", "财务部", "售后服务部", "人力行政部"][i % 8]
    add("fin_expense_claim", {"claim_id": f"EC{i:03d}", "employee_name": ["张建国", "李敏", "王磊", "陈晓", "刘芳", "郑伟", "冯雪"][i % 7],
        "department": dept, "claim_type": ["差旅费", "业务招待费", "办公费", "交通费", "培训费"][i % 5],
        "claim_amount": round(random.randint(300, 18000) + random.randint(0, 99)/100, 2),
        "apply_date": date(2026, 1, 5) + timedelta(days=i * 7), "approve_status": ["待审批", "已通过", "已驳回", "已付款"][i % 4],
        "approver": ["赵敏", "孙秀英", "周晨"][i % 3], "cost_center": f"CC-{dept}-{i%4+1}"})

budget_subjects = [("销售部", "销售收入"), ("生产部", "生产成本"), ("技术中心", "研发费用"), ("采购部", "采购成本"),
    ("质量管理部", "质量成本"), ("财务部", "财务费用"), ("售后服务部", "售后服务费"), ("人力行政部", "人力成本")]
for i in range(1, 25):
    dept, subj = budget_subjects[(i-1) % len(budget_subjects)]
    amt = round(random.randint(30, 500) * 10000, 2)
    used = round(amt * random.uniform(0.35, 0.98), 2)
    add("fin_budget", {"budget_id": f"BG{i:03d}", "budget_year": 2026, "department": dept, "subject": subj,
        "budget_amount": amt, "used_amount": used, "frozen_amount": round(amt * 0.05, 2), "status": ["编制中", "已审批", "执行中", "已关闭"][i % 4]})

# inventory balances & txns
wh_codes = [w[0] for w in warehouses]
for i in range(1, 46):
    mc = materials[(i * 2) % len(materials)]
    wc = wh_codes[i % len(wh_codes)]
    on = random.randint(20, 1200)
    locked = random.randint(0, min(120, on // 3))
    add("inv_stock_balance", {"balance_id": f"SB{i:03d}", "material_code": mc, "warehouse_code": wc, "on_hand_qty": on,
        "locked_qty": locked, "available_qty": on - locked, "last_updated": date(2026, 12, 1) + timedelta(days=i % 28)})
for i in range(1, 81):
    mc = materials[i % len(materials)]
    wc = wh_codes[i % len(wh_codes)]
    ttype = ["采购入库", "生产领料", "销售出库", "生产入库", "盘点调整"][i % 5]
    qty = random.randint(10, 300) * (1 if ttype in ("采购入库", "生产入库") else -1)
    ref = f"PO2026{(i%35)+1:03d}" if ttype == "采购入库" else (f"WO2026{(i%35)+1:03d}" if ttype in ("生产领料", "生产入库") else f"SO2026{(i%60)+1:03d}")
    add("inv_stock_txn", {"txn_id": f"TR{i:04d}", "material_code": mc, "warehouse_code": wc, "txn_type": ttype, "quantity": qty,
        "txn_date": date(2026, 1, 6) + timedelta(days=i * 4), "related_order": ref, "operator_name": ["林峰", "周敏", "朱涛", "孙丽"][i % 4]})

# production
workshops = ["机加工一车间", "装配二车间", "机加工一车间", "装配二车间"]
equipments = []
for i in range(1, 13):
    eq = f"EQ{i:02d}"
    equipments.append(eq)
    add("prod_equipment", {"equipment_id": eq, "equipment_name": ["数控车床", "加工中心", "磨床", "自动装配线", "液压测试台", "三坐标测量仪"][i % 6] + f"-{i:02d}",
        "workshop": workshops[i % 4], "model": f"CNC-{i*10}H", "status": ["运行", "运行", "待机", "维修"][i % 4],
        "purchased_date": date(2020 + i % 5, 1 + i % 12, 10), "maintenance_due_date": date(2026, 12, 20) + timedelta(days=i * 4)})

work_orders = []
for i in range(1, 36):
    wo = f"WO2026{i:03d}"
    so = f"SO2026{((i-1) % 60) + 1:03d}"
    pc = products[i % len(products)]
    plan = random.randint(60, 400)
    done = plan if i % 3 == 0 else random.randint(0, plan)
    st = "已完成" if done >= plan else ("待下达" if i % 9 == 0 else ("已暂停" if i % 13 == 0 else "生产中"))
    start = date(2026, 2, 1) + timedelta(days=i * 5)
    work_orders.append((wo, pc, plan, done, st))
    add("prod_work_order", {"work_order_id": wo, "order_id": so, "product_code": pc, "plan_qty": plan, "completed_qty": done,
        "workshop": workshops[i % 4], "plan_start_date": start, "plan_end_date": start + timedelta(days=random.randint(5, 25)),
        "status": st, "priority": ["高", "中", "低"][i % 3]})

proc_names = ["下料", "粗车", "精车", "铣削", "磨削", "装配"]
for i in range(1, 121):
    wo, pc, plan, done, st = work_orders[i % len(work_orders)]
    pname = proc_names[i % len(proc_names)]
    rq = max(1, int(plan * random.uniform(0.2, 0.9)))
    qq = max(0, rq - random.randint(0, max(1, rq // 25)))
    add("prod_process_report", {"report_id": f"WR{i:04d}", "work_order_id": wo, "process_name": pname,
        "worker_name": ["胡军", "卜雪梅", "顾子涵", "孟宏伟", "萧浩宇", "李勇"][i % 6], "report_qty": rq, "qualified_qty": qq,
        "report_date": date(2026, 2, 5) + timedelta(days=i * 2), "hours": round(random.uniform(1.5, 12), 2)})

# quality
for i in range(1, 46):
    wo, pc, plan, done, st = work_orders[i % len(work_orders)]
    itype = ["IQC", "IPQC", "OQC"][i % 3]
    iq = random.randint(20, 300)
    dq = 0 if i % 4 else random.randint(1, max(2, iq // 20))
    res = "合格" if dq == 0 else ("让步接收" if dq <= 2 and i % 8 == 0 else "不合格")
    add("qa_inspection", {"inspection_id": f"QC{i:03d}", "inspection_type": itype, "work_order_id": wo, "product_code": pc,
        "batch_no": f"B2026{i:03d}", "inspect_qty": iq, "qualified_qty": iq - dq, "defect_qty": dq, "result": res,
        "inspector": ["曹晓东", "严勇刚", "华梦洁", "金伟东"][i % 4], "inspect_date": date(2026, 2, 8) + timedelta(days=i * 4)})

nc_list = []
for i in range(1, 21):
    qcid = f"QC{(i*2) % 45 + 1:03d}"
    qrow = next(x for x in data["qa_inspection"] if x["inspection_id"] == qcid)
    nid = f"NC{i:03d}"
    nc_list.append(nid)
    add("qa_nonconformance", {"nc_id": nid, "inspection_id": qcid, "product_code": qrow["product_code"], "batch_no": qrow["batch_no"],
        "defect_desc": ["外圆尺寸超差 0.02mm", "表面划伤", "密封面泄漏", "装配间隙过大", "螺纹孔位置偏移"][i % 5],
        "defect_level": ["轻微", "一般", "严重", "致命"][i % 4], "disposition": ["返工", "返修", "让步接收", "报废", "退供应商"][i % 5],
        "responsible_dept": ["机加工一车间", "装配二车间", "采购部", "技术中心"][i % 4],
        "status": "已关闭" if i % 3 == 0 else ("处理中" if i % 3 == 1 else "待处理"), "created_at": date(2026, 3, 1) + timedelta(days=i * 6)})
for i in range(1, 13):
    nid = nc_list[i % len(nc_list)] if i % 3 else None
    st = ["待整改", "整改中", "待验证", "已关闭"][i % 4]
    add("qa_capa", {"capa_id": f"CAPA{i:03d}", "nc_id": nid,
        "issue_desc": ["尺寸过程能力不足", "表面处理工艺不稳定", "来料批次一致性差", "装配作业标准未执行"][i % 4] + f"（第{i}次）",
        "root_cause": ["刀具磨损未及时更换", "工艺参数未固化", "供应商过程管控不足", "作业指导书培训不到位"][i % 4],
        "action_plan": ["增加首检频次并更新刀具寿命记录", "固化工艺参数并增加 SPC 监控", "约谈供应商并加严来料检验", "组织专项培训并开展过程审核"][i % 4],
        "owner_name": ["高静", "胡军", "马超", "林峰"][i % 4], "due_date": date(2026, 12, 15) + timedelta(days=i * 5),
        "status": st, "closed_date": date(2026, 12, 20) if st == "已关闭" else None})

# PLM
plm_products = products[:8]
for i, pc in enumerate(plm_products, 1):
    p = next(x for x in data["prod_product"] if x["product_code"] == pc)
    add("plm_product", {"product_code": pc, "product_name": p["product_name"], "version": f"V1.{i%3}", "category": p["category"],
        "lifecycle_status": "量产" if i <= 6 else "试产", "owner_name": ["许峰", "马超", "鲍平", "唐雨欣"][i % 4],
        "release_date": date(2025, 6, 1) + timedelta(days=i * 30), "standard_cost": round(p["standard_price"] * 0.62, 2)})
for i in range(1, 13):
    pc = plm_products[(i-1) % len(plm_products)]
    bid = f"BOM{i:03d}"
    add("plm_bom", {"bom_id": bid, "product_code": pc, "version": f"V1.{i%3}", "status": "已发布" if i % 4 else "设计中",
        "effective_date": date(2025, 7, 1) + timedelta(days=i * 25), "owner_name": ["许峰", "马超"][i % 2]})
    for j in range(3):
        mc = materials[(i * 3 + j) % len(materials)]
        mm = next(x for x in data["inv_material"] if x["material_code"] == mc)
        add("plm_bom_item", {"bom_item_id": f"BI{i:03d}{j+1}", "bom_id": bid, "material_code": mc, "material_name": mm["material_name"],
            "quantity": round(random.uniform(1, 6), 3), "unit": mm["unit"], "loss_rate": round(random.uniform(0.005, 0.05), 4)})
for i in range(1, 31):
    pc = plm_products[(i-1) % len(plm_products)]
    add("plm_routing", {"routing_id": f"RT{i:03d}", "product_code": pc, "process_no": (i % 6) + 1,
        "process_name": proc_names[i % len(proc_names)], "workshop": workshops[i % 4],
        "standard_hours": round(random.uniform(0.1, 1.8), 2), "equipment_type": ["数控车床", "加工中心", "磨床", "装配线"][i % 4]})

# service & complaint
for i in range(1, 26):
    cid = customers[i % len(customers)]
    pc = products[i % len(products)]
    st = ["待派工", "处理中", "待验收", "已关闭"][i % 4]
    add("svc_service_order", {"service_order_id": f"SV{i:03d}", "customer_id": cid, "product_code": pc,
        "problem_desc": ["设备运行异响，需现场排查", "阀体渗漏需要更换密封件", "传感器信号漂移需校准", "传动组件温升偏高", "电机启动异常"][i % 5],
        "priority": ["紧急", "高", "中", "低"][i % 4], "status": st, "assignee": ["范芳", "彭军", "郎明", "鲁建国"][i % 4],
        "created_at": date(2026, 3, 1) + timedelta(days=i * 7), "closed_at": date(2026, 12, 1) + timedelta(days=i * 3) if st == "已关闭" else None})
for i in range(1, 16):
    cid = customers[i % len(customers)]
    st = ["待处理", "处理中", "已解决", "已关闭"][i % 4]
    add("svc_complaint", {"complaint_id": f"CP{i:03d}", "customer_id": cid, "service_order_id": f"SV{(i*2)%25+1:03d}",
        "complaint_type": ["产品质量", "交付延迟", "服务态度", "备件供应", "其他"][i % 5],
        "content": ["批次产品外观存在划伤", "订单交期延迟 5 天影响产线", "售后响应时间超出承诺", "备件到货周期过长"][i % 4] + f"（客户反馈{i}）",
        "severity": ["高", "中", "低"][i % 3], "status": st, "handler": ["罗成", "葛丽娟", "奚文杰"][i % 3],
        "created_at": date(2026, 4, 1) + timedelta(days=i * 9), "resolved_at": date(2026, 12, 5) + timedelta(days=i * 4) if st in ("已解决", "已关闭") else None})
for i in range(1, 26):
    mc = materials[(i + 5) % len(materials)]
    mc_cost = next(x for x in data["inv_material"] if x["material_code"] == mc)["standard_cost"]
    qty = random.randint(1, 12)
    add("svc_spare_usage", {"usage_id": f"SU{i:03d}", "service_order_id": f"SV{(i % 25) + 1:03d}", "material_code": mc,
        "quantity": qty, "usage_date": date(2026, 4, 6) + timedelta(days=i * 6),
        "engineer_name": ["范芳", "彭军", "郎明", "鲁建国"][i % 4], "cost_amount": round(qty * mc_cost, 2)})

# HR
depts = [("D01", "总经理办公室", None, "张建国", "杭州总部", "CC-001"), ("D02", "销售部", "总经理办公室", "吴强", "杭州总部", "CC-002"),
    ("D03", "生产部", "总经理办公室", "朱斌", "杭州余杭", "CC-003"), ("D04", "技术中心", "总经理办公室", "许峰", "杭州总部", "CC-004"),
    ("D05", "采购部", "总经理办公室", "何军", "杭州总部", "CC-005"), ("D06", "质量管理部", "总经理办公室", "高静", "杭州余杭", "CC-006"),
    ("D07", "财务部", "总经理办公室", "周涛", "杭州总部", "CC-007"), ("D08", "售后服务部", "总经理办公室", "罗成", "杭州滨江", "CC-008"),
    ("D09", "人力行政部", "总经理办公室", "陈晓", "杭州总部", "CC-009"), ("D10", "仓储物流部", "生产部", "林峰", "杭州余杭", "CC-010")]
for d in depts:
    add("hr_department", {"dept_id": d[0], "dept_name": d[1], "parent_dept": d[2], "manager_name": d[3], "location": d[4], "cost_center": d[5]})
emp_names = ["张建国", "李敏", "王磊", "陈晓", "刘芳", "赵鹏", "周涛", "孙丽", "吴强", "郑伟", "冯雪", "何军", "许峰", "马超", "朱斌", "胡军",
    "高静", "林峰", "罗成", "梁爽", "赵敏", "钱勇", "孙秀英", "李文博", "周晨", "吴慧敏", "郑国庆", "王辉", "冯峰", "陈梅",
    "褚璐", "卫博文", "蒋晓峰", "沈静怡", "韩伟", "杨磊", "朱涛", "秦桂英", "尤建华", "许思远", "何立新", "吕建军", "施旭", "张晓东", "孔勇刚"]
employees = []
for i in range(1, 46):
    eid = f"E{i:03d}"
    employees.append(eid)
    did = depts[i % len(depts)][0]
    add("hr_employee", {"employee_id": eid, "employee_name": emp_names[(i-1) % len(emp_names)], "dept_id": did,
        "position": ["经理", "主管", "工程师", "专员", "操作工", "检验员"][i % 6], "hire_date": date(2018 + i % 8, 1 + i % 12, 1 + i % 25),
        "status": "离职" if i % 17 == 0 else ("试用" if i % 13 == 0 else ("休假" if i % 19 == 0 else "在职")),
        "phone": f"138{random.randint(10000000,99999999)}", "email": f"emp{i:03d}@hengrun.com",
        "base_salary": round(random.randint(6000, 28000) + random.randint(0,99)/100, 2)})
for i in range(1, 201):
    eid = employees[i % len(employees)]
    st = ["正常", "正常", "正常", "迟到", "早退", "请假", "出差"][i % 7]
    add("hr_attendance", {"attendance_id": f"AT{i:04d}", "employee_id": eid, "attend_date": date(2026, 11, 1) + timedelta(days=i % 58),
        "check_in": "08:28" if st == "正常" else ("09:10" if st == "迟到" else None),
        "check_out": "17:35" if st in ("正常", "迟到") else ("16:20" if st == "早退" else None),
        "status": st, "work_hours": 8.0 if st in ("正常", "迟到", "早退") else (4.0 if st == "请假" else 0.0),
        "overtime_hours": round(random.choice([0, 0, 0, 1.5, 2.0, 3.0]), 1)})
for i in range(1, 31):
    eid = employees[i % len(employees)]
    sc = round(random.uniform(62, 98), 2)
    grade = "S" if sc >= 95 else ("A" if sc >= 88 else ("B" if sc >= 75 else ("C" if sc >= 65 else "D")))
    add("hr_performance", {"performance_id": f"PF{i:03d}", "employee_id": eid, "period": ["2026Q3", "2026Q4"][i % 2],
        "score": sc, "grade": grade, "reviewer": ["张建国", "陈晓", "吴强"][i % 3],
        "review_date": date(2026, 10, 15) + timedelta(days=i * 2), "remark": ["表现优秀，超额完成目标", "达到岗位要求", "需加强跨部门协同", "业绩待提升"][i % 4]})

# write seed SQL
lines = ["-- HeTi-Business sample data", "BEGIN;"]
for tname, rows in data.items():
    if not rows: continue
    cols = [c["name"] for c in T[tname]["fields"]]
    lines.append(f"-- {tname}: {len(rows)} rows")
    for row in rows:
        vals = ",".join(q(row[c]) for c in cols)
        lines.append(f"INSERT INTO {tname}({','.join(cols)}) VALUES ({vals});")
lines.append("COMMIT;")
(BASE / "02_seed.sql").write_text("\n".join(lines), encoding="utf-8")

# views
views = """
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
"""
(BASE / "03_views.sql").write_text(views, encoding="utf-8")
print("seed rows:", sum(len(v) for v in data.values()))

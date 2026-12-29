package ai.heti.routes

import ai.heti.db.Db
import ai.heti.security.Crypto
import ai.heti.security.adminScopeOrgIds
import ai.heti.security.orgScopeClause
import ai.heti.security.requireAdmin
import ai.heti.security.requireUser
import ai.heti.security.userResourceOrgIds
import ai.heti.service.AuditLog
import ai.heti.util.*
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.json.*
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.sql.DriverManager
import java.time.Duration
import java.util.Base64

// ---------------------------------------------------------------------------
// 业务模型本体：图结构工具
// ---------------------------------------------------------------------------

private fun gNodes(graph: JsonObject): List<JsonObject> =
    (graph["nodes"] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()

private fun gEdges(graph: JsonObject): List<JsonObject> =
    (graph["edges"] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()

private fun nStr(node: JsonObject?, key: String): String =
    node?.get(key)?.let { el -> if (el is JsonPrimitive) el.contentOrNull else null } ?: ""

private fun nBool(node: JsonObject?, key: String): Boolean =
    node?.get(key)?.let { el -> (el as? JsonPrimitive)?.booleanOrNull } ?: false

private fun nList(node: JsonObject?, key: String): List<String> = when (val el = node?.get(key)) {
    is JsonArray -> el.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    is JsonPrimitive -> el.contentOrNull.orEmpty().split(',', '，', '|').map { it.trim() }.filter { it.isNotEmpty() }
    else -> emptyList()
}

private fun nFields(node: JsonObject?): List<JsonObject> =
    (node?.get("fields") as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()

private fun kindOf(node: JsonObject?): String = nStr(node, "kind").lowercase()
private fun isEntity(node: JsonObject?): Boolean = kindOf(node) == "entity"
private fun isAction(node: JsonObject?): Boolean = kindOf(node) == "action"
private fun isMetric(node: JsonObject?): Boolean = kindOf(node) == "metric"
private fun isDbNode(node: JsonObject?): Boolean = kindOf(node) in setOf("db_table", "db_view", "db_sql")
private fun isApiNode(node: JsonObject?): Boolean = kindOf(node) == "api_endpoint"
private fun isDocNode(node: JsonObject?): Boolean = kindOf(node) == "doc_section"
private fun isResourceNode(node: JsonObject?): Boolean = isDbNode(node) || isApiNode(node) || isDocNode(node)

private fun nodeFieldsWithSemantic(node: JsonObject?): Pair<Int, Int> {
    val fields = nFields(node)
    val semantic = fields.count { nStr(it, "note").isNotBlank() }
    return fields.size to semantic
}

private fun bindingEdgesOf(entityNode: JsonObject, nodesById: Map<String, JsonObject>, edges: List<JsonObject>): List<Pair<JsonObject, JsonObject>> {
    val id = nStr(entityNode, "id")
    val out = mutableListOf<Pair<JsonObject, JsonObject>>()
    for (e in edges) {
        if (nStr(e, "relationType") != "binding") continue
        val from = nStr(e, "from")
        val to = nStr(e, "to")
        val otherId = when {
            from == id -> to
            to == id -> from
            else -> continue
        }
        val other = nodesById[otherId] ?: continue
        if (isResourceNode(other)) out.add(e to other)
    }
    return out
}

// ---------------------------------------------------------------------------
// 治理报告（引导 + 校验 + 门禁 + 看板）
// ---------------------------------------------------------------------------

internal fun ontologyGovernanceReport(
    ontologyId: String,
    name: String,
    description: String,
    semanticDescription: String,
    owner: String,
    graph: JsonObject,
    status: String = "draft"
): JsonObject {
    val nodes = gNodes(graph)
    val edges = gEdges(graph)
    val nodesById = nodes.associateBy { nStr(it, "id") }
    val entities = nodes.filter { isEntity(it) }
    val actions = nodes.filter { isAction(it) }
    val metrics = nodes.filter { isMetric(it) }
    val docNodes = nodes.filter { isDocNode(it) }

    val blockers = mutableListOf<JsonObject>()
    val warnings = mutableListOf<JsonObject>()
    fun issue(
        target: MutableList<JsonObject>,
        severity: String,
        code: String,
        message: String,
        targetType: String,
        targetId: String = "",
        targetName: String = ""
    ) {
        target.add(
            obj(
                "severity" to severity, "code" to code, "message" to message,
                "targetType" to targetType, "targetId" to targetId, "targetName" to targetName
            )
        )
    }

    val semanticTrim = semanticDescription.trim()
    if (semanticTrim.isEmpty()) {
        issue(blockers, "blocker", "semantic_description", "缺少业务模型本体语义描述", "ontology", ontologyId, name)
    }
    if (owner.trim().isEmpty()) {
        issue(warnings, "warning", "owner_missing", "未指定业务/数据负责人（Owner）", "ontology", ontologyId, name)
    }
    if (entities.isEmpty()) {
        issue(blockers, "blocker", "no_entity", "尚未建立任何业务实体（Entity）", "ontology", ontologyId, name)
    }

    var entityWithIdentifier = 0
    var entityBound = 0
    var totalEntityFields = 0
    var semanticEntityFields = 0
    for (entity in entities) {
        val id = nStr(entity, "id")
        val ename = nStr(entity, "name")
        val fields = nFields(entity)
        totalEntityFields += fields.size
        semanticEntityFields += fields.count { nStr(it, "note").isNotBlank() }
        val hasPk = fields.any { nBool(it, "primaryKey") }
        if (hasPk) entityWithIdentifier++ else {
            issue(blockers, "blocker", "entity_no_identifier", "实体「$ename」缺少主键/业务标识字段", "node", id, ename)
        }
        if (nStr(entity, "note").isBlank()) {
            issue(warnings, "warning", "entity_no_semantic", "实体「$ename」缺少业务语义说明", "node", id, ename)
        }
        val bindings = bindingEdgesOf(entity, nodesById, edges).filter { (_, res) -> nStr(res, "sourceId").isNotBlank() }
        if (bindings.isNotEmpty()) entityBound++ else {
            issue(warnings, "warning", "entity_unbound", "实体「$ename」尚未绑定数据库/API/文档来源", "node", id, ename)
        }
        val hasSensitiveField = fields.any { nBool(it, "sensitive") }
        val sensitivity = nStr(entity, "sensitivity")
        if (hasSensitiveField && sensitivity.isBlank()) {
            issue(blockers, "blocker", "sensitive_unclassified", "实体「$ename」包含敏感字段但未设置数据敏感级别", "node", id, ename)
        }
        if (fields.isNotEmpty() && fields.none { nStr(it, "note").isNotBlank() }) {
            issue(warnings, "warning", "field_no_semantic", "实体「$ename」字段缺少语义备注", "node", id, ename)
        }
    }

    // 业务关系（实体↔实体）
    val businessEdges = edges.filter { e ->
        val from = nodesById[nStr(e, "from")]
        val to = nodesById[nStr(e, "to")]
        isEntity(from) && isEntity(to) && nStr(e, "relationType") != "binding"
    }
    var computableRelations = 0
    for (e in businessEdges) {
        val eid = nStr(e, "id")
        val label = nStr(e, "label").ifBlank { nStr(e, "from") + " → " + nStr(e, "to") }
        val fromField = nStr(e, "fromField")
        val toField = nStr(e, "toField")
        if (fromField.isBlank() || toField.isBlank()) {
            issue(blockers, "blocker", "relation_no_join", "关联「$label」缺少连接条件（fromField/toField）", "edge", eid, label)
        } else {
            computableRelations++
        }
    }
    if (entities.size > 1 && businessEdges.isEmpty()) {
        issue(warnings, "warning", "no_relation", "存在多个实体但未定义业务关联关系", "ontology", ontologyId, name)
    }

    // Action（仅 API）
    var governedActions = 0
    for (a in actions) {
        val id = nStr(a, "id")
        val aname = nStr(a, "name")
        val key = nStr(a, "actionKey").ifBlank { aname }
        var ok = true
        val connector = nStr(a, "sourceId").ifBlank { nStr(a, "connectorId") }
        val endpoint = nStr(a, "endpointName").ifBlank { nStr(a, "name") }
        if (connector.isBlank() || endpoint.isBlank()) {
            ok = false
            issue(blockers, "blocker", "action_no_api", "Action「$key」未绑定外部 API 连接器/端点", "node", id, aname)
        }
        val risk = nStr(a, "riskLevel")
        if (risk !in setOf("read", "write", "external")) {
            ok = false
            issue(blockers, "blocker", "action_risk_missing", "Action「$key」未设置风险等级（只读/写入/外部）", "node", id, aname)
        }
        if (!nBool(a, "requiresApproval")) {
            ok = false
            issue(blockers, "blocker", "action_no_approval", "Action「$key」必须配置人工审批", "node", id, aname)
        }
        if (nStr(a, "idempotencyKey").isBlank()) {
            ok = false
            issue(blockers, "blocker", "action_no_idempotency", "Action「$key」缺少幂等键字段（防止重复执行）", "node", id, aname)
        }
        if (nFields(a).isEmpty()) {
            issue(warnings, "warning", "action_no_input", "Action「$key」未定义输入参数 schema", "node", id, aname)
        }
        if (ok) governedActions++
    }

    // 文档规则
    var reviewedDocs = 0
    for (d in docNodes) {
        val id = nStr(d, "id")
        val dname = nStr(d, "name")
        val rulesText = nStr(d, "rulesText")
        if (rulesText.isNotBlank() && nBool(d, "rulesReviewed")) {
            reviewedDocs++
        } else if (docNodes.isNotEmpty() && (rulesText.isBlank() || !nBool(d, "rulesReviewed"))) {
            issue(warnings, "warning", "doc_rules_unreviewed", "文档分片「$dname」的业务规则/口径尚未抽取并人工校对", "node", id, dname)
        }
    }

    // 指标
    for (m in metrics) {
        val id = nStr(m, "id")
        val mname = nStr(m, "name")
        if (nStr(m, "formula").isBlank()) {
            issue(warnings, "warning", "metric_no_formula", "指标「$mname」缺少计算口径/公式", "node", id, mname)
        }
    }

    val fieldSemanticRate = if (totalEntityFields == 0) 0 else semanticEntityFields * 100 / totalEntityFields
    val entityBindingRate = if (entities.isEmpty()) 0 else entityBound * 100 / entities.size
    val relationComputableRate = if (businessEdges.isEmpty()) 100 else computableRelations * 100 / businessEdges.size
    val actionGovernanceRate = if (actions.isEmpty()) 100 else governedActions * 100 / actions.size
    val docRuleRate = if (docNodes.isEmpty()) 100 else reviewedDocs * 100 / docNodes.size

    val checklist = listOf(
        obj("key" to "semantic", "label" to "已填写业务模型本体语义描述", "done" to semanticTrim.isNotEmpty(), "hint" to "用业务语言说明本体覆盖范围、适用问题与核心对象，帮助 AI 选择资源"),
        obj("key" to "owner", "label" to "已指定业务/数据负责人", "done" to owner.trim().isNotEmpty(), "hint" to "明确负责人，便于变更评审、定期复核与问题整改"),
        obj("key" to "entity", "label" to "已建立业务实体", "done" to entities.isNotEmpty(), "hint" to "以业务实体为中心建模，而不是只堆放数据库表/接口/文档"),
        obj("key" to "identifier", "label" to "实体具备主键/业务标识", "done" to (entities.isNotEmpty() && entityWithIdentifier == entities.size), "hint" to "每个实体至少设置一个主键/标识字段，用于跨源关联与去重"),
        obj("key" to "binding", "label" to "实体已绑定数据库/API/文档来源", "done" to (entities.isNotEmpty() && entityBound == entities.size), "hint" to "通过「资源绑定」连线把实体与表/视图/SQL、API 端点或文档分片关联"),
        obj("key" to "relation", "label" to "业务关系具备可计算连接条件", "done" to (businessEdges.isEmpty() || computableRelations == businessEdges.size), "hint" to "实体之间的业务关联需填写 fromField/toField（join 键），跨系统时可补充 ID 对齐规则"),
        obj("key" to "field_semantic", "label" to "字段语义备注完整", "done" to (totalEntityFields > 0 && fieldSemanticRate == 100), "hint" to "为每个字段补充业务含义、类型、单位、同义词与样例，帮助 AI 统一口径"),
        obj("key" to "doc_rules", "label" to "文档规则已抽取并人工校对", "done" to (docNodes.isEmpty() || reviewedDocs == docNodes.size), "hint" to "在文档分片对象中填写业务规则/SOP/口径并勾选已校对"),
        obj("key" to "action", "label" to "Action 已绑定 API 并配置审批与幂等", "done" to (actions.isEmpty() || governedActions == actions.size), "hint" to "外部 Action 只通过 API 执行，必须设置风险等级、人工审批与幂等键字段"),
        obj("key" to "gate", "label" to "本体通过发布门禁（无阻断项）", "done" to blockers.isEmpty(), "hint" to "发布前需清零全部高风险阻断项")
    )
    val doneCount = checklist.count { nBool(it, "done") }
    val score = doneCount * 10
    val level = when {
        score >= 90 -> "优秀"
        score >= 70 -> "良好"
        score >= 50 -> "待完善"
        else -> "待治理"
    }

    val allTodos = (blockers + warnings).map { JsonObject(it + mapOf("severity" to (it["severity"] ?: JsonPrimitive("blocker")))) }

    val metricsObj = obj(
        "entityCount" to entities.size,
        "entityBoundCount" to entityBound,
        "entityBindingRate" to entityBindingRate,
        "relationCount" to businessEdges.size,
        "relationComputableCount" to computableRelations,
        "relationComputableRate" to relationComputableRate,
        "fieldCount" to totalEntityFields,
        "fieldSemanticCount" to semanticEntityFields,
        "fieldSemanticRate" to fieldSemanticRate,
        "docRuleCount" to docNodes.size,
        "docRuleReviewedCount" to reviewedDocs,
        "docRuleRate" to docRuleRate,
        "actionCount" to actions.size,
        "actionGovernedCount" to governedActions,
        "actionGovernanceRate" to actionGovernanceRate,
        "metricCount" to metrics.size,
        "clusterCount" to 0
    )

    return obj(
        "ontologyId" to ontologyId, "ontologyName" to name, "status" to status,
        "score" to score, "maxScore" to 100, "level" to level,
        "blockerCount" to blockers.size, "warningCount" to warnings.size,
        "blockers" to arr(blockers), "warnings" to arr(warnings), "todos" to arr(allTodos),
        "metrics" to metricsObj, "checklist" to arr(checklist),
        "generatedAt" to Db.now()
    )
}

internal fun ontologyGovernanceSummary(
    name: String,
    description: String,
    semanticDescription: String,
    owner: String,
    graph: JsonObject
): JsonObject {
    val report = ontologyGovernanceReport("", name, description, semanticDescription, owner, graph)
    return obj(
        "score" to report.int("score"),
        "level" to (report.str("level") ?: "待治理"),
        "blockerCount" to report.int("blockerCount"),
        "warningCount" to report.int("warningCount"),
        "metrics" to report.obj("metrics"),
        "todos" to report["todos"]
    )
}

private fun governanceReportMarkdown(report: JsonObject): String {
    val sb = StringBuilder()
    sb.appendLine("# 业务模型本体治理报告：${report.str("ontologyName")}")
    sb.appendLine()
    sb.appendLine("- 治理得分：${report.int("score") ?: 0}/100（${report.str("level")}）")
    sb.appendLine("- 阻断项：${report.int("blockerCount") ?: 0} 个；提醒项：${report.int("warningCount") ?: 0} 个")
    sb.appendLine("- 生成时间：${report.long("generatedAt") ?: Db.now()}")
    sb.appendLine()
    val m = report.obj("metrics")
    sb.appendLine("## 覆盖率指标")
    sb.appendLine()
    sb.appendLine("| 指标 | 数值 |")
    sb.appendLine("| --- | --- |")
    sb.appendLine("| 业务实体数量 | ${m?.int("entityCount") ?: 0} |")
    sb.appendLine("| 实体来源绑定率 | ${m?.int("entityBindingRate") ?: 0}% |")
    sb.appendLine("| 实体关系可计算率 | ${m?.int("relationComputableRate") ?: 0}% |")
    sb.appendLine("| 字段语义覆盖率 | ${m?.int("fieldSemanticRate") ?: 0}% |")
    sb.appendLine("| 文档规则标注率 | ${m?.int("docRuleRate") ?: 0}% |")
    sb.appendLine("| Action 审批审计覆盖率 | ${m?.int("actionGovernanceRate") ?: 0}% |")
    sb.appendLine("| 指标口径数量 | ${m?.int("metricCount") ?: 0} |")
    sb.appendLine()
    sb.appendLine("## 治理清单")
    sb.appendLine()
    (report["checklist"] as? JsonArray)?.forEach { item ->
        val o = item as? JsonObject ?: return@forEach
        sb.appendLine("- [${if (nBool(o, "done")) "x" else " "}] ${nStr(o, "label")}：${nStr(o, "hint")}")
    }
    sb.appendLine()
    sb.appendLine("## 待办与阻断项")
    sb.appendLine()
    val todos = report["todos"] as? JsonArray ?: JsonArray(emptyList())
    if (todos.isEmpty()) {
        sb.appendLine("暂无待整改项。")
    } else {
        todos.forEach { item ->
            val o = item as? JsonObject ?: return@forEach
            val severity = if (nStr(o, "severity") == "blocker") "【阻断】" else "【提醒】"
            sb.appendLine("- $severity ${nStr(o, "message")}（对象：${nStr(o, "targetType")} ${nStr(o, "targetName")}）")
        }
    }
    sb.appendLine()
    sb.appendLine("> 治理建议：外部 Action 必须经 API 执行并完成人工审批、幂等与审计；请保持实体绑定、关系连接条件、字段语义与文档规则持续更新。")
    return sb.toString()
}

private fun nextOntologyVersion(current: String?): String {
    val raw = current?.trim().orEmpty().removePrefix("v").removePrefix("V")
    val parts = raw.split(".")
    val major = parts.getOrNull(0)?.toIntOrNull() ?: 1
    val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
    return "v$major.${minor + 1}"
}

// ---------------------------------------------------------------------------
// 模板
// ---------------------------------------------------------------------------

private data class OntologyTemplate(
    val key: String,
    val name: String,
    val description: String,
    val semanticDescription: String,
    val graph: JsonObject
)

private fun field(
    name: String,
    type: String,
    note: String,
    pk: Boolean = false,
    sample: String = "",
    synonym: String = "",
    unit: String = "",
    sensitive: Boolean = false,
    sourceField: String = ""
): JsonObject = obj(
    "id" to "field-$name", "name" to name, "type" to type, "note" to note,
    "nullable" to !pk, "primaryKey" to pk, "sample" to sample, "rules" to "",
    "enumValues" to arr(emptyList<String>()), "min" to "", "max" to "",
    "synonym" to synonym, "unit" to unit, "sensitive" to sensitive, "sourceField" to sourceField
)

private fun entityNode(id: String, name: String, code: String, note: String, x: Int, y: Int, owner: String, sensitivity: String, fields: List<JsonObject>): JsonObject = obj(
    "id" to id, "kind" to "entity", "name" to name, "entityCode" to code, "note" to note,
    "owner" to owner, "sensitivity" to sensitivity, "synonyms" to arr(emptyList<String>()),
    "x" to x, "y" to y, "fields" to arr(fields), "sampleValues" to obj()
)

private fun ontologyTemplates(): List<OntologyTemplate> {
    val orderCustomerGraph = buildJsonObject {
        val nodes = listOf(
            entityNode(
                "tmpl-order-customer", "客户订单回款", "order_customer_flow", "客户、订单与回款分析场景：从订单明细汇总客户金额与回款进度，识别风险客户。", 60, 80, "销售运营负责人", "internal",
                listOf(
                    field("customerId", "string", "客户唯一标识", true, "C001", "客户编号,客户ID", sourceField = "customer_id"),
                    field("customerName", "string", "客户名称", false, "张三", "客户名", sourceField = "customer_name"),
                    field("region", "string", "所属区域", false, "华东", "大区", sourceField = "region")
                )
            ),
            entityNode(
                "tmpl-order", "订单", "order", "销售订单主数据与金额状态；可按客户关联回款。", 460, 80, "销售运营负责人", "internal",
                listOf(
                    field("orderId", "string", "订单唯一标识", true, "SO2026001", "订单编号", sourceField = "order_id"),
                    field("customerId", "string", "所属客户标识", false, "C001", "客户编号", sourceField = "customer_id"),
                    field("amount", "number", "订单金额", false, "12000.00", "订单金额（元）", unit = "元", sourceField = "amount"),
                    field("status", "string", "订单状态", false, "已交付", "订单状态", sourceField = "status")
                )
            ),
            entityNode(
                "tmpl-payment", "回款", "payment", "客户回款记录，与订单/客户关联用于回款率分析。", 860, 80, "财务负责人", "confidential",
                listOf(
                    field("paymentId", "string", "回款唯一标识", true, "PAY2026001", "回款编号", sourceField = "payment_id"),
                    field("orderId", "string", "关联订单标识", false, "SO2026001", "订单编号", sourceField = "order_id"),
                    field("paidAmount", "number", "回款金额", false, "8000.00", "回款金额（元）", unit = "元", sensitive = true, sourceField = "paid_amount"),
                    field("paidAt", "string", "回款日期", false, "2026-12-01", "回款时间", sourceField = "paid_at")
                )
            ),
            obj("id" to "tmpl-order-doc", "kind" to "doc_section", "name" to "回款口径与审批规则", "note" to "回款率与逾期口径说明", "sourceId" to "", "sourceName" to "销售管理制度", "sourceKind" to "doc", "sectionId" to "", "preview" to "", "rulesText" to "回款率 = 已回款金额 / 应收金额；逾期超过30天需销售负责人审批。", "rulesReviewed" to false, "x" to 860, "y" to 360, "fields" to arr(listOf(field("content", "text", "文档分片正文"))), "sampleValues" to obj()),
            obj("id" to "tmpl-order-action", "kind" to "action", "name" to "创建回款催办", "actionKey" to "create_payment_reminder", "note" to "对逾期客户创建催办任务", "sourceId" to "", "sourceName" to "待绑定 API 连接器", "sourceKind" to "api", "endpointName" to "create_payment_reminder", "method" to "POST", "path" to "/payment-reminders", "riskLevel" to "write", "requiresApproval" to true, "idempotencyKey" to "orderId", "auditFields" to arr(listOf("orderId", "reason")), "x" to 460, "y" to 360, "fields" to arr(listOf(field("orderId", "string", "订单编号（必填）", true, "SO2026001"), field("reason", "string", "催办原因", false, "逾期未回款"))), "sampleValues" to obj()),
            obj("id" to "tmpl-order-metric", "kind" to "metric", "name" to "回款率", "metricKey" to "payment_rate", "formula" to "SUM(payment.paidAmount) / SUM(order.amount)", "unit" to "%", "note" to "按客户/区域统计的回款完成比例", "sourceEntities" to arr(listOf("tmpl-order-customer", "tmpl-order", "tmpl-payment")), "x" to 1200, "y" to 80, "fields" to arr(emptyList<JsonObject>()), "sampleValues" to obj())
        )
        val edges = listOf(
            obj("id" to "tmpl-e1", "from" to "tmpl-order", "to" to "tmpl-order-customer", "fromAnchor" to "l", "toAnchor" to "r", "cardinality" to "N:1", "label" to "所属客户", "description" to "订单通过 customerId 关联客户", "relationType" to "business", "fromField" to "customerId", "toField" to "customerId", "joinType" to "left", "idAlignment" to ""),
            obj("id" to "tmpl-e2", "from" to "tmpl-payment", "to" to "tmpl-order", "fromAnchor" to "l", "toAnchor" to "r", "cardinality" to "1:1", "label" to "对应订单", "description" to "回款通过 orderId 关联订单", "relationType" to "business", "fromField" to "orderId", "toField" to "orderId", "joinType" to "left", "idAlignment" to ""),
            obj("id" to "tmpl-e3", "from" to "tmpl-order-doc", "to" to "tmpl-order", "fromAnchor" to "tl", "toAnchor" to "br", "cardinality" to "1:N", "label" to "规则口径", "description" to "回款口径与逾期审批规则", "relationType" to "rule", "fromField" to "", "toField" to "", "joinType" to "", "idAlignment" to "")
        )
        put("nodes", arr(nodes))
        put("edges", arr(edges))
    }
    val ticketGraph = buildJsonObject {
        val nodes = listOf(
            entityNode(
                "tmpl-ticket", "工单审批", "it_ticket_flow", "内部工单提报、审批与关闭场景：AI 汇总待办并建议审批动作。", 60, 80, "运维负责人", "internal",
                listOf(
                    field("ticketId", "string", "工单编号", true, "TK2026001", "工单ID", sourceField = "ticket_id"),
                    field("title", "string", "工单标题", false, "VPN 权限申请", "标题", sourceField = "title"),
                    field("status", "string", "工单状态", false, "待审批", "状态", sourceField = "status"),
                    field("assignee", "string", "处理人", false, "李四", "负责人", sourceField = "assignee")
                )
            ),
            entityNode(
                "tmpl-employee", "申请人", "employee", "工单申请人信息。", 460, 80, "运维负责人", "internal",
                listOf(
                    field("employeeId", "string", "员工编号", true, "E001", "工号", sourceField = "employee_id"),
                    field("name", "string", "员工姓名", false, "张三", "姓名", sensitive = true, sourceField = "name"),
                    field("department", "string", "所属部门", false, "信息部", "部门", sourceField = "department")
                )
            ),
            obj("id" to "tmpl-ticket-doc", "kind" to "doc_section", "name" to "工单审批 SOP", "note" to "工单分类与审批权限说明", "sourceId" to "", "sourceName" to "IT 运维手册", "sourceKind" to "doc", "sectionId" to "", "preview" to "", "rulesText" to "高优先级工单需部门负责人审批；普通工单由运维值班审批。", "rulesReviewed" to false, "x" to 460, "y" to 360, "fields" to arr(listOf(field("content", "text", "文档分片正文"))), "sampleValues" to obj()),
            obj("id" to "tmpl-ticket-action", "kind" to "action", "name" to "审批工单", "actionKey" to "approve_ticket", "note" to "调用工单系统 API 完成审批", "sourceId" to "", "sourceName" to "待绑定 API 连接器", "sourceKind" to "api", "endpointName" to "approve_ticket", "method" to "POST", "path" to "/tickets/{ticketId}/approve", "riskLevel" to "write", "requiresApproval" to true, "idempotencyKey" to "ticketId", "auditFields" to arr(listOf("ticketId", "decision", "reason")), "x" to 60, "y" to 360, "fields" to arr(listOf(field("ticketId", "string", "工单编号", true, "TK2026001"), field("decision", "string", "审批结果", true, "approve"), field("reason", "string", "审批意见", false, "同意"))), "sampleValues" to obj()),
            obj("id" to "tmpl-ticket-metric", "kind" to "metric", "name" to "工单平均处理时长", "metricKey" to "ticket_avg_duration", "formula" to "AVG(closedAt - createdAt)", "unit" to "小时", "note" to "统计工单处理效率", "sourceEntities" to arr(listOf("tmpl-ticket")), "x" to 860, "y" to 80, "fields" to arr(emptyList<JsonObject>()), "sampleValues" to obj())
        )
        val edges = listOf(
            obj("id" to "tmpl-te1", "from" to "tmpl-ticket", "to" to "tmpl-employee", "fromAnchor" to "l", "toAnchor" to "r", "cardinality" to "N:1", "label" to "申请人", "description" to "工单通过 employeeId 关联申请人", "relationType" to "business", "fromField" to "employeeId", "toField" to "employeeId", "joinType" to "left", "idAlignment" to ""),
            obj("id" to "tmpl-te2", "from" to "tmpl-ticket-doc", "to" to "tmpl-ticket", "fromAnchor" to "tl", "toAnchor" to "br", "cardinality" to "1:N", "label" to "审批规则", "description" to "工单审批 SOP", "relationType" to "rule", "fromField" to "", "toField" to "", "joinType" to "", "idAlignment" to "")
        )
        put("nodes", arr(nodes))
        put("edges", arr(edges))
    }
    val supplierGraph = buildJsonObject {
        val nodes = listOf(
            entityNode(
                "tmpl-supplier", "供应商对账", "supplier_reconcile", "供应商、采购单与发票对账场景：AI 核对差异并建议发起对账确认。", 60, 80, "采购负责人", "internal",
                listOf(
                    field("supplierId", "string", "供应商编号", true, "S001", "供应商ID", sourceField = "supplier_id"),
                    field("supplierName", "string", "供应商名称", false, "华东供应链", "供应商名", sourceField = "supplier_name"),
                    field("taxNo", "string", "纳税人识别号", false, "91310000XXXX", "税号", sensitive = true, sourceField = "tax_no")
                )
            ),
            entityNode(
                "tmpl-purchase", "采购单", "purchase_order", "采购订单及金额。", 460, 80, "采购负责人", "internal",
                listOf(
                    field("poId", "string", "采购单编号", true, "PO2026001", "采购单号", sourceField = "po_id"),
                    field("supplierId", "string", "供应商编号", false, "S001", "供应商ID", sourceField = "supplier_id"),
                    field("amount", "number", "采购金额", false, "50000.00", "采购金额（元）", unit = "元", sourceField = "amount"),
                    field("invoiceNo", "string", "发票号", false, "INV001", "发票编号", sourceField = "invoice_no")
                )
            ),
            obj("id" to "tmpl-supplier-doc", "kind" to "doc_section", "name" to "对账差异处理规范", "note" to "差异阈值与确认流程说明", "sourceId" to "", "sourceName" to "采购管理制度", "sourceKind" to "doc", "sectionId" to "", "preview" to "", "rulesText" to "对账差异超过 1% 或 1000 元时需发起差异确认并由采购负责人审批。", "rulesReviewed" to false, "x" to 460, "y" to 360, "fields" to arr(listOf(field("content", "text", "文档分片正文"))), "sampleValues" to obj()),
            obj("id" to "tmpl-supplier-action", "kind" to "action", "name" to "发起对账确认", "actionKey" to "start_reconciliation", "note" to "调用采购系统 API 发起供应商对账确认", "sourceId" to "", "sourceName" to "待绑定 API 连接器", "sourceKind" to "api", "endpointName" to "start_reconciliation", "method" to "POST", "path" to "/reconciliations", "riskLevel" to "external", "requiresApproval" to true, "idempotencyKey" to "poId", "auditFields" to arr(listOf("poId", "supplierId", "reason")), "x" to 60, "y" to 360, "fields" to arr(listOf(field("poId", "string", "采购单编号", true, "PO2026001"), field("supplierId", "string", "供应商编号", true, "S001"), field("reason", "string", "发起原因", false, "对账差异确认"))), "sampleValues" to obj()),
            obj("id" to "tmpl-supplier-metric", "kind" to "metric", "name" to "采购对账差异率", "metricKey" to "reconcile_diff_rate", "formula" to "ABS(receivedAmount - invoiceAmount) / invoiceAmount", "unit" to "%", "note" to "衡量对账差异比例", "sourceEntities" to arr(listOf("tmpl-purchase")), "x" to 860, "y" to 80, "fields" to arr(emptyList<JsonObject>()), "sampleValues" to obj())
        )
        val edges = listOf(
            obj("id" to "tmpl-se1", "from" to "tmpl-purchase", "to" to "tmpl-supplier", "fromAnchor" to "l", "toAnchor" to "r", "cardinality" to "N:1", "label" to "所属供应商", "description" to "采购单通过 supplierId 关联供应商", "relationType" to "business", "fromField" to "supplierId", "toField" to "supplierId", "joinType" to "left", "idAlignment" to ""),
            obj("id" to "tmpl-se2", "from" to "tmpl-supplier-doc", "to" to "tmpl-purchase", "fromAnchor" to "tl", "toAnchor" to "br", "cardinality" to "1:N", "label" to "对账规范", "description" to "差异处理规范", "relationType" to "rule", "fromField" to "", "toField" to "", "joinType" to "", "idAlignment" to "")
        )
        put("nodes", arr(nodes))
        put("edges", arr(edges))
    }
    return listOf(
        OntologyTemplate("order_customer_payment", "客户订单回款", "订单、客户与回款多源分析与催办动作模板", "面向销售运营：识别客户、订单与回款关系，汇总回款率并可发起回款催办（经 API 审批执行）。", orderCustomerGraph),
        OntologyTemplate("ticket_approval", "工单审批", "内部工单汇总、SOP 核对与审批动作模板", "面向运维：汇总待审批工单，依据 SOP 给出审批建议，并经 API 提交审批动作。", ticketGraph),
        OntologyTemplate("supplier_reconcile", "供应商对账", "供应商、采购单与发票对账模板", "面向采购：跨采购单/供应商汇总对账差异，依据规则建议发起对账确认。", supplierGraph)
    )
}

// ---------------------------------------------------------------------------
// 用户侧本体读取与资源访问
// ---------------------------------------------------------------------------

private data class OntoAccess(
    val id: String,
    val name: String,
    val description: String,
    val semanticDescription: String,
    val owner: String,
    val version: String,
    val graph: JsonObject,
    val orgId: String?
)

private fun loadPublishedOntologiesForUser(uid: String): List<OntoAccess> {
    val orgIds = userResourceOrgIds(uid)
    val (clause, args) = orgScopeClause("o.org_id", orgIds)
    return Db.list(
        "SELECT o.id,o.name,o.description,o.semantic_description,o.owner,o.version,o.graph_json,o.org_id" +
            " FROM model_ontology o WHERE o.enabled=TRUE AND o.status='published' AND $clause ORDER BY o.updated_at DESC",
        *args.toTypedArray()
    ) {
        OntoAccess(
            it.getString(1) ?: "", it.getString(2) ?: "", it.getString(3) ?: "",
            it.getString(4) ?: "", it.getString(5) ?: "", it.getString(6) ?: "v1.0",
            parseGraph(it.getString(7)), it.getString(8)
        )
    }
}

private fun loadOntologyById(uid: String?, adminScope: Set<String>?, id: String): OntoAccess? {
    if (uid != null) {
        val orgIds = userResourceOrgIds(uid)
        val (clause, args) = orgScopeClause("o.org_id", orgIds)
        return Db.one(
            "SELECT o.id,o.name,o.description,o.semantic_description,o.owner,o.version,o.graph_json,o.org_id,o.status,o.enabled" +
                " FROM model_ontology o WHERE o.id=? AND $clause",
            id, *args.toTypedArray()
        ) {
            OntoAccess(
                it.getString(1) ?: "", it.getString(2) ?: "", it.getString(3) ?: "",
                it.getString(4) ?: "", it.getString(5) ?: "", it.getString(6) ?: "v1.0",
                parseGraph(it.getString(7)), it.getString(8)
            )
        }
    }
    val row = Db.one(
        "SELECT id,name,description,semantic_description,owner,version,graph_json,org_id FROM model_ontology WHERE id=?",
        id
    ) {
        OntoAccess(
            it.getString(1) ?: "", it.getString(2) ?: "", it.getString(3) ?: "",
            it.getString(4) ?: "", it.getString(5) ?: "", it.getString(6) ?: "v1.0",
            parseGraph(it.getString(7)), it.getString(8)
        )
    } ?: return null
    if (adminScope != null && !row.orgId.isNullOrBlank() && row.orgId !in adminScope) return null
    return row
}

private fun userResourceAllowed(uid: String?, table: String, id: String, requireEnabled: Boolean = true): Boolean {
    if (id.isBlank()) return false
    val orgId = Db.one("SELECT COALESCE(org_id,'') FROM $table WHERE id=?", id) { it.getString(1) } ?: return false
    if (uid == null) return true
    if (orgId.isBlank()) return true
    return orgId in userResourceOrgIds(uid)
}

private fun findEntityRecord(
    ontologies: List<OntoAccess>,
    entityKey: String,
    ontologyHint: String?
): Pair<OntoAccess, JsonObject>? {
    val key = entityKey.trim()
    if (key.isEmpty()) return null
    val hint = ontologyHint?.trim().orEmpty()
    for (onto in ontologies) {
        if (hint.isNotEmpty() && !onto.id.equals(hint, true) && !onto.name.equals(hint, true)) continue
        val nodes = gNodes(onto.graph)
        val entity = nodes.firstOrNull { n ->
            isEntity(n) && (
                nStr(n, "id").equals(key, true) ||
                    nStr(n, "name").equals(key, true) ||
                    nStr(n, "entityCode").equals(key, true) ||
                    nList(n, "synonyms").any { it.equals(key, true) } ||
                    nFields(n).any { f -> nStr(f, "synonym").split(',', '，', '|').any { it.trim().equals(key, true) } }
                )
        }
        if (entity != null) return onto to entity
    }
    return null
}

private fun findActionRecord(
    ontologies: List<OntoAccess>,
    actionKey: String,
    ontologyHint: String?
): Pair<OntoAccess, JsonObject>? {
    val key = actionKey.trim()
    if (key.isEmpty()) return null
    val hint = ontologyHint?.trim().orEmpty()
    for (onto in ontologies) {
        if (hint.isNotEmpty() && !onto.id.equals(hint, true) && !onto.name.equals(hint, true)) continue
        val node = gNodes(onto.graph).firstOrNull { n ->
            isAction(n) && (nStr(n, "actionKey").equals(key, true) || nStr(n, "name").equals(key, true) || nStr(n, "id").equals(key, true))
        }
        if (node != null) return onto to node
    }
    return null
}

// ---------------------------------------------------------------------------
// API 调用（服务端执行，Action 仅通过 API）
// ---------------------------------------------------------------------------

private data class ApiInvocation(
    val connectorId: String,
    val connectorName: String,
    val endpointName: String,
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val body: String?,
    val authType: String
)

private data class ApiConnectorRow(
    val id: String,
    val name: String,
    val baseUrl: String,
    val authType: String,
    val authConfig: String,
    val endpoints: String,
    val enabled: Boolean
)

private fun apiConnectorRow(id: String): ApiConnectorRow? = Db.one(
    "SELECT id,name,base_url,auth_type,auth_config_enc,endpoints,enabled FROM api_connector WHERE id=?",
    id
) {
    val raw = it.getString(5)
    val dec = Crypto.decrypt(raw) ?: raw?.takeIf { s -> s.trim().startsWith("{") } ?: ""
    ApiConnectorRow(
        it.getString(1) ?: "", it.getString(2) ?: "", it.getString(3) ?: "",
        it.getString(4) ?: "none", dec, it.getString(6) ?: "[]", it.getBoolean(7)
    )
}

private fun parseEndpointDefs(raw: String): List<JsonObject> =
    try {
        (J.parseToJsonElement(raw) as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }

private fun extractAuthValue(config: String, keys: List<String>): String {
    val trimmed = config.trim()
    if (!trimmed.startsWith("{")) return trimmed
    return try {
        val o = J.parseToJsonElement(trimmed).jsonObject
        keys.firstNotNullOfOrNull { k -> o[k]?.let { el -> (el as? JsonPrimitive)?.contentOrNull } } ?: ""
    } catch (_: Exception) {
        trimmed
    }
}

private fun authJsonField(config: String, key: String): String? {
    val trimmed = config.trim()
    if (!trimmed.startsWith("{")) return null
    return try {
        val o = J.parseToJsonElement(trimmed).jsonObject
        o[key]?.let { (it as? JsonPrimitive)?.contentOrNull }
    } catch (_: Exception) {
        null
    }
}

private fun scalarText(el: JsonElement): String = when (el) {
    is JsonPrimitive -> el.contentOrNull ?: el.toString()
    else -> el.toString()
}

private fun urlEnc(value: String): String = URLEncoder.encode(value, Charsets.UTF_8)

private fun prepareApiInvocation(connectorId: String, endpointName: String, args: JsonObject, dryRun: Boolean = false): ApiInvocation {
    val connector = apiConnectorRow(connectorId) ?: throw IllegalArgumentException("未找到 API 连接器：$connectorId")
    if (!connector.enabled) throw IllegalArgumentException("API 连接器已停用：${connector.name}")
    val endpoints = parseEndpointDefs(connector.endpoints)
    val endpoint = endpoints.firstOrNull { nStr(it, "name").equals(endpointName, true) || nStr(it, "id").equals(endpointName, true) }
        ?: throw IllegalArgumentException("未找到 API 端点：$endpointName")
    val defs = (endpoint["params"] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
    val argsObj = args
    val missing = defs.filter { nBool(it, "required") && argsObj[nStr(it, "name")] == null }.map { nStr(it, "name") }
    if (missing.isNotEmpty()) throw IllegalArgumentException("缺少必填参数：${missing.joinToString("、")}")
    var url = connector.baseUrl.trimEnd('/') + nStr(endpoint, "path").ifBlank { "/" }
    val queryPairs = mutableListOf<Pair<String, String>>()
    val headerPairs = mutableListOf<Pair<String, String>>()
    val bodyMap = LinkedHashMap<String, JsonElement>()
    argsObj.forEach { (key, value) ->
        val def = defs.firstOrNull { nStr(it, "name").equals(key, true) }
        val location = nStr(def, "in").ifBlank { "body" }.lowercase()
        when (location) {
            "path" -> url = url.replace("{$key}", urlEnc(scalarText(value)))
            "query" -> queryPairs.add(key to scalarText(value))
            "header" -> headerPairs.add(key to scalarText(value))
            else -> bodyMap[key] = value
        }
    }
    if (queryPairs.isNotEmpty()) {
        val qs = queryPairs.joinToString("&") { "${urlEnc(it.first)}=${urlEnc(it.second)}" }
        url += (if (url.contains('?')) "&" else "?") + qs
    }
    val headers = LinkedHashMap<String, String>()
    headerPairs.forEach { headers[it.first] = it.second }
    when (connector.authType.lowercase()) {
        "bearer", "oauth2" -> {
            val token = extractAuthValue(connector.authConfig, listOf("token", "accessToken", "access_token", "value"))
            if (token.isNotBlank()) headers["Authorization"] = "Bearer $token"
        }
        "apikey" -> {
            val headerName = authJsonField(connector.authConfig, "header")?.ifBlank { null } ?: "X-API-Key"
            val value = extractAuthValue(connector.authConfig, listOf("value", "key", "apiKey", "api_key"))
            if (value.isNotBlank()) headers[headerName] = value
        }
        "basic" -> {
            val raw = if (connector.authConfig.trim().startsWith("{")) {
                val u = authJsonField(connector.authConfig, "username") ?: ""
                val p = authJsonField(connector.authConfig, "password") ?: ""
                "$u:$p"
            } else connector.authConfig.trim()
            if (raw.isNotBlank()) headers["Authorization"] = "Basic " + Base64.getEncoder().encodeToString(raw.toByteArray())
        }
    }
    val method = nStr(endpoint, "method").ifBlank { "GET" }.uppercase()
    val body = if (bodyMap.isNotEmpty() && method in setOf("POST", "PUT", "PATCH", "DELETE")) {
        JsonObject(bodyMap).toString()
    } else null
    return ApiInvocation(connector.id, connector.name, nStr(endpoint, "name").ifBlank { endpointName }, method, url, headers, body, connector.authType)
}

private fun executeApiInvocation(inv: ApiInvocation): JsonObject {
    val started = System.currentTimeMillis()
    return try {
        val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build()
        val builder = HttpRequest.newBuilder(URI.create(inv.url)).timeout(Duration.ofSeconds(20))
        inv.headers.forEach { (k, v) -> builder.header(k, v) }
        if (inv.method in setOf("POST", "PUT", "PATCH", "DELETE")) {
            builder.header("Content-Type", "application/json")
            builder.method(inv.method, HttpRequest.BodyPublishers.ofString(inv.body ?: "{}"))
        } else {
            builder.method(inv.method, HttpRequest.BodyPublishers.noBody())
        }
        val res = client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
        val ok = res.statusCode() in 200..299
        obj(
            "success" to ok, "statusCode" to res.statusCode(),
            "elapsedMs" to (System.currentTimeMillis() - started),
            "bodyPreview" to res.body().take(8000),
            "error" to if (ok) null else "HTTP ${res.statusCode()}",
            "url" to inv.url, "method" to inv.method
        )
    } catch (e: Exception) {
        obj(
            "success" to false, "statusCode" to 0,
            "elapsedMs" to (System.currentTimeMillis() - started),
            "bodyPreview" to "", "error" to (e.message ?: "请求失败"),
            "url" to inv.url, "method" to inv.method
        )
    }
}

// ---------------------------------------------------------------------------
// 实体读取（DB 只读 / API 只读 / 文档）
// ---------------------------------------------------------------------------

private fun entityFields(node: JsonObject): List<JsonObject> = nFields(node)

private fun findEntityField(node: JsonObject, key: String): JsonObject? {
    val k = key.trim()
    if (k.isEmpty()) return null
    return entityFields(node).firstOrNull { f ->
        nStr(f, "name").equals(k, true) ||
            nStr(f, "sourceField").equals(k, true) ||
            nStr(f, "synonym").split(',', '，', '|').any { it.trim().equals(k, true) }
    }
}

private fun resolveSourceField(entityNode: JsonObject, edge: JsonObject, field: JsonObject): String {
    val direct = nStr(field, "sourceField")
    if (direct.isNotBlank()) return direct
    val entityId = nStr(entityNode, "id")
    val attrSide = if (nStr(edge, "from") == entityId) nStr(edge, "fromField") else nStr(edge, "toField")
    val resourceSide = if (nStr(edge, "from") == entityId) nStr(edge, "toField") else nStr(edge, "fromField")
    if (attrSide.isNotBlank() && attrSide.equals(nStr(field, "name"), true) && resourceSide.isNotBlank()) return resourceSide
    return nStr(field, "name")
}

private fun fieldMappingFor(entityNode: JsonObject, edge: JsonObject?, fields: List<JsonObject>): LinkedHashMap<String, String> {
    val mapping = LinkedHashMap<String, String>()
    for (f in fields) {
        mapping[nStr(f, "name")] = if (edge != null) resolveSourceField(entityNode, edge, f) else nStr(f, "sourceField").ifBlank { nStr(f, "name") }
    }
    return mapping
}

private fun safeIdent(name: String): String {
    val trimmed = name.trim()
    require(trimmed.isNotEmpty() && trimmed.split('.').all { Regex("^[A-Za-z_][A-Za-z0-9_]*$").matches(it) }) {
        "非法字段或表名：$name"
    }
    return trimmed
}

private fun quoteIdent(dbType: String, name: String): String {
    val parts = safeIdent(name).split(".")
    val quote = if (dbType.lowercase().let { it == "mysql" || it == "mariadb" }) "`" else "\""
    return parts.joinToString(".") { quote + it.replace(quote, quote + quote) + quote }
}

private fun jsonValueOf(v: Any?): JsonElement = when (v) {
    null -> JsonNull
    is Number -> JsonPrimitive(v)
    is Boolean -> JsonPrimitive(v)
    is String -> JsonPrimitive(v)
    else -> JsonPrimitive(v.toString())
}

private data class DbBindingReadOut(val records: List<JsonObject>, val mapping: Map<String, String>, val columns: List<String>)

private fun readDbBinding(
    dbNode: JsonObject, entityNode: JsonObject, edge: JsonObject,
    filters: JsonObject, requestedFields: List<JsonObject>, limit: Int
): DbBindingReadOut {
    val sourceId = nStr(dbNode, "sourceId")
    if (sourceId.isBlank()) throw IllegalArgumentException("绑定资源缺少数据库连接 ID")
    val tpl = loadDbTemplateRuntime(sourceId) ?: throw IllegalArgumentException("数据库连接不存在：$sourceId")
    val password = Crypto.decrypt(tpl.passwordEnc) ?: ""
    if (password.isBlank()) throw IllegalArgumentException("数据库连接未保存密码，无法读取：${nStr(dbNode, "sourceName")}")
    val parts = dbConnectionParts(tpl.dbType, tpl.host, tpl.port, tpl.database)
        ?: throw IllegalArgumentException("当前数据库类型暂不支持在线读取")
    val mapping = fieldMappingFor(entityNode, edge, requestedFields.ifEmpty { entityFields(entityNode) })
    val attrByAnyKey = entityFields(entityNode).associateBy { nStr(it, "name").lowercase() }
    val whereParts = mutableListOf<String>()
    val params = mutableListOf<Any?>()
    filters.forEach { (rawKey, value) ->
        if (rawKey == "q" || rawKey == "keyword" || rawKey == "query") return@forEach
        val attr = findEntityField(entityNode, rawKey) ?: throw IllegalArgumentException("未知筛选字段：$rawKey")
        val attrName = nStr(attr, "name")
        val col = mapping[attrName] ?: attrName
        val quoted = quoteIdent(tpl.dbType, col)
        if (value is JsonArray) {
            val items = value.map { scalarText(it) }
            if (items.isEmpty()) {
                whereParts.add("1=0")
            } else {
                whereParts.add("$quoted IN (${items.joinToString(",") { "?" }})")
                params.addAll(items)
            }
        } else if (value is JsonPrimitive && value.isString) {
            whereParts.add("$quoted = ?")
            params.add(value.content)
        } else if (value is JsonPrimitive && value.booleanOrNull != null) {
            whereParts.add("$quoted = ?")
            params.add(value.booleanOrNull)
        } else if (value is JsonPrimitive && value.longOrNull != null) {
            whereParts.add("$quoted = ?")
            params.add(value.longOrNull)
        } else if (value is JsonPrimitive && value.doubleOrNull != null) {
            whereParts.add("$quoted = ?")
            params.add(value.doubleOrNull)
        } else if (value is JsonObject) {
            val op = nStr(value, "op").lowercase().ifBlank { "eq" }
            val v = value["value"] ?: value["values"] ?: value["like"]
            when (op) {
                "in" -> {
                    if (v is JsonArray) {
                        val items = v.map { scalarText(it) }
                        whereParts.add("$quoted IN (${items.joinToString(",") { "?" }})")
                        params.addAll(items)
                    }
                }
                "like" -> {
                    whereParts.add("$quoted LIKE ?")
                    params.add("%${scalarText(v ?: JsonPrimitive(""))}%")
                }
                "gte" -> {
                    whereParts.add("$quoted >= ?")
                    params.add(scalarText(v ?: JsonPrimitive("")))
                }
                "lte" -> {
                    whereParts.add("$quoted <= ?")
                    params.add(scalarText(v ?: JsonPrimitive("")))
                }
                else -> {
                    whereParts.add("$quoted = ?")
                    params.add(scalarText(v ?: JsonPrimitive("")))
                }
            }
        } else {
            whereParts.add("$quoted = ?")
            params.add(scalarText(value))
        }
    }
    val base = if (kindOf(dbNode) == "db_sql") {
        val rawSql = nStr(dbNode, "sql").trim().trimEnd(';')
        if (!isReadOnlyViewSql(rawSql)) throw IllegalArgumentException("自定义查询视图不是只读 SQL")
        "($rawSql) heti_sub"
    } else {
        quoteIdent(tpl.dbType, nStr(dbNode, "name"))
    }
    val safeLimit = limit.coerceIn(1, 500)
    val whereSql = if (whereParts.isEmpty()) "" else " WHERE " + whereParts.joinToString(" AND ")
    val sql = "SELECT * FROM $base$whereSql LIMIT $safeLimit"
    Class.forName(parts.first)
    DriverManager.setLoginTimeout(3)
    val records = mutableListOf<JsonObject>()
    val columnsOut = mutableListOf<String>()
    DriverManager.getConnection(parts.second, tpl.username, password).use { conn ->
        conn.isReadOnly = true
        conn.prepareStatement(sql).use { ps ->
            params.forEachIndexed { i, p -> ps.setObject(i + 1, p) }
            ps.maxRows = safeLimit
            ps.queryTimeout = 12
            ps.executeQuery().use { rs ->
                val meta = rs.metaData
                val colIndex = mutableMapOf<String, Int>()
                for (i in 1..meta.columnCount) {
                    val label = meta.getColumnLabel(i) ?: meta.getColumnName(i) ?: "col_$i"
                    columnsOut.add(label)
                    colIndex[label.lowercase()] = i
                }
                while (rs.next()) {
                    val row = LinkedHashMap<String, JsonElement>()
                    for ((attrName, src) in mapping) {
                        val idx = colIndex[src.lowercase()] ?: colIndex[attrName.lowercase()]
                        row[attrName] = if (idx != null) jsonValueOf(rs.getObject(idx)) else JsonNull
                    }
                    records.add(JsonObject(row))
                }
            }
        }
    }
    return DbBindingReadOut(records, mapping, columnsOut)
}

private fun extractApiRows(body: String): List<JsonObject> {
    val trimmed = body.trim()
    if (trimmed.isEmpty()) return emptyList()
    val parsed = runCatching { J.parseToJsonElement(trimmed) }.getOrNull() ?: return emptyList()
    fun fromEl(el: JsonElement?): List<JsonObject> = when (el) {
        is JsonArray -> el.mapNotNull { it as? JsonObject }
        is JsonObject -> {
            val preferred = listOf("data", "list", "items", "records", "rows", "result", "results")
            val found = preferred.firstNotNullOfOrNull { k ->
                when (val v = el[k]) {
                    is JsonArray -> v.mapNotNull { it as? JsonObject }
                    is JsonObject -> fromEl(v)
                    else -> null
                }
            }
            if (found != null && found.isNotEmpty()) found
            else el.values.firstNotNullOfOrNull { v ->
                when (v) {
                    is JsonArray -> v.mapNotNull { it as? JsonObject }.takeIf { it.isNotEmpty() }
                    is JsonObject -> fromEl(v).takeIf { it.isNotEmpty() }
                    else -> null
                }
            } ?: listOf(el)
        }
        else -> emptyList()
    }
    return fromEl(parsed)
}

private fun readApiRowsByFields(entityNode: JsonObject, edge: JsonObject, requestedFields: List<JsonObject>, rows: List<JsonObject>): List<JsonObject> {
    val fields = requestedFields.ifEmpty { entityFields(entityNode) }
    val mapping = fieldMappingFor(entityNode, edge, fields)
    return rows.map { item ->
        val out = LinkedHashMap<String, JsonElement>()
        for ((attr, src) in mapping) {
            val direct = item[src] ?: item[attr] ?: item.entries.firstOrNull { it.key.equals(src, true) || it.key.equals(attr, true) }?.value
            out[attr] = direct ?: JsonNull
        }
        JsonObject(out)
    }
}

private fun readApiBinding(
    apiNode: JsonObject, entityNode: JsonObject, edge: JsonObject,
    filters: JsonObject, requestedFields: List<JsonObject>, limit: Int
): JsonObject {
    val connectorId = nStr(apiNode, "sourceId")
    val endpointName = nStr(apiNode, "name")
    if (connectorId.isBlank()) throw IllegalArgumentException("绑定 API 资源缺少连接器 ID")
    val connector = apiConnectorRow(connectorId) ?: throw IllegalArgumentException("API 连接器不存在：$connectorId")
    val endpoint = parseEndpointDefs(connector.endpoints).firstOrNull {
        nStr(it, "name").equals(endpointName, true) || nStr(it, "id").equals(endpointName, true)
    } ?: throw IllegalArgumentException("未找到 API 端点：$endpointName")
    val defs = (endpoint["params"] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
    val args = LinkedHashMap<String, JsonElement>()
    filters.forEach { (k, v) ->
        if (k == "q" || k == "keyword" || k == "query") return@forEach
        val attr = findEntityField(entityNode, k)
        val mapped = if (attr != null) resolveSourceField(entityNode, edge, attr) else k
        val def = defs.firstOrNull { nStr(it, "name").equals(mapped, true) || nStr(it, "name").equals(k, true) }
        val paramName = if (def != null) nStr(def, "name") else mapped
        args[paramName] = v
    }
    // 未提供筛选参数时，填充端点必填参数中的默认值/第一个字段值
    val inv = prepareApiInvocation(connectorId, endpointName, JsonObject(args))
    val result = executeApiInvocation(inv)
    if (!(result.bool("success") ?: false)) throw IllegalStateException(result.str("error") ?: "API 调用失败")
    val rows = extractApiRows(result.str("bodyPreview") ?: "")
    val mappedRows = readApiRowsByFields(entityNode, edge, requestedFields, rows).take(limit.coerceIn(1, 500))
    return obj(
        "success" to true, "sourceType" to "api",
        "records" to arr(mappedRows), "count" to mappedRows.size,
        "truncated" to (rows.size > mappedRows.size),
        "httpStatus" to result.int("statusCode"), "elapsedMs" to result.long("elapsedMs")
    )
}

private fun readDocBinding(
    docNode: JsonObject, entityNode: JsonObject, edge: JsonObject,
    filters: JsonObject, limit: Int, uid: String
): JsonObject {
    val orgIds = userResourceOrgIds(uid)
    val (orgClause, orgArgs) = orgScopeClause("d.org_id", orgIds)
    val sectionId = nStr(docNode, "sectionId")
    val keyword = filters["q"]?.let { scalarText(it) }?.trim().orEmpty()
        .ifBlank { filters["keyword"]?.let { scalarText(it) }?.trim().orEmpty() }
        .ifBlank { filters["query"]?.let { scalarText(it) }?.trim().orEmpty() }
    val records = mutableListOf<JsonObject>()
    if (sectionId.isNotBlank()) {
        Db.list(
            "SELECT s.id,d.id,d.title,v.version,s.heading_path,s.content,s.summary FROM doc_section s" +
                " JOIN doc d ON d.id=s.doc_id JOIN doc_version v ON v.id=s.version_id" +
                " WHERE s.id=? AND d.status='published' AND v.status='published' AND $orgClause",
            sectionId, *orgArgs.toTypedArray()
        ) {
            records.add(
                obj(
                    "sectionId" to it.getString(1), "docId" to it.getString(2), "docTitle" to it.getString(3),
                    "version" to it.getString(4), "headingPath" to (it.getString(5) ?: ""),
                    "content" to (it.getString(6) ?: "").take(2000), "summary" to (it.getString(7) ?: "")
                )
            )
        }
    } else if (keyword.isNotBlank()) {
        val like = "%" + keyword.replace("%", "\\%").replace("_", "\\_") + "%"
        Db.list(
            "SELECT s.id,d.id,d.title,v.version,s.heading_path,s.content,s.summary FROM doc_section s" +
                " JOIN doc d ON d.id=s.doc_id JOIN doc_version v ON v.id=s.version_id" +
                " WHERE d.status='published' AND v.status='published'" +
                " AND (s.content ILIKE ? OR s.heading_path ILIKE ? OR d.title ILIKE ? OR d.summary ILIKE ?)" +
                " AND $orgClause ORDER BY length(s.content) ASC LIMIT ?",
            like, like, like, like, *orgArgs.toTypedArray(), limit.coerceIn(1, 50)
        ) {
            records.add(
                obj(
                    "sectionId" to it.getString(1), "docId" to it.getString(2), "docTitle" to it.getString(3),
                    "version" to it.getString(4), "headingPath" to (it.getString(5) ?: ""),
                    "content" to (it.getString(6) ?: "").take(2000), "summary" to (it.getString(7) ?: "")
                )
            )
        }
    }
    return obj(
        "success" to true, "sourceType" to "doc",
        "records" to arr(records), "count" to records.size, "truncated" to false
    )
}

private fun readEntity(
    uid: String, onto: OntoAccess, entityNode: JsonObject,
    filters: JsonObject, requested: List<String>, limit: Int, sourcePreference: String
): JsonObject {
    val nodes = gNodes(onto.graph)
    val edges = gEdges(onto.graph)
    val nodesById = nodes.associateBy { nStr(it, "id") }
    val entityFieldsAll = entityFields(entityNode)
    val requestedFields = if (requested.isEmpty()) entityFieldsAll else requested.mapNotNull { key ->
        findEntityField(entityNode, key) ?: throw IllegalArgumentException("实体「${nStr(entityNode, "name")}」不存在字段：$key")
    }
    val bindings = bindingEdgesOf(entityNode, nodesById, edges).filter { (_, res) -> nStr(res, "sourceId").isNotBlank() }
    if (bindings.isEmpty()) throw IllegalStateException("实体「${nStr(entityNode, "name")}」尚未绑定可用的数据库/API/文档来源")
    val ordered = when (sourcePreference.lowercase()) {
        "api" -> bindings.sortedBy { if (isApiNode(it.second)) 0 else if (isDbNode(it.second)) 1 else 2 }
        "doc" -> bindings.sortedBy { if (isDocNode(it.second)) 0 else if (isDbNode(it.second)) 1 else 2 }
        else -> bindings.sortedBy { if (isDbNode(it.second)) 0 else if (isApiNode(it.second)) 1 else 2 }
    }
    val errors = mutableListOf<String>()
    for ((edge, resNode) in ordered) {
        val sourceId = nStr(resNode, "sourceId")
        try {
            val result = when {
                isDbNode(resNode) -> {
                    if (!userResourceAllowed(uid, "db_template", sourceId)) throw IllegalStateException("无权访问数据库连接")
                    val out = readDbBinding(resNode, entityNode, edge, filters, requestedFields, limit)
                    obj(
                        "success" to true, "sourceType" to "db",
                        "records" to arr(out.records), "count" to out.records.size,
                        "truncated" to (out.records.size >= limit.coerceIn(1, 500)),
                        "fieldMapping" to buildJsonObject { out.mapping.forEach { (k, v) -> put(k, JsonPrimitive(v)) } },
                        "sourceColumns" to arr(out.columns)
                    )
                }
                isApiNode(resNode) -> {
                    if (!userResourceAllowed(uid, "api_connector", sourceId)) throw IllegalStateException("无权访问 API 连接器")
                    readApiBinding(resNode, entityNode, edge, filters, requestedFields, limit)
                }
                isDocNode(resNode) -> {
                    if (!userResourceAllowed(uid, "doc", sourceId)) throw IllegalStateException("无权访问文档")
                    readDocBinding(resNode, entityNode, edge, filters, limit, uid)
                }
                else -> throw IllegalStateException("不支持的绑定资源类型")
            }
            val citation = obj(
                "ontologyId" to onto.id, "ontologyName" to onto.name,
                "entity" to nStr(entityNode, "name"), "entityCode" to nStr(entityNode, "entityCode"),
                "sourceId" to sourceId, "sourceName" to nStr(resNode, "sourceName").ifBlank { nStr(resNode, "name") },
                "resourceName" to nStr(resNode, "name"), "kind" to kindOf(resNode),
                "sourceType" to result.str("sourceType")
            )
            return JsonObject(result + mapOf(
                "citation" to citation,
                "ontologyId" to JsonPrimitive(onto.id),
                "ontologyName" to JsonPrimitive(onto.name),
                "entityName" to JsonPrimitive(nStr(entityNode, "name")),
                "freshness" to JsonPrimitive(Db.now())
            ))
        } catch (e: Exception) {
            errors.add("${nStr(resNode, "name")}: ${e.message ?: "读取失败"}")
        }
    }
    throw IllegalStateException("实体「${nStr(entityNode, "name")}」来源读取失败：${errors.joinToString("；")}")
}

// ---------------------------------------------------------------------------
// 多源关联与确定性聚合
// ---------------------------------------------------------------------------

private fun numericOf(el: JsonElement?): Double? = when (el) {
    is JsonPrimitive -> el.doubleOrNull ?: el.contentOrNull?.toDoubleOrNull()
    else -> null
}

private fun aggregateRows(rows: List<JsonObject>, spec: JsonObject): List<JsonObject> {
    val groupKeys = nList(spec, "groupBy")
    val metricSpecs = (spec["metrics"] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
    if (groupKeys.isEmpty() && metricSpecs.isEmpty()) return rows
    val groups = LinkedHashMap<String, MutableList<JsonObject>>()
    for (row in rows) {
        val key = groupKeys.joinToString("|") { k ->
            row[k]?.let { scalarText(it) } ?: row.entries.firstOrNull { it.key.equals(k, true) || it.key.endsWith(".$k", true) }?.value?.let { scalarText(it) } ?: ""
        }
        groups.getOrPut(key) { mutableListOf() }.add(row)
    }
    val out = mutableListOf<JsonObject>()
    for ((_, groupRows) in groups) {
        val item = LinkedHashMap<String, JsonElement>()
        for (gk in groupKeys) {
            val v = groupRows.first().let { row ->
                row[gk] ?: row.entries.firstOrNull { it.key.equals(gk, true) || it.key.endsWith(".$gk", true) }?.value
            }
            item[gk] = v ?: JsonNull
        }
        for (m in metricSpecs) {
            val field = nStr(m, "field")
            val op = nStr(m, "op").lowercase().ifBlank { "count" }
            val alias = nStr(m, "alias").ifBlank { "${op}_$field" }
            val values = groupRows.mapNotNull { row ->
                row[field] ?: row.entries.firstOrNull { it.key.equals(field, true) || it.key.endsWith(".$field", true) }?.value
            }
            val nums = values.mapNotNull { numericOf(it) }
            val result: JsonElement = when (op) {
                "count" -> JsonPrimitive(groupRows.size)
                "sum" -> JsonPrimitive(nums.sum())
                "avg" -> JsonPrimitive(if (nums.isEmpty()) 0.0 else nums.average())
                "min" -> JsonPrimitive(nums.minOrNull() ?: 0.0)
                "max" -> JsonPrimitive(nums.maxOrNull() ?: 0.0)
                else -> JsonNull
            }
            item[alias] = result
        }
        out.add(JsonObject(item))
    }
    return out
}

private fun runMultiSourceQuery(uid: String, body: JsonObject): JsonObject {
    val ontologies = loadPublishedOntologiesForUser(uid)
    val hint = body.str("ontology")
    val entitySpecs = (body["entities"] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
    if (entitySpecs.isEmpty()) throw IllegalArgumentException("缺少 entities 取数计划")
    val maxLimit = body.int("limit")?.coerceIn(1, 1000) ?: 200
    data class Loaded(val alias: String, val entityName: String, val rows: List<JsonObject>, val citation: JsonObject)
    val loaded = mutableListOf<Loaded>()
    val citations = mutableListOf<JsonObject>()
    for (spec in entitySpecs) {
        val entityName = spec.str("entity")?.trim().orEmpty()
        if (entityName.isEmpty()) throw IllegalArgumentException("entity 不能为空")
        val alias = spec.str("alias")?.trim().orEmpty().ifBlank { entityName }
        val pair = findEntityRecord(ontologies, entityName, hint)
            ?: throw IllegalArgumentException("未找到业务实体：$entityName")
        val filters = spec.obj("filters") ?: JsonObject(emptyMap())
        val fields = nList(spec, "fields")
        val limit = spec.int("limit")?.coerceIn(1, 1000) ?: 500
        val pref = spec.str("sourcePreference") ?: body.str("sourcePreference") ?: ""
        val res = readEntity(uid, pair.first, pair.second, filters, fields, limit, pref)
        val rows = (res["records"] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
        val citation = res.obj("citation") ?: obj()
        citations.add(citation)
        loaded.add(Loaded(alias, entityName, rows.map { row ->
            val prefixed = LinkedHashMap<String, JsonElement>()
            row.forEach { (k, v) -> prefixed["$alias.$k"] = v }
            row.forEach { (k, v) -> prefixed.putIfAbsent(k, v) }
            JsonObject(prefixed)
        }, citation))
    }
    // joins
    var resultRows = loaded.first().rows
    val joined = mutableListOf<Loaded>(loaded.first())
    val joinSpecs = (body["joins"] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
    for (j in joinSpecs) {
        val fromName = j.str("from")?.trim().orEmpty()
        val toName = j.str("to")?.trim().orEmpty()
        val leftField = j.str("leftField")?.trim().orEmpty()
        val rightField = j.str("rightField")?.trim().orEmpty()
        if (fromName.isEmpty() || toName.isEmpty() || leftField.isEmpty() || rightField.isEmpty()) {
            throw IllegalArgumentException("join 配置需包含 from/to/leftField/rightField")
        }
        val joinType = (j.str("type") ?: "inner").lowercase()
        val rightLoaded = joined.firstOrNull { it.alias.contains(toName, true) || it.entityName.equals(toName, true) } ?: continue
        val leftLoaded = joined.firstOrNull { it.alias.contains(fromName, true) || it.entityName.equals(fromName, true) }
        val strippedRight = rightLoaded.rows.map { row ->
            val m = LinkedHashMap<String, JsonElement>()
            row.forEach { (k, v) ->
                val idx = k.indexOf('.')
                val plain = if (idx > 0) k.substring(idx + 1) else k
                m["${rightLoaded.alias}.$plain"] = v
                if (idx > 0) m.putIfAbsent(k, v)
            }
            JsonObject(m)
        }
        val rightIndex = LinkedHashMap<String, MutableList<JsonObject>>()
        for (rr in strippedRight) {
            val key = rr["${rightLoaded.alias}.$rightField"]?.let { scalarText(it) }
                ?: rr[rightField]?.let { scalarText(it) }
                ?: rr.entries.firstOrNull { it.key.endsWith(".$rightField", true) || it.key.equals(rightField, true) }?.value?.let { scalarText(it) }
                ?: ""
            rightIndex.getOrPut(key) { mutableListOf() }.add(rr)
        }
        val next = mutableListOf<JsonObject>()
        for (lr in resultRows) {
            val lkey = lr[leftField]?.let { scalarText(it) }
                ?: lr.entries.firstOrNull { it.key.endsWith(".$leftField", true) || it.key.equals(leftField, true) }?.value?.let { scalarText(it) }
                ?: ""
            val matches = rightIndex[lkey]
            if (matches != null && matches.isNotEmpty()) {
                for (rr in matches) next.add(JsonObject(LinkedHashMap<String, JsonElement>().apply {
                    lr.forEach { (k, v) -> put(k, v) }
                    rr.forEach { (k, v) -> putIfAbsent(k, v) }
                }))
            } else if (joinType == "left") {
                next.add(lr)
            }
        }
        resultRows = next
        joined.add(rightLoaded)
    }
    // aggregate
    val aggSpec = body.obj("aggregate")
    if (aggSpec != null) {
        resultRows = aggregateRows(resultRows, aggSpec)
    }
    val total = resultRows.size
    val rowsOut = resultRows.take(maxLimit)
    return obj(
        "success" to true,
        "rows" to arr(rowsOut),
        "rowCount" to rowsOut.size,
        "totalGroups" to total,
        "truncated" to (total > rowsOut.size),
        "citations" to arr(citations),
        "entitiesLoaded" to arr(loaded.map {
            obj("alias" to it.alias, "entity" to it.entityName, "rows" to it.rows.size, "citation" to it.citation)
        }),
        "ontologyScope" to arr(ontologies.map { obj("id" to it.id, "name" to it.name, "version" to it.version) })
    )
}

// ---------------------------------------------------------------------------
// Action 预览 / 草稿 / 审批 / 执行 / 审计
// ---------------------------------------------------------------------------

private fun actionEndpoint(actionNode: JsonObject): Triple<String, String, String> {
    val connectorId = nStr(actionNode, "sourceId").ifBlank { nStr(actionNode, "connectorId") }
    val endpointName = nStr(actionNode, "endpointName").ifBlank { nStr(actionNode, "name") }
    val key = nStr(actionNode, "actionKey").ifBlank { endpointName }
    return Triple(connectorId, endpointName, key)
}

private fun validateActionArgs(actionNode: JsonObject, args: JsonObject): List<String> {
    val warnings = mutableListOf<String>()
    for (f in entityFields(actionNode)) {
        val name = nStr(f, "name")
        val required = !nBool(f, "nullable") || nStr(f, "rules").contains("必填") || nStr(f, "rules").contains("required")
        if (required && args[name] == null) throw IllegalArgumentException("缺少必填参数：$name")
        if (args[name] != null) {
            val enumValues = nList(f, "enumValues")
            if (enumValues.isNotEmpty()) {
                val v = scalarText(args[name]!!)
                if (v !in enumValues) warnings.add("参数 $name 的值 $v 不在枚举范围：${enumValues.joinToString("/")}")
            }
        }
    }
    return warnings
}

private fun buildActionPreview(actionNode: JsonObject, args: JsonObject): JsonObject {
    val (connectorId, endpointName, key) = actionEndpoint(actionNode)
    if (connectorId.isBlank() || endpointName.isBlank()) {
        throw IllegalArgumentException("Action「$key」未绑定 API 连接器或端点")
    }
    val warnings = validateActionArgs(actionNode, args).toMutableList()
    if (!nBool(actionNode, "requiresApproval")) warnings.add("该 Action 未配置人工审批，发布前需补齐")
    if (nStr(actionNode, "idempotencyKey").isBlank()) warnings.add("该 Action 未配置幂等键")
    val inv = prepareApiInvocation(connectorId, endpointName, args)
    return obj(
        "success" to true,
        "dryRun" to true,
        "actionKey" to key,
        "actionName" to nStr(actionNode, "name"),
        "riskLevel" to nStr(actionNode, "riskLevel").ifBlank { "external" },
        "requiresApproval" to nBool(actionNode, "requiresApproval"),
        "idempotencyKeyField" to nStr(actionNode, "idempotencyKey"),
        "auditFields" to actionNode["auditFields"],
        "connectorId" to connectorId,
        "connectorName" to inv.connectorName,
        "endpointName" to inv.endpointName,
        "method" to inv.method,
        "url" to inv.url,
        "authType" to inv.authType,
        "bodyPreview" to inv.body,
        "arguments" to args,
        "warnings" to arr(warnings),
        "message" to "已生成 Action 执行预览（未实际调用外部 API）；需创建草稿并经人工审批后执行。"
    )
}

private fun idempotencyValueOf(actionNode: JsonObject, args: JsonObject): String {
    val fieldKey = nStr(actionNode, "idempotencyKey")
    if (fieldKey.isBlank()) return ""
    val v = args[fieldKey] ?: args.entries.firstOrNull { it.key.equals(fieldKey, true) }?.value
    return if (v == null) "" else scalarText(v)
}

private fun recordActionAudit(requestId: String, ontologyId: String?, actionKey: String?, event: String, actorId: String?, actorType: String, detail: String?) {
    Db.exec(
        "INSERT INTO ontology_action_audit(id,request_id,ontology_id,action_key,event,actor_id,actor_type,detail,created_at) VALUES(?,?,?,?,?,?,?,?,?)",
        Db.uuid(), requestId, ontologyId, actionKey, event, actorId, actorType, detail?.take(2000), Db.now()
    )
}

private fun createActionRequest(uid: String, onto: OntoAccess, actionNode: JsonObject, args: JsonObject, reason: String): JsonObject {
    val (connectorId, endpointName, key) = actionEndpoint(actionNode)
    if (connectorId.isBlank() || endpointName.isBlank()) throw IllegalArgumentException("Action「$key」未绑定 API 连接器或端点")
    if (!nBool(actionNode, "requiresApproval")) throw IllegalArgumentException("Action「$key」未开启人工审批，禁止直接执行")
    if (nStr(actionNode, "idempotencyKey").isBlank()) throw IllegalArgumentException("Action「$key」缺少幂等键，禁止创建执行请求")
    validateActionArgs(actionNode, args)
    val idemValue = idempotencyValueOf(actionNode, args)
    if (idemValue.isNotBlank()) {
        val dup = Db.one(
            "SELECT id,status FROM ontology_action_request WHERE ontology_id=? AND action_key=? AND idempotency_key=? AND status IN ('pending','approved','executed') ORDER BY created_at DESC LIMIT 1",
            onto.id, key, idemValue
        ) { (it.getString(1) ?: "") to (it.getString(2) ?: "") }
        if (dup != null) {
            throw IllegalStateException("幂等键 $idemValue 已存在请求（${dup.first}，状态 ${dup.second}），不可重复提交")
        }
    }
    val connector = apiConnectorRow(connectorId)
    val endpoint = connector?.let { parseEndpointDefs(it.endpoints).firstOrNull { e -> nStr(e, "name").equals(endpointName, true) || nStr(e, "id").equals(endpointName, true) } }
    val id = Db.uuid()
    val now = Db.now()
    Db.exec(
        "INSERT INTO ontology_action_request(id,ontology_id,action_node_id,action_key,action_name,risk_level,connector_id,endpoint_name,method,path,args_json,reason,status,requester_id,idempotency_key,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
        id, onto.id, nStr(actionNode, "id"), key, nStr(actionNode, "name"),
        nStr(actionNode, "riskLevel").ifBlank { "external" }, connectorId, endpointName,
        nStr(actionNode, "method").ifBlank { nStr(endpoint, "method").ifBlank { "POST" } },
        nStr(actionNode, "path").ifBlank { nStr(endpoint, "path") },
        args.toString(), reason.take(1000), "pending", uid, idemValue.ifBlank { null }, now, now
    )
    recordActionAudit(id, onto.id, key, "requested", uid, "user", "申请执行 Action：${nStr(actionNode, "name")}；原因：${reason.ifBlank { "未填写" }}")
    AuditLog.record(uid, null, null, "ontology", "申请业务模型本体 Action", key, args.toString().take(1000), status = "pending")
    return obj(
        "id" to id, "status" to "pending", "actionKey" to key,
        "ontologyId" to onto.id, "ontologyName" to onto.name,
        "riskLevel" to nStr(actionNode, "riskLevel").ifBlank { "external" },
        "requiresApproval" to true, "idempotencyKey" to idemValue,
        "message" to "Action 草稿已提交，等待管理员人工审批后执行"
    )
}

private fun executeActionRequest(requestId: String, actorId: String?, actorType: String): JsonObject {
    val req = Db.one(
        "SELECT id,ontology_id,action_key,action_name,connector_id,endpoint_name,args_json,status,requester_id,idempotency_key,risk_level FROM ontology_action_request WHERE id=?",
        requestId
    ) {
        obj(
            "id" to it.getString(1), "ontologyId" to it.getString(2), "actionKey" to it.getString(3),
            "actionName" to it.getString(4), "connectorId" to it.getString(5), "endpointName" to it.getString(6),
            "argsJson" to (it.getString(7) ?: "{}"), "status" to it.getString(8),
            "requesterId" to it.getString(9), "idempotencyKey" to it.getString(10),
            "riskLevel" to it.getString(11)
        )
    } ?: throw IllegalArgumentException("Action 请求不存在")
    if (req.str("status") != "approved") {
        throw IllegalStateException("Action 请求当前状态为 ${req.str("status")}，仅已审批通过的请求可执行")
    }
    val connectorId = req.str("connectorId").orEmpty()
    val endpointName = req.str("endpointName").orEmpty()
    val args = parseJsonAny(req.str("argsJson")) as? JsonObject ?: JsonObject(emptyMap())
    val started = System.currentTimeMillis()
    val result = try {
        val inv = prepareApiInvocation(connectorId, endpointName, args)
        executeApiInvocation(inv)
    } catch (e: Exception) {
        obj("success" to false, "statusCode" to 0, "elapsedMs" to 0, "bodyPreview" to "", "error" to (e.message ?: "调用失败"))
    }
    val success = result.bool("success") ?: false
    val status = if (success) "executed" else "failed"
    Db.exec(
        "UPDATE ontology_action_request SET status=?,result_json=?,error=?,executed_at=?,updated_at=? WHERE id=?",
        status, result.toString(), result.str("error"), Db.now(), Db.now(), requestId
    )
    recordActionAudit(requestId, req.str("ontologyId"), req.str("actionKey"), if (success) "executed" else "failed", actorId, actorType,
        if (success) "外部 API 执行成功：HTTP ${result.int("statusCode")}" else "外部 API 执行失败：${result.str("error")}")
    AuditLog.record(
        if (actorType == "user") actorId else null, null, null, "ontology",
        if (success) "执行业务模型本体 Action" else "执行业务模型本体 Action 失败",
        req.str("actionKey"), result.toString().take(1000),
        durationMs = System.currentTimeMillis() - started, status = if (success) "success" else "failed"
    )
    return obj(
        "success" to success, "status" to status, "requestId" to requestId,
        "actionKey" to req.str("actionKey"), "result" to result,
        "message" to if (success) "Action 已通过外部 API 执行完成" else "Action 执行失败，已记录审计日志"
    )
}

// ---------------------------------------------------------------------------
// 路由：管理端治理 / 模板 / Action 审批 / 反馈
// ---------------------------------------------------------------------------

private fun ontologyAccessibleForAdmin(ontologyId: String, scope: Set<String>?): Boolean {
    if (Db.count("SELECT COUNT(*) FROM model_ontology WHERE id=?", ontologyId) == 0L) return false
    if (scope == null) return true
    val orgId = Db.one("SELECT COALESCE(org_id,'') FROM model_ontology WHERE id=?", ontologyId) { it.getString(1) } ?: ""
    return orgId.isBlank() || orgId in scope
}

private data class OntologyAdminRow(
    val id: String, val name: String, val description: String, val semantic: String,
    val owner: String, val version: String, val status: String, val graph: JsonObject, val orgId: String?
)

private fun loadOntologyAdminRow(id: String): OntologyAdminRow? = Db.one(
    "SELECT id,name,description,semantic_description,owner,version,status,graph_json,org_id FROM model_ontology WHERE id=?",
    id
) {
    OntologyAdminRow(
        it.getString(1) ?: "", it.getString(2) ?: "", it.getString(3) ?: "", it.getString(4) ?: "",
        it.getString(5) ?: "", it.getString(6) ?: "v1.0", it.getString(7) ?: "draft",
        parseGraph(it.getString(8)), it.getString(9)
    )
}

fun Route.ontologyGovernanceAdminRoutes() {
    route("/ontologies/{id}") {
        get("/governance") {
            val adminId = call.requireAdmin("ontology") ?: return@get
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@get call.badRequest("缺少业务模型本体 ID")
            if (!ontologyAccessibleForAdmin(id, scope)) return@get call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无权访问该业务模型本体"))
            val row = loadOntologyAdminRow(id) ?: return@get call.notFound("业务模型本体不存在")
            call.respond(
                ontologyGovernanceReport(row.id, row.name, row.description, row.semantic, row.owner, row.graph, row.status)
            )
        }

        get("/governance/report") {
            val adminId = call.requireAdmin("ontology") ?: return@get
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@get call.badRequest("缺少业务模型本体 ID")
            if (!ontologyAccessibleForAdmin(id, scope)) return@get call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无权访问该业务模型本体"))
            val row = loadOntologyAdminRow(id) ?: return@get call.notFound("业务模型本体不存在")
            val report = ontologyGovernanceReport(row.id, row.name, row.description, row.semantic, row.owner, row.graph, row.status)
            call.respond(obj("report" to report, "markdown" to governanceReportMarkdown(report)))
        }

        post("/publish") {
            val adminId = call.requireAdmin("ontology") ?: return@post
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@post call.badRequest("缺少业务模型本体 ID")
            if (!ontologyAccessibleForAdmin(id, scope)) return@post call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无权操作该业务模型本体"))
            val row = loadOntologyAdminRow(id) ?: return@post call.notFound("业务模型本体不存在")
            val body = call.bodyJson() ?: JsonObject(emptyMap())
            val report = ontologyGovernanceReport(row.id, row.name, row.description, row.semantic, row.owner, row.graph, row.status)
            val blockers = report["blockers"] as? JsonArray ?: JsonArray(emptyList())
            if (blockers.isNotEmpty()) {
                call.respond(
                    HttpStatusCode.BadRequest,
                    obj("error" to "governance_blocked", "message" to "存在 ${blockers.size} 个发布阻断项，请先整改", "blockers" to blockers, "report" to report)
                )
                return@post
            }
            val versionCount = Db.count("SELECT COUNT(*) FROM ontology_version WHERE ontology_id=?", id)
            val latestVersion = Db.one(
                "SELECT version FROM ontology_version WHERE ontology_id=? ORDER BY published_at DESC LIMIT 1", id
            ) { it.getString(1) } ?: row.version
            val version = body.str("version")?.trim().orEmpty().ifBlank {
                if (versionCount == 0L) row.version.ifBlank { "v1.0" } else nextOntologyVersion(latestVersion.ifBlank { "v1.0" })
            }
            val note = body.str("note")?.takeIf { it.isNotBlank() } ?: ""
            val now = Db.now()
            Db.exec(
                "UPDATE model_ontology SET status='published',version=?,published_at=?,reviewed_at=?,updated_at=? WHERE id=?",
                version.take(32), now, now, now, id
            )
            Db.exec(
                "INSERT INTO ontology_version(id,ontology_id,version,graph_json,note,published_by,published_at) VALUES(?,?,?,?,?,?,?)",
                Db.uuid(), id, version.take(32), row.graph.toString(), note, adminId, now
            )
            call.ok(
                "message" to "业务模型本体已发布，版本 $version 已留存快照",
                "status" to "published", "version" to version, "publishedAt" to now,
                "report" to report
            )
        }

        post("/review") {
            val adminId = call.requireAdmin("ontology") ?: return@post
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@post call.badRequest("缺少业务模型本体 ID")
            if (!ontologyAccessibleForAdmin(id, scope)) return@post call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无权操作该业务模型本体"))
            val now = Db.now()
            Db.exec("UPDATE model_ontology SET reviewed_at=?,updated_at=? WHERE id=?", now, now, id)
            call.ok("message" to "已完成负责人复核确认", "reviewedAt" to now)
        }

        get("/versions") {
            val adminId = call.requireAdmin("ontology") ?: return@get
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@get call.badRequest("缺少业务模型本体 ID")
            if (!ontologyAccessibleForAdmin(id, scope)) return@get call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无权访问该业务模型本体"))
            val activeVersion = Db.one("SELECT version FROM model_ontology WHERE id=?", id) { it.getString(1) } ?: ""
            val rows = Db.list(
                "SELECT v.id,v.version,v.note,v.published_by,v.published_at,u.name,v.graph_json FROM ontology_version v" +
                    " LEFT JOIN admin_user u ON u.id=v.published_by WHERE v.ontology_id=? ORDER BY v.published_at DESC LIMIT 50",
                id
            ) {
                val graph = parseGraph(it.getString(7))
                obj(
                    "id" to it.getString(1), "version" to it.getString(2), "note" to (it.getString(3) ?: ""),
                    "publishedBy" to (it.getString(6) ?: it.getString(4) ?: ""), "publishedAt" to it.getLong(5),
                    "active" to ((it.getString(2) ?: "") == activeVersion),
                    "nodeCount" to gNodes(graph).size, "edgeCount" to gEdges(graph).size
                )
            }
            call.respond(obj("items" to arr(rows), "count" to rows.size, "activeVersion" to activeVersion))
        }

        post("/versions/{versionId}/rollback") {
            val adminId = call.requireAdmin("ontology") ?: return@post
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@post call.badRequest("缺少业务模型本体 ID")
            val versionId = call.parameters["versionId"] ?: return@post call.badRequest("缺少版本 ID")
            if (!ontologyAccessibleForAdmin(id, scope)) return@post call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无权操作该业务模型本体"))
            val ver = Db.one(
                "SELECT version,graph_json,note,published_at FROM ontology_version WHERE id=? AND ontology_id=?", versionId, id
            ) { obj("version" to (it.getString(1) ?: ""), "graph" to (it.getString(2) ?: "{}"), "note" to (it.getString(3) ?: ""), "publishedAt" to it.getLong(4)) }
                ?: return@post call.notFound("版本不存在")
            val version = ver.str("version") ?: ""
            val graph = parseGraph(ver.str("graph"))
            val now = Db.now()
            Db.exec(
                "UPDATE model_ontology SET graph_json=?,version=?,status='published',enabled=TRUE,published_at=?,reviewed_at=?,updated_at=? WHERE id=?",
                graph.toString(), version, ver.long("publishedAt") ?: now, now, now, id
            )
            call.ok("message" to "已回退并将版本 $version 设为当前生效版本", "version" to version, "publishedAt" to (ver.long("publishedAt") ?: now), "graph" to graph)
        }
    }

    route("/ontology") {
        post("/api-test") {
            val adminId = call.requireAdmin("ontology") ?: return@post
            val scope = adminScopeOrgIds(adminId)
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val connectorId = b.str("connectorId")?.trim().orEmpty()
            val endpointName = b.str("endpointName")?.trim().orEmpty()
            if (connectorId.isEmpty()) return@post call.badRequest("缺少 API 连接器 ID")
            if (endpointName.isEmpty()) return@post call.badRequest("缺少端点名称")
            val orgId = Db.one("SELECT COALESCE(org_id,'') FROM api_connector WHERE id=?", connectorId) { it.getString(1) }
                ?: return@post call.notFound("API 连接器不存在")
            if (scope != null && orgId.isNotBlank() && orgId !in scope) {
                return@post call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无权访问该 API 连接器"))
            }
            val connector = apiConnectorRow(connectorId) ?: return@post call.notFound("API 连接器不存在")
            if (!connector.enabled) return@post call.badRequest("API 连接器已停用")
            val endpoints = parseEndpointDefs(connector.endpoints)
            val endpoint = endpoints.firstOrNull { nStr(it, "name").equals(endpointName, true) || nStr(it, "id").equals(endpointName, true) }
                ?: return@post call.badRequest("未找到 API 端点：$endpointName")
            val args = b.obj("args") ?: JsonObject(emptyMap())
            val started = System.currentTimeMillis()
            try {
                val inv = prepareApiInvocation(connectorId, endpointName, args)
                val result = executeApiInvocation(inv)
                val snapshot = extractApiDataSnapshot(result.str("bodyPreview") ?: "", b.str("rootPath"))
                call.respond(
                    JsonObject(result + mapOf(
                        "connectorId" to JsonPrimitive(connector.id),
                        "connectorName" to JsonPrimitive(connector.name),
                        "endpointName" to JsonPrimitive(endpointName),
                        "endpointMethod" to JsonPrimitive(nStr(endpoint, "method").ifBlank { "GET" }),
                        "endpointPath" to JsonPrimitive(nStr(endpoint, "path").ifBlank { "/" }),
                        "elapsedMs" to JsonPrimitive(System.currentTimeMillis() - started),
                        "rootPath" to (snapshot["rootPath"] ?: JsonPrimitive("")),
                        "dataKind" to (snapshot["kind"] ?: JsonPrimitive("")),
                        "dataFields" to (snapshot["fields"] ?: JsonArray(emptyList())),
                        "dataPreview" to (snapshot["preview"] ?: JsonNull),
                        "dataRowCount" to (snapshot["rowCount"] ?: JsonPrimitive(0)),
                        "dataError" to (snapshot["error"] ?: JsonPrimitive(""))
                    ))
                )
            } catch (e: Exception) {
                call.respond(
                    obj("success" to false, "statusCode" to 0, "elapsedMs" to (System.currentTimeMillis() - started),
                        "bodyPreview" to "", "error" to (e.message ?: "在线测试失败"), "url" to "", "method" to nStr(endpoint, "method").ifBlank { "GET" },
                        "connectorId" to connectorId, "connectorName" to connector.name, "endpointName" to endpointName)
                )
            }
        }

        get("/templates") {
            call.requireAdmin("ontology") ?: return@get
            val items = ontologyTemplates().map {
                obj(
                    "key" to it.key, "name" to it.name, "description" to it.description,
                    "semanticDescription" to it.semanticDescription,
                    "nodeCount" to gNodes(it.graph).size, "edgeCount" to gEdges(it.graph).size
                )
            }
            call.respond(obj("templates" to arr(items)))
        }

        post("/templates/{key}/create") {
            val adminId = call.requireAdmin("ontology") ?: return@post
            val scope = adminScopeOrgIds(adminId)
            val key = call.parameters["key"] ?: return@post call.badRequest("缺少模板标识")
            val tpl = ontologyTemplates().firstOrNull { it.key == key } ?: return@post call.notFound("模板不存在")
            val body = call.bodyJson() ?: JsonObject(emptyMap())
            val name = body.str("name")?.trim().orEmpty().ifBlank { tpl.name }
            val orgRaw = body.str("orgId")
            val orgId = orgRaw?.trim()?.takeIf { it.isNotEmpty() && it != "none" && it != "public" }
            if (scope != null && (orgId == null || orgId !in scope)) {
                return@post call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "普通管理员需选择自己管辖的组织"))
            }
            if (orgId != null && Db.count("SELECT COUNT(*) FROM org_node WHERE id=?", orgId) == 0L) {
                return@post call.badRequest("所属组织不存在")
            }
            val id = Db.uuid()
            val now = Db.now()
            Db.exec(
                "INSERT INTO model_ontology(id,name,description,semantic_description,graph_json,enabled,org_id,created_by,created_at,updated_at,owner,version,status) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, name.take(200), tpl.description, tpl.semanticDescription, tpl.graph.toString(),
                true, orgId, adminId, now, now, body.str("owner")?.trim().orEmpty(), "v1.0", "draft"
            )
            call.respond(HttpStatusCode.Created, obj("id" to id, "message" to "已基于模板创建业务模型本体草稿，请绑定实际资源后发布"))
        }

        get("/governance-overview") {
            val adminId = call.requireAdmin("ontology") ?: return@get
            val scope = adminScopeOrgIds(adminId)
            val (clause, args) = if (scope == null) "1=1" to emptyList<Any?>() else {
                val (c, a) = orgScopeClause("o.org_id", scope)
                c to a
            }
            val rows = Db.list(
                "SELECT o.id,o.name,o.description,o.semantic_description,o.owner,o.graph_json,o.status,o.version,o.org_id,n.name" +
                    " FROM model_ontology o LEFT JOIN org_node n ON n.id=o.org_id WHERE $clause ORDER BY o.updated_at DESC",
                *args.toTypedArray()
            ) {
                val graph = parseGraph(it.getString(6))
                val report = ontologyGovernanceReport(
                    it.getString(1) ?: "", it.getString(2) ?: "", it.getString(3) ?: "",
                    it.getString(4) ?: "", it.getString(5) ?: "", graph, it.getString(7) ?: "draft"
                )
                obj(
                    "id" to it.getString(1), "name" to it.getString(2), "status" to (it.getString(7) ?: "draft"),
                    "version" to (it.getString(8) ?: "v1.0"), "orgName" to (it.getString(10) ?: ""),
                    "owner" to (it.getString(5) ?: ""),
                    "score" to report.int("score"), "level" to report.str("level"),
                    "blockerCount" to report.int("blockerCount"), "warningCount" to report.int("warningCount"),
                    "metrics" to report.obj("metrics"), "todos" to report["todos"]
                )
            }
            val avg = if (rows.isEmpty()) 0 else rows.sumOf { (it.int("score") ?: 0) } / rows.size
            val totalBlockers = rows.sumOf { it.int("blockerCount") ?: 0 }
            call.respond(
                obj(
                    "items" to arr(rows), "count" to rows.size,
                    "averageScore" to avg, "totalBlockers" to totalBlockers,
                    "pendingActionRequests" to Db.count("SELECT COUNT(*) FROM ontology_action_request WHERE status='pending'"),
                    "openFeedback" to Db.count("SELECT COUNT(*) FROM ontology_feedback WHERE status='open'")
                )
            )
        }

        get("/action-requests") {
            val adminId = call.requireAdmin("ontology") ?: return@get
            val scope = adminScopeOrgIds(adminId)
            val status = call.q("status").trim()
            val ontologyId = call.q("ontologyId").trim()
            val (page, size) = ontologyQueryPage(call)
            val where = StringBuilder(" WHERE 1=1")
            val args = mutableListOf<Any?>()
            if (scope != null) {
                val (c, a) = orgScopeClause("o.org_id", scope)
                where.append(" AND ").append(c); args.addAll(a)
            }
            if (status.isNotEmpty()) { where.append(" AND r.status=?"); args.add(status) }
            if (ontologyId.isNotEmpty()) { where.append(" AND r.ontology_id=?"); args.add(ontologyId) }
            val total = Db.count(
                "SELECT COUNT(*) FROM ontology_action_request r LEFT JOIN model_ontology o ON o.id=r.ontology_id$where",
                *args.toTypedArray()
            )
            val items = Db.list(
                "SELECT r.id,r.ontology_id,r.action_node_id,r.action_key,r.action_name,r.risk_level,r.connector_id,r.endpoint_name,r.method,r.path," +
                    " r.args_json,r.reason,r.status,r.requester_id,r.approver_id,r.approval_note,r.idempotency_key,r.result_json,r.error," +
                    " r.created_at,r.updated_at,r.approved_at,r.executed_at,o.name,u.nickname,o.org_id" +
                    " FROM ontology_action_request r LEFT JOIN model_ontology o ON o.id=r.ontology_id" +
                    " LEFT JOIN app_user u ON u.id=r.requester_id$where ORDER BY r.created_at DESC LIMIT ? OFFSET ?",
                *args.toTypedArray(), size, (page - 1) * size
            ) {
                obj(
                    "id" to it.getString(1), "ontologyId" to it.getString(2), "actionNodeId" to it.getString(3),
                    "actionKey" to it.getString(4), "actionName" to (it.getString(5) ?: ""),
                    "riskLevel" to (it.getString(6) ?: ""), "connectorId" to (it.getString(7) ?: ""),
                    "endpointName" to (it.getString(8) ?: ""), "method" to (it.getString(9) ?: ""),
                    "path" to (it.getString(10) ?: ""), "args" to (parseJsonAny(it.getString(11)) ?: JsonNull),
                    "reason" to (it.getString(12) ?: ""), "status" to (it.getString(13) ?: ""),
                    "requesterId" to it.getString(14), "requesterName" to (it.getString(25) ?: ""),
                    "approverId" to it.getString(15), "approvalNote" to (it.getString(16) ?: ""),
                    "idempotencyKey" to (it.getString(17) ?: ""),
                    "result" to (parseJsonAny(it.getString(18)) ?: JsonNull), "error" to (it.getString(19) ?: ""),
                    "createdAt" to it.getLong(20), "updatedAt" to it.getLong(21),
                    "approvedAt" to it.getObject(22), "executedAt" to it.getObject(23),
                    "ontologyName" to (it.getString(24) ?: ""), "orgId" to it.getString(26)
                )
            }
            call.respond(paged(items, total, page, size))
        }

        get("/action-requests/{id}/audit") {
            val adminId = call.requireAdmin("ontology") ?: return@get
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@get call.badRequest("缺少请求 ID")
            val reqOnto = Db.one("SELECT ontology_id FROM ontology_action_request WHERE id=?", id) { it.getString(1) }
                ?: return@get call.notFound("Action 请求不存在")
            if (!ontologyAccessibleForAdmin(reqOnto, scope)) return@get call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无权访问该请求"))
            val rows = Db.list(
                "SELECT a.id,a.event,a.actor_id,a.actor_type,a.detail,a.created_at,au.name FROM ontology_action_audit a" +
                    " LEFT JOIN admin_user au ON au.id=a.actor_id WHERE a.request_id=? ORDER BY a.created_at ASC",
                id
            ) {
                obj(
                    "id" to it.getString(1), "event" to it.getString(2), "actorId" to it.getString(3),
                    "actorType" to it.getString(4), "detail" to (it.getString(5) ?: ""),
                    "createdAt" to it.getLong(6), "actorName" to (it.getString(7) ?: "")
                )
            }
            call.respond(obj("items" to arr(rows), "count" to rows.size))
        }

        post("/action-requests/{id}/approve") {
            val adminId = call.requireAdmin("ontology") ?: return@post
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@post call.badRequest("缺少请求 ID")
            val req = Db.one(
                "SELECT ontology_id,action_key,status FROM ontology_action_request WHERE id=?", id
            ) { Triple(it.getString(1) ?: "", it.getString(2) ?: "", it.getString(3) ?: "") }
                ?: return@post call.notFound("Action 请求不存在")
            if (!ontologyAccessibleForAdmin(req.first, scope)) return@post call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无权审批该请求"))
            if (req.third != "pending") return@post call.badRequest("仅待审批请求可通过，当前状态：${req.third}")
            val body = call.bodyJson() ?: JsonObject(emptyMap())
            val note = body.str("note")?.take(1000).orEmpty()
            val now = Db.now()
            Db.exec(
                "UPDATE ontology_action_request SET status='approved',approver_id=?,approval_note=?,approved_at=?,updated_at=? WHERE id=?",
                adminId, note, now, now, id
            )
            recordActionAudit(id, req.first, req.second, "approved", adminId, "admin", "管理员审批通过${if (note.isNotBlank()) "：$note" else ""}")
            call.ok("message" to "Action 请求已审批通过，可由申请人执行", "status" to "approved")
        }

        post("/action-requests/{id}/reject") {
            val adminId = call.requireAdmin("ontology") ?: return@post
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@post call.badRequest("缺少请求 ID")
            val req = Db.one(
                "SELECT ontology_id,action_key,status FROM ontology_action_request WHERE id=?", id
            ) { Triple(it.getString(1) ?: "", it.getString(2) ?: "", it.getString(3) ?: "") }
                ?: return@post call.notFound("Action 请求不存在")
            if (!ontologyAccessibleForAdmin(req.first, scope)) return@post call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无权审批该请求"))
            if (req.third != "pending") return@post call.badRequest("仅待审批请求可拒绝，当前状态：${req.third}")
            val body = call.bodyJson() ?: JsonObject(emptyMap())
            val note = body.str("note")?.take(1000).orEmpty()
            val now = Db.now()
            Db.exec(
                "UPDATE ontology_action_request SET status='rejected',approver_id=?,approval_note=?,approved_at=?,updated_at=? WHERE id=?",
                adminId, note, now, now, id
            )
            recordActionAudit(id, req.first, req.second, "rejected", adminId, "admin", "管理员拒绝${if (note.isNotBlank()) "：$note" else ""}")
            call.ok("message" to "Action 请求已拒绝", "status" to "rejected")
        }

        post("/action-requests/{id}/execute") {
            val adminId = call.requireAdmin("ontology") ?: return@post
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@post call.badRequest("缺少请求 ID")
            val reqOnto = Db.one("SELECT ontology_id FROM ontology_action_request WHERE id=?", id) { it.getString(1) }
                ?: return@post call.notFound("Action 请求不存在")
            if (!ontologyAccessibleForAdmin(reqOnto, scope)) return@post call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无权执行该请求"))
            try {
                call.respond(executeActionRequest(id, adminId, "admin"))
            } catch (e: Exception) {
                call.respond(HttpStatusCode.BadRequest, obj("error" to "execute_failed", "message" to (e.message ?: "执行失败")))
            }
        }

        get("/feedback") {
            val adminId = call.requireAdmin("ontology") ?: return@get
            val scope = adminScopeOrgIds(adminId)
            val status = call.q("status").trim()
            val ontologyId = call.q("ontologyId").trim()
            val where = StringBuilder(" WHERE 1=1")
            val args = mutableListOf<Any?>()
            if (scope != null) {
                val (c, a) = orgScopeClause("o.org_id", scope)
                where.append(" AND ").append(c); args.addAll(a)
            }
            if (status.isNotEmpty()) { where.append(" AND f.status=?"); args.add(status) }
            if (ontologyId.isNotEmpty()) { where.append(" AND f.ontology_id=?"); args.add(ontologyId) }
            val rows = Db.list(
                "SELECT f.id,f.ontology_id,f.entity_name,f.action_key,f.kind,f.content,f.status,f.created_at,f.resolved_at,f.resolution,o.name,u.nickname" +
                    " FROM ontology_feedback f LEFT JOIN model_ontology o ON o.id=f.ontology_id" +
                    " LEFT JOIN app_user u ON u.id=f.created_by$where ORDER BY f.created_at DESC LIMIT 200",
                *args.toTypedArray()
            ) {
                obj(
                    "id" to it.getString(1), "ontologyId" to it.getString(2), "entityName" to (it.getString(3) ?: ""),
                    "actionKey" to (it.getString(4) ?: ""), "kind" to (it.getString(5) ?: "suggestion"),
                    "content" to (it.getString(6) ?: ""), "status" to (it.getString(7) ?: "open"),
                    "createdAt" to it.getLong(8), "resolvedAt" to it.getObject(9),
                    "resolution" to (it.getString(10) ?: ""), "ontologyName" to (it.getString(11) ?: ""),
                    "createdByName" to (it.getString(12) ?: "")
                )
            }
            call.respond(obj("items" to arr(rows), "count" to rows.size))
        }

        post("/feedback/{id}/resolve") {
            val adminId = call.requireAdmin("ontology") ?: return@post
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@post call.badRequest("缺少反馈 ID")
            val ontologyId = Db.one("SELECT ontology_id FROM ontology_feedback WHERE id=?", id) { it.getString(1) }
                ?: return@post call.notFound("反馈不存在")
            if (!ontologyAccessibleForAdmin(ontologyId, scope)) return@post call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无权处理该反馈"))
            val body = call.bodyJson() ?: JsonObject(emptyMap())
            val resolution = body.str("resolution")?.take(1000).orEmpty()
            Db.exec(
                "UPDATE ontology_feedback SET status='resolved',resolved_at=?,resolution=? WHERE id=?",
                Db.now(), resolution, id
            )
            call.ok("message" to "反馈已标记解决")
        }
    }
}

// ---------------------------------------------------------------------------
// 路由：用户侧本体工具（供智能体 MCP 调用）
// ---------------------------------------------------------------------------

private fun ontologyCompactCatalog(ontologies: List<OntoAccess>): JsonObject {
    return obj(
        "ontologies" to arr(ontologies.map { onto ->
            val nodes = gNodes(onto.graph)
            val edges = gEdges(onto.graph)
            val nodesById = nodes.associateBy { nStr(it, "id") }
            val entities = nodes.filter { isEntity(it) }.map { e ->
                val bindings = bindingEdgesOf(e, nodesById, edges).map { (_, res) ->
                    obj(
                        "kind" to kindOf(res), "name" to nStr(res, "name"),
                        "sourceId" to nStr(res, "sourceId"), "sourceName" to nStr(res, "sourceName")
                    )
                }
                obj(
                    "id" to nStr(e, "id"), "name" to nStr(e, "name"), "entityCode" to nStr(e, "entityCode"),
                    "synonyms" to e["synonyms"], "note" to nStr(e, "note"),
                    "owner" to nStr(e, "owner"), "sensitivity" to nStr(e, "sensitivity"),
                    "fields" to arr(entityFields(e).map { f ->
                        obj("name" to nStr(f, "name"), "type" to nStr(f, "type"), "note" to nStr(f, "note"), "primaryKey" to nBool(f, "primaryKey"))
                    }),
                    "bindings" to arr(bindings)
                )
            }
            val relations = edges.filter { e ->
                val f = nodesById[nStr(e, "from")]
                val t = nodesById[nStr(e, "to")]
                isEntity(f) && isEntity(t) && nStr(e, "relationType") != "binding"
            }.map { e ->
                obj(
                    "from" to nStr(nodesById[nStr(e, "from")], "name"),
                    "to" to nStr(nodesById[nStr(e, "to")], "name"),
                    "fromField" to nStr(e, "fromField"), "toField" to nStr(e, "toField"),
                    "cardinality" to nStr(e, "cardinality"), "label" to nStr(e, "label"),
                    "description" to nStr(e, "description")
                )
            }
            val metrics = nodes.filter { isMetric(it) }.map { m ->
                obj("name" to nStr(m, "name"), "key" to nStr(m, "metricKey"), "formula" to nStr(m, "formula"), "note" to nStr(m, "note"))
            }
            val actions = nodes.filter { isAction(it) }.map { a ->
                obj(
                    "name" to nStr(a, "name"), "key" to nStr(a, "actionKey"),
                    "riskLevel" to nStr(a, "riskLevel"), "requiresApproval" to nBool(a, "requiresApproval"),
                    "idempotencyKey" to nStr(a, "idempotencyKey"),
                    "inputFields" to arr(entityFields(a).map { f -> obj("name" to nStr(f, "name"), "type" to nStr(f, "type"), "note" to nStr(f, "note"), "nullable" to nBool(f, "nullable")) })
                )
            }
            obj(
                "id" to onto.id, "name" to onto.name, "semanticDescription" to onto.semanticDescription,
                "description" to onto.description, "owner" to onto.owner, "version" to onto.version,
                "entities" to arr(entities), "relations" to arr(relations),
                "metrics" to arr(metrics), "actions" to arr(actions)
            )
        }),
        "hint" to "业务模型本体已按实体/来源绑定/关系连接条件/指标口径/API Action 组织。请使用 heti_ontology_search、heti_ontology_describe、heti_ontology_relations、heti_ontology_read、heti_ontology_query 获取真实数据并做确定性关联聚合；外部动作只能使用 heti_ontology_action_preview / heti_ontology_action_request / heti_ontology_action_status / heti_ontology_action_execute，经人工审批后通过 API 执行。"
    )
}

private fun ontoEntityDetail(onto: OntoAccess, entity: JsonObject): JsonObject {
    val nodes = gNodes(onto.graph)
    val edges = gEdges(onto.graph)
    val nodesById = nodes.associateBy { nStr(it, "id") }
    val eid = nStr(entity, "id")
    val bindings = bindingEdgesOf(entity, nodesById, edges).map { (edge, res) ->
        obj(
            "relationType" to "binding", "kind" to kindOf(res), "name" to nStr(res, "name"),
            "sourceId" to nStr(res, "sourceId"), "sourceName" to nStr(res, "sourceName"),
            "sourceKind" to nStr(res, "sourceKind"), "fromField" to nStr(edge, "fromField"),
            "toField" to nStr(edge, "toField"), "note" to nStr(res, "note"),
            "fields" to arr(nFields(res).map { f -> obj("name" to nStr(f, "name"), "type" to nStr(f, "type"), "note" to nStr(f, "note")) })
        )
    }
    val relations = edges.filter { e ->
        if (nStr(e, "relationType") == "binding") return@filter false
        val from = nodesById[nStr(e, "from")]
        val to = nodesById[nStr(e, "to")]
        (nStr(e, "from") == eid || nStr(e, "to") == eid) && (isEntity(from) || isEntity(to) || isDocNode(from) || isDocNode(to))
    }.map { e ->
        val from = nodesById[nStr(e, "from")]
        val to = nodesById[nStr(e, "to")]
        val direction = if (nStr(e, "from") == eid) "outgoing" else "incoming"
        val peer = if (direction == "outgoing") to else from
        obj(
            "direction" to direction, "peer" to nStr(peer, "name"), "peerKind" to kindOf(peer),
            "cardinality" to nStr(e, "cardinality"), "label" to nStr(e, "label"),
            "description" to nStr(e, "description"), "fromField" to nStr(e, "fromField"),
            "toField" to nStr(e, "toField"), "joinType" to nStr(e, "joinType"),
            "idAlignment" to nStr(e, "idAlignment"), "relationType" to nStr(e, "relationType").ifBlank { "business" }
        )
    }
    val docs = nodes.filter { isDocNode(it) && nStr(it, "rulesText").isNotBlank() }.map { d ->
        obj("name" to nStr(d, "name"), "rulesText" to nStr(d, "rulesText"), "rulesReviewed" to nBool(d, "rulesReviewed"), "note" to nStr(d, "note"))
    }
    return obj(
        "ontologyId" to onto.id, "ontologyName" to onto.name, "version" to onto.version,
        "semanticDescription" to onto.semanticDescription,
        "entity" to obj(
            "id" to eid, "name" to nStr(entity, "name"), "entityCode" to nStr(entity, "entityCode"),
            "note" to nStr(entity, "note"), "owner" to nStr(entity, "owner"),
            "sensitivity" to nStr(entity, "sensitivity"), "synonyms" to entity["synonyms"],
            "fields" to arr(entityFields(entity).map { f ->
                obj(
                    "name" to nStr(f, "name"), "type" to nStr(f, "type"), "note" to nStr(f, "note"),
                    "primaryKey" to nBool(f, "primaryKey"), "nullable" to nBool(f, "nullable"),
                    "sample" to nStr(f, "sample"), "rules" to nStr(f, "rules"),
                    "enumValues" to f["enumValues"], "synonym" to nStr(f, "synonym"),
                    "unit" to nStr(f, "unit"), "sensitive" to nBool(f, "sensitive"),
                    "sourceField" to nStr(f, "sourceField")
                )
            }),
            "bindings" to arr(bindings), "relations" to arr(relations)
        ),
        "documentRules" to arr(docs)
    )
}

fun Route.ontologyToolMobileRoutes() {
    route("/ontology") {
        get("/tools/catalog") {
            val uid = call.requireUser() ?: return@get
            call.respond(ontologyCompactCatalog(loadPublishedOntologiesForUser(uid)))
        }

        get("/tools/search") {
            val uid = call.requireUser() ?: return@get
            val q = call.q("q").trim()
            val ontologies = loadPublishedOntologiesForUser(uid)
            val kw = q.lowercase()
            val hits = mutableListOf<JsonObject>()
            for (onto in ontologies) {
                for (node in gNodes(onto.graph)) {
                    val haystack = listOf(
                        nStr(node, "name"), nStr(node, "entityCode"), nStr(node, "note"), nStr(node, "actionKey"),
                        nStr(node, "metricKey"), nStr(node, "formula"), nStr(node, "synonym"), nStr(node, "sourceName"), nStr(node, "sourceKind")
                    ).plus(nList(node, "synonyms")).joinToString(" ").lowercase()
                    if (kw.isNotEmpty() && !haystack.contains(kw)) continue
                    if (!(isEntity(node) || isAction(node) || isMetric(node) || isDocNode(node) || isResourceNode(node))) continue
                    hits.add(
                        obj(
                            "ontologyId" to onto.id, "ontologyName" to onto.name,
                            "kind" to kindOf(node), "name" to nStr(node, "name"),
                            "note" to nStr(node, "note"), "entityCode" to nStr(node, "entityCode"),
                            "actionKey" to nStr(node, "actionKey"), "metricKey" to nStr(node, "metricKey")
                        )
                    )
                }
            }
            call.respond(obj("query" to q, "hits" to arr(hits.take(80)), "count" to hits.size))
        }

        get("/tools/describe") {
            val uid = call.requireUser() ?: return@get
            val key = call.q("entity").trim().ifEmpty { call.q("name").trim() }
            if (key.isEmpty()) return@get call.badRequest("缺少 entity 参数")
            val ontologies = loadPublishedOntologiesForUser(uid)
            val pair = findEntityRecord(ontologies, key, call.q("ontology").trim().ifEmpty { null })
                ?: return@get call.notFound("未找到业务实体：$key")
            call.respond(ontoEntityDetail(pair.first, pair.second))
        }

        get("/tools/relations") {
            val uid = call.requireUser() ?: return@get
            val key = call.q("entity").trim()
            if (key.isEmpty()) return@get call.badRequest("缺少 entity 参数")
            val depth = call.qInt("depth", 2).coerceIn(1, 4)
            val ontologies = loadPublishedOntologiesForUser(uid)
            val pair = findEntityRecord(ontologies, key, call.q("ontology").trim().ifEmpty { null })
                ?: return@get call.notFound("未找到业务实体：$key")
            val onto = pair.first
            val nodes = gNodes(onto.graph)
            val edges = gEdges(onto.graph)
            val nodesById = nodes.associateBy { nStr(it, "id") }
            val byName = nodes.filter { isEntity(it) }.associateBy { nStr(it, "name").lowercase() }
            val paths = mutableListOf<JsonObject>()
            val visited = mutableSetOf<String>()
            var frontier = mutableSetOf(nStr(pair.second, "id"))
            visited.add(nStr(pair.second, "id"))
            for (step in 1..depth) {
                val next = mutableSetOf<String>()
                for (e in edges) {
                    if (nStr(e, "relationType") == "binding") continue
                    val from = nStr(e, "from")
                    val to = nStr(e, "to")
                    val fromNode = nodesById[from]
                    val toNode = nodesById[to]
                    if (!isEntity(fromNode) || !isEntity(toNode)) continue
                    val direction = when {
                        from in frontier -> "outgoing"
                        to in frontier -> "incoming"
                        else -> continue
                    }
                    val startId = if (direction == "outgoing") from else to
                    val endId = if (direction == "outgoing") to else from
                    if (endId in visited) continue
                    visited.add(endId)
                    next.add(endId)
                    paths.add(
                        obj(
                            "depth" to step, "direction" to direction,
                            "from" to obj("name" to nStr(nodesById[startId], "name"), "entityCode" to nStr(nodesById[startId], "entityCode")),
                            "to" to obj("name" to nStr(nodesById[endId], "name"), "entityCode" to nStr(nodesById[endId], "entityCode")),
                            "fromField" to nStr(e, "fromField"), "toField" to nStr(e, "toField"),
                            "joinType" to nStr(e, "joinType"), "cardinality" to nStr(e, "cardinality"),
                            "label" to nStr(e, "label"), "description" to nStr(e, "description"),
                            "idAlignment" to nStr(e, "idAlignment")
                        )
                    )
                }
                frontier = next
                if (frontier.isEmpty()) break
            }
            call.respond(
                obj(
                    "ontologyId" to onto.id, "ontologyName" to onto.name,
                    "entity" to nStr(pair.second, "name"), "depth" to depth,
                    "relations" to arr(paths), "entities" to arr(byName.values.map { obj("name" to nStr(it, "name"), "entityCode" to nStr(it, "entityCode")) })
                )
            )
        }

        get("/tools/metrics") {
            val uid = call.requireUser() ?: return@get
            val ontologies = loadPublishedOntologiesForUser(uid)
            val list = mutableListOf<JsonObject>()
            for (onto in ontologies) {
                val nodes = gNodes(onto.graph)
                val entityNames = nodes.filter { isEntity(it) }.associate { nStr(it, "id") to nStr(it, "name") }
                for (m in nodes.filter { isMetric(it) }) {
                    val sources = nList(m, "sourceEntities").map { entityNames[it] ?: it }
                    list.add(
                        obj(
                            "ontologyId" to onto.id, "ontologyName" to onto.name,
                            "name" to nStr(m, "name"), "key" to nStr(m, "metricKey"),
                            "formula" to nStr(m, "formula"), "unit" to nStr(m, "unit"),
                            "note" to nStr(m, "note"), "sourceEntities" to arr(sources)
                        )
                    )
                }
            }
            call.respond(obj("metrics" to arr(list), "count" to list.size))
        }

        post("/tools/read") {
            val uid = call.requireUser() ?: return@post
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val entityKey = b.str("entity")?.trim().orEmpty()
            if (entityKey.isEmpty()) return@post call.badRequest("缺少 entity 参数")
            val ontologies = loadPublishedOntologiesForUser(uid)
            val pair = findEntityRecord(ontologies, entityKey, b.str("ontology")?.trim()) ?: return@post call.notFound("未找到业务实体：$entityKey")
            try {
                val filters = b.obj("filters") ?: JsonObject(emptyMap())
                val fields = nList(b, "fields")
                val limit = b.int("limit")?.coerceIn(1, 500) ?: 100
                val pref = b.str("sourcePreference") ?: ""
                val result = readEntity(uid, pair.first, pair.second, filters, fields, limit, pref)
                AuditLog.record(uid, null, null, "ontology", "读取业务模型本体实体", entityKey, "sourceType=${result.str("sourceType")} limit=$limit")
                call.respond(result)
            } catch (e: Exception) {
                call.respond(HttpStatusCode.BadRequest, obj("error" to "read_failed", "message" to (e.message ?: "读取失败")))
            }
        }

        post("/tools/query") {
            val uid = call.requireUser() ?: return@post
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            try {
                val result = runMultiSourceQuery(uid, b)
                AuditLog.record(uid, null, null, "ontology", "多源聚合查询", (b["entities"] as? JsonArray)?.size?.toString() ?: "", "rows=${result.int("rowCount")}")
                call.respond(result)
            } catch (e: Exception) {
                call.respond(HttpStatusCode.BadRequest, obj("error" to "query_failed", "message" to (e.message ?: "查询失败")))
            }
        }

        post("/tools/action/preview") {
            val uid = call.requireUser() ?: return@post
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val actionKey = b.str("action")?.trim().orEmpty()
            if (actionKey.isEmpty()) return@post call.badRequest("缺少 action 参数")
            val ontologies = loadPublishedOntologiesForUser(uid)
            val pair = findActionRecord(ontologies, actionKey, b.str("ontology")?.trim()) ?: return@post call.notFound("未找到 Action：$actionKey")
            try {
                val args = b.obj("arguments") ?: JsonObject(emptyMap())
                val preview = buildActionPreview(pair.second, args)
                call.respond(JsonObject(preview + mapOf("ontologyId" to JsonPrimitive(pair.first.id), "ontologyName" to JsonPrimitive(pair.first.name))))
            } catch (e: Exception) {
                call.respond(HttpStatusCode.BadRequest, obj("error" to "action_preview_failed", "message" to (e.message ?: "预览失败")))
            }
        }

        post("/tools/action/request") {
            val uid = call.requireUser() ?: return@post
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val actionKey = b.str("action")?.trim().orEmpty()
            if (actionKey.isEmpty()) return@post call.badRequest("缺少 action 参数")
            val ontologies = loadPublishedOntologiesForUser(uid)
            val pair = findActionRecord(ontologies, actionKey, b.str("ontology")?.trim()) ?: return@post call.notFound("未找到 Action：$actionKey")
            try {
                val args = b.obj("arguments") ?: JsonObject(emptyMap())
                val reason = b.str("reason")?.trim().orEmpty()
                val created = createActionRequest(uid, pair.first, pair.second, args, reason)
                call.respond(HttpStatusCode.Created, created)
            } catch (e: Exception) {
                call.respond(HttpStatusCode.BadRequest, obj("error" to "action_request_failed", "message" to (e.message ?: "创建请求失败")))
            }
        }

        get("/tools/action/requests") {
            val uid = call.requireUser() ?: return@get
            val rows = Db.list(
                "SELECT r.id,r.ontology_id,r.action_key,r.action_name,r.risk_level,r.status,r.args_json,r.reason,r.approval_note,r.result_json,r.error,r.created_at,r.approved_at,r.executed_at,o.name" +
                    " FROM ontology_action_request r LEFT JOIN model_ontology o ON o.id=r.ontology_id" +
                    " WHERE r.requester_id=? ORDER BY r.created_at DESC LIMIT 100",
                uid
            ) {
                obj(
                    "id" to it.getString(1), "ontologyId" to it.getString(2), "actionKey" to it.getString(3),
                    "actionName" to (it.getString(4) ?: ""), "riskLevel" to (it.getString(5) ?: ""),
                    "status" to (it.getString(6) ?: ""), "arguments" to (parseJsonAny(it.getString(7)) ?: JsonNull),
                    "reason" to (it.getString(8) ?: ""), "approvalNote" to (it.getString(9) ?: ""),
                    "result" to (parseJsonAny(it.getString(10)) ?: JsonNull), "error" to (it.getString(11) ?: ""),
                    "createdAt" to it.getLong(12), "approvedAt" to it.getObject(13),
                    "executedAt" to it.getObject(14), "ontologyName" to (it.getString(15) ?: "")
                )
            }
            call.respond(obj("requests" to arr(rows), "count" to rows.size))
        }

        post("/actions/{id}/execute") {
            val uid = call.requireUser() ?: return@post
            val id = call.parameters["id"] ?: return@post call.badRequest("缺少请求 ID")
            val req = Db.one(
                "SELECT requester_id,ontology_id FROM ontology_action_request WHERE id=?", id
            ) { (it.getString(1) ?: "") to (it.getString(2) ?: "") }
                ?: return@post call.notFound("Action 请求不存在")
            if (req.first != uid) return@post call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "仅申请人可执行该 Action 请求"))
            val onto = loadOntologyById(uid, null, req.second)
            if (onto == null) return@post call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无权访问该业务模型本体"))
            try {
                call.respond(executeActionRequest(id, uid, "user"))
            } catch (e: Exception) {
                call.respond(HttpStatusCode.BadRequest, obj("error" to "execute_failed", "message" to (e.message ?: "执行失败")))
            }
        }

        post("/tools/feedback") {
            val uid = call.requireUser() ?: return@post
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val ontologyKey = b.str("ontology")?.trim().orEmpty()
            val content = b.str("content")?.trim().orEmpty()
            if (content.isEmpty()) return@post call.badRequest("反馈内容不能为空")
            val ontologies = loadPublishedOntologiesForUser(uid)
            val onto = ontologies.firstOrNull {
                ontologyKey.isEmpty() || it.id.equals(ontologyKey, true) || it.name.equals(ontologyKey, true)
            } ?: return@post call.notFound("未找到业务模型本体")
            val id = Db.uuid()
            Db.exec(
                "INSERT INTO ontology_feedback(id,ontology_id,entity_name,action_key,kind,content,status,created_by,created_at) VALUES(?,?,?,?,?,?,?,?,?)",
                id, onto.id, b.str("entity")?.take(200), b.str("actionKey")?.take(128),
                b.str("kind")?.take(32).orEmpty().ifBlank { "suggestion" }, content.take(2000),
                "open", uid, Db.now()
            )
            call.respond(HttpStatusCode.Created, obj("id" to id, "message" to "反馈已提交，管理员将在治理中心跟进"))
        }
    }
}

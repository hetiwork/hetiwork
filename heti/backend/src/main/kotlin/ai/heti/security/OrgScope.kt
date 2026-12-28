package ai.heti.security

import ai.heti.db.Db
import ai.heti.util.obj
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond

/**
 * 组织级权限：管理员组织范围、模块权限、资源组织隔离。
 *
 * 语义：
 * - 超管（admin_user.is_super = TRUE）不受组织范围与模块限制；
 * - 管理员组织范围 = admin_org 直接分配节点 + 这些节点的全部后代节点；
 * - 资源（doc / api_connector / db_template）的 org_id 为 NULL 表示公共资源；
 * - 用户端（客户端 / 小程序）只能看到「自身组织节点 + 全部后代节点」及公共资源。
 */

/** 管理后台模块 key，顺序即前端菜单顺序。 */
val ADMIN_MODULES: List<Pair<String, String>> = listOf(
    "dashboard" to "平台概览",
    "orgs" to "组织架构",
    "admins" to "管理员管理",
    "devices" to "智能体客户端",
    "tasks" to "任务管理",
    "notifications" to "通知管理",
    "ontology" to "数据模型本体",
    "models" to "模型预设",
    "releases" to "版本升级",
    "audit" to "用户审计",
    "settings" to "系统设置",
)

private val ADMIN_MODULE_KEYS: Set<String> = ADMIN_MODULES.map { it.first }.toSet()

/** 过滤出合法的模块 key（保持传入顺序，去重）。 */
fun sanitizeModules(modules: Iterable<String>): List<String> =
    modules.map { it.trim() }.filter { it.isNotEmpty() && it in ADMIN_MODULE_KEYS }.distinct()

fun adminIsSuper(adminId: String): Boolean =
    Db.count("SELECT COUNT(*) FROM admin_user WHERE id=? AND is_super=TRUE", adminId) > 0L

/** 管理员被直接分配的组织节点 ID。 */
fun adminDirectOrgIds(adminId: String): List<String> =
    Db.list("SELECT org_id FROM admin_org WHERE admin_id=? ORDER BY org_id", adminId) { it.getString(1) }

/** 组织节点集合的「自身 + 全部后代」（PostgreSQL 递归 CTE）。 */
fun orgSubtree(orgIds: Collection<String>): Set<String> {
    val seeds = orgIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    if (seeds.isEmpty()) return emptySet()
    val marks = seeds.joinToString(",") { "?" }
    val sql = "WITH RECURSIVE sub AS (" +
        " SELECT id FROM org_node WHERE id IN ($marks)" +
        " UNION ALL" +
        " SELECT o.id FROM org_node o JOIN sub s ON o.parent_id = s.id" +
        ") SELECT id FROM sub"
    return Db.list(sql, *seeds.toTypedArray()) { it.getString(1) }.toSet()
}

/** 管理员组织范围：超管返回 null（表示不限），否则返回直接分配节点 + 全部后代。 */
fun adminScopeOrgIds(adminId: String): Set<String>? {
    if (adminIsSuper(adminId)) return null
    return orgSubtree(adminDirectOrgIds(adminId))
}

fun adminModules(adminId: String): List<String> =
    Db.list("SELECT module FROM admin_module WHERE admin_id=? ORDER BY module", adminId) { it.getString(1) }

fun adminModuleAllowed(adminId: String, module: String): Boolean {
    if (adminIsSuper(adminId)) return true
    val modules = adminModules(adminId)
    if (modules.contains(module)) return true
    // 原文档中心 / API 集成 / 数据库集成已迁移到「数据模型本体」模块下，拥有 ontology 权限的账号可访问三个资源接口。
    if (module in setOf("documents", "api", "db") && modules.contains("ontology")) return true
    return false
}

/** 模块权限校验：超管或拥有该模块时通过，否则写出 403 并返回 false。 */
suspend fun ApplicationCall.requireModule(adminId: String, module: String): Boolean {
    if (adminModuleAllowed(adminId, module)) return true
    respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无该模块操作权限"))
    return false
}

/** 超管校验：否者写出 403 并返回 false。 */
suspend fun ApplicationCall.requireSuper(adminId: String): Boolean {
    if (adminIsSuper(adminId)) return true
    respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "仅超级管理员可执行该操作"))
    return false
}

/** 用户端资源可见组织：用户所属组织节点 + 全部后代；无组织返回空集。 */
fun userResourceOrgIds(userId: String): Set<String> {
    val orgId = Db.one("SELECT org_id FROM app_user WHERE id=?", userId) { it.getString(1) }
    if (orgId.isNullOrBlank()) return emptySet()
    return orgSubtree(listOf(orgId))
}

/**
 * 资源组织可见性 SQL 片段。
 * @param column 资源表上的组织字段（如 `d.org_id`）
 * @param orgIds 可见组织集合
 * @param public 是否包含公共资源（org_id IS NULL）
 * @return 片段与对应占位符实参（顺序一致）
 */
fun orgScopeClause(column: String, orgIds: Set<String>, public: Boolean = true): Pair<String, List<Any?>> {
    val ids = orgIds.filter { it.isNotBlank() }
    if (ids.isEmpty()) {
        return if (public) "($column IS NULL)" to emptyList() else "(1=0)" to emptyList()
    }
    val inClause = "$column IN (" + ids.joinToString(",") { "?" } + ")"
    return if (public) "($column IS NULL OR $inClause)" to ids else "($inClause)" to ids
}

/** 组织 ID 集合 → 组织名列表（保持入参顺序，忽略已删除节点）。 */
fun orgNamesOf(orgIds: List<String>): List<String> {
    if (orgIds.isEmpty()) return emptyList()
    val marks = orgIds.joinToString(",") { "?" }
    val names = Db.list("SELECT id,name FROM org_node WHERE id IN ($marks)", *orgIds.toTypedArray()) {
        it.getString(1) to it.getString(2)
    }.toMap()
    return orgIds.mapNotNull { names[it] }
}

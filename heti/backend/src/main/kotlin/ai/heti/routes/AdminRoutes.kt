package ai.heti.routes

import ai.heti.db.Db
import ai.heti.service.DocsService
import ai.heti.service.SemanticDraft
import ai.heti.security.ADMIN_MODULES
import ai.heti.security.Crypto
import ai.heti.security.Security
import ai.heti.security.adminDirectOrgIds
import ai.heti.security.adminIsSuper
import ai.heti.security.adminModules
import ai.heti.security.adminScopeOrgIds
import ai.heti.security.orgNamesOf
import ai.heti.security.orgScopeClause
import ai.heti.security.orgSubtree
import ai.heti.security.requireAdmin
import ai.heti.security.requireAdminSuper
import ai.heti.security.requireSuper
import ai.heti.security.sanitizeModules
import ai.heti.service.GatewayHub
import ai.heti.service.ArtifactStore
import ai.heti.service.AuditLog
import ai.heti.service.Notifier
import ai.heti.service.WeChatService
import ai.heti.util.*
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.json.*
import org.slf4j.LoggerFactory
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val log = LoggerFactory.getLogger("HeTi.Admin")
private val userPhoneRegex = Regex("^1[3-9]\\d{9}$")

private fun artifactsOf(json: String?): JsonArray =
    try {
        (J.parseToJsonElement(json ?: "[]") as? JsonArray) ?: JsonArray(emptyList())
    } catch (_: Exception) {
        JsonArray(emptyList())
    }

private fun queryPage(call: ApplicationCall): Pair<Int, Int> {
    val page = call.qInt("page", 1).coerceAtLeast(1)
    val size = call.qInt("size", 20).coerceIn(1, 200)
    return page to size
}

/**
 * 概览页专用校验：超管、无任何模块权限的管理员（方案允许访问概览页）、
 * 或持有 dashboard 模块的管理员可通过。
 */
private suspend fun ApplicationCall.requireDashboard(): String? {
    val adminId = requireAdmin() ?: return null
    val modules = adminModules(adminId)
    if (adminIsSuper(adminId) || modules.isEmpty() || modules.contains("dashboard")) return adminId
    respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无该模块操作权限"))
    return null
}

private suspend fun ApplicationCall.forbidden(msg: String) {
    respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to msg))
}

/** 资源组织归属解析结果。 */
private data class OrgDecision(val ok: Boolean, val orgId: String?)

/**
 * 校验资源写入的组织归属。
 * 超管（scope == null）可写任意组织或公共（org_id = NULL）；
 * 普通管理员只能写自己范围内的组织节点，公共资源不可维护。
 */
private fun resolveOrgTarget(raw: String?, scope: Set<String>?): OrgDecision {
    val orgId = raw?.trim()?.takeIf { it.isNotEmpty() && it != "none" && it != "public" }
    if (orgId == null) return OrgDecision(scope == null, null)
    if (scope != null && orgId !in scope) return OrgDecision(false, null)
    if (Db.count("SELECT COUNT(*) FROM org_node WHERE id=?", orgId) == 0L) return OrgDecision(false, null)
    return OrgDecision(true, orgId)
}

/** 资源当前归属是否在管理员可写范围内（公共资源与范围外资源均不可写）。 */
private fun resourceWritable(table: String, id: String, scope: Set<String>?): Boolean {
    if (scope == null) return true
    val orgId = Db.one("SELECT org_id FROM $table WHERE id=?", id) { it.getString(1) }
    return orgId != null && orgId.isNotBlank() && orgId in scope
}

/** 资源当前归属是否对管理员可见（范围内组织 + 公共资源）。 */
private fun resourceVisible(table: String, id: String, scope: Set<String>?): Boolean {
    if (scope == null) return true
    val orgId = Db.one("SELECT org_id FROM $table WHERE id=?", id) { it.getString(1) }
    return orgId.isNullOrBlank() || orgId in scope
}

fun Route.adminRoutes() {
    route("/admin") {
        adminAuditRoutes()
        ontologyAdminRoutes()
        ontologyGovernanceAdminRoutes()

        // ---------------------------------------------------------- 认证
        post("/auth/login") {
            val body = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val username = body.str("username")?.trim().orEmpty()
            val password = body.str("password").orEmpty()
            if (username.isEmpty() || password.isEmpty()) return@post call.badRequest("请输入用户名与密码")
            val row = Db.one(
                "SELECT id, username, password_hash, name, role, status FROM admin_user WHERE username = ?",
                username
            ) { listOf(it.getString(1), it.getString(2), it.getString(3), it.getString(4), it.getString(5), it.getString(6)) }
                ?: return@post call.respond(HttpStatusCode.Unauthorized, obj("error" to "invalid_credentials", "message" to "用户名或密码错误"))
            if (row[5] != "active") return@post call.respond(HttpStatusCode.Forbidden, obj("error" to "disabled", "message" to "账号已停用"))
            if (!Security.check(password, row[2])) {
                return@post call.respond(HttpStatusCode.Unauthorized, obj("error" to "invalid_credentials", "message" to "用户名或密码错误"))
            }
            val token = Security.sign(row[0], "admin")
            call.respond(
                obj(
                    "token" to token,
                    "user" to obj("id" to row[0], "username" to row[1], "name" to row[3], "role" to row[4])
                )
            )
        }

        get("/auth/me") {
            val adminId = call.requireAdmin() ?: return@get
            val row = Db.one(
                "SELECT id, username, name, role, status, is_super FROM admin_user WHERE id = ?", adminId
            ) { listOf(it.getString(1), it.getString(2), it.getString(3), it.getString(4), it.getString(5), it.getBoolean(6)) }
                ?: return@get call.notFound("管理员不存在")
            val isSuper = row[5] as Boolean
            val directOrgIds = adminDirectOrgIds(adminId)
            call.respond(
                obj(
                    "id" to row[0], "username" to row[1], "name" to row[2], "role" to row[3], "status" to row[4],
                    "isSuper" to isSuper,
                    "orgIds" to arr(directOrgIds),
                    "orgNames" to arr(orgNamesOf(directOrgIds)),
                    "modules" to arr(adminModules(adminId))
                )
            )
        }

        post("/auth/password") {
            val adminId = call.requireAdmin() ?: return@post
            val body = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val old = body.str("oldPassword").orEmpty()
            val new = body.str("newPassword").orEmpty()
            if (new.length < 8) return@post call.badRequest("新密码至少 8 位")
            val hash = Db.one("SELECT password_hash FROM admin_user WHERE id = ?", adminId) { it.getString(1) }
            if (hash == null || !Security.check(old, hash)) return@post call.badRequest("原密码不正确")
            Db.exec("UPDATE admin_user SET password_hash = ? WHERE id = ?", Security.hash(new), adminId)
            call.ok("message" to "密码已更新")
        }

        // ---------------------------------------------------------- 仪表盘
        get("/stats/overview") {
            call.requireDashboard() ?: return@get
            val now = System.currentTimeMillis()
            val zone = ZoneId.systemDefault()
            val days = (6 downTo 0).map { LocalDate.now().minusDays(it.toLong()) }
            val since = days.first().atStartOfDay(zone).toInstant().toEpochMilli()
            val created = Db.list("SELECT created_at FROM task WHERE created_at >= ?", since) { it.getLong(1) }
            val byDay = created.groupBy {
                Instant.ofEpochMilli(it).atZone(zone).toLocalDate()
            }
            val fmt = DateTimeFormatter.ofPattern("MM-dd")
            call.respond(
                obj(
                    "users" to Db.count("SELECT COUNT(*) FROM app_user"),
                    "devices" to Db.count("SELECT COUNT(*) FROM device"),
                    "onlineDevices" to GatewayHub.onlineCount(),
                    "tasks" to Db.count("SELECT COUNT(*) FROM task"),
                    "runningTasks" to Db.count("SELECT COUNT(*) FROM task WHERE status IN ('Running','WaitingApproval')"),
                    "notifications" to Db.count("SELECT COUNT(*) FROM notification"),
                    "apiConnectors" to Db.count("SELECT COUNT(*) FROM api_connector"),
                    "dbTemplates" to Db.count("SELECT COUNT(*) FROM db_template"),
                    "taskTrend" to arr(days.map { d ->
                        obj("date" to d.format(fmt), "count" to (byDay[d]?.size ?: 0))
                    }),
                    "devicePlatform" to arr(Db.list(
                        "SELECT platform, COUNT(*) FROM device GROUP BY platform ORDER BY 2 DESC"
                    ) { obj("name" to it.getString(1), "value" to it.getInt(2)) }),
                    "taskStatus" to arr(Db.list(
                        "SELECT status, COUNT(*) FROM task GROUP BY status ORDER BY 2 DESC"
                    ) { obj("name" to it.getString(1), "value" to it.getInt(2)) })
                )
            )
        }

        // ---------------------------------------------------------- 用户
        get("/users") {
            val adminId = call.requireAdmin("orgs") ?: return@get
            val (page, size) = queryPage(call)
            val keyword = call.q("keyword")
            val status = call.q("status")
            val scope = adminScopeOrgIds(adminId)
            val where = StringBuilder(" WHERE 1=1")
            val args = mutableListOf<Any?>()
            if (keyword.isNotBlank()) {
                where.append(" AND (u.phone LIKE ? OR u.nickname LIKE ?)")
                args.add("%$keyword%"); args.add("%$keyword%")
            }
            if (status.isNotBlank()) { where.append(" AND u.status = ?"); args.add(status) }
            // 组织过滤：orgId 为空表示管理员可见范围内的全部用户；includeChildren 默认 true（含下级组织）
            val orgIdParam = call.q("orgId").trim().takeIf { it.isNotEmpty() && it != "none" }
            val includeChildren = call.q("includeChildren", "true") != "false"
            val orgFilter: Set<String>? = if (orgIdParam == null) {
                scope
            } else {
                val target = if (includeChildren) orgSubtree(listOf(orgIdParam)) else setOf(orgIdParam)
                if (scope == null) target else target.intersect(scope)
            }
            if (orgFilter != null) {
                if (orgFilter.isEmpty()) return@get call.respond(paged(emptyList(), 0L, page, size))
                where.append(" AND u.org_id IN (" + orgFilter.joinToString(",") { "?" } + ")")
                args.addAll(orgFilter)
            }
            val total = Db.count("SELECT COUNT(*) FROM app_user u$where", *args.toTypedArray())
            val items = Db.list(
                "SELECT u.id,u.phone,u.nickname,u.status,u.created_at,u.last_login_at," +
                    " (SELECT COUNT(*) FROM device d WHERE d.user_id=u.id)," +
                    " (SELECT COUNT(*) FROM task t WHERE t.user_id=u.id)," +
                    " u.org_id, o.name" +
                    " FROM app_user u LEFT JOIN org_node o ON o.id=u.org_id$where ORDER BY u.created_at DESC LIMIT ? OFFSET ?",
                *args.toTypedArray(), size, (page - 1) * size
            ) {
                obj(
                    "id" to it.getString(1),
                    "phone" to it.getString(2),
                    "name" to it.getString(3),
                    "nickname" to it.getString(3),
                    "status" to it.getString(4),
                    "createdAt" to it.getLong(5),
                    "lastLoginAt" to (it.getObject(6) as? Long),
                    "deviceCount" to it.getInt(7),
                    "taskCount" to it.getInt(8),
                    "orgId" to it.getString(9),
                    "orgName" to it.getString(10)
                )
            }
            call.respond(paged(items, total, page, size))
        }

        get("/users/{id}") {
            call.requireAdmin("orgs") ?: return@get
            val id = call.parameters["id"] ?: return@get call.badRequest("缺少用户 ID")
            val user = Db.one(
                "SELECT u.id,u.phone,u.nickname,u.status,u.created_at,u.last_login_at,u.org_id,o.name" +
                    " FROM app_user u LEFT JOIN org_node o ON o.id=u.org_id WHERE u.id=?", id
            ) {
                obj(
                    "id" to it.getString(1), "phone" to it.getString(2), "name" to it.getString(3),
                    "nickname" to it.getString(3), "status" to it.getString(4),
                    "createdAt" to it.getLong(5), "lastLoginAt" to (it.getObject(6) as? Long),
                    "orgId" to it.getString(7), "orgName" to it.getString(8)
                )
            } ?: return@get call.notFound("用户不存在")
            val devices = Db.list(
                "SELECT device_id,name,platform,app_version,status,last_seen FROM device WHERE user_id=? ORDER BY created_at DESC", id
            ) {
                obj(
                    "deviceId" to it.getString(1), "name" to it.getString(2), "platform" to it.getString(3),
                    "appVersion" to it.getString(4),
                    "status" to GatewayHub.statusOf(it.getString(1)), "lastSeen" to (it.getObject(6) as? Long)
                )
            }
            val tasks = Db.list(
                "SELECT id,title,status,model,created_at,updated_at FROM task WHERE user_id=? ORDER BY updated_at DESC LIMIT 10", id
            ) {
                obj(
                    "id" to it.getString(1), "title" to it.getString(2), "status" to it.getString(3),
                    "model" to it.getString(4), "createdAt" to it.getLong(5), "updatedAt" to it.getLong(6)
                )
            }
            call.respond(obj("user" to user, "devices" to arr(devices), "tasks" to arr(tasks)))
        }

        put("/users/{id}") {
            val adminId = call.requireAdmin("orgs") ?: return@put
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@put call.badRequest("缺少用户 ID")
            val body = call.bodyJson() ?: return@put call.badRequest("请求体格式错误")
            body.str("name")?.trim()?.takeIf { it.isNotEmpty() }?.let {
                Db.exec("UPDATE app_user SET nickname=? WHERE id=?", it, id)
            } ?: body.str("nickname")?.trim()?.takeIf { it.isNotEmpty() }?.let {
                Db.exec("UPDATE app_user SET nickname=? WHERE id=?", it, id)
            }
            body.str("status")?.takeIf { it in setOf("active", "disabled") }?.let {
                Db.exec("UPDATE app_user SET status=? WHERE id=?", it, id)
            }
            if (body.containsKey("orgId")) {
                val orgId = body.str("orgId")?.trim().orEmpty().takeIf { it.isNotEmpty() && it != "none" }
                if (orgId != null && Db.count("SELECT COUNT(*) FROM org_node WHERE id=?", orgId) == 0L) {
                    return@put call.badRequest("组织不存在")
                }
                if (orgId != null && scope != null && orgId !in scope) {
                    return@put call.forbidden("只能将用户调整到自己管理的组织节点")
                }
                Db.exec("UPDATE app_user SET org_id=? WHERE id=?", orgId, id)
            }
            call.ok("message" to "已更新")
        }

        post("/users") {
            val adminId = call.requireAdmin("orgs") ?: return@post
            val scope = adminScopeOrgIds(adminId)
            val body = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val phone = body.str("phone")?.trim().orEmpty()
            val name = (body.str("name") ?: body.str("nickname"))?.trim().orEmpty()
            val password = (body.str("password") ?: body.str("newPassword")).orEmpty()
            val orgId = body.str("orgId")?.trim().orEmpty().takeIf { it.isNotEmpty() && it != "none" }
            val status = body.str("status")?.trim()?.takeIf { it in setOf("active", "disabled") } ?: "active"
            if (!userPhoneRegex.matches(phone)) return@post call.badRequest("手机号格式不正确")
            if (name.isEmpty()) return@post call.badRequest("姓名不能为空")
            if (password.length < 6) return@post call.badRequest("初始密码至少 6 位")
            if (Db.count("SELECT COUNT(*) FROM app_user WHERE phone=?", phone) > 0L) {
                return@post call.badRequest("手机号已存在")
            }
            if (orgId != null) {
                if (Db.count("SELECT COUNT(*) FROM org_node WHERE id=?", orgId) == 0L) {
                    return@post call.badRequest("组织不存在")
                }
                if (scope != null && orgId !in scope) {
                    return@post call.forbidden("只能在自己管理的组织节点下创建用户")
                }
            } else if (scope != null) {
                return@post call.forbidden("请选择自己管理的组织节点")
            }
            val id = Db.uuid()
            Db.exec(
                "INSERT INTO app_user(id,phone,password_hash,nickname,status,org_id,created_at) VALUES(?,?,?,?,?,?,?)",
                id, phone, Security.hash(password), name.take(64), status, orgId, Db.now()
            )
            call.respond(HttpStatusCode.Created, obj("id" to id, "message" to "用户已创建"))
        }

        post("/users/{id}/reset-password") {
            val adminId = call.requireAdmin("orgs") ?: return@post
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@post call.badRequest("缺少用户 ID")
            val body = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val password = (body.str("password") ?: body.str("newPassword")).orEmpty()
            if (password.length < 6) return@post call.badRequest("新密码至少 6 位")
            if (Db.count("SELECT COUNT(*) FROM app_user WHERE id=?", id) == 0L) {
                return@post call.notFound("用户不存在")
            }
            val orgId = Db.one("SELECT org_id FROM app_user WHERE id=?", id) { it.getString(1) }
            if (scope != null && (orgId.isNullOrBlank() || orgId !in scope)) {
                return@post call.forbidden("只能重置自己管理范围内的用户密码")
            }
            Db.exec("UPDATE app_user SET password_hash=? WHERE id=?", Security.hash(password), id)
            call.ok("message" to "密码已重置")
        }

        // ---------------------------------------------------------- 管理员管理（增删改仅超管）
        get("/admins/modules") {
            call.requireAdmin("admins") ?: return@get
            call.respond(arr(ADMIN_MODULES.map { obj("key" to it.first, "label" to it.second) }))
        }

        get("/admins") {
            call.requireAdmin("admins") ?: return@get
            val (page, size) = queryPage(call)
            val keyword = call.q("keyword").trim()
            val status = call.q("status").trim()
            val where = StringBuilder(" WHERE 1=1")
            val args = mutableListOf<Any?>()
            if (keyword.isNotEmpty()) {
                where.append(" AND (username LIKE ? OR name LIKE ?)")
                args.add("%$keyword%"); args.add("%$keyword%")
            }
            if (status.isNotEmpty()) { where.append(" AND status = ?"); args.add(status) }
            val total = Db.count("SELECT COUNT(*) FROM admin_user$where", *args.toTypedArray())
            val items = Db.list(
                "SELECT id FROM admin_user$where ORDER BY is_super DESC, created_at ASC LIMIT ? OFFSET ?",
                *args.toTypedArray(), size, (page - 1) * size
            ) { adminRowOf(it.getString(1)) }.filterNotNull()
            call.respond(paged(items, total, page, size))
        }

        get("/admins/{id}") {
            call.requireAdmin("admins") ?: return@get
            val id = call.parameters["id"] ?: return@get call.badRequest("缺少管理员 ID")
            val row = adminRowOf(id) ?: return@get call.notFound("管理员不存在")
            call.respond(row)
        }

        post("/admins") {
            call.requireAdminSuper("admins") ?: return@post
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val username = b.str("username")?.trim().orEmpty()
            val password = b.str("password").orEmpty()
            val name = b.str("name")?.trim().orEmpty()
            if (username.isEmpty()) return@post call.badRequest("用户名不能为空")
            if (password.length < 8) return@post call.badRequest("密码至少 8 位")
            if (name.isEmpty()) return@post call.badRequest("姓名不能为空")
            if (Db.count("SELECT COUNT(*) FROM admin_user WHERE username=?", username) > 0L) {
                return@post call.badRequest("用户名已存在")
            }
            val orgIds = stringList(b["orgIds"]).distinct()
            if (!orgsExist(orgIds)) return@post call.badRequest("组织不存在")
            val modules = sanitizeModules(stringList(b["modules"]))
            val status = b.str("status")?.trim()?.takeIf { it in setOf("active", "disabled") } ?: "active"
            val id = Db.uuid()
            Db.exec(
                "INSERT INTO admin_user(id,username,password_hash,name,role,status,is_super,created_at) VALUES(?,?,?,?,?,?,?,?)",
                id, username, Security.hash(password), name, "admin", status, false, Db.now()
            )
            saveAdminBindings(id, orgIds, modules)
            call.ok("id" to id, "message" to "已创建管理员")
        }

        put("/admins/{id}") {
            val operator = call.requireAdminSuper("admins") ?: return@put
            val id = call.parameters["id"] ?: return@put call.badRequest("缺少管理员 ID")
            val current = Db.one("SELECT is_super FROM admin_user WHERE id=?", id) { it.getBoolean(1) }
                ?: return@put call.notFound("管理员不存在")
            val b = call.bodyJson() ?: return@put call.badRequest("请求体格式错误")
            val isSuperBody = b.bool("isSuper")
            if (isSuperBody == false && current &&
                Db.count("SELECT COUNT(*) FROM admin_user WHERE is_super=TRUE") <= 1L
            ) {
                return@put call.badRequest("不能取消最后一个超级管理员")
            }
            val newStatus = b.str("status")?.trim()?.takeIf { it in setOf("active", "disabled") }
            if (newStatus == "disabled" && id == operator) return@put call.badRequest("不能禁用当前登录账号")
            b.str("name")?.trim()?.takeIf { it.isNotEmpty() }?.let {
                Db.exec("UPDATE admin_user SET name=? WHERE id=?", it, id)
            }
            if (newStatus != null) Db.exec("UPDATE admin_user SET status=? WHERE id=?", newStatus, id)
            b.str("password")?.takeIf { it.isNotBlank() }?.let { pw ->
                if (pw.length < 8) return@put call.badRequest("密码至少 8 位")
                Db.exec("UPDATE admin_user SET password_hash=? WHERE id=?", Security.hash(pw), id)
            }
            if (b.containsKey("orgIds")) {
                val orgIds = stringList(b["orgIds"]).distinct()
                if (!orgsExist(orgIds)) return@put call.badRequest("组织不存在")
                Db.exec("DELETE FROM admin_org WHERE admin_id=?", id)
                orgIds.forEach {
                    Db.exec("INSERT INTO admin_org(admin_id,org_id) VALUES(?,?) ON CONFLICT DO NOTHING", id, it)
                }
            }
            if (b.containsKey("modules")) {
                val modules = sanitizeModules(stringList(b["modules"]))
                Db.exec("DELETE FROM admin_module WHERE admin_id=?", id)
                modules.forEach {
                    Db.exec("INSERT INTO admin_module(admin_id,module) VALUES(?,?) ON CONFLICT DO NOTHING", id, it)
                }
            }
            if (isSuperBody != null) {
                Db.exec(
                    "UPDATE admin_user SET is_super=?, role=? WHERE id=?",
                    isSuperBody, if (isSuperBody) "superadmin" else "admin", id
                )
            }
            call.ok("message" to "已更新")
        }

        delete("/admins/{id}") {
            val operator = call.requireAdminSuper("admins") ?: return@delete
            val id = call.parameters["id"] ?: return@delete call.badRequest("缺少管理员 ID")
            if (id == operator) return@delete call.badRequest("不能删除当前登录账号")
            val targetSuper = Db.one("SELECT is_super FROM admin_user WHERE id=?", id) { it.getBoolean(1) }
                ?: return@delete call.notFound("管理员不存在")
            if (targetSuper && Db.count("SELECT COUNT(*) FROM admin_user WHERE is_super=TRUE") <= 1L) {
                return@delete call.badRequest("不能删除最后一个超级管理员")
            }
            Db.exec("DELETE FROM admin_org WHERE admin_id=?", id)
            Db.exec("DELETE FROM admin_module WHERE admin_id=?", id)
            Db.exec("DELETE FROM admin_user WHERE id=?", id)
            call.ok("message" to "已删除")
        }

        // ---------------------------------------------------------- 智能体客户端
        get("/devices") {
            call.requireAdmin("devices") ?: return@get
            val (page, size) = queryPage(call)
            val keyword = call.q("keyword")
            val status = call.q("status")
            val where = StringBuilder(" WHERE 1=1")
            val args = mutableListOf<Any?>()
            if (keyword.isNotBlank()) {
                where.append(" AND (d.name LIKE ? OR d.device_id LIKE ? OR u.phone LIKE ? OR u.nickname LIKE ?)")
                repeat(4) { args.add("%$keyword%") }
            }
            if (status.isNotBlank()) { where.append(" AND d.status = ?"); args.add(status) }
            val total = Db.count("SELECT COUNT(*) FROM device d LEFT JOIN app_user u ON u.id=d.user_id$where", *args.toTypedArray())
            val rows = Db.list(
                "SELECT d.id,d.device_id,d.name,d.platform,d.app_version,d.status,d.enabled,d.last_seen,d.created_at," +
                    "u.phone,u.nickname FROM device d LEFT JOIN app_user u ON u.id=d.user_id$where" +
                    " ORDER BY d.created_at DESC LIMIT ? OFFSET ?",
                *args.toTypedArray(), size, (page - 1) * size
            ) { rs ->
                val devId = rs.getString(2)
                val realStatus = if (GatewayHub.isOnline(devId)) "online" else "offline"
                obj(
                    "id" to rs.getString(1), "deviceId" to devId, "name" to rs.getString(3),
                    "platform" to rs.getString(4), "appVersion" to rs.getString(5),
                    "status" to realStatus, "enabled" to rs.getBoolean(7),
                    "lastSeen" to (rs.getObject(8) as? Long), "lastOnlineAt" to (rs.getObject(8) as? Long), "createdAt" to rs.getLong(9),
                    "userPhone" to rs.getString(10), "userNickname" to rs.getString(11)
                )
            }
            call.respond(paged(rows, total, page, size))
        }

        put("/devices/{id}") {
            call.requireAdmin("devices") ?: return@put
            val id = call.parameters["id"] ?: return@put call.badRequest("缺少设备 ID")
            val body = call.bodyJson() ?: return@put call.badRequest("请求体格式错误")
            body.str("name")?.trim()?.takeIf { it.isNotEmpty() }?.let {
                Db.exec("UPDATE device SET name=? WHERE id=?", it, id)
            }
            body.bool("enabled")?.let { Db.exec("UPDATE device SET enabled=? WHERE id=?", it, id) }
            call.ok("message" to "已更新")
        }

        delete("/devices/{id}") {
            call.requireAdmin("devices") ?: return@delete
            val id = call.parameters["id"] ?: return@delete call.badRequest("缺少设备 ID")
            Db.exec("DELETE FROM device WHERE id=?", id)
            call.ok("message" to "已删除")
        }

        // ---------------------------------------------------------- 任务
        get("/tasks") {
            call.requireAdmin("tasks") ?: return@get
            val (page, size) = queryPage(call)
            val keyword = call.q("keyword")
            val status = call.q("status")
            val where = StringBuilder(" WHERE 1=1")
            val args = mutableListOf<Any?>()
            if (keyword.isNotBlank()) {
                where.append(" AND (t.title LIKE ? OR t.prompt LIKE ? OR d.name LIKE ? OR t.device_id LIKE ? OR u.phone LIKE ? OR u.nickname LIKE ?)")
                repeat(6) { args.add("%$keyword%") }
            }
            if (status.isNotBlank()) {
                where.append(" AND LOWER(t.status)=LOWER(?)")
                args.add(
                    when (status.trim().lowercase()) {
                        "pending" -> "Pending"
                        "running" -> "Running"
                        "waiting", "waitingapproval", "waiting_approval" -> "WaitingApproval"
                        "completed" -> "Completed"
                        "failed" -> "Failed"
                        "cancelled", "canceled", "stopped" -> "Cancelled"
                        else -> status.trim()
                    }
                )
            }
            val total = Db.count(
                "SELECT COUNT(*) FROM task t LEFT JOIN app_user u ON u.id=t.user_id LEFT JOIN device d ON d.device_id=t.device_id$where",
                *args.toTypedArray()
            )
            val rows = Db.list(
                "SELECT t.id,t.title,t.status,t.model,t.pinned,t.artifacts_json,t.created_at,t.updated_at,t.source," +
                    "u.phone,u.nickname,d.name,t.device_id FROM task t" +
                    " LEFT JOIN app_user u ON u.id=t.user_id LEFT JOIN device d ON d.device_id=t.device_id$where" +
                    " ORDER BY t.updated_at DESC LIMIT ? OFFSET ?",
                *args.toTypedArray(), size, (page - 1) * size
            ) {
                val arts = artifactsOf(it.getString(6))
                obj(
                    "id" to it.getString(1), "title" to it.getString(2), "status" to it.getString(3),
                    "model" to it.getString(4), "pinned" to it.getBoolean(5),
                    "artifacts" to arts,
                    "artifactTags" to artifactTags(arts),
                    "createdAt" to it.getLong(7), "updatedAt" to it.getLong(8), "source" to it.getString(9),
                    "userPhone" to it.getString(10), "userNickname" to it.getString(11),
                    "deviceName" to it.getString(12), "deviceId" to it.getString(13)
                )
            }
            call.respond(paged(rows, total, page, size))
        }

        get("/tasks/{id}") {
            call.requireAdmin("tasks") ?: return@get
            val id = call.parameters["id"] ?: return@get call.badRequest("缺少任务 ID")
            val task = Db.one(
                "SELECT t.id,t.title,t.prompt,t.status,t.model,t.pinned,t.artifacts_json,t.created_at,t.updated_at,t.source," +
                    "u.phone,u.nickname,d.name,t.device_id FROM task t" +
                    " LEFT JOIN app_user u ON u.id=t.user_id LEFT JOIN device d ON d.device_id=t.device_id WHERE t.id=?",
                id
            ) {
                val arts = artifactsOf(it.getString(7))
                obj(
                    "id" to it.getString(1), "title" to it.getString(2), "prompt" to it.getString(3),
                    "status" to it.getString(4), "model" to it.getString(5), "pinned" to it.getBoolean(6),
                    "artifacts" to arts, "artifactTags" to artifactTags(arts),
                    "createdAt" to it.getLong(8), "updatedAt" to it.getLong(9), "source" to it.getString(10),
                    "userPhone" to it.getString(11), "userNickname" to it.getString(12),
                    "deviceName" to it.getString(13), "deviceId" to it.getString(14)
                )
            } ?: return@get call.notFound("任务不存在")
            val messages = Db.list(
                "SELECT id,role,content,created_at FROM message WHERE task_id=? ORDER BY created_at ASC", id
            ) {
                obj(
                    "id" to it.getString(1), "role" to it.getString(2), "content" to it.getString(3),
                    "createdAt" to it.getLong(4)
                )
            }
            // 前端按扁平结构消费；保留 task 全字段并补充消息列表。
            val flat = buildJsonObject {
                task.forEach { (k, v) -> put(k, v) }
                put("messages", arr(messages))
            }
            call.respond(flat)
        }

        post("/tasks/{id}/stop") {
            call.requireAdmin("tasks") ?: return@post
            val id = call.parameters["id"] ?: return@post call.badRequest("缺少任务 ID")
            val row = Db.one("SELECT user_id, device_id FROM task WHERE id=?", id) { it.getString(1) to it.getString(2) }
                ?: return@post call.notFound("任务不存在")
            val cmd = buildJsonObject {
                put("type", "command")
                put("command", buildJsonObject {
                    put("action", "task.stop")
                    put("taskId", id)
                })
            }
            if (row.second != null) GatewayHub.enqueue(row.second!!, row.first, id, cmd)
            Db.exec("UPDATE task SET status='Cancelled', updated_at=? WHERE id=?", Db.now(), id)
            call.ok("message" to "停止指令已下发")
        }

        get("/tasks/{id}/artifacts/{index}/download") {
            call.requireAdmin("tasks") ?: return@get
            val id = call.parameters["id"] ?: return@get call.badRequest("缺少任务 ID")
            val index = call.parameters["index"]?.toIntOrNull() ?: return@get call.badRequest("缺少交付物序号")
            val json = Db.one("SELECT artifacts_json FROM task WHERE id=?", id) { it.getString(1) }
                ?: return@get call.notFound("任务不存在")
            ArtifactStore.ensureBlobsForTask(id, json)
            val arr = runCatching { J.parseToJsonElement(json ?: "[]") as? JsonArray }.getOrNull()
                ?: return@get call.notFound("交付物不存在")
            val artifact = arr.getOrNull(index) as? JsonObject ?: return@get call.notFound("交付物不存在")
            val name = artifact.str("name")?.takeIf { it.isNotBlank() } ?: return@get call.notFound("交付物缺少文件名")
            val (bytes, mime) = ArtifactStore.load(id, name) ?: return@get call.notFound("交付物文件不存在")
            val owner = Db.one("SELECT user_id, device_id FROM task WHERE id=?", id) { it.getString(1) to it.getString(2) }
            AuditLog.record(owner?.first, owner?.second, id, "download", "下载交付物", name, "运营后台下载", createdAt = Db.now())
            val encoded = java.net.URLEncoder.encode(name, "UTF-8").replace("+", "%20")
            call.response.header(
                HttpHeaders.ContentDisposition,
                "attachment; filename=\"artifact-$index\"; filename*=UTF-8''$encoded"
            )
            call.respondBytes(bytes, ContentType.parse(mime))
        }

        // ---------------------------------------------------------- 通知
        get("/notifications") {
            call.requireAdmin("notifications") ?: return@get
            val (page, size) = queryPage(call)
            val total = Db.count("SELECT COUNT(*) FROM notification")
            val rows = Db.list(
                "SELECT n.id,n.title,n.content,n.type,n.channel,n.status,n.created_at,u.phone,u.nickname" +
                    " FROM notification n LEFT JOIN app_user u ON u.id=n.user_id ORDER BY n.created_at DESC LIMIT ? OFFSET ?",
                size, (page - 1) * size
            ) {
                obj(
                    "id" to it.getString(1), "title" to it.getString(2), "content" to it.getString(3),
                    "type" to it.getString(4), "channel" to it.getString(5), "status" to it.getString(6),
                    "createdAt" to it.getLong(7), "userPhone" to it.getString(8), "userNickname" to it.getString(9)
                )
            }
            call.respond(paged(rows, total, page, size))
        }

        post("/notifications") {
            call.requireAdmin("notifications") ?: return@post
            val body = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val title = body.str("title")?.trim().orEmpty()
            val content = body.str("content")?.trim().orEmpty()
            if (title.isEmpty() || content.isEmpty()) return@post call.badRequest("标题与内容不能为空")
            val scope = body.str("scope") ?: "all"
            val phoneList: List<String> = when (val p = body["phones"]) {
                is JsonArray -> p.mapNotNull { it.jsonPrimitive.contentOrNull }
                is JsonPrimitive -> p.contentOrNull.orEmpty().split(',', '，', ' ', ';', '\n')
                else -> body.str("phones")?.split(',', '，', ' ', ';', '\n') ?: emptyList()
            }.map { it.trim() }.filter { it.isNotEmpty() }
            val userIds = when (scope) {
                "specific" -> {
                    val fromPhones = phoneList.mapNotNull { phone ->
                        Db.one("SELECT id FROM app_user WHERE phone=?", phone) { it.getString(1) }
                    }
                    val fromIds = (body["userIds"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
                    (fromPhones + fromIds).distinct()
                }
                "online" -> Db.list(
                    "SELECT DISTINCT user_id FROM device WHERE status='online'"
                ) { it.getString(1) }
                else -> Db.list("SELECT id FROM app_user WHERE status='active'") { it.getString(1) }
            }
            if (userIds.isEmpty()) return@post call.badRequest("未找到匹配的用户，请检查手机号")
            userIds.forEach { uid ->
                Notifier.create(uid, title, content, "ops", "ops")
            }
            call.ok("message" to "已发送给 ${userIds.size} 位用户", "count" to userIds.size)
        }

        // ---------------------------------------------------------- 文档中心
        get("/documents") {
            val adminId = call.requireAdmin("documents") ?: return@get
            val scope = adminScopeOrgIds(adminId)
            val where = StringBuilder(" WHERE 1=1")
            val args = mutableListOf<Any?>()
            // 非超管：仅可见「自己组织范围内 + 公共」的资源
            if (scope != null) {
                val (clause, clauseArgs) = orgScopeClause("d.org_id", scope)
                where.append(" AND ").append(clause)
                args.addAll(clauseArgs)
            }
            val orgFilter = call.q("orgId").trim()
            if (orgFilter.isNotEmpty()) {
                if (orgFilter == "none" || orgFilter == "public") {
                    where.append(" AND d.org_id IS NULL")
                } else {
                    where.append(" AND d.org_id = ?")
                    args.add(orgFilter)
                }
            }
            val rows = Db.list(
                "SELECT d.id,d.title,d.category,d.summary,d.tags,d.status,d.current_version,d.updated_at," +
                    " (SELECT COUNT(*) FROM doc_version v WHERE v.doc_id=d.id) AS version_count," +
                    " d.org_id, o.name" +
                    " FROM doc d LEFT JOIN org_node o ON o.id=d.org_id$where ORDER BY d.updated_at DESC",
                *args.toTypedArray()
            ) {
                obj(
                    "id" to it.getString(1), "title" to it.getString(2), "category" to it.getString(3),
                    "summary" to (it.getString(4) ?: ""), "tags" to (it.getString(5) ?: ""),
                    "status" to it.getString(6), "currentVersion" to (it.getString(7) ?: ""),
                    "updatedAt" to it.getLong(8), "versionCount" to it.getInt(9),
                    "orgId" to it.getString(10), "orgName" to (it.getString(11) ?: "")
                )
            }
            call.respond(arr(rows))
        }

        post("/documents") {
            val adminId = call.requireAdmin("documents") ?: return@post
            val scope = adminScopeOrgIds(adminId)
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val fileName = b.str("fileName")?.trim().orEmpty()
            val mime = b.str("mime")?.trim().orEmpty()
            val contentBase64 = b.str("contentBase64").orEmpty()
            if (fileName.isEmpty() || contentBase64.isEmpty()) return@post call.badRequest("缺少文件")
            val bytes = runCatching { java.util.Base64.getDecoder().decode(contentBase64) }
                .getOrElse { return@post call.badRequest("文件内容不是合法 Base64") }
            val markdown = runCatching { DocsService.convertToMarkdown(fileName, mime, bytes) }
                .getOrElse { return@post call.badRequest(it.message ?: "文档转换失败") }
            val sections = DocsService.sectionize(markdown)
            if (sections.isEmpty()) return@post call.badRequest("文档内容为空或无法切分")
            val autoSummary = b.str("summary")?.trim()?.takeIf { it.isNotEmpty() }
                ?: DocsService.summaryOf(markdown)
            val version = b.str("version")?.trim()?.takeIf { it.isNotEmpty() } ?: "v1.0"
            val docIdIn = b.str("docId")?.trim()?.takeIf { it.isNotEmpty() }
            val now = Db.now()
            val hasOrgField = b.containsKey("orgId")
            val orgDecision = if (hasOrgField) resolveOrgTarget(b.str("orgId"), scope) else OrgDecision(true, null)
            if (!orgDecision.ok) return@post call.forbidden("组织不存在或无权在该组织下维护资源")
            val targetOrgId = orgDecision.orgId
            val docId: String
            if (docIdIn == null) {
                docId = Db.uuid()
                val title = b.str("title")?.trim()?.takeIf { it.isNotEmpty() } ?: fileName.substringBeforeLast('.')
                val category = b.str("category")?.trim()?.takeIf { it.isNotEmpty() } ?: "未分类"
                if (scope != null && targetOrgId == null) {
                    return@post call.forbidden("请选择所属组织（公共资源仅超级管理员可维护）")
                }
                Db.exec(
                    "INSERT INTO doc(id,title,category,summary,tags,status,current_version,created_at,updated_at,org_id) VALUES(?,?,?,?,?,?,?,?,?,?)",
                    docId, title.take(300), category.take(100), autoSummary, b.str("tags").orEmpty(),
                    "draft", null, now, now, targetOrgId
                )
            } else {
                val exists = Db.count("SELECT COUNT(*) FROM doc WHERE id=?", docIdIn) > 0L
                if (!exists) return@post call.notFound("文档不存在")
                if (!resourceWritable("doc", docIdIn, scope)) return@post call.forbidden("无权操作该组织下的资源")
                docId = docIdIn
                if (hasOrgField) Db.exec("UPDATE doc SET org_id=? WHERE id=?", targetOrgId, docId)
                b.str("title")?.trim()?.takeIf { it.isNotEmpty() }?.let { Db.exec("UPDATE doc SET title=? WHERE id=?", it, docId) }
                b.str("category")?.trim()?.takeIf { it.isNotEmpty() }?.let { Db.exec("UPDATE doc SET category=? WHERE id=?", it, docId) }
                Db.exec("UPDATE doc SET updated_at=? WHERE id=?", now, docId)
            }
            val versionId = Db.uuid()
            Db.exec(
                "INSERT INTO doc_version(id,doc_id,version,markdown,summary,source_name,source_mime,status,created_at) VALUES(?,?,?,?,?,?,?,?,?)",
                versionId, docId, version, markdown, autoSummary, fileName.take(300), mime.take(128), "draft", now
            )
            Db.tx { c ->
                c.prepareStatement("INSERT INTO doc_section(id,doc_id,version_id,anchor,heading_path,ord,content,summary,tokens) VALUES(?,?,?,?,?,?,?,?,?)").use { ps ->
                    sections.forEachIndexed { index, sec ->
                        ps.setString(1, Db.uuid())
                        ps.setString(2, docId)
                        ps.setString(3, versionId)
                        ps.setString(4, sec.anchor)
                        ps.setString(5, sec.headingPath.take(1000))
                        ps.setInt(6, index)
                        ps.setString(7, sec.content)
                        ps.setString(8, sec.summary)
                        ps.setInt(9, sec.tokens)
                        ps.executeUpdate()
                    }
                }
            }
            call.respond(
                obj(
                    "docId" to docId, "versionId" to versionId, "version" to version,
                    "summary" to autoSummary, "sectionCount" to sections.size,
                    "markdownPreview" to markdown.take(2000),
                    "sections" to arr(sections.map { obj("anchor" to it.anchor, "headingPath" to it.headingPath, "summary" to it.summary) })
                )
            )
        }

        get("/documents/{id}") {
            val adminId = call.requireAdmin("documents") ?: return@get
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@get call.badRequest("缺少 ID")
            if (!resourceVisible("doc", id, scope)) return@get call.forbidden("无权访问该组织下的资源")
            val doc = Db.one(
                "SELECT d.id,d.title,d.category,d.summary,d.tags,d.status,d.current_version,d.created_at,d.updated_at,d.org_id,o.name" +
                    " FROM doc d LEFT JOIN org_node o ON o.id=d.org_id WHERE d.id=?", id
            ) {
                obj(
                    "id" to it.getString(1), "title" to it.getString(2), "category" to it.getString(3),
                    "summary" to (it.getString(4) ?: ""), "tags" to (it.getString(5) ?: ""),
                    "status" to it.getString(6), "currentVersion" to (it.getString(7) ?: ""),
                    "createdAt" to it.getLong(8), "updatedAt" to it.getLong(9),
                    "orgId" to it.getString(10), "orgName" to (it.getString(11) ?: "")
                )
            } ?: return@get call.notFound("文档不存在")
            val versions = Db.list(
                "SELECT id,version,status,summary,source_name,published_at,created_at,(SELECT COUNT(*) FROM doc_section s WHERE s.version_id=doc_version.id) FROM doc_version WHERE doc_id=? ORDER BY created_at DESC",
                id
            ) {
                obj(
                    "id" to it.getString(1), "version" to it.getString(2), "status" to it.getString(3),
                    "summary" to (it.getString(4) ?: ""), "sourceName" to (it.getString(5) ?: ""),
                    "publishedAt" to (it.getObject(6) as? Long), "createdAt" to it.getLong(7),
                    "sectionCount" to it.getInt(8)
                )
            }
            val versionId = call.q("versionId").ifBlank {
                versions.firstOrNull()?.let { (it as kotlinx.serialization.json.JsonObject)["id"]?.toString()?.trim('"') } ?: ""
            }
            val sections = if (versionId.isBlank()) emptyList() else Db.list(
                "SELECT id,anchor,heading_path,ord,summary,left(content,400),tokens FROM doc_section WHERE version_id=? ORDER BY ord",
                versionId
            ) {
                obj(
                    "id" to it.getString(1), "anchor" to it.getString(2), "headingPath" to it.getString(3),
                    "ord" to it.getInt(4), "summary" to (it.getString(5) ?: ""),
                    "preview" to (it.getString(6) ?: ""), "tokens" to it.getInt(7)
                )
            }
            call.respond(obj("doc" to doc, "versions" to arr(versions), "sections" to arr(sections), "versionId" to versionId))
        }

        put("/documents/{id}") {
            val adminId = call.requireAdmin("documents") ?: return@put
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@put call.badRequest("缺少 ID")
            if (!resourceWritable("doc", id, scope)) return@put call.forbidden("无权操作该组织下的资源")
            val b = call.bodyJson() ?: return@put call.badRequest("请求体格式错误")
            if (b.containsKey("orgId")) {
                val decision = resolveOrgTarget(b.str("orgId"), scope)
                if (!decision.ok) return@put call.forbidden("组织不存在或无权在该组织下维护资源")
                Db.exec("UPDATE doc SET org_id=? WHERE id=?", decision.orgId, id)
            }
            b.str("title")?.trim()?.takeIf { it.isNotEmpty() }?.let { Db.exec("UPDATE doc SET title=? WHERE id=?", it.take(300), id) }
            b.str("category")?.trim()?.takeIf { it.isNotEmpty() }?.let { Db.exec("UPDATE doc SET category=? WHERE id=?", it.take(100), id) }
            b.str("summary")?.let { Db.exec("UPDATE doc SET summary=? WHERE id=?", it, id) }
            b.str("tags")?.let { Db.exec("UPDATE doc SET tags=? WHERE id=?", it, id) }
            Db.exec("UPDATE doc SET updated_at=? WHERE id=?", Db.now(), id)
            call.ok("message" to "已更新")
        }

        put("/documents/{id}/versions/{vid}") {
            val adminId = call.requireAdmin("documents") ?: return@put
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@put call.badRequest("缺少文档 ID")
            if (!resourceWritable("doc", id, scope)) return@put call.forbidden("无权操作该组织下的资源")
            val vid = call.parameters["vid"] ?: return@put call.badRequest("缺少版本 ID")
            val b = call.bodyJson() ?: return@put call.badRequest("请求体格式错误")
            b.str("summary")?.let { Db.exec("UPDATE doc_version SET summary=? WHERE id=? AND doc_id=?", it, vid, id) }
            Db.exec("UPDATE doc SET updated_at=? WHERE id=?", Db.now(), id)
            call.ok("message" to "已更新")
        }

        post("/documents/{id}/publish") {
            val adminId = call.requireAdmin("documents") ?: return@post
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@post call.badRequest("缺少 ID")
            if (!resourceWritable("doc", id, scope)) return@post call.forbidden("无权操作该组织下的资源")
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val versionId = b.str("versionId")?.trim().orEmpty()
            val ver = if (versionId.isNotEmpty()) {
                Db.one("SELECT version,summary FROM doc_version WHERE id=? AND doc_id=?", versionId, id) { it.getString(1) to (it.getString(2) ?: "") }
                    ?: return@post call.notFound("版本不存在")
            } else {
                Db.one("SELECT version,summary FROM doc_version WHERE doc_id=? ORDER BY created_at DESC LIMIT 1", id) { it.getString(1) to (it.getString(2) ?: "") }
                    ?: return@post call.notFound("文档还没有版本")
            }
            val now = Db.now()
            if (versionId.isNotEmpty()) {
                Db.exec("UPDATE doc_version SET status='published', published_at=? WHERE id=?", now, versionId)
                Db.exec("UPDATE doc_version SET status='deprecated' WHERE doc_id=? AND id<>? AND status='published'", id, versionId)
            } else {
                Db.exec("UPDATE doc_version SET status='published', published_at=? WHERE doc_id=? AND version=?", now, id, ver.first)
            }
            val currentSummary = Db.one("SELECT NULLIF(summary,'') FROM doc WHERE id=?", id) { it.getString(1) }
            Db.exec(
                "UPDATE doc SET status='published', current_version=?, summary=COALESCE(?, summary), updated_at=? WHERE id=?",
                ver.first, currentSummary ?: ver.second, now, id
            )
            call.ok("message" to "已发布", "version" to ver.first)
        }

        delete("/documents/{id}") {
            val adminId = call.requireAdmin("documents") ?: return@delete
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@delete call.badRequest("缺少 ID")
            if (!resourceWritable("doc", id, scope)) return@delete call.forbidden("无权操作该组织下的资源")
            Db.exec("DELETE FROM doc_section WHERE doc_id=?", id)
            Db.exec("DELETE FROM doc_version WHERE doc_id=?", id)
            Db.exec("DELETE FROM doc WHERE id=?", id)
            call.ok("message" to "已删除")
        }

        // ---------------------------------------------------------- 版本升级
        get("/app-releases") {
            call.requireAdmin("releases") ?: return@get
            val rows = Db.list(
                "SELECT id,platform,version,download_url,notes,enabled,created_at,updated_at FROM app_release ORDER BY platform ASC, updated_at DESC"
            ) {
                obj(
                    "id" to it.getString(1), "platform" to it.getString(2), "version" to it.getString(3),
                    "downloadUrl" to it.getString(4), "notes" to (it.getString(5) ?: ""),
                    "enabled" to it.getBoolean(6), "createdAt" to it.getLong(7), "updatedAt" to it.getLong(8)
                )
            }
            call.respond(arr(rows))
        }

        post("/app-releases") {
            call.requireAdmin("releases") ?: return@post
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val platform = b.str("platform")?.trim()?.lowercase().orEmpty()
            val version = b.str("version")?.trim().orEmpty()
            val downloadUrl = b.str("downloadUrl")?.trim().orEmpty()
            if (platform !in setOf("macos", "windows", "ubuntu", "kylin")) return@post call.badRequest("平台不合法（macos/windows/ubuntu/kylin）")
            if (version.isEmpty() || downloadUrl.isEmpty()) return@post call.badRequest("版本号与下载地址不能为空")
            Db.exec(
                "INSERT INTO app_release(id,platform,version,download_url,notes,enabled,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?)",
                Db.uuid(), platform, version, downloadUrl, b.str("notes").orEmpty(), b.bool("enabled") ?: true, Db.now(), Db.now()
            )
            call.ok("message" to "已创建")
        }

        put("/app-releases/{id}") {
            call.requireAdmin("releases") ?: return@put
            val id = call.parameters["id"] ?: return@put call.badRequest("缺少 ID")
            val b = call.bodyJson() ?: return@put call.badRequest("请求体格式错误")
            b.str("platform")?.trim()?.lowercase()?.let { p ->
                if (p !in setOf("macos", "windows", "ubuntu", "kylin")) return@put call.badRequest("平台不合法")
                Db.exec("UPDATE app_release SET platform=? WHERE id=?", p, id)
            }
            b.str("version")?.trim()?.takeIf { it.isNotEmpty() }?.let { Db.exec("UPDATE app_release SET version=? WHERE id=?", it, id) }
            b.str("downloadUrl")?.trim()?.takeIf { it.isNotEmpty() }?.let { Db.exec("UPDATE app_release SET download_url=? WHERE id=?", it, id) }
            b.str("notes")?.let { Db.exec("UPDATE app_release SET notes=? WHERE id=?", it, id) }
            b.bool("enabled")?.let { Db.exec("UPDATE app_release SET enabled=? WHERE id=?", it, id) }
            Db.exec("UPDATE app_release SET updated_at=? WHERE id=?", Db.now(), id)
            call.ok("message" to "已更新")
        }

        delete("/app-releases/{id}") {
            call.requireAdmin("releases") ?: return@delete
            call.parameters["id"]?.let { Db.exec("DELETE FROM app_release WHERE id=?", it) }
            call.ok("message" to "已删除")
        }

        // ---------------------------------------------------------- 模型预设
        get("/model-presets") {
            call.requireAdmin("models") ?: return@get
            val rows = Db.list(
                "SELECT id,provider,name,base_url,default_model,api_key_mask,enabled,created_at,(api_key_enc IS NOT NULL) FROM model_preset ORDER BY created_at ASC"
            ) {
                obj(
                    "id" to it.getString(1), "provider" to it.getString(2), "name" to it.getString(3),
                    "baseUrl" to it.getString(4), "defaultModel" to it.getString(5),
                    "apiKeyMask" to it.getString(6), "apiKey" to it.getString(6),
                    "enabled" to it.getBoolean(7), "createdAt" to it.getLong(8),
                    "hasApiKey" to it.getBoolean(9)
                )
            }
            call.respond(arr(rows))
        }

        post("/model-presets") {
            call.requireAdmin("models") ?: return@post
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val provider = b.str("provider")?.trim().orEmpty()
            if (provider.isEmpty()) return@post call.badRequest("提供商不能为空")
            val apiKey = b.str("apiKey").orEmpty()
            Db.exec(
                "INSERT INTO model_preset(id,provider,name,base_url,default_model,api_key_mask,api_key_enc,enabled,created_at) VALUES(?,?,?,?,?,?,?,?,?)",
                Db.uuid(), provider, b.str("name")?.trim().orEmpty().ifEmpty { provider },
                b.str("baseUrl").orEmpty(), b.str("defaultModel").orEmpty(), maskSecret(apiKey),
                Crypto.encrypt(apiKey.takeIf { it.isNotBlank() }), b.bool("enabled") ?: true, Db.now()
            )
            call.ok("message" to "已创建")
        }

        put("/model-presets/{id}") {
            call.requireAdmin("models") ?: return@put
            val id = call.parameters["id"] ?: return@put call.badRequest("缺少 ID")
            val b = call.bodyJson() ?: return@put call.badRequest("请求体格式错误")
            b.str("provider")?.let { Db.exec("UPDATE model_preset SET provider=? WHERE id=?", it, id) }
            b.str("name")?.let { Db.exec("UPDATE model_preset SET name=? WHERE id=?", it, id) }
            b.str("baseUrl")?.let { Db.exec("UPDATE model_preset SET base_url=? WHERE id=?", it, id) }
            b.str("defaultModel")?.let { Db.exec("UPDATE model_preset SET default_model=? WHERE id=?", it, id) }
            b.str("apiKey")?.takeIf { it.isNotBlank() && it != "******" }?.let {
                Db.exec("UPDATE model_preset SET api_key_mask=?, api_key_enc=? WHERE id=?", maskSecret(it), Crypto.encrypt(it), id)
            }
            b.bool("enabled")?.let { Db.exec("UPDATE model_preset SET enabled=? WHERE id=?", it, id) }
            call.ok("message" to "已更新")
        }

        delete("/model-presets/{id}") {
            call.requireAdmin("models") ?: return@delete
            call.parameters["id"]?.let { Db.exec("DELETE FROM model_preset WHERE id=?", it) }
            call.ok("message" to "已删除")
        }

        // ---------------------------------------------------------- 外部 API 集成
        get("/api-connectors") {
            val adminId = call.requireAdmin("api") ?: return@get
            val scope = adminScopeOrgIds(adminId)
            val where = StringBuilder(" WHERE 1=1")
            val args = mutableListOf<Any?>()
            // 非超管：仅可见「自己组织范围内 + 公共」的资源
            if (scope != null) {
                val (clause, clauseArgs) = orgScopeClause("c.org_id", scope)
                where.append(" AND ").append(clause)
                args.addAll(clauseArgs)
            }
            val orgFilter = call.q("orgId").trim()
            if (orgFilter.isNotEmpty()) {
                if (orgFilter == "none" || orgFilter == "public") where.append(" AND c.org_id IS NULL")
                else { where.append(" AND c.org_id = ?"); args.add(orgFilter) }
            }
            call.respond(arr(Db.list(
                "SELECT c.id,c.name,c.base_url,c.auth_type,c.auth_mask,c.endpoints,c.enabled,c.created_at," +
                    " (c.auth_config_enc IS NOT NULL), c.org_id, o.name" +
                    " FROM api_connector c LEFT JOIN org_node o ON o.id=c.org_id$where ORDER BY c.created_at DESC",
                *args.toTypedArray()
            ) {
                obj(
                    "id" to it.getString(1), "name" to it.getString(2), "baseUrl" to it.getString(3),
                    "authType" to it.getString(4), "authMask" to it.getString(5),
                    "authConfig" to it.getString(5),
                    "endpoints" to (it.getString(6) ?: "[]"), "enabled" to it.getBoolean(7),
                    "createdAt" to it.getLong(8), "hasAuthConfig" to it.getBoolean(9),
                    "orgId" to it.getString(10), "orgName" to (it.getString(11) ?: "")
                )
            }))
        }

        post("/api-connectors") {
            val adminId = call.requireAdmin("api") ?: return@post
            val scope = adminScopeOrgIds(adminId)
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val name = b.str("name")?.trim().orEmpty()
            val baseUrl = b.str("baseUrl")?.trim().orEmpty()
            if (name.isEmpty() || baseUrl.isEmpty()) return@post call.badRequest("名称与 Base URL 不能为空")
            val decision = resolveOrgTarget(b.str("orgId"), scope)
            if (!decision.ok) return@post call.forbidden("组织不存在或无权在该组织下维护资源")
            if (scope != null && decision.orgId == null) {
                return@post call.forbidden("请选择所属组织（公共资源仅超级管理员可维护）")
            }
            val authCfg = b.str("authConfig").orEmpty()
            Db.exec(
                "INSERT INTO api_connector(id,name,base_url,auth_type,auth_mask,auth_config_enc,endpoints,enabled,created_at,org_id) VALUES(?,?,?,?,?,?,?,?,?,?)",
                Db.uuid(), name, baseUrl, b.str("authType") ?: "none",
                maskSecret(authCfg), Crypto.encrypt(authCfg.takeIf { it.isNotBlank() }),
                endpointsText(b["endpoints"]), b.bool("enabled") ?: true, Db.now(), decision.orgId
            )
            call.ok("message" to "已创建")
        }

        put("/api-connectors/{id}") {
            val adminId = call.requireAdmin("api") ?: return@put
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@put call.badRequest("缺少 ID")
            if (!resourceWritable("api_connector", id, scope)) return@put call.forbidden("无权操作该组织下的资源")
            val b = call.bodyJson() ?: return@put call.badRequest("请求体格式错误")
            if (b.containsKey("orgId")) {
                val decision = resolveOrgTarget(b.str("orgId"), scope)
                if (!decision.ok) return@put call.forbidden("组织不存在或无权在该组织下维护资源")
                if (scope != null && decision.orgId == null) return@put call.forbidden("公共资源仅超级管理员可维护")
                Db.exec("UPDATE api_connector SET org_id=? WHERE id=?", decision.orgId, id)
            }
            b.str("name")?.let { Db.exec("UPDATE api_connector SET name=? WHERE id=?", it, id) }
            b.str("baseUrl")?.let { Db.exec("UPDATE api_connector SET base_url=? WHERE id=?", it, id) }
            b.str("authType")?.let { Db.exec("UPDATE api_connector SET auth_type=? WHERE id=?", it, id) }
            b.str("authConfig")?.takeIf { it.isNotBlank() && it != "******" }?.let {
                Db.exec("UPDATE api_connector SET auth_mask=?, auth_config_enc=? WHERE id=?", maskSecret(it), Crypto.encrypt(it), id)
            }
            b["endpoints"]?.let {
                Db.exec("UPDATE api_connector SET endpoints=? WHERE id=?", endpointsText(it), id)
            }
            b.bool("enabled")?.let { Db.exec("UPDATE api_connector SET enabled=? WHERE id=?", it, id) }
            call.ok("message" to "已更新")
        }

        delete("/api-connectors/{id}") {
            val adminId = call.requireAdmin("api") ?: return@delete
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@delete call.badRequest("缺少 ID")
            if (!resourceWritable("api_connector", id, scope)) return@delete call.forbidden("无权操作该组织下的资源")
            Db.exec("DELETE FROM api_connector WHERE id=?", id)
            call.ok("message" to "已删除")
        }

        // ---------------------------------------------------------- 数据库集成
        get("/db-templates") {
            val adminId = call.requireAdmin("db") ?: return@get
            val scope = adminScopeOrgIds(adminId)
            val where = StringBuilder(" WHERE 1=1")
            val args = mutableListOf<Any?>()
            // 非超管：仅可见「自己组织范围内 + 公共」的资源
            if (scope != null) {
                val (clause, clauseArgs) = orgScopeClause("t.org_id", scope)
                where.append(" AND ").append(clause)
                args.addAll(clauseArgs)
            }
            val orgFilter = call.q("orgId").trim()
            if (orgFilter.isNotEmpty()) {
                if (orgFilter == "none" || orgFilter == "public") where.append(" AND t.org_id IS NULL")
                else { where.append(" AND t.org_id = ?"); args.add(orgFilter) }
            }
            call.respond(arr(Db.list(
                "SELECT t.id,t.name,t.db_type,t.host,t.port,t.database_name,t.username,t.read_only,t.enabled,t.note,t.created_at," +
                    " t.password_mask,(t.password_enc IS NOT NULL),t.description,t.semantic_json,t.org_id,o.name" +
                    " FROM db_template t LEFT JOIN org_node o ON o.id=t.org_id$where ORDER BY t.created_at DESC",
                *args.toTypedArray()
            ) {
                obj(
                    "id" to it.getString(1), "name" to it.getString(2), "dbType" to it.getString(3),
                    "host" to it.getString(4), "port" to (it.getObject(5) as? Int),
                    "databaseName" to it.getString(6), "username" to it.getString(7),
                    "readOnly" to it.getBoolean(8), "enabled" to it.getBoolean(9),
                    "note" to it.getString(10), "createdAt" to it.getLong(11),
                    "passwordMask" to it.getString(12), "hasPassword" to it.getBoolean(13),
                    "description" to (it.getString(14) ?: ""), "semanticJson" to (it.getString(15) ?: ""),
                    "orgId" to it.getString(16), "orgName" to (it.getString(17) ?: "")
                )
            }))
        }

        post("/db-templates") {
            val adminId = call.requireAdmin("db") ?: return@post
            val scope = adminScopeOrgIds(adminId)
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val name = b.str("name")?.trim().orEmpty()
            val dbType = b.str("dbType")?.trim().orEmpty()
            if (name.isEmpty() || dbType.isEmpty()) return@post call.badRequest("名称与数据库类型不能为空")
            val decision = resolveOrgTarget(b.str("orgId"), scope)
            if (!decision.ok) return@post call.forbidden("组织不存在或无权在该组织下维护资源")
            if (scope != null && decision.orgId == null) {
                return@post call.forbidden("请选择所属组织（公共资源仅超级管理员可维护）")
            }
            val dbPassword = b.str("password").orEmpty()
            Db.exec(
                "INSERT INTO db_template(id,name,db_type,host,port,database_name,username,password_mask,password_enc,read_only,enabled,note,description,semantic_json,created_at,org_id) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                Db.uuid(), name, dbType, b.str("host").orEmpty(), b.int("port") ?: defaultPort(dbType),
                b.str("databaseName").orEmpty(), b.str("username").orEmpty(),
                maskSecret(dbPassword), Crypto.encrypt(dbPassword.takeIf { it.isNotBlank() }),
                b.bool("readOnly") ?: true, b.bool("enabled") ?: true,
                b.str("note").orEmpty(), b.str("description").orEmpty(), b.str("semanticJson").orEmpty(), Db.now(),
                decision.orgId
            )
            call.ok("message" to "已创建")
        }

        put("/db-templates/{id}") {
            val adminId = call.requireAdmin("db") ?: return@put
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@put call.badRequest("缺少 ID")
            if (!resourceWritable("db_template", id, scope)) return@put call.forbidden("无权操作该组织下的资源")
            val b = call.bodyJson() ?: return@put call.badRequest("请求体格式错误")
            if (b.containsKey("orgId")) {
                val decision = resolveOrgTarget(b.str("orgId"), scope)
                if (!decision.ok) return@put call.forbidden("组织不存在或无权在该组织下维护资源")
                if (scope != null && decision.orgId == null) return@put call.forbidden("公共资源仅超级管理员可维护")
                Db.exec("UPDATE db_template SET org_id=? WHERE id=?", decision.orgId, id)
            }
            b.str("name")?.let { Db.exec("UPDATE db_template SET name=? WHERE id=?", it, id) }
            b.str("dbType")?.let { Db.exec("UPDATE db_template SET db_type=? WHERE id=?", it, id) }
            b.str("host")?.let { Db.exec("UPDATE db_template SET host=? WHERE id=?", it, id) }
            b.int("port")?.let { Db.exec("UPDATE db_template SET port=? WHERE id=?", it, id) }
            b.str("databaseName")?.let { Db.exec("UPDATE db_template SET database_name=? WHERE id=?", it, id) }
            b.str("username")?.let { Db.exec("UPDATE db_template SET username=? WHERE id=?", it, id) }
            b.str("password")?.takeIf { it.isNotBlank() && it != "******" }?.let {
                Db.exec("UPDATE db_template SET password_mask=?, password_enc=? WHERE id=?", maskSecret(it), Crypto.encrypt(it), id)
            }
            b.bool("readOnly")?.let { Db.exec("UPDATE db_template SET read_only=? WHERE id=?", it, id) }
            b.bool("enabled")?.let { Db.exec("UPDATE db_template SET enabled=? WHERE id=?", it, id) }
            b.str("note")?.let { Db.exec("UPDATE db_template SET note=? WHERE id=?", it, id) }
            b.str("description")?.let { Db.exec("UPDATE db_template SET description=? WHERE id=?", it, id) }
            b.str("semanticJson")?.let { Db.exec("UPDATE db_template SET semantic_json=? WHERE id=?", it, id) }
            call.ok("message" to "已更新")
        }

        delete("/db-templates/{id}") {
            val adminId = call.requireAdmin("db") ?: return@delete
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@delete call.badRequest("缺少 ID")
            if (!resourceWritable("db_template", id, scope)) return@delete call.forbidden("无权操作该组织下的资源")
            Db.exec("DELETE FROM db_template WHERE id=?", id)
            call.ok("message" to "已删除")
        }

        post("/db-templates/{id}/semantic/draft") {
            val adminId = call.requireAdmin("db") ?: return@post
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@post call.badRequest("缺少 ID")
            if (!resourceWritable("db_template", id, scope)) return@post call.forbidden("无权操作该组织下的资源")
            val tpl = Db.one(
                "SELECT db_type,host,port,database_name,username,password_enc FROM db_template WHERE id=?", id
            ) {
                obj(
                    "dbType" to it.getString(1), "host" to (it.getString(2) ?: "127.0.0.1"),
                    "port" to ((it.getObject(3) as? Int) ?: 5432), "databaseName" to (it.getString(4) ?: ""),
                    "username" to (it.getString(5) ?: ""),
                    "password" to (Crypto.decrypt(it.getString(6)) ?: "")
                )
            } ?: return@post call.notFound("模板不存在")
            val result = runCatching {
                SemanticDraft.generate(
                    tpl.str("dbType") ?: "", tpl.str("host") ?: "", (tpl.long("port") ?: 0).toInt(),
                    tpl.str("databaseName") ?: "", tpl.str("username") ?: "", tpl.str("password") ?: ""
                )
            }.getOrElse { return@post call.badRequest(it.message ?: "生成草稿失败") }
            call.respond(obj("semanticJson" to result))
        }

        get("/db-audits") {
            call.requireAdmin("db") ?: return@get
            val (page, size) = queryPage(call)
            val total = Db.count("SELECT COUNT(*) FROM db_audit")
            val rows = Db.list(
                "SELECT a.id,a.connection_name,a.action,a.sql_digest,a.duration_ms,a.status,a.row_count,a.created_at," +
                    "u.phone,a.device_id FROM db_audit a LEFT JOIN app_user u ON u.id=a.user_id ORDER BY a.created_at DESC LIMIT ? OFFSET ?",
                size, (page - 1) * size
            ) {
                obj(
                    "id" to it.getString(1), "connectionName" to it.getString(2), "templateName" to it.getString(2),
                    "action" to it.getString(3), "sqlDigest" to it.getString(4), "sqlSummary" to it.getString(4),
                    "durationMs" to (it.getObject(5) as? Long), "status" to it.getString(6), "result" to it.getString(6),
                    "rowCount" to (it.getObject(7) as? Int), "createdAt" to it.getLong(8),
                    "userPhone" to it.getString(9), "operator" to it.getString(9), "deviceId" to it.getString(10)
                )
            }
            call.respond(paged(rows, total, page, size))
        }

        // ---------------------------------------------------------- 系统设置
        get("/settings") {
            call.requireAdmin("settings") ?: return@get
            val secretKeys = setOf(
                "aliyunSmsKeySecret", "wechat.miniProgramSecret", "wechat.serviceAppSecret",
                "aliyunSmsKeyId", "wechat.serviceToken", "wechat.openAppSecret"
            )
            val all = Db.list("SELECT setting_key, setting_value FROM system_setting") { it.getString(1) to it.getString(2) }
                .toMap()
            val out = buildJsonObject {
                all.forEach { (k, v) ->
                    put(k, if (k in secretKeys && v.isNotBlank()) maskSecret(v) else v)
                }
            }
            call.respond(out)
        }

        put("/settings") {
            call.requireAdmin("settings") ?: return@put
            val b = call.bodyJson() ?: return@put call.badRequest("请求体格式错误")
            val whitelist = setOf(
                "siteName", "gatewayBaseUrl", "smsProvider", "noticeText",
                "aliyunSmsKeyId", "aliyunSmsKeySecret", "aliyunSmsSignName", "aliyunSmsTemplateCode",
                "wechat.miniProgramAppId", "wechat.miniProgramSecret",
                "wechat.serviceAppId", "wechat.serviceAppSecret", "wechat.serviceToken",
                "wechat.templateTaskDone", "wechat.templateApproval", "wechat.templateFailed",
                "wechat.enabled", "wechat.openAppId", "wechat.openAppSecret",
                "wechat.qrLoginEnabled", "wechat.qrRedirectUri",
                "wechat.miniProgramShowMessages"
            )
            val secretKeys = setOf(
                "aliyunSmsKeySecret", "wechat.miniProgramSecret", "wechat.serviceAppSecret",
                "wechat.serviceToken", "wechat.openAppSecret"
            )
            var n = 0
            b.forEach { (k, v) ->
                if (k in whitelist) {
                    val text = v.jsonPrimitive.contentOrNull ?: return@forEach
                    if (text != "******" && !(k in secretKeys && text.contains('*'))) {
                        Db.putSetting(k, text)
                        n++
                    }
                }
            }
            call.ok("message" to "已保存 $n 项设置")
        }

        get("/settings/wechat") {
            call.requireAdmin("settings") ?: return@get
            call.respond(
                obj(
                    "enabled" to WeChatService.enabled(),
                    "miniProgramAppId" to Db.setting("wechat.miniProgramAppId"),
                    "miniProgramSecret" to maskSecret(Db.setting("wechat.miniProgramSecret")),
                    "serviceAppId" to Db.setting("wechat.serviceAppId"),
                    "serviceAppSecret" to maskSecret(Db.setting("wechat.serviceAppSecret")),
                    "serviceToken" to Db.setting("wechat.serviceToken"),
                    "templateTaskDone" to Db.setting("wechat.templateTaskDone"),
                    "templateApproval" to Db.setting("wechat.templateApproval"),
                    "templateFailed" to Db.setting("wechat.templateFailed"),
                    "openAppId" to Db.setting("wechat.openAppId"),
                    "openAppSecret" to maskSecret(Db.setting("wechat.openAppSecret")),
                    "qrLoginEnabled" to (Db.setting("wechat.qrLoginEnabled", "true") != "false"),
                    "miniProgramShowMessages" to (Db.setting("wechat.miniProgramShowMessages", "false") == "true"),
                    "qrRedirectUri" to Db.setting("wechat.qrRedirectUri"),
                    "qrCallbackUrl" to WeChatService.qrRedirectUri(),
                    "mpCallbackUrl" to WeChatService.mpCallbackUrl(),
                    "bindUrl" to WeChatService.bindUrl(),
                    "entryUrl" to WeChatService.entryUrl(),
                    "mpBoundUsers" to Db.count("SELECT COUNT(*) FROM wechat_binding WHERE mp_openid IS NOT NULL"),
                    "webBoundUsers" to Db.count("SELECT COUNT(*) FROM wechat_binding WHERE web_openid IS NOT NULL")
                )
            )
        }

        put("/settings/wechat") {
            call.requireAdmin("settings") ?: return@put
            val b = call.bodyJson() ?: return@put call.badRequest("请求体格式错误")
            val map = mapOf(
                "miniProgramAppId" to "wechat.miniProgramAppId",
                "miniProgramSecret" to "wechat.miniProgramSecret",
                "serviceAppId" to "wechat.serviceAppId",
                "serviceAppSecret" to "wechat.serviceAppSecret",
                "serviceToken" to "wechat.serviceToken",
                "templateTaskDone" to "wechat.templateTaskDone",
                "templateApproval" to "wechat.templateApproval",
                "templateFailed" to "wechat.templateFailed",
                "openAppId" to "wechat.openAppId",
                "openAppSecret" to "wechat.openAppSecret",
                "qrRedirectUri" to "wechat.qrRedirectUri"
            )
            val secretFields = setOf("miniProgramSecret", "serviceAppSecret", "serviceToken", "openAppSecret")
            map.forEach { (field, key) ->
                b.str(field)?.let { value ->
                    if (value != "******" && !(field in secretFields && value.contains('*'))) {
                        Db.putSetting(key, value)
                    }
                }
            }
            val enabled = b.bool("enabled") ?: b.str("enabled")?.toBooleanStrictOrNull()
            if (enabled != null) Db.putSetting("wechat.enabled", enabled.toString())
            val qrEnabled = b.bool("qrLoginEnabled") ?: b.str("qrLoginEnabled")?.toBooleanStrictOrNull()
            if (qrEnabled != null) Db.putSetting("wechat.qrLoginEnabled", qrEnabled.toString())
            val showMessages = b.bool("miniProgramShowMessages") ?: b.str("miniProgramShowMessages")?.toBooleanStrictOrNull()
            if (showMessages != null) Db.putSetting("wechat.miniProgramShowMessages", showMessages.toString())
            call.ok("message" to "微信生态配置已保存")
        }

        // 发送一条测试模板消息，验证服务号配置与用户绑定是否生效
        post("/settings/wechat/test") {
            call.requireAdmin("settings") ?: return@post
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val phone = b.str("phone")?.trim().orEmpty()
            val userId = b.str("userId")?.trim().orEmpty()
            val uid = when {
                userId.isNotBlank() -> userId
                phone.isNotBlank() -> Db.one("SELECT id FROM app_user WHERE phone=?", phone) { it.getString(1) }
                else -> null
            } ?: return@post call.notFound("用户不存在")
            val event = when (b.str("event")?.trim()?.lowercase()) {
                "approval", "审批", "审批提醒" -> "approval"
                "task_failed", "failed", "alert", "异常", "异常告警" -> "task_failed"
                else -> "task_done"
            }
            val (title, content) = when (event) {
                "approval" -> "审批提醒：季度销售报告" to "智能体请求执行敏感操作（读取客户订单数据），请打开小程序确认授权。"
                "task_failed" -> "异常告警：定价策略分析" to "任务执行异常：数据源连接超时，请打开客户端查看详情。"
                else -> "任务完成：季度销售报告" to "交付物：Q3销售分析报告.docx、q3-sales.csv"
            }
            val result = WeChatService.notify(
                uid, event, "核体 - HeTi 通知测试 · $title", "测试消息｜$content", null
            )
            val mpOpenid = WeChatService.mpOpenidOf(uid)
            val hint = when (result) {
                "sent" -> "测试消息已发送（${title.substringBefore("：")}）"
                "wechat_disabled" -> "微信生态总开关已关闭，服务号消息不会推送"
                "no_mp_openid" -> "该用户尚未绑定服务号（请打开绑定链接完成绑定）"
                "no_template" -> "未配置消息模板 ID（三项模板可填同一个统一模板）"
                "disabled" -> "该用户已关闭对应场景的通知开关"
                else -> "发送失败，请检查服务号 AppID/Secret 与模板 ID"
            }
            call.ok(
                "result" to result,
                "message" to hint,
                "mpBound" to (mpOpenid != null),
                "bindUrl" to WeChatService.bindUrl()
            )
        }

        // ---------------------------------------------------------- 组织架构（树形，增删改 + 用户归属）
        get("/orgs/tree") {
            call.requireAdmin("orgs") ?: return@get
            val rows = Db.list(
                "SELECT o.id,o.parent_id,o.name,o.sort_order,(SELECT COUNT(*) FROM app_user u WHERE u.org_id=o.id)," +
                    " (SELECT COUNT(*) FROM admin_org a WHERE a.org_id=o.id)" +
                    " FROM org_node o ORDER BY o.sort_order ASC, o.created_at ASC"
            ) { OrgNodeRow(it.getString(1), it.getString(2), it.getString(3), it.getInt(4), it.getInt(5), it.getInt(6)) }
            fun build(parentId: String?): List<JsonObject> = rows.filter { it.parentId == parentId }.map { n ->
                obj(
                    "id" to n.id, "name" to n.name, "parentId" to n.parentId,
                    "sortOrder" to n.sortOrder, "userCount" to n.userCount, "adminCount" to n.adminCount,
                    "children" to arr(build(n.id))
                )
            }
            call.respond(arr(build(null)))
        }

        post("/orgs") {
            call.requireAdmin("orgs") ?: return@post
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val name = b.str("name")?.trim().orEmpty()
            if (name.isEmpty()) return@post call.badRequest("组织名称不能为空")
            val parentId = b.str("parentId")?.trim().orEmpty().takeIf { it.isNotEmpty() && it != "none" }
            if (parentId != null && Db.count("SELECT COUNT(*) FROM org_node WHERE id=?", parentId) == 0L) {
                return@post call.badRequest("上级组织不存在")
            }
            val id = Db.uuid()
            Db.exec(
                "INSERT INTO org_node(id,parent_id,name,sort_order,created_at) VALUES(?,?,?,?,?)",
                id, parentId, name, b.int("sortOrder") ?: 0, Db.now()
            )
            call.ok("id" to id, "message" to "已创建组织")
        }

        put("/orgs/{id}") {
            call.requireAdmin("orgs") ?: return@put
            val id = call.parameters["id"] ?: return@put call.badRequest("缺少组织 ID")
            val existing = Db.one("SELECT COALESCE(parent_id, '') FROM org_node WHERE id=?", id) { it.getString(1) }
                ?: run { return@put call.notFound("组织不存在") }
            val b = call.bodyJson() ?: return@put call.badRequest("请求体格式错误")
            b.str("name")?.trim()?.takeIf { it.isNotEmpty() }?.let {
                Db.exec("UPDATE org_node SET name=? WHERE id=?", it, id)
            }
            if (b.containsKey("parentId")) {
                val newParent = b.str("parentId")?.trim().orEmpty().takeIf { it.isNotEmpty() && it != "none" }
                if (newParent != null) {
                    if (newParent == id) return@put call.badRequest("上级组织不能是自己")
                    if (Db.count("SELECT COUNT(*) FROM org_node WHERE id=?", newParent) == 0L) return@put call.badRequest("上级组织不存在")
                    // 防止形成环
                    var cursor: String? = newParent
                    var guard = 0
                    while (cursor != null && guard++ < 100) {
                        if (cursor == id) return@put call.badRequest("不能移动到自己的下级组织")
                        cursor = Db.one("SELECT parent_id FROM org_node WHERE id=?", cursor) { it.getString(1) }
                    }
                }
                Db.exec("UPDATE org_node SET parent_id=? WHERE id=?", newParent, id)
            }
            b.int("sortOrder")?.let { Db.exec("UPDATE org_node SET sort_order=? WHERE id=?", it, id) }
            call.ok("message" to "已更新组织")
        }

        delete("/orgs/{id}") {
            call.requireAdmin("orgs") ?: return@delete
            val id = call.parameters["id"] ?: return@delete call.badRequest("缺少组织 ID")
            if (Db.count("SELECT COUNT(*) FROM org_node WHERE id=?", id) == 0L) return@delete call.notFound("组织不存在")
            if (Db.count("SELECT COUNT(*) FROM org_node WHERE parent_id=?", id) > 0L) {
                return@delete call.badRequest("请先删除或移动下级组织")
            }
            Db.exec("UPDATE app_user SET org_id=NULL WHERE org_id=?", id)
            Db.exec("DELETE FROM org_node WHERE id=?", id)
            call.ok("message" to "已删除组织，原成员已转为未分配")
        }

        // ---------------------------------------------------------- 数据库模板在线预览（密码仅本次请求使用，不落库）
        post("/db-templates/{id}/preview") {
            val adminId = call.requireAdmin("db") ?: return@post
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@post call.badRequest("缺少模板 ID")
            if (!resourceVisible("db_template", id, scope)) return@post call.forbidden("无权访问该组织下的资源")
            val row = Db.one(
                "SELECT name, db_type, host, port, database_name, username, read_only, password_enc FROM db_template WHERE id=?",
                id
            ) {
                listOf(it.getString(1), it.getString(2), it.getString(3) ?: "", (it.getObject(4) as? Int)?.toString() ?: "5432", it.getString(5) ?: "", it.getString(6) ?: "", if (it.getBoolean(7)) "readonly" else "writable", it.getString(8) ?: "")
            } ?: return@post call.notFound("模板不存在")
            val b = call.bodyJson() ?: obj()
            val dbType = row[1].lowercase()
            val password = b.str("password")?.takeIf { it.isNotBlank() } ?: Crypto.decrypt(row[7]).orEmpty()
            val rawSql = b.str("sql")?.trim().orEmpty()
            if (dbType != "postgresql") {
                return@post call.respond(obj("success" to false, "error" to "管理后台在线预览当前支持 PostgreSQL 模板；${row[1]} 请在客户端“数据库连接”中测试与查询"))
            }
            if (password.isBlank()) return@post call.badRequest("请输入数据库密码（仅本次使用，不会保存）")
            val start = System.currentTimeMillis()
            try {
                Class.forName("org.postgresql.Driver")
                java.sql.DriverManager.setLoginTimeout(8)
                val url = "jdbc:postgresql://${row[2]}:${row[3]}/${row[4]}"
                java.sql.DriverManager.getConnection(url, row[5], password).use { c ->
                    c.isReadOnly = true
                    if (rawSql.isBlank()) {
                        val tables = mutableListOf<JsonObject>()
                        c.prepareStatement(
                            "SELECT table_schema, table_name FROM information_schema.tables WHERE table_schema NOT IN ('pg_catalog','information_schema') ORDER BY table_schema, table_name LIMIT 200"
                        ).use { ps ->
                            ps.executeQuery().use { rs ->
                                while (rs.next()) tables += obj("schema" to rs.getString(1), "name" to rs.getString(2))
                            }
                        }
                        AuditLog.record(null, null, null, "db", "查看数据库表结构", row[0], "数据库模板在线预览", durationMs = System.currentTimeMillis() - start, createdAt = Db.now())
                        return@post call.respond(obj(
                            "success" to true, "tables" to arr(tables), "columns" to arr(emptyList<String>()),
                            "rows" to arr(emptyList<List<String?>>()), "rowCount" to 0,
                            "elapsedMs" to (System.currentTimeMillis() - start), "message" to "已读取 ${tables.size} 张表"
                        ))
                    }
                    val sql = rawSql.trimEnd().trimEnd(';')
                    if (sql.length > 10_000) return@post call.badRequest("SQL 超过长度限制（10000 字符）")
                    if (sql.contains(';')) return@post call.badRequest("禁止多语句拼接")
                    val head = sql.trimStart().take(12).uppercase()
                    if (!listOf("SELECT", "WITH", "EXPLAIN", "TABLE").any { head.startsWith(it) }) {
                        return@post call.badRequest("在线预览仅允许只读查询（SELECT / WITH / EXPLAIN）")
                    }
                    val columns = mutableListOf<String>()
                    val rows = mutableListOf<JsonArray>()
                    c.createStatement().use { st ->
                        st.maxRows = 100
                        st.queryTimeout = 15
                        st.executeQuery(sql).use { rs ->
                            val meta = rs.metaData
                            for (i in 1..meta.columnCount) columns += meta.getColumnLabel(i)
                            while (rs.next()) {
                                rows += JsonArray((1..meta.columnCount).map { i -> JsonPrimitive(rs.getString(i)) })
                            }
                        }
                    }
                    val elapsed = System.currentTimeMillis() - start
                    AuditLog.record(null, null, null, "db", "执行 SQL 查询", "${row[0]} · ${row[1]}", sql.take(500), durationMs = elapsed, createdAt = Db.now())
                    call.respond(obj(
                        "success" to true, "columns" to arr(columns), "rows" to arr(rows),
                        "rowCount" to rows.size, "elapsedMs" to elapsed
                    ))
                }
            } catch (e: java.sql.SQLException) {
                call.respond(obj("success" to false, "error" to (e.message ?: "数据库连接失败"), "elapsedMs" to (System.currentTimeMillis() - start)))
            }
        }

        // ---------------------------------------------------------- 外部 API 在线测试
        post("/api-connectors/test") {
            val adminId = call.requireAdmin("api") ?: return@post
            val scope = adminScopeOrgIds(adminId)
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val connectorId = b.str("connectorId")?.trim().orEmpty()
            var baseUrl = b.str("baseUrl")?.trim().orEmpty()
            var authType = b.str("authType")?.trim().orEmpty().ifEmpty { "none" }
            var authConfig = b.str("authConfig").orEmpty()
            if (connectorId.isNotEmpty()) {
                if (!resourceVisible("api_connector", connectorId, scope)) return@post call.forbidden("无权访问该 API 连接器")
                val saved = Db.one(
                    "SELECT base_url,auth_type,auth_config_enc FROM api_connector WHERE id=?", connectorId
                ) { Triple(it.getString(1) ?: "", it.getString(2) ?: "none", it.getString(3)) }
                    ?: return@post call.notFound("API 连接器不存在")
                if (baseUrl.isEmpty()) baseUrl = saved.first
                if (b.str("authType").isNullOrBlank()) authType = saved.second.ifBlank { "none" }
                if (authConfig.isBlank()) {
                    authConfig = Crypto.decrypt(saved.third) ?: saved.third?.takeIf { it.trim().startsWith("{") } ?: ""
                }
            }
            if (baseUrl.isEmpty()) return@post call.badRequest("Base URL 不能为空")
            val path = b.str("path")?.trim().orEmpty().ifEmpty { "/" }
            val method = (b.str("method") ?: "GET").uppercase()
            val url = baseUrl.trimEnd('/') + "/" + path.trimStart('/')
            val start = System.currentTimeMillis()
            try {
                val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build()
                val builder = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(12))
                when (authType) {
                    "bearer", "oauth2" -> if (authConfig.isNotBlank()) {
                        builder.header("Authorization", "Bearer " + extractSecret(authConfig, listOf("token", "accessToken", "access_token", "value")))
                    }
                    "apiKey" -> if (authConfig.isNotBlank()) {
                        val headerName = extractJsonField(authConfig, "header")?.ifBlank { null } ?: "X-API-Key"
                        builder.header(headerName, extractSecret(authConfig, listOf("value", "key", "apiKey", "api_key")))
                    }
                    "basic" -> if (authConfig.isNotBlank()) {
                        val raw = if (authConfig.trim().startsWith("{")) {
                            val u = extractJsonField(authConfig, "username") ?: ""
                            val p = extractJsonField(authConfig, "password") ?: ""
                            "$u:$p"
                        } else authConfig.trim()
                        val token = java.util.Base64.getEncoder().encodeToString(raw.toByteArray())
                        builder.header("Authorization", "Basic " + token)
                    }
                }
                if (method in setOf("POST", "PUT", "PATCH")) {
                    val body = b.str("body") ?: "{}"
                    builder.header("Content-Type", "application/json")
                    builder.method(method, HttpRequest.BodyPublishers.ofString(body))
                } else {
                    builder.method(method, HttpRequest.BodyPublishers.noBody())
                }
                val res = client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
                val elapsed = System.currentTimeMillis() - start
                val body = res.body() ?: ""
                val snapshot = extractApiDataSnapshot(body, b.str("rootPath"))
                call.respond(
                    obj(
                        "success" to (res.statusCode() in 200..399),
                        "status" to res.statusCode(),
                        "elapsedMs" to elapsed,
                        "bodyPreview" to body.take(8000),
                        "url" to url,
                        "rootPath" to snapshot.str("rootPath"),
                        "dataKind" to snapshot.str("kind"),
                        "dataFields" to (snapshot["fields"] ?: arr(emptyList<Any?>())),
                        "dataPreview" to (snapshot["preview"] ?: JsonNull),
                        "dataError" to snapshot.str("error")
                    )
                )
            } catch (e: Exception) {
                call.respond(
                    obj(
                        "success" to false,
                        "status" to 0,
                        "elapsedMs" to (System.currentTimeMillis() - start),
                        "bodyPreview" to "",
                        "error" to (e.message ?: "请求失败"),
                        "url" to url
                    )
                )
            }
        }

        // ---------------------------------------------------------- 数据库模板推送到用户
        post("/db-templates/{id}/push") {
            val adminId = call.requireAdmin("db") ?: return@post
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@post call.badRequest("缺少模板 ID")
            if (!resourceWritable("db_template", id, scope)) return@post call.forbidden("无权操作该组织下的资源")
            val tpl = Db.one("SELECT name, db_type, host, port, database_name, read_only FROM db_template WHERE id=?", id) {
                listOf(it.getString(1), it.getString(2), it.getString(3) ?: "", (it.getObject(4) as? Int)?.toString() ?: "", it.getString(5) ?: "", if (it.getBoolean(6)) "只读" else "可写")
            } ?: return@post call.notFound("模板不存在")
            val b = call.bodyJson() ?: obj()
            val raw = b.str("phones")?.trim().orEmpty()
            val phones = raw.split(',', '，', ' ', '\n').map { it.trim() }.filter { it.isNotEmpty() }
            val userIds = if (phones.isEmpty()) {
                Db.list("SELECT id FROM app_user WHERE status='active'") { it.getString(1) }
            } else {
                phones.mapNotNull { phone -> Db.one("SELECT id FROM app_user WHERE phone=?", phone) { it.getString(1) } }
            }
            if (userIds.isEmpty()) return@post call.badRequest("未找到匹配用户")
            val title = "数据库连接模板：${tpl[0]}"
            val content = "${tpl[1]} · ${tpl[2]}:${tpl[3]}/${tpl[4]} · ${tpl[5]}。请在客户端“设置 → 数据库连接”中填入密码后使用。"
            userIds.forEach { uid -> Notifier.create(uid, title, content, "ops", "ops") }
            call.ok("message" to "已推送给 ${userIds.size} 位用户", "count" to userIds.size)
        }

        post("/wechat/push-test") {
            call.requireAdmin("settings") ?: return@post
            val enabled = WeChatService.enabled()
            val configured = Db.setting("wechat.serviceAppId").isNotBlank() &&
                Db.setting("wechat.serviceAppSecret").isNotBlank()
            call.respond(
                obj(
                    "enabled" to enabled,
                    "configured" to configured,
                    "message" to when {
                        !enabled -> "微信生态总开关已关闭，服务号消息不会推送"
                        !configured -> "未配置服务号 AppID/Secret，当前推送将静默跳过（开发模式）"
                        else -> "服务号已配置，事件发生时将自动推送模板消息"
                    }
                )
            )
        }
    }
}

private fun artifactTags(arts: JsonArray): List<String> {
    if (arts.isEmpty()) return emptyList()
    val counts = arts.groupingBy { (it as? JsonObject)?.str("type") ?: "File" }.eachCount()
    return counts.map { (type, n) ->
        val label = when (type) {
            "OfficeDocument" -> "文档"
            "Report" -> "报告"
            "Dataset" -> "数据集"
            "Image" -> "图片"
            "Code" -> "代码"
            else -> "文件"
        }
        "$n 个$label"
    }
}

private fun stringList(el: JsonElement?): List<String> = when (el) {
    null -> emptyList()
    is JsonArray -> el.mapNotNull { it.jsonPrimitive.contentOrNull }
    is JsonPrimitive -> el.contentOrNull.orEmpty().split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
    else -> emptyList()
}

private fun orgsExist(orgIds: List<String>): Boolean {
    if (orgIds.isEmpty()) return true
    val marks = orgIds.joinToString(",") { "?" }
    return Db.count("SELECT COUNT(*) FROM org_node WHERE id IN ($marks)", *orgIds.toTypedArray()) == orgIds.size.toLong()
}

private fun saveAdminBindings(adminId: String, orgIds: List<String>, modules: List<String>) {
    Db.exec("DELETE FROM admin_org WHERE admin_id=?", adminId)
    Db.exec("DELETE FROM admin_module WHERE admin_id=?", adminId)
    orgIds.distinct().forEach {
        Db.exec("INSERT INTO admin_org(admin_id,org_id) VALUES(?,?) ON CONFLICT DO NOTHING", adminId, it)
    }
    modules.distinct().forEach {
        Db.exec("INSERT INTO admin_module(admin_id,module) VALUES(?,?) ON CONFLICT DO NOTHING", adminId, it)
    }
}

/** 管理员完整信息：基础字段 + 组织范围 + 模块权限。 */
private fun adminRowOf(id: String): JsonObject? = Db.one(
    "SELECT id,username,name,status,is_super,created_at,role FROM admin_user WHERE id=?", id
) {
    obj(
        "id" to it.getString(1), "username" to it.getString(2), "name" to it.getString(3),
        "status" to it.getString(4), "isSuper" to it.getBoolean(5), "createdAt" to it.getLong(6),
        "role" to it.getString(7)
    )
}?.let { base ->
    val orgIds = adminDirectOrgIds(id)
    buildJsonObject {
        base.forEach { (k, v) -> put(k, v) }
        put("orgIds", arr(orgIds))
        put("orgNames", arr(orgNamesOf(orgIds)))
        put("modules", arr(adminModules(id)))
    }
}

private fun endpointsText(el: JsonElement?): String = when (el) {
    null -> "[]"
    is JsonArray -> el.toString()
    is JsonPrimitive -> el.content
    else -> el.toString()
}

private fun defaultPort(dbType: String): Int = when (dbType) {
    "postgresql" -> 5432
    "mysql" -> 3306
    "sqlserver" -> 1433
    "oracle" -> 1521
    else -> 0
}

private fun extractSecret(raw: String, keys: List<String>): String {
    val trimmed = raw.trim()
    if (!trimmed.startsWith("{")) return trimmed
    return try {
        val o = J.parseToJsonElement(trimmed).jsonObject
        keys.firstNotNullOfOrNull { k -> o[k]?.jsonPrimitive?.contentOrNull } ?: trimmed
    } catch (_: Exception) {
        trimmed
    }
}

private fun extractJsonField(raw: String, key: String): String? {
    val trimmed = raw.trim()
    if (!trimmed.startsWith("{")) return null
    return try {
        J.parseToJsonElement(trimmed).jsonObject[key]?.jsonPrimitive?.contentOrNull
    } catch (_: Exception) {
        null
    }
}

private data class OrgNodeRow(
    val id: String,
    val parentId: String?,
    val name: String,
    val sortOrder: Int,
    val userCount: Int,
    val adminCount: Int,
)

package ai.heti.routes

import ai.heti.db.Db
import ai.heti.security.requireAdmin
import ai.heti.util.*
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.json.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun rangeOf(call: ApplicationCall): Pair<Long, Long> {
    val to = call.request.queryParameters["to"]?.toLongOrNull() ?: System.currentTimeMillis()
    val from = call.request.queryParameters["from"]?.toLongOrNull() ?: (to - 7L * 24 * 3600_000L)
    return from to to
}

fun Route.adminAuditRoutes() {
    route("/audit") {

        // 筛选项：用户、智能体客户端、事件类别
        get("/meta") {
            call.requireAdmin("audit") ?: return@get
            val users = Db.list(
                "SELECT u.id,u.phone,u.nickname,o.name FROM app_user u LEFT JOIN org_node o ON o.id=u.org_id ORDER BY u.created_at DESC"
            ) {
                obj("id" to it.getString(1), "phone" to it.getString(2), "name" to it.getString(3), "orgName" to it.getString(4))
            }
            val devices = Db.list("SELECT device_id,name,platform FROM device ORDER BY created_at DESC") {
                obj("deviceId" to it.getString(1), "name" to it.getString(2), "platform" to it.getString(3))
            }
            val categories = listOf(
                obj("value" to "client", "label" to "智能体客户端"),
                obj("value" to "task", "label" to "任务"),
                obj("value" to "instruction", "label" to "指令"),
                obj("value" to "file", "label" to "上传文件"),
                obj("value" to "api", "label" to "外部 API"),
                obj("value" to "db", "label" to "数据库/SQL"),
                obj("value" to "artifact", "label" to "交付物生成"),
                obj("value" to "view", "label" to "在线查看"),
                obj("value" to "download", "label" to "下载"),
                obj("value" to "llm", "label" to "大模型/Token")
            )
            call.respond(obj("users" to arr(users), "devices" to arr(devices), "categories" to arr(categories)))
        }

        // 时间范围总览
        get("/overview") {
            call.requireAdmin("audit") ?: return@get
            val (from, to) = rangeOf(call)
            val where = " WHERE created_at BETWEEN ? AND ?"
            fun categoryCount(c: String) = Db.count("SELECT COUNT(*) FROM audit_event$where AND category=?", from, to, c)
            val totalTokens = Db.one("SELECT COALESCE(SUM(total_tokens),0) FROM audit_event$where", from, to) { it.getLong(1) } ?: 0L
            val zone = ZoneId.systemDefault()
            val endDate = Instant.ofEpochMilli(to).atZone(zone).toLocalDate()
            val allDays = mutableListOf<LocalDate>()
            var cursorDay = Instant.ofEpochMilli(from).atZone(zone).toLocalDate()
            var guardDays = 0
            while (!cursorDay.isAfter(endDate) && guardDays++ < 62) {
                allDays.add(cursorDay)
                cursorDay = cursorDay.plusDays(1)
            }
            val days = allDays.takeLast(31)
            val times = Db.list("SELECT created_at FROM audit_event$where", from, to) { it.getLong(1) }
            val grouped = times.groupBy { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
            val fmt = DateTimeFormatter.ofPattern("MM-dd")
            call.respond(
                obj(
                    "from" to from, "to" to to,
                    "totalEvents" to Db.count("SELECT COUNT(*) FROM audit_event$where", from, to),
                    "users" to Db.count("SELECT COUNT(DISTINCT user_id) FROM audit_event$where AND user_id IS NOT NULL", from, to),
                    "devices" to Db.count("SELECT COUNT(DISTINCT device_id) FROM audit_event$where AND device_id IS NOT NULL", from, to),
                    "tasks" to Db.count("SELECT COUNT(DISTINCT task_id) FROM audit_event$where AND task_id IS NOT NULL", from, to),
                    "totalTokens" to totalTokens,
                    "llmCalls" to categoryCount("llm"),
                    "instructions" to categoryCount("instruction"),
                    "fileUploads" to categoryCount("file"),
                    "apiCalls" to categoryCount("api"),
                    "dbQueries" to categoryCount("db"),
                    "artifacts" to categoryCount("artifact"),
                    "views" to categoryCount("view"),
                    "downloads" to categoryCount("download"),
                    "clients" to categoryCount("client"),
                    "categoryBreakdown" to arr(Db.list(
                        "SELECT category, COUNT(*) FROM audit_event$where GROUP BY category ORDER BY 2 DESC", from, to
                    ) { obj("name" to it.getString(1), "value" to it.getInt(2)) }),
                    "dailyTrend" to arr(days.map { d ->
                        obj("date" to d.format(fmt), "count" to (grouped[d]?.size ?: 0))
                    })
                )
            )
        }

        // 时间范围审计明细
        get("/details") {
            call.requireAdmin("audit") ?: return@get
            val (from, to) = rangeOf(call)
            val page = call.qInt("page", 1).coerceAtLeast(1)
            val size = call.qInt("size", 20).coerceIn(1, 100)
            val userId = call.q("userId")
            val deviceId = call.q("deviceId")
            val category = call.q("category")
            val keyword = call.q("keyword").trim()
            val where = StringBuilder(" WHERE e.created_at BETWEEN ? AND ?")
            val args = mutableListOf<Any?>(from, to)
            if (userId.isNotBlank()) { where.append(" AND e.user_id=?"); args.add(userId) }
            if (deviceId.isNotBlank()) { where.append(" AND e.device_id=?"); args.add(deviceId) }
            if (category.isNotBlank()) { where.append(" AND e.category=?"); args.add(category) }
            if (keyword.isNotEmpty()) {
                where.append(" AND (e.action LIKE ? OR e.target LIKE ? OR e.detail LIKE ? OR e.model LIKE ? OR u.phone LIKE ? OR u.nickname LIKE ? OR d.name LIKE ? OR t.title LIKE ?)")
                repeat(8) { args.add("%$keyword%") }
            }
            val joins = " FROM audit_event e" +
                " LEFT JOIN app_user u ON u.id=e.user_id" +
                " LEFT JOIN org_node o ON o.id=u.org_id" +
                " LEFT JOIN device d ON d.device_id=e.device_id" +
                " LEFT JOIN task t ON t.id=e.task_id"
            val total = Db.count("SELECT COUNT(*) $joins$where", *args.toTypedArray())
            val rows = Db.list(
                "SELECT e.id,e.user_id,u.phone,u.nickname,o.name,e.device_id,d.name,e.task_id,t.title," +
                    "e.category,e.action,e.target,e.detail,e.model,e.prompt_tokens,e.completion_tokens,e.total_tokens," +
                    "e.duration_ms,e.status,e.created_at $joins$where ORDER BY e.created_at DESC LIMIT ? OFFSET ?",
                *args.toTypedArray(), size, (page - 1) * size
            ) {
                obj(
                    "id" to it.getString(1), "userId" to it.getString(2), "phone" to it.getString(3),
                    "userName" to it.getString(4), "orgName" to it.getString(5),
                    "deviceId" to it.getString(6), "deviceName" to it.getString(7),
                    "taskId" to it.getString(8), "taskTitle" to it.getString(9),
                    "category" to it.getString(10), "action" to it.getString(11),
                    "target" to it.getString(12), "detail" to it.getString(13), "model" to it.getString(14),
                    "promptTokens" to it.getLong(15), "completionTokens" to it.getLong(16), "totalTokens" to it.getLong(17),
                    "durationMs" to it.getLong(18), "status" to it.getString(19), "createdAt" to it.getLong(20)
                )
            }
            call.respond(paged(rows, total, page, size))
        }

        // 按用户统计（时间范围内）
        get("/users") {
            call.requireAdmin("audit") ?: return@get
            val (from, to) = rangeOf(call)
            val page = call.qInt("page", 1).coerceAtLeast(1)
            val size = call.qInt("size", 12).coerceIn(1, 100)
            val keyword = call.q("keyword").trim()

            val grouped = Db.list(
                "SELECT user_id,category,COUNT(*),COALESCE(SUM(total_tokens),0) FROM audit_event" +
                    " WHERE created_at BETWEEN ? AND ? AND user_id IS NOT NULL GROUP BY user_id,category",
                from, to
            ) { Triple(it.getString(1), it.getString(2), it.getLong(3) to it.getLong(4)) }
            val perUser = grouped.groupBy({ it.first }, { it.second to it.third })
            val tasksByUser = Db.list(
                "SELECT user_id,COUNT(DISTINCT task_id) FROM audit_event WHERE created_at BETWEEN ? AND ? AND user_id IS NOT NULL AND task_id IS NOT NULL GROUP BY user_id",
                from, to
            ) { it.getString(1) to it.getInt(2) }.toMap()
            val devicesByUser = Db.list(
                "SELECT user_id,COUNT(DISTINCT device_id) FROM audit_event WHERE created_at BETWEEN ? AND ? AND user_id IS NOT NULL AND device_id IS NOT NULL GROUP BY user_id",
                from, to
            ) { it.getString(1) to it.getInt(2) }.toMap()
            val lastActive = Db.list(
                "SELECT user_id,MAX(created_at) FROM audit_event WHERE created_at BETWEEN ? AND ? AND user_id IS NOT NULL GROUP BY user_id",
                from, to
            ) { it.getString(1) to it.getLong(2) }.toMap()
            val modelsByUser = Db.list(
                "SELECT user_id,model,MAX(created_at) FROM audit_event WHERE created_at BETWEEN ? AND ? AND user_id IS NOT NULL AND model IS NOT NULL AND model<>'' GROUP BY user_id,model ORDER BY 3 DESC",
                from, to
            ) { it.getString(1) to it.getString(2) }.groupBy({ it.first }, { it.second })

            val userIds = perUser.keys.toList()
            val users = if (userIds.isEmpty()) emptyList() else Db.list(
                "SELECT u.id,u.phone,u.nickname,o.name FROM app_user u LEFT JOIN org_node o ON o.id=u.org_id" +
                    " WHERE u.id IN (${userIds.joinToString(",") { "?" }})",
                *userIds.toTypedArray()
            ) { obj("id" to it.getString(1), "phone" to it.getString(2), "name" to it.getString(3), "orgName" to it.getString(4)) }

            fun countOf(list: List<Pair<String, Pair<Long, Long>>>, cat: String): Long =
                list.firstOrNull { it.first == cat }?.second?.first ?: 0L
            fun tokensOf(list: List<Pair<String, Pair<Long, Long>>>, cat: String? = null): Long =
                list.filter { cat == null || it.first == cat }.sumOf { it.second.second }

            val stats = users.map { u ->
                val id = u.str("id")!!
                val list = perUser[id] ?: emptyList()
                obj(
                    "userId" to id, "name" to u.str("name"), "phone" to u.str("phone"), "orgName" to u.str("orgName"),
                    "devices" to (devicesByUser[id] ?: 0),
                    "tasks" to (tasksByUser[id] ?: 0),
                    "instructions" to countOf(list, "instruction"),
                    "fileUploads" to countOf(list, "file"),
                    "apiCalls" to countOf(list, "api"),
                    "dbQueries" to countOf(list, "db"),
                    "artifacts" to countOf(list, "artifact"),
                    "views" to countOf(list, "view"),
                    "downloads" to countOf(list, "download"),
                    "llmCalls" to countOf(list, "llm"),
                    "totalTokens" to tokensOf(list),
                    "models" to arr(modelsByUser[id] ?: emptyList()),
                    "events" to list.sumOf { it.second.first },
                    "lastActiveAt" to (lastActive[id] ?: 0L)
                )
            }.filter { item ->
                keyword.isEmpty() || listOf("name", "phone", "orgName").any { k ->
                    (item.str(k) ?: "").contains(keyword, ignoreCase = true)
                }
            }.sortedByDescending { it.long("lastActiveAt") ?: 0L }
            val total = stats.size.toLong()
            val items = stats.drop((page - 1) * size).take(size)
            call.respond(paged(items, total, page, size))
        }

        // 单个用户审计详情（按任务归集）
        get("/users/{id}") {
            call.requireAdmin("audit") ?: return@get
            val uid = call.parameters["id"] ?: return@get call.badRequest("缺少用户 ID")
            val (from, to) = rangeOf(call)
            val user = Db.one(
                "SELECT u.id,u.phone,u.nickname,u.status,u.created_at,u.last_login_at,o.name" +
                    " FROM app_user u LEFT JOIN org_node o ON o.id=u.org_id WHERE u.id=?", uid
            ) {
                obj(
                    "id" to it.getString(1), "phone" to it.getString(2), "name" to it.getString(3),
                    "status" to it.getString(4), "createdAt" to it.getLong(5),
                    "lastLoginAt" to (it.getObject(6) as? Long), "orgName" to it.getString(7)
                )
            } ?: return@get call.notFound("用户不存在")

            val events = Db.list(
                "SELECT e.id,e.device_id,d.name,e.task_id,e.category,e.action,e.target,e.detail,e.model," +
                    "e.prompt_tokens,e.completion_tokens,e.total_tokens,e.duration_ms,e.status,e.created_at" +
                    " FROM audit_event e LEFT JOIN device d ON d.device_id=e.device_id" +
                    " WHERE e.user_id=? AND e.created_at BETWEEN ? AND ? ORDER BY e.created_at ASC LIMIT 2000",
                uid, from, to
            ) {
                AuditEventRow(
                    id = it.getString(1), deviceId = it.getString(2), deviceName = it.getString(3),
                    taskId = it.getString(4), category = it.getString(5), action = it.getString(6),
                    target = it.getString(7), detail = it.getString(8), model = it.getString(9),
                    promptTokens = it.getLong(10), completionTokens = it.getLong(11), totalTokens = it.getLong(12),
                    durationMs = it.getLong(13), status = it.getString(14), createdAt = it.getLong(15)
                )
            }

            val devices = Db.list(
                "SELECT device_id,name,platform,app_version,status,last_seen FROM device WHERE user_id=? ORDER BY created_at DESC", uid
            ) {
                val devId = it.getString(1)
                obj(
                    "deviceId" to devId, "name" to it.getString(2), "platform" to it.getString(3),
                    "appVersion" to it.getString(4), "status" to it.getString(5), "lastSeen" to (it.getObject(6) as? Long),
                    "tasks" to events.filter { e -> e.deviceId == devId && e.taskId != null }.mapNotNull { it.taskId }.distinct().size
                )
            }

            val taskRows = Db.list(
                "SELECT t.id,t.title,t.prompt,t.status,t.model,t.device_id,d.name,t.created_at,t.updated_at" +
                    " FROM task t LEFT JOIN device d ON d.device_id=t.device_id WHERE t.user_id=? ORDER BY t.created_at DESC LIMIT 100",
                uid
            ) {
                TaskAuditRow(
                    id = it.getString(1), title = it.getString(2), prompt = it.getString(3), status = it.getString(4),
                    model = it.getString(5), deviceId = it.getString(6), deviceName = it.getString(7),
                    createdAt = it.getLong(8), updatedAt = it.getLong(9)
                )
            }
            val eventTaskIds = events.mapNotNull { it.taskId }.toSet()
            val tasks = taskRows.filter { it.id in eventTaskIds || it.createdAt in from..to }.map { t ->
                val evs = events.filter { it.taskId == t.id }
                fun listOfCat(cat: String) = arr(evs.filter { it.category == cat }.map { e ->
                    obj(
                        "action" to e.action, "target" to e.target, "detail" to e.detail, "model" to e.model,
                        "status" to e.status, "durationMs" to e.durationMs, "createdAt" to e.createdAt,
                        "promptTokens" to e.promptTokens, "completionTokens" to e.completionTokens, "totalTokens" to e.totalTokens
                    )
                })
                obj(
                    "id" to t.id, "title" to t.title, "prompt" to t.prompt, "status" to t.status,
                    "model" to t.model, "deviceId" to t.deviceId, "deviceName" to t.deviceName,
                    "createdAt" to t.createdAt, "updatedAt" to t.updatedAt,
                    "instructions" to listOfCat("instruction"),
                    "files" to listOfCat("file"),
                    "apiCalls" to listOfCat("api"),
                    "dbCalls" to listOfCat("db"),
                    "artifacts" to listOfCat("artifact"),
                    "views" to listOfCat("view"),
                    "downloads" to listOfCat("download"),
                    "llmCalls" to listOfCat("llm"),
                    "totalTokens" to evs.sumOf { it.totalTokens }
                )
            }

            val categoryCounts = events.groupingBy { it.category }.eachCount()
            val tokensByModel = events.filter { it.category == "llm" && !it.model.isNullOrBlank() }
                .groupBy { it.model!! }
                .map { (model, list) -> obj("model" to model, "tokens" to list.sumOf { it.totalTokens }, "calls" to list.size) }
            call.respond(
                obj(
                    "user" to user,
                    "from" to from, "to" to to,
                    "summary" to obj(
                        "events" to events.size,
                        "tasks" to tasks.size,
                        "devices" to devices.size,
                        "instructions" to (categoryCounts["instruction"] ?: 0),
                        "fileUploads" to (categoryCounts["file"] ?: 0),
                        "apiCalls" to (categoryCounts["api"] ?: 0),
                        "dbQueries" to (categoryCounts["db"] ?: 0),
                        "artifacts" to (categoryCounts["artifact"] ?: 0),
                        "views" to (categoryCounts["view"] ?: 0),
                        "downloads" to (categoryCounts["download"] ?: 0),
                        "llmCalls" to (categoryCounts["llm"] ?: 0),
                        "totalTokens" to events.sumOf { it.totalTokens },
                        "categoryCounts" to categoryCounts,
                        "tokensByModel" to arr(tokensByModel)
                    ),
                    "devices" to arr(devices),
                    "tasks" to arr(tasks),
                    "recentEvents" to arr(events.takeLast(100).reversed().map { e ->
                        obj(
                            "id" to e.id, "deviceId" to e.deviceId, "deviceName" to e.deviceName,
                            "taskId" to e.taskId, "category" to e.category, "action" to e.action,
                            "target" to e.target, "detail" to e.detail, "model" to e.model,
                            "totalTokens" to e.totalTokens, "durationMs" to e.durationMs,
                            "status" to e.status, "createdAt" to e.createdAt
                        )
                    })
                )
            )
        }
    }
}

private data class AuditEventRow(
    val id: String,
    val deviceId: String?,
    val deviceName: String?,
    val taskId: String?,
    val category: String,
    val action: String,
    val target: String?,
    val detail: String?,
    val model: String?,
    val promptTokens: Long,
    val completionTokens: Long,
    val totalTokens: Long,
    val durationMs: Long,
    val status: String,
    val createdAt: Long,
)

private data class TaskAuditRow(
    val id: String,
    val title: String,
    val prompt: String?,
    val status: String,
    val model: String?,
    val deviceId: String?,
    val deviceName: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

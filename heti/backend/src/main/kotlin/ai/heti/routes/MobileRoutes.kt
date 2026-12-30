package ai.heti.routes

import ai.heti.Cfg
import ai.heti.db.Db
import ai.heti.security.Crypto
import ai.heti.security.Security
import ai.heti.security.orgScopeClause
import ai.heti.security.requireDevice
import ai.heti.security.requireUser
import ai.heti.security.userResourceOrgIds
import ai.heti.service.ArtifactStore
import ai.heti.service.AuditLog
import ai.heti.service.GatewayHub
import ai.heti.service.Notifier
import ai.heti.service.SmsService
import ai.heti.service.WeChatQrService
import ai.heti.service.WeChatService
import ai.heti.service.deliverableNames
import ai.heti.service.refreshTaskSummary
import ai.heti.util.*
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.json.*
import org.slf4j.LoggerFactory
import java.security.SecureRandom

private val log = LoggerFactory.getLogger("HeTi.Mobile")
private val phoneRegex = Regex("^1[3-9]\\d{9}$")
private val random = SecureRandom()

private fun token(bytes: Int = 32): String {
    val b = ByteArray(bytes)
    random.nextBytes(b)
    return b.joinToString("") { "%02x".format(it) }
}

private fun artifactsOf(json: String?): JsonArray =
    try {
        (J.parseToJsonElement(json ?: "[]") as? JsonArray) ?: JsonArray(emptyList())
    } catch (_: Exception) {
        JsonArray(emptyList())
    }

private fun tags(arts: JsonArray): List<String> {
    if (arts.isEmpty()) return emptyList()
    val counts = arts.groupingBy { (it as? JsonObject)?.str("type") ?: "File" }.eachCount()
    return counts.map { (type, n) ->
        val label = when (type) {
            "OfficeDocument" -> "文档"; "Report" -> "报告"; "Dataset" -> "数据集"
            "Image" -> "图片"; "Code" -> "代码"; else -> "文件"
        }
        "$n 个$label"
    }
}

private fun issueLogin(userId: String, phone: String, nickname: String): JsonObject =
    obj(
        "token" to Security.sign(userId, "user"),
        "refreshToken" to Security.sign(userId, "user", 24 * 30),
        "user" to obj("id" to userId, "phone" to phone, "nickname" to nickname)
    )

private fun normalizeTaskStatus(value: String?): String = when (value?.trim()?.lowercase()) {
    "pending" -> "Pending"
    "running", "busy" -> "Running"
    "waiting", "waitingapproval", "waiting_approval", "approval" -> "WaitingApproval"
    "completed", "done", "success", "idle" -> "Completed"
    "failed", "error" -> "Failed"
    "cancelled", "canceled", "stopped" -> "Cancelled"
    else -> "Running"
}

private fun verifySms(phone: String, code: String, purpose: String): Boolean {
    if (!SmsService.enabled()) return false
    val row = Db.one(
        "SELECT id FROM sms_code WHERE phone=? AND code=? AND purpose=? AND used=FALSE AND expires_at>? ORDER BY created_at DESC",
        phone, code, purpose, Db.now()
    ) { it.getString(1) }
    if (row != null) {
        Db.exec("UPDATE sms_code SET used=TRUE WHERE id=?", row)
        return true
    }
    // Mock 模式（未配置阿里云短信通道）：通用验证码 123456，无需先点击“获取验证码”也可直接登录/重置密码
    val provider = Db.setting("smsProvider", Cfg.smsProvider)
    val keyId = Db.setting("aliyunSmsKeyId", Cfg.aliSmsKeyId)
    val configured = provider == "aliyun" && keyId.isNotBlank()
    return !configured && code == "123456"
}

private fun createUser(phone: String): Triple<String, String, String> {
    val id = Db.uuid()
    val nickname = "用户${phone.takeLast(4)}"
    Db.exec(
        "INSERT INTO app_user(id,phone,nickname,status,created_at) VALUES(?,?,?,?,?)",
        id, phone, nickname, "active", Db.now()
    )
    return Triple(id, phone, nickname)
}

private fun resolveUser(phone: String): Triple<String, String, String> =
    Db.one("SELECT id, phone, nickname FROM app_user WHERE phone=?", phone) {
        Triple(it.getString(1), it.getString(2), it.getString(3))
    } ?: createUser(phone)

fun Route.mobileRoutes() {
    route("/mobile") {
        ontologyMobileRoutes()
        ontologyToolMobileRoutes()

        get("/auth/config") {
            call.respond(
                obj(
                    "smsEnabled" to SmsService.enabled(),
                    "wechatEnabled" to WeChatService.enabled(),
                    "wechatQrEnabled" to WeChatService.qrLoginEnabled()
                )
            )
        }

        post("/auth/sms/send") {
            if (!SmsService.enabled()) {
                return@post call.respond(HttpStatusCode.BadRequest, obj("error" to "sms_disabled", "message" to "短信通道未启用，请使用账号密码登录"))
            }
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val phone = b.str("phone")?.trim().orEmpty()
            val purpose = b.str("purpose") ?: "login"
            if (!phoneRegex.matches(phone)) return@post call.badRequest("手机号格式不正确")
            if (purpose !in setOf("login", "reset", "bind")) return@post call.badRequest("验证码用途不合法")
            val recent = Db.count(
                "SELECT COUNT(*) FROM sms_code WHERE phone=? AND created_at>?",
                phone, Db.now() - 60_000
            )
            if (recent > 0) return@post call.respond(HttpStatusCode.TooManyRequests, obj("error" to "too_frequent", "message" to "发送过于频繁，请 60 秒后重试"))
            val providerConfigured = Db.setting("smsProvider", Cfg.smsProvider) == "aliyun" &&
                Db.setting("aliyunSmsKeyId", Cfg.aliSmsKeyId).isNotBlank()
            val code = if (providerConfigured) random.nextInt(100000, 999999).toString() else "123456"
            Db.exec(
                "INSERT INTO sms_code(id,phone,code,purpose,expires_at,used,created_at) VALUES(?,?,?,?,?,FALSE,?)",
                Db.uuid(), phone, code, purpose, Db.now() + 5 * 60_000L, Db.now()
            )
            val realSent = SmsService.send(phone, code)
            call.respond(
                obj(
                    "message" to if (realSent) "验证码已发送" else "开发模式：验证码为 123456",
                    "devCode" to if (realSent) null else code,
                    "cooldownSeconds" to 60,
                    "expiresIn" to 300
                )
            )
        }

        post("/auth/login") {
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val phone = b.str("phone")?.trim().orEmpty()
            if (!phoneRegex.matches(phone)) return@post call.badRequest("手机号格式不正确")
            val code = b.str("code")?.trim()
            val password = b.str("password")
            val user = Db.one("SELECT id, phone, nickname, password_hash, status FROM app_user WHERE phone=?", phone) {
                listOf(it.getString(1), it.getString(2), it.getString(3), it.getString(4), it.getString(5))
            }

            if (!code.isNullOrEmpty()) {
                if (!SmsService.enabled()) return@post call.badRequest("短信通道未启用，请使用账号密码登录")
                if (!verifySms(phone, code, "login")) return@post call.badRequest("验证码错误或已过期")
            } else if (!password.isNullOrEmpty()) {
                if (user == null || user[3] == null || !Security.check(password, user[3]!!)) {
                    return@post call.respond(HttpStatusCode.Unauthorized, obj("error" to "invalid_credentials", "message" to "手机号或密码错误"))
                }
            } else return@post call.badRequest("请输入验证码或密码")

            val u = if (user != null) Triple(user[0], user[1], user[2]) else createUser(phone)
            if (user != null && user[4] == "disabled") {
                return@post call.respond(HttpStatusCode.Forbidden, obj("error" to "disabled", "message" to "账号已停用"))
            }
            Db.exec("UPDATE app_user SET last_login_at=? WHERE id=?", Db.now(), u.first)
            call.respond(issueLogin(u.first, u.second, u.third))
        }

        post("/auth/password/reset") {
            if (!SmsService.enabled()) {
                return@post call.respond(HttpStatusCode.BadRequest, obj("error" to "sms_disabled", "message" to "短信通道未启用，请联系管理员重置密码"))
            }
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val phone = b.str("phone")?.trim().orEmpty()
            val code = b.str("code")?.trim().orEmpty()
            val newPassword = b.str("newPassword").orEmpty()
            if (!phoneRegex.matches(phone)) return@post call.badRequest("手机号格式不正确")
            if (newPassword.length < 6) return@post call.badRequest("密码至少 6 位")
            if (!verifySms(phone, code, "reset")) return@post call.badRequest("验证码错误或已过期")
            val user = Db.one("SELECT id FROM app_user WHERE phone=?", phone) { it.getString(1) }
                ?: return@post call.notFound("账号不存在，请先使用验证码登录")
            Db.exec("UPDATE app_user SET password_hash=? WHERE id=?", Security.hash(newPassword), user)
            call.ok("message" to "密码已设置，请使用新密码登录")
        }

        get("/auth/me") {
            val uid = call.requireUser() ?: return@get
            val row = Db.one("SELECT id,phone,nickname,status,created_at FROM app_user WHERE id=?", uid) {
                listOf(it.getString(1), it.getString(2), it.getString(3), it.getString(4), it.getLong(5))
            } ?: return@get call.notFound("用户不存在")
            val deviceCount = Db.count("SELECT COUNT(*) FROM device WHERE user_id=?", uid)
            val wxBound = Db.count("SELECT COUNT(*) FROM wechat_binding WHERE user_id=?", uid) > 0
            call.respond(
                obj(
                    "id" to row[0], "phone" to row[1], "nickname" to row[2], "status" to row[3],
                    "createdAt" to row[4], "deviceCount" to deviceCount, "wechatBound" to wxBound
                )
            )
        }

        post("/auth/password") {
            val uid = call.requireUser() ?: return@post
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val oldPassword = b.str("oldPassword").orEmpty()
            val newPassword = b.str("newPassword").orEmpty()
            if (oldPassword.isEmpty()) return@post call.badRequest("请输入原密码")
            if (newPassword.length < 6) return@post call.badRequest("新密码至少 6 位")
            val hash = Db.one("SELECT password_hash FROM app_user WHERE id=?", uid) { it.getString(1) }
            if (hash.isNullOrBlank() || !Security.check(oldPassword, hash)) {
                return@post call.badRequest("原密码不正确")
            }
            Db.exec("UPDATE app_user SET password_hash=? WHERE id=?", Security.hash(newPassword), uid)
            call.ok("message" to "密码修改成功")
        }

        post("/auth/bind-wechat") {
            if (!WeChatService.enabled()) {
                return@post call.respond(
                    HttpStatusCode.Forbidden,
                    obj("error" to "wechat_disabled", "message" to "微信生态功能当前已关闭，请使用手机号登录")
                )
            }
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val code = b.str("code")?.trim().orEmpty()
            if (code.isEmpty()) return@post call.badRequest("缺少微信登录 code")
            val session = WeChatService.code2Session(code)
                ?: return@post call.respond(HttpStatusCode.BadGateway, obj("error" to "wechat_failed", "message" to "微信登录失败"))
            val openid = session.first
            val unionid = session.second
            // 1) 小程序 openid 已绑定；2) 同一开放平台 unionid 已绑定（服务号→小程序免登录）
            var bound = WeChatService.userByMiniOpenid(openid)
            if (bound == null && !unionid.isNullOrBlank()) {
                bound = WeChatService.userByUnionid(unionid)
            }
            if (bound != null) {
                val user = Db.one(
                    "SELECT id,phone,nickname FROM app_user WHERE id=?", bound.first
                ) { Triple(it.getString(1), it.getString(2), it.getString(3)) }
                    ?: return@post call.notFound("账号不存在")
                // 补齐 unionid / 小程序 openid，供后续服务号通知与免登录使用
                WeChatService.updateUnionid(user.first, unionid)
                Db.exec(
                    "UPDATE wechat_binding SET openid=? WHERE user_id=? AND (openid IS NULL OR openid='')",
                    openid, user.first
                )
                Db.exec("UPDATE app_user SET last_login_at=? WHERE id=?", Db.now(), user.first)
                return@post call.respond(issueLogin(user.first, user.second, user.third))
            }
            val phone = b.str("phone")?.trim().orEmpty()
            val smsCode = b.str("smsCode")?.trim().orEmpty()
            val password = b.str("password").orEmpty()
            if (!phoneRegex.matches(phone)) {
                return@post call.respond(
                    HttpStatusCode.BadRequest,
                    obj("error" to "bind_required", "message" to "首次微信登录需要绑定手机号")
                )
            }
            val existingAccount = Db.one(
                "SELECT id,phone,nickname,password_hash,status FROM app_user WHERE phone=?", phone
            ) {
                listOf(it.getString(1), it.getString(2), it.getString(3), it.getString(4), it.getString(5))
            }
            val user: Triple<String, String, String>
            if (password.isNotEmpty()) {
                // 小程序首次登录：通过账号密码绑定微信 openid
                if (existingAccount == null || existingAccount[3] == null || !Security.check(password, existingAccount[3]!!)) {
                    return@post call.respond(HttpStatusCode.Unauthorized, obj("error" to "invalid_credentials", "message" to "手机号或密码错误"))
                }
                if (existingAccount[4] == "disabled") {
                    return@post call.respond(HttpStatusCode.Forbidden, obj("error" to "disabled", "message" to "账号已停用"))
                }
                user = Triple(existingAccount[0], existingAccount[1], existingAccount[2])
            } else {
                if (!SmsService.enabled()) {
                    return@post call.respond(HttpStatusCode.BadRequest, obj("error" to "sms_disabled", "message" to "短信通道未启用，请使用账号密码登录绑定"))
                }
                if (!verifySms(phone, smsCode, "bind")) return@post call.badRequest("验证码错误或已过期")
                user = resolveUser(phone)
            }
            // 复用该用户已有绑定行（可能来自服务号绑定），补齐小程序 openid
            val existing = Db.one("SELECT id FROM wechat_binding WHERE user_id=? ORDER BY created_at ASC LIMIT 1", user.first) { it.getString(1) }
            if (existing != null) {
                Db.exec("UPDATE wechat_binding SET openid=?, unionid=COALESCE(?, unionid) WHERE id=?", openid, unionid, existing)
            } else {
                Db.exec(
                    "INSERT INTO wechat_binding(id,user_id,openid,unionid,created_at) VALUES(?,?,?,?,?)",
                    Db.uuid(), user.first, openid, unionid, Db.now()
                )
            }
            Db.exec("UPDATE app_user SET last_login_at=? WHERE id=?", Db.now(), user.first)
            call.respond(issueLogin(user.first, user.second, user.third))
        }

        // ------------------------------------------------------ 微信开放平台扫码登录
        post("/auth/wechat/qr/start") {
            if (!WeChatService.enabled()) {
                return@post call.respond(
                    HttpStatusCode.Forbidden,
                    obj("error" to "wechat_disabled", "message" to "微信生态功能当前已关闭")
                )
            }
            val started = WeChatQrService.start()
                ?: return@post call.respond(
                    HttpStatusCode.BadRequest,
                    obj(
                        "error" to "wechat_qr_not_configured",
                        "message" to "微信扫码登录未配置，请在管理后台「系统设置 → 微信生态配置」中填写微信开放平台网站应用信息"
                    )
                )
            call.respond(
                obj(
                    "state" to started.state,
                    "qrUrl" to started.qrUrl,
                    "expiresIn" to started.expiresIn
                )
            )
        }

        get("/auth/wechat/qr/poll") {
            if (!WeChatService.enabled()) {
                return@get call.respond(HttpStatusCode.Forbidden, obj("error" to "wechat_disabled", "message" to "微信生态功能当前已关闭"))
            }
            val state = call.q("state")
            if (state.isBlank()) return@get call.badRequest("缺少登录状态")
            val session = WeChatQrService.get(state)
                ?: return@get call.respond(obj("status" to "expired"))
            if (session.expiresAt < Db.now() && session.status != "authorized") {
                WeChatQrService.expire(state)
                return@get call.respond(obj("status" to "expired"))
            }
            when (session.status) {
                "authorized" -> {
                    val consumed = WeChatQrService.consumeAuthorized(state)
                        ?: return@get call.respond(obj("status" to "expired"))
                    val uid = consumed.userId ?: return@get call.respond(obj("status" to "expired"))
                    val user = Db.one("SELECT id,phone,nickname,status FROM app_user WHERE id=?", uid) {
                        listOf(it.getString(1), it.getString(2), it.getString(3), it.getString(4))
                    } ?: return@get call.notFound("账号不存在")
                    if (user[3] == "disabled") {
                        return@get call.respond(HttpStatusCode.Forbidden, obj("error" to "disabled", "message" to "账号已停用"))
                    }
                    Db.exec("UPDATE app_user SET last_login_at=? WHERE id=?", Db.now(), uid)
                    val login = issueLogin(user[0], user[1], user[2])
                    call.respond(buildJsonObject {
                        put("status", "authorized")
                        login.forEach { (k, v) -> put(k, v) }
                    })
                }
                "need_bind" -> call.respond(
                    obj(
                        "status" to "need_bind",
                        "bindTicket" to session.bindTicket,
                        "expiresIn" to WeChatQrService.remainingSeconds(session)
                    )
                )
                else -> call.respond(
                    obj(
                        "status" to if (session.status == "consumed" || session.status == "expired" || session.expiresAt < Db.now()) "expired" else "pending"
                    )
                )
            }
        }

        post("/auth/wechat/qr/bind") {
            if (!WeChatService.enabled()) {
                return@post call.respond(HttpStatusCode.Forbidden, obj("error" to "wechat_disabled", "message" to "微信生态功能当前已关闭"))
            }
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val state = b.str("state")?.trim().orEmpty()
            val bindTicket = b.str("bindTicket")?.trim().orEmpty()
            val phone = b.str("phone")?.trim().orEmpty()
            val smsCode = b.str("code")?.trim().orEmpty()
            if (state.isBlank() || bindTicket.isBlank()) return@post call.badRequest("缺少登录状态")
            if (!phoneRegex.matches(phone)) return@post call.badRequest("手机号格式不正确")
            val session = WeChatQrService.get(state)
                ?: return@post call.badRequest("二维码已失效，请重新扫码")
            if (session.status != "need_bind" || session.bindTicket.isNullOrBlank() || session.bindTicket != bindTicket) {
                return@post call.badRequest("二维码已失效，请重新扫码")
            }
            if (session.expiresAt < Db.now()) {
                WeChatQrService.expire(state)
                return@post call.badRequest("二维码已过期，请重新扫码")
            }
            if (!verifySms(phone, smsCode, "bind")) return@post call.badRequest("验证码错误或已过期")
            val webOpenid = session.webOpenid.orEmpty()
            if (webOpenid.isBlank()) return@post call.badRequest("微信身份信息缺失，请重新扫码")
            val user = resolveUser(phone)
            val status = Db.one("SELECT status FROM app_user WHERE id=?", user.first) { it.getString(1) }
            if (status == "disabled") {
                return@post call.respond(HttpStatusCode.Forbidden, obj("error" to "disabled", "message" to "账号已停用"))
            }
            WeChatService.linkWebOpenid(user.first, webOpenid, session.unionid)
            if (!WeChatQrService.completeBind(state, user.first)) {
                return@post call.badRequest("二维码已失效，请重新扫码")
            }
            Db.exec("UPDATE app_user SET last_login_at=? WHERE id=?", Db.now(), user.first)
            call.respond(issueLogin(user.first, user.second, user.third))
        }

        get("/devices") {
            val uid = call.requireUser() ?: return@get
            val rows = Db.list(
                "SELECT id,device_id,name,platform,app_version,status,enabled,last_seen FROM device WHERE user_id=? ORDER BY created_at DESC",
                uid
            ) {
                val devId = it.getString(2)
                obj(
                    "id" to it.getString(1), "deviceId" to devId, "name" to it.getString(3),
                    "platform" to it.getString(4), "appVersion" to it.getString(5),
                    "status" to GatewayHub.statusOf(devId), "enabled" to it.getBoolean(7),
                    "lastSeen" to (it.getObject(8) as? Long)
                )
            }
            call.respond(arr(rows))
        }

        put("/devices/{id}") {
            val uid = call.requireUser() ?: return@put
            val id = call.parameters["id"] ?: return@put call.badRequest("缺少设备 ID")
            val b = call.bodyJson() ?: return@put call.badRequest("请求体格式错误")
            val name = b.str("name")?.trim()
            if (name.isNullOrEmpty()) return@put call.badRequest("名称不能为空")
            val n = Db.exec("UPDATE device SET name=? WHERE id=? AND user_id=?", name, id, uid)
            if (n == 0) return@put call.notFound("设备不存在")
            call.ok("message" to "已更新")
        }

        // 与桌面客户端 sync_integrations 的可见性规则保持一致：
        // 仅返回已配置密钥的云端模型与本地模型（localhost/127.0.0.1/ollama），
        // 保证小程序模型列表与客户端可选模型完全同步。
        // 客户端版本升级：返回每个平台的最新启用版本
        get("/app-releases") {
            call.requireUser() ?: return@get
            val rows = Db.list(
                "SELECT DISTINCT ON (platform) id,platform,version,download_url,notes,updated_at" +
                    " FROM app_release WHERE enabled=TRUE ORDER BY platform, updated_at DESC"
            ) {
                obj(
                    "id" to it.getString(1), "platform" to it.getString(2), "version" to it.getString(3),
                    "downloadUrl" to it.getString(4), "notes" to (it.getString(5) ?: ""),
                    "updatedAt" to it.getLong(6)
                )
            }
            call.respond(arr(rows))
        }

        // ---------------------------------------------------------- 知识库（只读）
        get("/knowledge/catalog") {
            val uid = call.requireUser() ?: return@get
            // 组织隔离：用户可见「自身组织节点 + 全部后代节点」及公共资源（只向下不向上）
            val (orgClause, orgArgs) = orgScopeClause("d.org_id", userResourceOrgIds(uid))
            val rows = Db.list(
                "SELECT d.id,d.title,d.category,d.summary,d.tags,d.current_version" +
                    " FROM doc d JOIN doc_version v ON v.doc_id=d.id AND v.version=d.current_version AND v.status='published'" +
                    " WHERE d.status='published' AND $orgClause ORDER BY d.category ASC, d.title ASC",
                *orgArgs.toTypedArray()
            ) {
                obj(
                    "id" to it.getString(1), "title" to it.getString(2), "category" to (it.getString(3) ?: "未分类"),
                    "summary" to (it.getString(4) ?: ""), "tags" to (it.getString(5) ?: ""),
                    "version" to (it.getString(6) ?: "")
                )
            }
            val categories = rows.groupBy { (it as kotlinx.serialization.json.JsonObject)["category"]?.toString()?.trim('"') ?: "未分类" }
                .map { (cat, list) -> obj("name" to cat, "documents" to arr(list)) }
            call.respond(obj("documents" to arr(rows), "categories" to arr(categories), "count" to rows.size))
        }

        get("/knowledge/search") {
            val uid = call.requireUser() ?: return@get
            val q = call.q("q").trim()
            if (q.isEmpty()) return@get call.badRequest("缺少查询词 q")
            val limit = call.qInt("limit", 6).coerceIn(1, 10)
            val like = "%" + q.replace("%", "\\%").replace("_", "\\_") + "%"
            val tagList = call.q("tags").split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
            val tagSql = if (tagList.isEmpty()) "" else
                " AND (" + tagList.joinToString(" OR ") { "d.tags ILIKE ?" } + ")"
            val (orgClause, orgArgs) = orgScopeClause("d.org_id", userResourceOrgIds(uid))
            val args = mutableListOf<Any?>(like, like, like, like)
            tagList.forEach { args.add("%$it%") }
            args.addAll(orgArgs)
            args.add(like)
            args.add(like)
            args.add(limit)
            val rows = Db.list(
                "SELECT s.id,d.id,d.title,d.category,v.version,s.heading_path,s.content,d.summary" +
                    " FROM doc_section s JOIN doc d ON d.id=s.doc_id" +
                    " JOIN doc_version v ON v.id=s.version_id" +
                    " WHERE d.status='published' AND v.status='published'" +
                    " AND (s.content ILIKE ? OR s.heading_path ILIKE ? OR d.title ILIKE ? OR d.summary ILIKE ?)" +
                    tagSql + " AND $orgClause" +
                    " ORDER BY (CASE WHEN d.title ILIKE ? THEN 0 ELSE 1 END)," +
                    " (CASE WHEN d.summary ILIKE ? THEN 0 ELSE 1 END), length(s.content) ASC LIMIT ?",
                *args.toTypedArray()
            ) {
                val content = it.getString(7) ?: ""
                val idx = content.indexOf(q, ignoreCase = true)
                val start = if (idx > 60) idx - 60 else 0
                val end = minOf(start + 220, content.length)
                val snippet = (if (start > 0) "…" else "") + content.substring(start, end) + (if (end < content.length) "…" else "")
                obj(
                    "sectionId" to it.getString(1), "docId" to it.getString(2), "title" to it.getString(3),
                    "category" to (it.getString(4) ?: "未分类"), "version" to it.getString(5),
                    "headingPath" to (it.getString(6) ?: ""), "snippet" to snippet,
                    "docSummary" to (it.getString(8) ?: "")
                )
            }
            call.respond(obj("query" to q, "hits" to arr(rows), "count" to rows.size))
        }

        get("/knowledge/sections/{id}") {
            val uid = call.requireUser() ?: return@get
            val id = call.parameters["id"] ?: return@get call.badRequest("缺少章节 ID")
            val (orgClause, orgArgs) = orgScopeClause("d.org_id", userResourceOrgIds(uid))
            val row = Db.one(
                "SELECT s.id,d.id,d.title,d.category,v.version,v.id,s.heading_path,s.content,s.summary" +
                    " FROM doc_section s JOIN doc d ON d.id=s.doc_id" +
                    " JOIN doc_version v ON v.id=s.version_id" +
                    " WHERE s.id=? AND d.status='published' AND v.status='published' AND $orgClause",
                id, *orgArgs.toTypedArray()
            ) {
                obj(
                    "sectionId" to it.getString(1), "docId" to it.getString(2), "title" to it.getString(3),
                    "category" to (it.getString(4) ?: "未分类"), "version" to it.getString(5),
                    "versionId" to it.getString(6), "headingPath" to (it.getString(7) ?: ""),
                    "content" to (it.getString(8) ?: ""), "summary" to (it.getString(9) ?: "")
                )
            } ?: return@get call.notFound("章节不存在或未发布")
            AuditLog.record(uid, null, null, "knowledge", "阅读文档章节", row.str("title"), row.str("headingPath"))
            call.respond(row)
        }

        get("/models") {
            call.requireUser() ?: return@get
            val rows = Db.list(
                "SELECT id,provider,name,default_model,base_url,api_key_enc FROM model_preset WHERE enabled=TRUE ORDER BY created_at ASC"
            ) {
                val apiKey = Crypto.decrypt(it.getString(6)) ?: ""
                val provider = it.getString(2).orEmpty().lowercase()
                val baseUrl = it.getString(5).orEmpty().lowercase()
                val isLocal = baseUrl.contains("127.0.0.1") || baseUrl.contains("localhost") ||
                    baseUrl.contains("0.0.0.0") || provider == "ollama"
                if (apiKey.isEmpty() && !isLocal) null else obj(
                    "id" to it.getString(1), "provider" to it.getString(2), "name" to it.getString(3),
                    "defaultModel" to it.getString(4), "baseUrl" to it.getString(5),
                    "hasApiKey" to apiKey.isNotEmpty()
                )
            }.filterNotNull()
            call.respond(arr(rows))
        }

        get("/tasks") {
            val uid = call.requireUser() ?: return@get
            val page = call.qInt("page", 1).coerceAtLeast(1)
            val size = call.qInt("size", 20).coerceIn(1, 100)
            val deviceId = call.q("deviceId")
            val where = StringBuilder(" WHERE t.user_id=?")
            val args = mutableListOf<Any?>(uid)
            if (deviceId.isNotBlank()) { where.append(" AND t.device_id=?"); args.add(deviceId) }
            val total = Db.count("SELECT COUNT(*) FROM task t$where", *args.toTypedArray())
            val rows = Db.list(
                "SELECT t.id,t.title,t.status,t.model,t.pinned,t.artifacts_json,t.created_at,t.updated_at,t.device_id,d.name,t.summary,t.prompt" +
                    " FROM task t LEFT JOIN device d ON d.device_id=t.device_id$where" +
                    " ORDER BY t.updated_at DESC LIMIT ? OFFSET ?",
                *args.toTypedArray(), size, (page - 1) * size
            ) {
                val arts = artifactsOf(it.getString(6))
                val summary = plainTextSummary(it.getString(11)?.takeIf { v -> v.isNotBlank() } ?: it.getString(12), 500)
                obj(
                    "id" to it.getString(1), "title" to it.getString(2), "status" to it.getString(3),
                    "model" to it.getString(4), "pinned" to it.getBoolean(5),
                    "summary" to summary,
                    "artifacts" to arts, "artifactTags" to tags(arts),
                    "createdAt" to it.getLong(7), "updatedAt" to it.getLong(8),
                    "deviceId" to it.getString(9), "deviceName" to (it.getString(10) ?: "未绑定设备")
                )
            }
            call.respond(paged(rows, total, page, size))
        }

        post("/tasks") {
            val uid = call.requireUser() ?: return@post
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val title = b.str("title")?.trim().orEmpty()
            val prompt = b.str("prompt")?.trim().orEmpty()
            if (title.isEmpty() || prompt.isEmpty()) return@post call.badRequest("任务名称与描述不能为空")
            var deviceId = b.str("deviceId")?.trim().orEmpty()
            if (deviceId.isEmpty()) {
                deviceId = Db.one(
                    "SELECT device_id FROM device WHERE user_id=? AND enabled=TRUE ORDER BY status='online' DESC, created_at DESC",
                    uid
                ) { it.getString(1) } ?: ""
            }
            if (deviceId.isEmpty()) return@post call.badRequest("请先在桌面端注册智能体客户端")
            val device = Db.one(
                "SELECT name,enabled FROM device WHERE device_id=? AND user_id=?", deviceId, uid
            ) { it.getString(1) to it.getBoolean(2) } ?: return@post call.badRequest("设备不存在或不属于当前账号")
            if (!device.second) return@post call.badRequest("设备已停用")
            val id = Db.uuid()
            val model = b.str("model")
            Db.exec(
                "INSERT INTO task(id,user_id,device_id,title,prompt,summary,status,model,pinned,source,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,FALSE,?,?,?)",
                id, uid, deviceId, title, prompt, plainTextSummary(prompt, 500), "Pending", model, "mobile", Db.now(), Db.now()
            )
            Db.exec(
                "INSERT INTO message(id,task_id,role,content,created_at) VALUES(?,?,?,?,?)",
                Db.uuid(), id, "user", prompt, Db.now()
            )
            val online = GatewayHub.enqueue(deviceId, uid, id, buildJsonObject {
                put("type", "command")
                put("command", buildJsonObject {
                    put("action", "task.create")
                    put("taskId", id)
                    put("title", title)
                    put("prompt", prompt)
                    if (model != null) put("model", model)
                })
            })
            if (online) Db.exec("UPDATE task SET status='Running', updated_at=? WHERE id=?", Db.now(), id)
            AuditLog.record(uid, deviceId, id, "task", "创建任务", title, prompt, model, createdAt = Db.now())
            call.ok("id" to id, "status" to if (online) "Running" else "Pending", "deviceName" to device.first)
        }

        get("/tasks/{id}") {
            val uid = call.requireUser() ?: return@get
            val id = call.parameters["id"] ?: return@get call.badRequest("缺少任务 ID")
            val task = Db.one(
                "SELECT t.id,t.title,t.prompt,t.status,t.model,t.pinned,t.artifacts_json,t.created_at,t.updated_at,t.device_id,d.name,t.summary" +
                    " FROM task t LEFT JOIN device d ON d.device_id=t.device_id WHERE t.id=? AND t.user_id=?",
                id, uid
            ) {
                val arts = artifactsOf(it.getString(7))
                val summary = plainTextSummary(it.getString(12)?.takeIf { v -> v.isNotBlank() } ?: it.getString(3), 500)
                obj(
                    "id" to it.getString(1), "title" to it.getString(2), "prompt" to it.getString(3),
                    "summary" to summary,
                    "status" to it.getString(4), "model" to it.getString(5), "pinned" to it.getBoolean(6),
                    "artifacts" to arts, "artifactTags" to tags(arts),
                    "createdAt" to it.getLong(8), "updatedAt" to it.getLong(9),
                    "deviceId" to it.getString(10), "deviceName" to (it.getString(11) ?: "未绑定设备")
                )
            } ?: return@get call.notFound("任务不存在")
            val showMessages = Db.setting("wechat.miniProgramShowMessages", "false") == "true"
            val messages = if (!showMessages) emptyList() else Db.list(
                "SELECT id,role,content,tools_json,created_at FROM message WHERE task_id=? ORDER BY created_at ASC", id
            ) {
                obj(
                    "id" to it.getString(1), "role" to it.getString(2), "content" to it.getString(3),
                    "tools" to (it.getString(4)?.let { t -> runCatching { J.parseToJsonElement(t) }.getOrNull() }),
                    "createdAt" to it.getLong(5)
                )
            }
            call.respond(obj("task" to task, "messages" to arr(messages), "showMessages" to showMessages))
        }

        post("/tasks/{id}/messages") {
            val uid = call.requireUser() ?: return@post
            val id = call.parameters["id"] ?: return@post call.badRequest("缺少任务 ID")
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            var content = b.str("content")?.trim().orEmpty()
            // 附件：base64 传给客户端写入工作区后随消息发送
            val attachmentsIn = (b["attachments"] as? JsonArray)?.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val name = o.str("name")?.trim()?.take(200).orEmpty()
                val mime = o.str("mime")?.trim()?.take(120).orEmpty().ifEmpty { "application/octet-stream" }
                val data = o.str("data").orEmpty()
                if (name.isEmpty() || data.isEmpty()) return@mapNotNull null
                val bytesLen = runCatching { java.util.Base64.getDecoder().decode(data).size }.getOrDefault(0)
                if (bytesLen <= 0 || bytesLen > 4 * 1024 * 1024) return@mapNotNull null
                Triple(name, mime, data)
            }.orEmpty().take(3)
            if (content.isEmpty() && attachmentsIn.isEmpty()) return@post call.badRequest("消息内容不能为空")
            if (content.isEmpty()) content = "发送了文件：" + attachmentsIn.joinToString("、") { it.first }
            val task = Db.one("SELECT device_id,status,title FROM task WHERE id=? AND user_id=?", id, uid) {
                Triple(it.getString(1), it.getString(2), it.getString(3))
            } ?: return@post call.notFound("任务不存在")
            // 任何状态（完成/停止/失败/待审批）都允许继续发送消息，任务可无限续聊
            val toolsJson = if (attachmentsIn.isEmpty()) null else buildJsonObject {
                put("attachments", arr(attachmentsIn.map { (name, mime, _) -> obj("name" to name, "mime" to mime) }))
            }.toString()
            Db.exec("INSERT INTO message(id,task_id,role,content,tools_json,created_at) VALUES(?,?,?,?,?,?)",
                Db.uuid(), id, "user", content, toolsJson, Db.now())
            Db.exec("UPDATE task SET updated_at=? WHERE id=?", Db.now(), id)
            refreshTaskSummary(id)
            AuditLog.record(uid, task.first, id, "instruction", "发送指令", task.third, content, createdAt = Db.now())
            val online = task.first != null && GatewayHub.enqueue(task.first!!, uid, id, buildJsonObject {
                put("type", "command")
                put("command", buildJsonObject {
                    put("action", "task.message")
                    put("taskId", id)
                    put("content", content)
                    if (attachmentsIn.isNotEmpty()) {
                        put("attachments", arr(attachmentsIn.map { (name, mime, data) ->
                            obj("name" to name, "mime" to mime, "data" to data)
                        }))
                    }
                })
            })
            if (online) Db.exec("UPDATE task SET status='Running', updated_at=? WHERE id=?", Db.now(), id)
            call.ok("message" to if (online) "已发送" else "设备离线，指令将在上线后送达", "delivered" to online)
        }

        // 小程序授权卡片：允许 / 拒绝 OpenCode 权限请求
        post("/tasks/{id}/approval") {
            val uid = call.requireUser() ?: return@post
            val id = call.parameters["id"] ?: return@post call.badRequest("缺少任务 ID")
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val permissionId = b.str("permissionId")?.trim().orEmpty()
            val allow = b["allow"]?.let { (it as? JsonPrimitive)?.booleanOrNull } ?: false
            if (permissionId.isEmpty()) return@post call.badRequest("缺少 permissionId")
            val task = Db.one("SELECT device_id FROM task WHERE id=? AND user_id=?", id, uid) { it.getString(1) }
                ?: return@post call.notFound("任务不存在")
            val deviceId = task
            Db.exec("UPDATE task SET status=?, updated_at=? WHERE id=?", if (allow) "Running" else "WaitingApproval", Db.now(), id)
            val online = GatewayHub.enqueue(deviceId, uid, id, buildJsonObject {
                put("type", "command")
                put("command", buildJsonObject {
                    put("action", "permission.reply")
                    put("taskId", id)
                    put("permissionId", permissionId)
                    put("allow", allow)
                })
            })
            AuditLog.record(uid, deviceId, id, "approval", if (allow) "允许授权" else "拒绝授权", permissionId, null, createdAt = Db.now())
            call.ok("message" to if (online) "已发送授权结果" else "客户端离线，指令将在上线后送达", "delivered" to online)
        }

        post("/tasks/{id}/rename") {
            val uid = call.requireUser() ?: return@post
            val id = call.parameters["id"] ?: return@post call.badRequest("缺少任务 ID")
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val title = b.str("title")?.trim().orEmpty()
            if (title.isEmpty()) return@post call.badRequest("任务名称不能为空")
            val n = Db.exec("UPDATE task SET title=?, updated_at=? WHERE id=? AND user_id=?", title.take(200), Db.now(), id, uid)
            if (n == 0) return@post call.notFound("任务不存在")
            call.ok("message" to "已重命名")
        }

        post("/tasks/{id}/stop") {
            val uid = call.requireUser() ?: return@post
            val id = call.parameters["id"] ?: return@post call.badRequest("缺少任务 ID")
            val deviceId = Db.one("SELECT device_id FROM task WHERE id=? AND user_id=?", id, uid) { it.getString(1) }
                ?: return@post call.notFound("任务不存在")
            val online = deviceId != null && GatewayHub.enqueue(deviceId!!, uid, id, buildJsonObject {
                put("type", "command")
                put("command", buildJsonObject {
                    put("action", "task.stop"); put("taskId", id)
                })
            })
            val oldTitle = Db.one("SELECT title FROM task WHERE id=?", id) { it.getString(1) }
            Db.exec("UPDATE task SET status='Cancelled', updated_at=? WHERE id=?", Db.now(), id)
            AuditLog.record(uid, deviceId, id, "task", "停止任务", oldTitle, "用户下发停止指令", createdAt = Db.now())
            call.ok("message" to if (online) "已停止" else "设备离线，指令将在上线后送达")
        }

        // 客户端同步：后台配置的模型/API/数据库连接（含密钥）下发给已登录用户
        get("/integrations") {
            val uid = call.requireUser() ?: return@get
            // 组织隔离：集成资源按「用户组织节点 + 全部后代节点」可见，另含公共资源
            val userOrgIds = userResourceOrgIds(uid)
            val (apiClause, apiArgs) = orgScopeClause("org_id", userOrgIds)
            val (dbClause, dbArgs) = orgScopeClause("org_id", userOrgIds)
            val models = Db.list(
                "SELECT id,provider,name,base_url,default_model,api_key_enc FROM model_preset WHERE enabled=TRUE ORDER BY created_at ASC"
            ) {
                obj(
                    "id" to it.getString(1), "provider" to it.getString(2), "name" to it.getString(3),
                    "baseUrl" to it.getString(4), "defaultModel" to it.getString(5),
                    "apiKey" to (Crypto.decrypt(it.getString(6)) ?: "")
                )
            }
            val connectors = Db.list(
                "SELECT id,name,base_url,auth_type,auth_config_enc,endpoints FROM api_connector" +
                    " WHERE enabled=TRUE AND $apiClause ORDER BY created_at DESC",
                *apiArgs.toTypedArray()
            ) {
                obj(
                    "id" to it.getString(1), "name" to it.getString(2), "baseUrl" to it.getString(3),
                    "authType" to it.getString(4), "authConfig" to (Crypto.decrypt(it.getString(5)) ?: ""),
                    "endpoints" to (it.getString(6) ?: "[]")
                )
            }
            val databases = Db.list(
                "SELECT id,name,db_type,host,port,database_name,username,password_enc,read_only,note,description,semantic_json" +
                    " FROM db_template WHERE enabled=TRUE AND $dbClause ORDER BY created_at DESC",
                *dbArgs.toTypedArray()
            ) {
                obj(
                    "id" to it.getString(1), "name" to it.getString(2), "dbType" to it.getString(3),
                    "host" to it.getString(4), "port" to (it.getObject(5) as? Int),
                    "databaseName" to it.getString(6), "username" to it.getString(7),
                    "password" to (Crypto.decrypt(it.getString(8)) ?: ""),
                    "readOnly" to it.getBoolean(9), "note" to (it.getString(10) ?: ""),
                    "description" to (it.getString(11) ?: ""), "semanticJson" to (it.getString(12) ?: "")
                )
            }
            call.respond(obj("models" to arr(models), "apiConnectors" to arr(connectors), "dbTemplates" to arr(databases), "syncedAt" to Db.now()))
        }

        post("/audit/events") {
            val uid = call.requireUser() ?: return@post
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val events = b["events"] as? JsonArray ?: JsonArray(listOf(b))
            var count = 0
            events.forEach { el ->
                val o = el as? JsonObject ?: return@forEach
                val category = o.str("category")?.takeIf { it.isNotBlank() } ?: return@forEach
                val action = o.str("action")?.takeIf { it.isNotBlank() } ?: category
                val taskId = o.str("taskId")?.takeIf { it.isNotBlank() }
                // 仅允许上报本人任务相关事件
                val validTask = taskId == null || Db.count("SELECT COUNT(*) FROM task WHERE id=? AND user_id=?", taskId, uid) > 0L
                if (!validTask) return@forEach
                AuditLog.record(
                    uid, o.str("deviceId"), taskId, category, action, o.str("target"), o.str("detail"),
                    o.str("model"),
                    o.long("promptTokens") ?: 0L, o.long("completionTokens") ?: 0L,
                    o.long("totalTokens") ?: ((o.long("promptTokens") ?: 0L) + (o.long("completionTokens") ?: 0L)),
                    o.long("durationMs") ?: 0L, o.str("status") ?: "success",
                    o.long("createdAt")?.takeIf { it > 0 } ?: Db.now()
                )
                count++
            }
            call.ok("message" to "已记录 $count 条审计事件", "count" to count)
        }

        get("/notifications/settings") {
            val uid = call.requireUser() ?: return@get
            val raw = Db.one("SELECT notify_json FROM app_user WHERE id=?", uid) { it.getString(1) }
            val defaults = obj(
                "taskDone" to true, "approval" to true, "taskFailed" to true,
                "offline" to true, "ops" to true
            )
            val merged = if (raw.isNullOrBlank()) defaults else {
                val parsed = runCatching { J.parseToJsonElement(raw).jsonObject }.getOrNull()
                if (parsed == null) defaults else buildJsonObject {
                    defaults.forEach { (k, v) -> put(k, (parsed[k] ?: v)) }
                }
            }
            call.respond(merged)
        }

        put("/notifications/settings") {
            val uid = call.requireUser() ?: return@put
            val b = call.bodyJson() ?: return@put call.badRequest("请求体格式错误")
            val allowed = setOf("taskDone", "approval", "taskFailed", "offline", "ops")
            // 兼容旧版小程序的字段命名，统一映射到服务端规范键
            val aliases = mapOf(
                "taskCompleted" to "taskDone", "needApproval" to "approval",
                "deviceOffline" to "offline", "marketing" to "ops"
            )
            val map = buildJsonObject {
                b.forEach { (k, v) ->
                    if (v is JsonPrimitive) {
                        val key = if (k in allowed) k else aliases[k]
                        if (key != null) put(key, v.booleanOrNull ?: true)
                    }
                }
            }
            if (map.isEmpty()) return@put call.badRequest("未提供有效的通知设置项")
            Db.exec("UPDATE app_user SET notify_json=? WHERE id=?", map.toString(), uid)
            call.ok("message" to "通知设置已保存")
        }
    }

    // ---------------------------------------------------------- 智能体客户端注册与事件上报
    route("/gateway") {
        post("/devices/register") {
            val uid = call.requireUser() ?: return@post
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val deviceId = b.str("deviceId")?.trim().orEmpty()
            val platform = b.str("platform")?.trim().orEmpty()
            val appVersion = b.str("appVersion")?.trim().orEmpty().ifEmpty { "1.0.0" }
            if (deviceId.isEmpty() || platform.isEmpty()) return@post call.badRequest("deviceId 与 platform 不能为空")
            val deviceToken = token(32)
            val hash = Db.sha256(deviceToken)
            val name = b.str("deviceName")?.trim()?.takeIf { it.isNotEmpty() } ?: "智能体客户端"
            val existing = Db.one("SELECT id FROM device WHERE device_id=?", deviceId) { it.getString(1) }
            if (existing != null) {
                Db.exec(
                    "UPDATE device SET user_id=?,name=?,platform=?,app_version=?,token_hash=?,enabled=TRUE,status='offline' WHERE id=?",
                    uid, name, platform, appVersion, hash, existing
                )
                Db.exec("DELETE FROM device_command WHERE device_id=? AND status='pending'", deviceId)
            } else {
                Db.exec(
                    "INSERT INTO device(id,user_id,device_id,name,platform,app_version,public_key,token_hash,status,enabled,last_seen,created_at) VALUES(?,?,?,?,?,?,?,?,?,TRUE,?,?)",
                    Db.uuid(), uid, deviceId, name, platform, appVersion, b.str("publicKey"),
                    hash, "offline", Db.now(), Db.now()
                )
            }
            val base = Db.setting("gatewayBaseUrl", "http://127.0.0.1:${Cfg.port}").trimEnd('/')
            call.respond(
                obj(
                    "deviceId" to deviceId,
                    "deviceToken" to deviceToken,
                    "wsUrl" to "$base/ws/device?deviceId=$deviceId&token=$deviceToken",
                    "heartbeatSeconds" to 30
                )
            )
        }

        delete("/tasks/{id}/artifacts/{name}") {
            val deviceId = call.requireDevice() ?: return@delete
            val taskId = call.parameters["id"] ?: return@delete call.badRequest("缺少任务 ID")
            val name = call.parameters["name"] ?: return@delete call.badRequest("缺少交付物名称")
            val owner = Db.one("SELECT device_id FROM task WHERE id=?", taskId) { it.getString(1) }
            if (owner == null || owner != deviceId) return@delete call.notFound("任务不存在")
            val n = Db.exec("DELETE FROM artifact_blob WHERE task_id=? AND name=?", taskId, name)
            // 同步清理任务元数据里的同名交付物。任务列表/详情接口返回的 artifacts
            // 直接取自 task.artifacts_json，只删 blob 的话客户端重启或换端拉取任务时
            // 会按旧元数据把已删除的交付物重新写回本地。
            val metaRemoved = Db.one("SELECT artifacts_json FROM task WHERE id=?", taskId) { it.getString(1) }
                ?.let { raw ->
                    val arr = artifactsOf(raw)
                    val kept = arr.filterNot { (it as? JsonObject)?.str("name") == name }
                    if (kept.size != arr.size) {
                        Db.exec(
                            "UPDATE task SET artifacts_json=?, updated_at=? WHERE id=?",
                            JsonArray(kept).toString(), Db.now(), taskId
                        )
                        arr.size - kept.size
                    } else {
                        0
                    }
                } ?: 0
            call.ok("message" to "已删除", "count" to n, "metaRemoved" to metaRemoved)
        }

        post("/tasks/{id}/artifacts/upload") {
            val deviceId = call.requireDevice() ?: return@post
            val taskId = call.parameters["id"] ?: return@post call.badRequest("缺少任务 ID")
            val owner = Db.one("SELECT device_id FROM task WHERE id=?", taskId) { it.getString(1) }
            if (owner == null || owner != deviceId) return@post call.notFound("任务不存在")
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val name = b.str("name")?.trim().orEmpty()
            val contentBase64 = b.str("contentBase64").orEmpty()
            if (name.isEmpty() || contentBase64.isEmpty()) return@post call.badRequest("缺少文件名或文件内容")
            val bytes = runCatching { java.util.Base64.getDecoder().decode(contentBase64) }
                .getOrElse { return@post call.badRequest("文件内容不是合法的 Base64") }
            val mime = b.str("mime")?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
            ArtifactStore.save(taskId, name, mime, bytes)
            call.ok("message" to "交付物文件已保存", "sizeBytes" to bytes.size)
        }

        post("/audit/events") {
            val deviceId = call.requireDevice() ?: return@post
            val userId = Db.one("SELECT user_id FROM device WHERE device_id=?", deviceId) { it.getString(1) }
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val events = b["events"] as? JsonArray ?: JsonArray(listOf(b))
            var count = 0
            events.forEach { el ->
                val o = el as? JsonObject ?: return@forEach
                val category = o.str("category")?.takeIf { it.isNotBlank() } ?: return@forEach
                val action = o.str("action")?.takeIf { it.isNotBlank() } ?: category
                val taskId = o.str("taskId")?.takeIf { it.isNotBlank() }
                if (taskId != null && Db.count("SELECT COUNT(*) FROM task WHERE id=? AND device_id=?", taskId, deviceId) == 0L) return@forEach
                AuditLog.record(
                    userId, deviceId, taskId, category, action, o.str("target"), o.str("detail"), o.str("model"),
                    o.long("promptTokens") ?: 0L, o.long("completionTokens") ?: 0L,
                    o.long("totalTokens") ?: ((o.long("promptTokens") ?: 0L) + (o.long("completionTokens") ?: 0L)),
                    o.long("durationMs") ?: 0L, o.str("status") ?: "success",
                    o.long("createdAt")?.takeIf { it > 0 } ?: Db.now()
                )
                count++
            }
            call.ok("message" to "已记录 $count 条审计事件", "count" to count)
        }

        // 客户端真实数据同步：任务元数据、消息快照、交付物（设备令牌鉴权）
        post("/tasks/sync") {
            val deviceId = call.requireDevice() ?: return@post
            val userId = Db.one("SELECT user_id FROM device WHERE device_id=?", deviceId) { it.getString(1) }
                ?: return@post call.notFound("设备不存在")
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val id = b.str("id")?.trim().orEmpty()
            if (!Regex("^[A-Za-z0-9_.:-]{1,64}$").matches(id)) return@post call.badRequest("任务 ID 不合法")
            val title = b.str("title")?.trim()?.take(300)?.ifEmpty { "未命名任务" } ?: "未命名任务"
            val prompt = b.str("prompt")?.take(20_000).orEmpty()
            val status = normalizeTaskStatus(b.str("status"))
            val model = b.str("model")?.trim()?.take(128)?.takeIf { it.isNotEmpty() }
            val artifactsJson = (b["artifacts"] ?: JsonArray(emptyList())).toString()
            val now = Db.now()
            val createdAt = b.long("createdAt")?.takeIf { it > 0 } ?: now
            val updatedAt = b.long("updatedAt")?.takeIf { it > 0 } ?: now
            val existing = Db.one("SELECT user_id,device_id,status,source,prompt FROM task WHERE id=?", id) {
                listOf(it.getString(1), it.getString(2), it.getString(3), it.getString(4), it.getString(5) ?: "")
            }
            if (existing == null) {
                Db.exec(
                    "INSERT INTO task(id,user_id,device_id,title,prompt,summary,status,model,pinned,artifacts_json,source,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,FALSE,?,?,?,?)",
                    id, userId, deviceId, title, prompt, plainTextSummary(prompt, 500), status, model, artifactsJson, "desktop", createdAt, updatedAt
                )
                AuditLog.record(userId, deviceId, id, "task", "创建任务", title, prompt.take(500), model, createdAt = now)
            } else {
                if (existing[1] != null && existing[1] != deviceId) return@post call.notFound("任务不属于当前设备")
                Db.exec(
                    "UPDATE task SET title=?, prompt=CASE WHEN ?<>'' THEN ? ELSE prompt END, status=?, model=?, artifacts_json=?, updated_at=? WHERE id=? AND device_id=?",
                    title, prompt, prompt, status, model, artifactsJson, updatedAt, id, deviceId
                )
                if (existing[2] != status) {
                    val action = when (status) {
                        "Completed" -> "任务完成"; "Failed" -> "任务失败"; "Cancelled" -> "任务取消"
                        "Running" -> "任务运行中"; "WaitingApproval" -> "任务等待审批"; else -> "任务状态更新"
                    }
                    AuditLog.record(userId, deviceId, id, "task", action, title, "状态：$status", model, createdAt = now)
                    // 站内通知 + 服务号模板消息（任务完成/失败/待审批）
                    when (status) {
                        "Completed" -> run {
                            val names = deliverableNames(artifactsJson)
                            val content = if (names.isEmpty()) "任务已完成，可查看交付物。" else "交付物：" + names.joinToString("、")
                            Notifier.create(userId, "任务完成：$title", content, "task_done", "task_done", id)
                        }
                        "Failed" -> Notifier.create(
                            userId, "任务失败：$title", "任务执行异常，请打开客户端查看详情。", "task_failed", "task_failed", id
                        )
                        "WaitingApproval" -> Notifier.create(
                            userId, "需要审批：$title", "智能体请求权限，请确认。", "approval", "approval", id
                        )
                        else -> {}
                    }
                } else if (artifactsJson != "[]") {
                    AuditLog.record(userId, deviceId, id, "artifact", "同步交付物", title, artifactsJson.take(300), model, createdAt = now)
                }
            }
            refreshTaskSummary(id)
            call.ok("id" to id, "status" to status)
        }

        post("/tasks/{id}/messages/sync") {
            val deviceId = call.requireDevice() ?: return@post
            val taskId = call.parameters["id"] ?: return@post call.badRequest("缺少任务 ID")
            val owner = Db.one("SELECT device_id FROM task WHERE id=?", taskId) { it.getString(1) }
            if (owner == null || owner != deviceId) return@post call.notFound("任务不存在")
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val messages = b["messages"] as? JsonArray ?: return@post call.badRequest("缺少 messages")
            val seen = HashSet<String>()
            var count = 0
            Db.tx { c ->
                // 合并式同步：按 id 更新或插入，不删除小程序侧刚发送的消息，
                // 避免客户端完整快照覆盖导致“消息丢失/不同步”
                val existingByRoleContent = HashMap<String, MutableList<Long>>()
                // 用户消息去重：小程序直发消息与客户端 opencode 回显内容会略有差异（附件说明/工具记录），
                // 按“前缀匹配 + 时间接近”合并，避免聊天里出现重复用户气泡
                data class UserEntry(val id: String, val content: String, val createdAt: Long)
                val userEntries = mutableListOf<UserEntry>()
                c.prepareStatement("SELECT id,role,content,created_at FROM message WHERE task_id=?").use { ps ->
                    ps.setString(1, taskId)
                    ps.executeQuery().use { rs ->
                        while (rs.next()) {
                            val role = rs.getString(2)
                            val content = rs.getString(3) ?: ""
                            val createdAt = rs.getLong(4)
                            val key = role + "\u0000" + content
                            existingByRoleContent.getOrPut(key) { mutableListOf() }.add(createdAt)
                            if (role == "user") userEntries.add(UserEntry(rs.getString(1), content, createdAt))
                        }
                    }
                }
                val updateSql = "UPDATE message SET role=?, content=?, tools_json=?, created_at=? WHERE id=? AND task_id=?"
                val insertSql = "INSERT INTO message(id,task_id,role,content,tools_json,created_at) VALUES(?,?,?,?,?,?)"
                c.prepareStatement(updateSql).use { upd ->
                    c.prepareStatement(insertSql).use { ins ->
                        messages.forEach { el ->
                            val o = el as? JsonObject ?: return@forEach
                            val content = o.str("content")?.take(100_000) ?: return@forEach
                            val role = when (o.str("role")?.lowercase()) {
                                "user" -> "user"; "system" -> "system"; else -> "assistant"
                            }
                            val createdAt = o.long("createdAt")?.takeIf { it > 0 } ?: Db.now()
                            val tools = o["tools"]?.takeIf { it !is JsonNull }?.toString()
                            val rawId = o.str("id")?.trim().orEmpty()
                            val id = if (Regex("^[A-Za-z0-9_.:-]{1,64}$").matches(rawId) && seen.add(rawId)) rawId else Db.uuid()
                            upd.setString(1, role)
                            upd.setString(2, content)
                            upd.setString(3, tools)
                            upd.setLong(4, createdAt)
                            upd.setString(5, id)
                            upd.setString(6, taskId)
                            if (upd.executeUpdate() > 0) { count++; return@forEach }
                            // 内容相同且时间接近的消息视为同一条（小程序发的 uuid 消息 vs 客户端 opencode 消息）
                            val key = role + "\u0000" + content
                            val exactDup = existingByRoleContent[key]?.any { Math.abs(it - createdAt) <= 15_000L } == true
                            if (exactDup) return@forEach
                            if (role == "user") {
                                val norm = content.trim().take(120)
                                val matched = userEntries.firstOrNull { e ->
                                    Math.abs(e.createdAt - createdAt) <= 60_000L &&
                                        (e.content.trim().startsWith(norm) || norm.startsWith(e.content.trim().take(120)))
                                }
                                if (matched != null) {
                                    // 用更完整的版本（含附件说明）更新原消息，保留原 ID
                                    if (content.length > matched.content.length) {
                                        c.prepareStatement("UPDATE message SET content=?, tools_json=COALESCE(?, tools_json), created_at=? WHERE id=? AND task_id=?").use { ps ->
                                            ps.setString(1, content)
                                            ps.setString(2, tools)
                                            ps.setLong(3, createdAt)
                                            ps.setString(4, matched.id)
                                            ps.setString(5, taskId)
                                            ps.executeUpdate()
                                        }
                                        val idx = userEntries.indexOf(matched)
                                        userEntries[idx] = UserEntry(matched.id, content, createdAt)
                                    }
                                    return@forEach
                                }
                            }
                            ins.setString(1, id)
                            ins.setString(2, taskId)
                            ins.setString(3, role)
                            ins.setString(4, content)
                            ins.setString(5, tools)
                            ins.setLong(6, createdAt)
                            ins.executeUpdate()
                            existingByRoleContent.getOrPut(key) { mutableListOf() }.add(createdAt)
                            if (role == "user") {
                                userEntries.add(UserEntry(id, content, createdAt))
                            }
                            count++
                        }
                    }
                }
                c.prepareStatement("UPDATE task SET updated_at=? WHERE id=?").use { ps ->
                    ps.setLong(1, Db.now()); ps.setString(2, taskId); ps.executeUpdate()
                }
            }
            refreshTaskSummary(taskId)
            call.ok("count" to count)
        }

        delete("/tasks/{id}") {
            val deviceId = call.requireDevice() ?: return@delete
            val taskId = call.parameters["id"] ?: return@delete call.badRequest("缺少任务 ID")
            val owner = Db.one("SELECT device_id FROM task WHERE id=?", taskId) { it.getString(1) }
            if (owner == null || owner != deviceId) return@delete call.notFound("任务不存在")
            Db.exec("DELETE FROM message WHERE task_id=?", taskId)
            Db.exec("DELETE FROM artifact_blob WHERE task_id=?", taskId)
            Db.exec("DELETE FROM device_command WHERE task_id=?", taskId)
            Db.exec("DELETE FROM task WHERE id=? AND device_id=?", taskId, deviceId)
            call.ok("message" to "已删除")
        }

        post("/tasks/{id}/result") {
            val deviceId = call.requireDevice() ?: return@post
            val taskId = call.parameters["id"] ?: return@post call.badRequest("缺少任务 ID")
            val owner = Db.one("SELECT device_id FROM task WHERE id=?", taskId) { it.getString(1) }
            if (owner == null || owner != deviceId) return@post call.notFound("任务不存在")
            val body = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val payload = buildJsonObject {
                put("type", body.str("type") ?: "message")
                put("taskId", taskId)
                body.forEach { (k, v) -> if (k != "taskId" && k != "type") put(k, v) }
            }
            GatewayHub.onFrame(deviceId, payload.toString())
            call.ok("message" to "ok")
        }
    }
}

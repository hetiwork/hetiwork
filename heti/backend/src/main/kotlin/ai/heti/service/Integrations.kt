package ai.heti.service

import ai.heti.Cfg
import ai.heti.db.Db
import ai.heti.util.J
import ai.heti.util.str
import ai.heti.util.plainTextSummary
import kotlinx.serialization.json.*
import org.slf4j.LoggerFactory
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private val log = LoggerFactory.getLogger("HeTi.Integration")
private val http: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build()

private fun get(url: String): String? = try {
    val req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(12)).GET().build()
    val res = http.send(req, HttpResponse.BodyHandlers.ofString())
    res.body()
} catch (e: Exception) {
    log.warn("HTTP GET 失败: {} ({})", url.substringBefore('?'), e.message)
    null
}

private fun postJson(url: String, body: String): String? = try {
    val req = HttpRequest.newBuilder(URI.create(url))
        .timeout(Duration.ofSeconds(12))
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(body))
        .build()
    val res = http.send(req, HttpResponse.BodyHandlers.ofString())
    res.body()
} catch (e: Exception) {
    log.warn("HTTP POST 失败: {} ({})", url.substringBefore('?'), e.message)
    null
}

private fun sha1(s: String): String =
    java.security.MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

private fun hmacSha1(key: String, data: String): String {
    val mac = Mac.getInstance("HmacSHA1")
    mac.init(SecretKeySpec(key.toByteArray(), "HmacSHA1"))
    return java.util.Base64.getEncoder().encodeToString(mac.doFinal(data.toByteArray()))
}

private fun hmacSha256Hex(key: String, data: String): String {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(key.toByteArray(), "HmacSHA256"))
    return mac.doFinal(data.toByteArray()).joinToString("") { "%02x".format(it) }
}

// ------------------------------------------------------------------ 短信
object SmsService {
    fun provider(): String = Db.setting("smsProvider", Cfg.smsProvider).trim().lowercase()

    /** 短信通道是否启用：none 表示不启用；mock / aliyun 表示启用。 */
    fun enabled(): Boolean = provider() == "mock" || provider() == "aliyun"

    /** 返回 true 表示已通过真实通道发送；false 表示开发模式（验证码固定 123456）或通道未启用。 */
    fun send(phone: String, code: String, templateParam: String = """{"code":"$code"}"""): Boolean {
        if (!enabled()) return false
        val providerName = provider()
        val keyId = Db.setting("aliyunSmsKeyId", Cfg.aliSmsKeyId)
        val keySecret = Db.setting("aliyunSmsKeySecret", Cfg.aliSmsKeySecret)
        val sign = Db.setting("aliyunSmsSignName", Cfg.aliSmsSignName)
        val template = Db.setting("aliyunSmsTemplateCode", Cfg.aliSmsTemplateCode)
        if (providerName != "aliyun" || keyId.isBlank() || keySecret.isBlank() || sign.isBlank() || template.isBlank()) {
            log.info("[开发模式] 短信验证码 phone={} code={}（未配置阿里云通道）", phone, code)
            return false
        }
        return try {
            val params = linkedMapOf(
                "AccessKeyId" to keyId,
                "Action" to "SendSms",
                "Format" to "JSON",
                "PhoneNumbers" to phone,
                "RegionId" to "cn-hangzhou",
                "SignName" to sign,
                "SignatureMethod" to "HMAC-SHA1",
                "SignatureNonce" to java.util.UUID.randomUUID().toString(),
                "SignatureVersion" to "1.0",
                "TemplateCode" to template,
                "TemplateParam" to templateParam,
                "Timestamp" to java.time.Instant.now().toString().replace(".\\d+Z".toRegex(), "Z"),
                "Version" to "2017-05-25"
            )
            val canonical = params.entries.sortedBy { it.key }
                .joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }
            val stringToSign = "GET&%2F&" + enc(canonical)
            val signature = hmacSha1("$keySecret&", stringToSign)
            val url = "https://dysmsapi.aliyuncs.com/?Signature=${enc(signature)}&$canonical"
            val body = get(url) ?: return false
            val ok = J.parseToJsonElement(body).jsonObject["Code"]?.jsonPrimitive?.content == "OK"
            if (!ok) log.warn("阿里云短信发送失败: {}", body.take(300))
            ok
        } catch (e: Exception) {
            log.warn("阿里云短信调用异常: {}", e.message)
            false
        }
    }

    private fun enc(v: String): String =
        URLEncoder.encode(v, "UTF-8").replace("+", "%20").replace("*", "%2A").replace("%7E", "~")
}

// ------------------------------------------------------------------ 微信
object WeChatService {
    @Volatile private var cachedToken: String? = null
    @Volatile private var tokenExpiresAt: Long = 0
    @Volatile private var cachedMiniToken: String? = null
    @Volatile private var miniTokenExpiresAt: Long = 0
    @Volatile private var cachedEntryScheme: String? = null

    private fun cfg(key: String, env: String): String = Db.setting(key, env)

    /** 微信生态总体开关：关闭后扫码登录、服务号推送、服务号菜单/网页授权入口全部停用。 */
    fun enabled(): Boolean = cfg("wechat.enabled", Cfg.wxEnabled).trim().lowercase() != "false"

    fun miniAppId() = cfg("wechat.miniProgramAppId", Cfg.wxMiniAppId)
    fun miniSecret() = cfg("wechat.miniProgramSecret", Cfg.wxMiniSecret)
    fun serviceAppId() = cfg("wechat.serviceAppId", Cfg.wxServiceAppId)
    fun serviceSecret() = cfg("wechat.serviceAppSecret", Cfg.wxServiceSecret)
    fun serviceToken() = cfg("wechat.serviceToken", Cfg.wxServiceToken)
    fun openAppId() = cfg("wechat.openAppId", Cfg.wxOpenAppId)
    fun openAppSecret() = cfg("wechat.openAppSecret", Cfg.wxOpenSecret)

    fun gatewayBaseUrl(): String =
        Db.setting("gatewayBaseUrl", "http://127.0.0.1:${Cfg.port}").trim().trimEnd('/')

    fun mpCallbackUrl(): String = "${gatewayBaseUrl()}/wechat/mp"

    fun entryUrl(): String = "${gatewayBaseUrl()}/wechat/enter"

    /** 微信扫码登录是否可用：总开关与扫码开关打开且已配置开放平台网站应用。 */
    fun qrLoginEnabled(): Boolean =
        enabled() &&
            Db.setting("wechat.qrLoginEnabled", "true") != "false" &&
            openAppId().isNotBlank() && openAppSecret().isNotBlank()

    /** 微信开放平台网站应用授权回调地址；可在后台覆盖。 */
    fun qrRedirectUri(): String {
        val configured = Db.setting("wechat.qrRedirectUri").trim()
        if (configured.isNotBlank()) return configured
        return "${gatewayBaseUrl()}/wechat/qr/callback"
    }

    /** 网站应用扫码登录地址（qrconnect）。 */
    fun webQrConnectUrl(redirectUri: String, state: String): String? {
        val appId = openAppId()
        if (appId.isBlank() || openAppSecret().isBlank()) return null
        val enc = URLEncoder.encode(redirectUri, "UTF-8")
        return "https://open.weixin.qq.com/connect/qrconnect?appid=$appId&redirect_uri=$enc" +
            "&response_type=code&scope=snsapi_login&state=${URLEncoder.encode(state, "UTF-8")}#wechat_redirect"
    }

    /** 网站应用扫码 code 换取 openid/unionid。 */
    fun webCode2Session(code: String): Pair<String, String?>? {
        val appId = openAppId()
        val secret = openAppSecret()
        if (appId.isBlank() || secret.isBlank()) return null
        val body = get(
            "https://api.weixin.qq.com/sns/oauth2/access_token?appid=$appId&secret=$secret&code=$code&grant_type=authorization_code"
        ) ?: return null
        return try {
            val o = J.parseToJsonElement(body).jsonObject
            val openid = o.str("openid")
            if (openid == null) {
                log.warn("网站应用扫码登录失败: {}", body.take(300))
                null
            } else openid to o.str("unionid")
        } catch (_: Exception) { null }
    }

    fun verifySignature(signature: String, timestamp: String, nonce: String): Boolean {
        val token = serviceToken()
        if (token.isBlank()) return true
        val expected = sha1(listOf(token, timestamp, nonce).sorted().joinToString(""))
        return expected.equals(signature, ignoreCase = true)
    }

    /** 小程序 code2session；未配置时返回开发用 mock openid。 */
    fun code2Session(code: String): Pair<String, String?>? {
        val appId = miniAppId()
        val secret = miniSecret()
        if (appId.isBlank() || secret.isBlank()) {
            log.info("[开发模式] code2session mock code={} -> mock-openid", code.take(12))
            return "mock-openid-${sha1(code).take(20)}" to null
        }
        val body = get("https://api.weixin.qq.com/sns/jscode2session?appid=$appId&secret=$secret&js_code=$code&grant_type=authorization_code")
            ?: return null
        return try {
            val o = J.parseToJsonElement(body).jsonObject
            val openid = o.str("openid")
            if (openid == null) {
                log.warn("code2session 失败: {}", body.take(300))
                null
            } else openid to o.str("unionid")
        } catch (_: Exception) { null }
    }

    private fun accessToken(forceRefresh: Boolean = false): String? {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            cachedToken?.let { if (now < tokenExpiresAt - 60_000) return it }
        }
        val appId = serviceAppId()
        val secret = serviceSecret()
        if (appId.isBlank() || secret.isBlank()) {
            log.warn("获取服务号 access_token 失败: 未配置服务号 AppID/Secret")
            return null
        }
        val body = get("https://api.weixin.qq.com/cgi-bin/token?grant_type=client_credential&appid=$appId&secret=$secret")
        if (body == null) {
            log.warn("获取服务号 access_token 失败: 请求微信接口无响应")
            return null
        }
        return try {
            val o = J.parseToJsonElement(body).jsonObject
            val token = o.str("access_token")
            if (token == null) {
                log.warn("获取服务号 access_token 失败: {}", body.take(300))
                return null
            }
            cachedToken = token
            tokenExpiresAt = now + (o["expires_in"]?.jsonPrimitive?.longOrNull ?: 7200) * 1000
            token
        } catch (_: Exception) { null }
    }

    private fun miniAccessToken(forceRefresh: Boolean = false): String? {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            cachedMiniToken?.let { if (now < miniTokenExpiresAt - 60_000) return it }
        }
        val appId = miniAppId()
        val secret = miniSecret()
        if (appId.isBlank() || secret.isBlank()) return null
        val body = get("https://api.weixin.qq.com/cgi-bin/token?grant_type=client_credential&appid=$appId&secret=$secret") ?: return null
        return try {
            val o = J.parseToJsonElement(body).jsonObject
            val token = o.str("access_token") ?: return null
            cachedMiniToken = token
            miniTokenExpiresAt = now + (o["expires_in"]?.jsonPrimitive?.longOrNull ?: 7200) * 1000
            token
        } catch (_: Exception) { null }
    }

    /** 生成进入小程序的 URL Scheme，供服务号菜单 URL `/wechat/enter` 跳转使用。 */
    fun miniEntryScheme(): String? {
        if (!enabled()) return null
        cachedEntryScheme?.let { return it }
        if (miniAppId().isBlank() || miniSecret().isBlank()) return null
        val reqBody = buildJsonObject {
            put("jump_wxa", buildJsonObject {
                put("path", "pages/index/index")
                put("query", "")
            })
            put("is_expire", false)
        }.toString()
        fun request(token: String): Pair<String?, Int> {
            val body = postJson("https://api.weixin.qq.com/wxa/generatescheme?access_token=$token", reqBody) ?: return null to -1
            return try {
                val o = J.parseToJsonElement(body).jsonObject
                o.str("openlink") to (o["errcode"]?.jsonPrimitive?.intOrNull ?: 0)
            } catch (_: Exception) { null to -1 }
        }
        var token = miniAccessToken() ?: return null
        var (link, errcode) = request(token)
        if (link == null && (errcode == 40001 || errcode == 42001)) {
            token = miniAccessToken(forceRefresh = true) ?: return null
            val retried = request(token)
            link = retried.first
            errcode = retried.second
        }
        if (link == null) {
            log.warn("生成小程序 URL Scheme 失败 errcode={}", errcode)
            return null
        }
        cachedEntryScheme = link
        return link
    }

    // ---------------------------------------------------------------- 服务号 OAuth（网页授权，获取服务号 openid）
    fun oauthAuthorizeUrl(redirectUri: String, state: String = "bind"): String? {
        val appId = serviceAppId()
        if (appId.isBlank()) return null
        val enc = URLEncoder.encode(redirectUri, "UTF-8")
        return "https://open.weixin.qq.com/connect/oauth2/authorize?appid=$appId&redirect_uri=$enc" +
            "&response_type=code&scope=snsapi_base&state=${URLEncoder.encode(state, "UTF-8")}#wechat_redirect"
    }

    /** 服务号网页授权 code 换取 openid/unionid。 */
    fun oauthCode2Session(code: String): Pair<String, String?>? {
        val appId = serviceAppId()
        val secret = serviceSecret()
        if (appId.isBlank() || secret.isBlank()) return null
        val body = get(
            "https://api.weixin.qq.com/sns/oauth2/access_token?appid=$appId&secret=$secret&code=$code&grant_type=authorization_code"
        ) ?: return null
        return try {
            val o = J.parseToJsonElement(body).jsonObject
            val openid = o.str("openid")
            if (openid == null) {
                log.warn("服务号网页授权失败: {}", body.take(300))
                null
            } else openid to o.str("unionid")
        } catch (_: Exception) { null }
    }

    // ---------------------------------------------------------------- 绑定状态
    fun miniOpenidOfUser(userId: String): String? =
        Db.one("SELECT openid FROM wechat_binding WHERE user_id=? AND openid IS NOT NULL LIMIT 1", userId) { it.getString(1) }

    /** 服务号 openid（模板消息收件人）。 */
    fun mpOpenidOf(userId: String): String? =
        Db.one("SELECT mp_openid FROM wechat_binding WHERE user_id=? AND mp_openid IS NOT NULL LIMIT 1", userId) { it.getString(1) }

    fun userByMiniOpenid(openid: String): Pair<String, String?>? =
        Db.one("SELECT user_id,unionid FROM wechat_binding WHERE openid=? LIMIT 1", openid) {
            it.getString(1) to it.getString(2)
        }

    fun userByUnionid(unionid: String): Pair<String, String?>? =
        Db.one("SELECT user_id,unionid FROM wechat_binding WHERE unionid=? LIMIT 1", unionid) {
            it.getString(1) to it.getString(2)
        }

    fun userByMpOpenid(openid: String): Pair<String, String?>? =
        Db.one("SELECT user_id,unionid FROM wechat_binding WHERE mp_openid=? LIMIT 1", openid) {
            it.getString(1) to it.getString(2)
        }

    fun userByWebOpenid(openid: String): Pair<String, String?>? =
        Db.one("SELECT user_id,unionid FROM wechat_binding WHERE web_openid=? LIMIT 1", openid) {
            it.getString(1) to it.getString(2)
        }

    /** 写入微信开放平台扫码绑定：优先复用该用户已有绑定行，否则新增一行。 */
    fun linkWebOpenid(userId: String, webOpenid: String, unionid: String?) {
        if (webOpenid.isBlank()) return
        val existing = Db.one("SELECT id FROM wechat_binding WHERE user_id=? ORDER BY created_at ASC LIMIT 1", userId) { it.getString(1) }
        if (existing != null) {
            Db.exec("UPDATE wechat_binding SET web_openid=?, unionid=COALESCE(?, unionid) WHERE id=?", webOpenid, unionid, existing)
        } else {
            Db.exec(
                "INSERT INTO wechat_binding(id,user_id,openid,mp_openid,web_openid,unionid,created_at) VALUES(?,?,NULL,NULL,?,?,?)",
                Db.uuid(), userId, webOpenid, unionid, Db.now()
            )
        }
    }

    /** 写入服务号绑定：优先复用该用户已有绑定行，否则新增一行（小程序 openid 可为空）。 */
    fun linkMpOpenid(userId: String, mpOpenid: String, unionid: String?) {
        val existing = Db.one("SELECT id FROM wechat_binding WHERE user_id=? ORDER BY created_at ASC LIMIT 1", userId) { it.getString(1) }
        if (existing != null) {
            Db.exec("UPDATE wechat_binding SET mp_openid=?, unionid=COALESCE(?, unionid) WHERE id=?", mpOpenid, unionid, existing)
        } else {
            Db.exec(
                "INSERT INTO wechat_binding(id,user_id,openid,mp_openid,unionid,created_at) VALUES(?,?,NULL,?,?,?)",
                Db.uuid(), userId, mpOpenid, unionid, Db.now()
            )
        }
    }

    /** 微信首次绑定时补齐 unionid */
    fun updateUnionid(userId: String, unionid: String?) {
        if (unionid.isNullOrBlank()) return
        Db.exec("UPDATE wechat_binding SET unionid=? WHERE user_id=? AND (unionid IS NULL OR unionid='')", unionid, userId)
    }

    // ---------------------------------------------------------------- 绑定票据（回调页 → 提交手机号）
    fun bindToken(mpOpenid: String, unionid: String?): String {
        val exp = Db.now() + 10 * 60_000L
        val payload = listOf(mpOpenid, unionid ?: "", exp.toString()).joinToString("|")
        val raw = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(payload.toByteArray())
        return "$raw.${hmacSha256Hex(Cfg.jwtSecret, raw)}"
    }

    fun verifyBindToken(token: String): Pair<String, String?>? {
        val parts = token.split(".")
        if (parts.size != 2) return null
        val expected = hmacSha256Hex(Cfg.jwtSecret, parts[0])
        if (!expected.equals(parts[1], ignoreCase = true)) return null
        return try {
            val decoded = String(java.util.Base64.getUrlDecoder().decode(parts[0]))
            val fields = decoded.split("|")
            if (fields.size != 3) return null
            val exp = fields[2].toLongOrNull() ?: return null
            if (exp < Db.now()) return null
            fields[0] to fields[1].takeIf { it.isNotBlank() }
        } catch (_: Exception) { null }
    }

    /** 发送模板消息；未配置/未绑定则静默跳过。返回是否真实发送。 */
    fun sendTemplate(
        openid: String,
        templateId: String,
        data: Map<String, String>,
        url: String? = null,
        miniPagePath: String? = null
    ): Boolean {
        if (!enabled()) {
            log.warn("模板消息未发送: 微信生态总开关已关闭")
            return false
        }
        if (templateId.isBlank()) {
            log.warn("模板消息未发送: 模板 ID 为空")
            return false
        }
        val payload = buildJsonObject {
            put("touser", openid)
            put("template_id", templateId)
            if (!url.isNullOrBlank()) put("url", url)
            val appId = miniAppId()
            if (!miniPagePath.isNullOrBlank() && appId.isNotBlank()) {
                // 点击模板消息直接进入小程序对应页面（已绑定用户免登录）
                put("miniprogram", buildJsonObject {
                    put("appid", appId)
                    put("pagepath", miniPagePath.take(128))
                })
            }
            put("data", buildJsonObject {
                data.forEach { (k, v) ->
                    put(k, buildJsonObject { put("value", v.take(500)) })
                }
            })
        }
        var token = accessToken() ?: run {
            log.warn("模板消息未发送: 未取得 access_token")
            return false
        }
        var body = postJson("https://api.weixin.qq.com/cgi-bin/message/template/send?access_token=$token", payload.toString())
        if (body == null) {
            log.warn("模板消息未发送: 调用微信模板消息接口无响应")
            return false
        }
        var errcode = runCatching {
            J.parseToJsonElement(body).jsonObject["errcode"]?.jsonPrimitive?.intOrNull
        }.getOrNull() ?: -1
        if (errcode == 40001 || errcode == 42001) {
            token = accessToken(forceRefresh = true) ?: return false
            body = postJson("https://api.weixin.qq.com/cgi-bin/message/template/send?access_token=$token", payload.toString())
                ?: return false
            errcode = runCatching {
                J.parseToJsonElement(body).jsonObject["errcode"]?.jsonPrimitive?.intOrNull
            }.getOrNull() ?: -1
        }
        val ok = errcode == 0
        if (!ok) log.warn("模板消息发送失败: {}", body.take(300))
        return ok
    }

    private fun notifyEnabled(userId: String, event: String): Boolean {
        val key = when (event) {
            "task_done" -> "taskDone"
            "approval" -> "approval"
            "task_failed" -> "taskFailed"
            "offline" -> "offline"
            "ops" -> "ops"
            else -> return true
        }
        val raw = Db.one("SELECT notify_json FROM app_user WHERE id=?", userId) { it.getString(1) } ?: return true
        if (raw.isBlank()) return true
        return try {
            J.parseToJsonElement(raw).jsonObject[key]?.jsonPrimitive?.booleanOrNull ?: true
        } catch (_: Exception) { true }
    }

    /**
     * 任务事件通知（站内已另行写入数据库，这里负责服务号推送）。
     * 返回状态：sent / no_mp_openid / no_template / disabled / failed
     */
    /** 统一模板：优先取场景对应模板 ID，未配置时复用任意已配置的模板（标题/内容/日期三个字段）。 */
    private fun resolveTemplateId(event: String): String {
        val preferred = when (event) {
            "task_done" -> cfg("wechat.templateTaskDone", "")
            "approval" -> cfg("wechat.templateApproval", "")
            "task_failed" -> cfg("wechat.templateFailed", "")
            else -> ""
        }
        if (preferred.isNotBlank()) return preferred
        return listOf("wechat.templateTaskDone", "wechat.templateApproval", "wechat.templateFailed")
            .map { cfg(it, "") }
            .firstOrNull { it.isNotBlank() }.orEmpty()
    }

    fun notify(userId: String, event: String, title: String, content: String, taskId: String? = null): String {
        if (!enabled()) return "wechat_disabled"
        if (!notifyEnabled(userId, event)) return "disabled"
        val openid = mpOpenidOf(userId) ?: return "no_mp_openid"
        val templateId = resolveTemplateId(event)
        if (templateId.isBlank()) return "no_template"
        val page = if (taskId != null) "pages/task/task?id=$taskId" else "pages/index/index"
        val data = linkedMapOf(
            "thing4" to plainTextSummary(title, 20),
            "thing5" to plainTextSummary(content, 20),
            "time9" to java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                .withZone(java.time.ZoneId.systemDefault())
                .format(java.time.Instant.now())
        )
        return if (sendTemplate(openid, templateId, data, null, page)) "sent" else "failed"
    }

    fun bindUrl(): String = "${gatewayBaseUrl()}/wechat/oauth"
}

// ------------------------------------------------------------------ 站内通知
/** 提取交付物名称列表。 */
fun deliverableNames(artifactsJson: String?): List<String> =
    try {
        val arr = J.parseToJsonElement(artifactsJson ?: "[]") as? JsonArray ?: return emptyList()
        arr.mapNotNull { el ->
            (el as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        }
    } catch (_: Exception) { emptyList() }

/** 根据最近一条对话消息刷新任务摘要（≤500 字，去除 Markdown 格式字符）。 */
fun refreshTaskSummary(taskId: String): String {
    val latest = Db.one(
        "SELECT content FROM message WHERE task_id=? AND TRIM(COALESCE(content,''))<>'' ORDER BY created_at DESC LIMIT 1",
        taskId
    ) { plainTextSummary(it.getString(1), 500) }
    val prompt = Db.one("SELECT prompt FROM task WHERE id=?", taskId) { plainTextSummary(it.getString(1), 500) }.orEmpty()
    val summary = latest?.takeIf { it.isNotBlank() } ?: prompt
    Db.exec("UPDATE task SET summary=? WHERE id=?", summary, taskId)
    return summary
}

object Notifier {
    fun create(userId: String?, title: String, content: String, type: String, event: String? = null, taskId: String? = null): String {
        val id = Db.uuid()
        Db.exec(
            "INSERT INTO notification(id,user_id,title,content,type,channel,status,created_at) VALUES(?,?,?,?,?,?,?,?)",
            id, userId, title, content, type, "inbox", "sent", Db.now()
        )
        if (userId != null) {
            try {
                val result = WeChatService.notify(userId, event ?: type, title, content, taskId)
                if (result != "sent") {
                    log.warn("服务号推送未送达: userId={} event={} result={}", userId, event ?: type, result)
                }
            } catch (e: Exception) {
                log.warn("服务号推送异常: {}", e.message)
            }
        }
        return id
    }
}

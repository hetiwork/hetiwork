package ai.heti.service

import ai.heti.Cfg
import ai.heti.db.Db
import ai.heti.util.J
import ai.heti.util.str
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

// ------------------------------------------------------------------ 短信
object SmsService {
    /** 返回 true 表示已通过真实通道发送；false 表示开发模式（验证码固定 123456）。 */
    fun send(phone: String, code: String, templateParam: String = """{"code":"$code"}"""): Boolean {
        val provider = Db.setting("smsProvider", Cfg.smsProvider)
        val keyId = Db.setting("aliyunSmsKeyId", Cfg.aliSmsKeyId)
        val keySecret = Db.setting("aliyunSmsKeySecret", Cfg.aliSmsKeySecret)
        val sign = Db.setting("aliyunSmsSignName", Cfg.aliSmsSignName)
        val template = Db.setting("aliyunSmsTemplateCode", Cfg.aliSmsTemplateCode)
        if (provider != "aliyun" || keyId.isBlank() || keySecret.isBlank() || sign.isBlank() || template.isBlank()) {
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

    private fun cfg(key: String, env: String): String = Db.setting(key, env)

    fun miniAppId() = cfg("wechat.miniProgramAppId", Cfg.wxMiniAppId)
    fun miniSecret() = cfg("wechat.miniProgramSecret", Cfg.wxMiniSecret)
    fun serviceAppId() = cfg("wechat.serviceAppId", Cfg.wxServiceAppId)
    fun serviceSecret() = cfg("wechat.serviceAppSecret", Cfg.wxServiceSecret)
    fun serviceToken() = cfg("wechat.serviceToken", Cfg.wxServiceToken)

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

    private fun accessToken(): String? {
        val now = System.currentTimeMillis()
        cachedToken?.let { if (now < tokenExpiresAt - 60_000) return it }
        val appId = serviceAppId()
        val secret = serviceSecret()
        if (appId.isBlank() || secret.isBlank()) return null
        val body = get("https://api.weixin.qq.com/cgi-bin/token?grant_type=client_credential&appid=$appId&secret=$secret") ?: return null
        return try {
            val o = J.parseToJsonElement(body).jsonObject
            val token = o.str("access_token") ?: return null
            cachedToken = token
            tokenExpiresAt = now + (o["expires_in"]?.jsonPrimitive?.longOrNull ?: 7200) * 1000
            token
        } catch (_: Exception) { null }
    }

    /** 发送模板消息；未配置/未绑定则静默跳过。返回是否真实发送。 */
    fun sendTemplate(openid: String, templateId: String, data: Map<String, String>, url: String? = null): Boolean {
        if (templateId.isBlank()) return false
        val token = accessToken() ?: return false
        val payload = buildJsonObject {
            put("touser", openid)
            put("template_id", templateId)
            if (!url.isNullOrBlank()) put("url", url)
            put("data", buildJsonObject {
                data.forEach { (k, v) ->
                    put(k, buildJsonObject { put("value", v.take(200)) })
                }
            })
        }
        val body = postJson("https://api.weixin.qq.com/cgi-bin/message/template/send?access_token=$token", payload.toString())
            ?: return false
        val ok = J.parseToJsonElement(body).jsonObject["errcode"]?.jsonPrimitive?.intOrNull == 0
        if (!ok) log.warn("模板消息发送失败: {}", body.take(300))
        return ok
    }

    fun openidOf(userId: String): String? =
        Db.one("SELECT openid FROM wechat_binding WHERE user_id = ?", userId) { it.getString(1) }

    /** 任务事件通知（站内已另行写入数据库，这里负责服务号推送）。 */
    fun notify(userId: String, event: String, title: String, content: String, taskId: String? = null) {
        val openid = openidOf(userId) ?: return
        val templateId = when (event) {
            "task_done" -> cfg("wechat.templateTaskDone", "")
            "approval" -> cfg("wechat.templateApproval", "")
            "task_failed" -> cfg("wechat.templateFailed", "")
            else -> ""
        }
        if (templateId.isBlank()) return
        val link = if (taskId != null) "pages/chat/chat?id=$taskId" else "pages/index/index"
        val data = linkedMapOf(
            "thing1" to title,
            "thing2" to content,
            "time3" to java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                .withZone(java.time.ZoneId.systemDefault())
                .format(java.time.Instant.now())
        )
        sendTemplate(openid, templateId, data, link)
    }
}

// ------------------------------------------------------------------ 站内通知
object Notifier {
    fun create(userId: String?, title: String, content: String, type: String, event: String? = null, taskId: String? = null): String {
        val id = Db.uuid()
        Db.exec(
            "INSERT INTO notification(id,user_id,title,content,type,channel,status,created_at) VALUES(?,?,?,?,?,?,?,?)",
            id, userId, title, content, type, "inbox", "sent", Db.now()
        )
        if (userId != null) {
            try {
                WeChatService.notify(userId, event ?: type, title, content, taskId)
            } catch (e: Exception) {
                log.warn("服务号推送异常: {}", e.message)
            }
        }
        return id
    }
}

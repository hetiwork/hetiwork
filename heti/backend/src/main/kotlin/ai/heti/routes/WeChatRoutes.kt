package ai.heti.routes

import ai.heti.Cfg
import ai.heti.db.Db
import ai.heti.service.SmsService
import ai.heti.service.WeChatQrService
import ai.heti.service.WeChatService
import ai.heti.util.obj
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("HeTi.WeChat")
private val phoneRegex = Regex("^1[3-9]\\d{9}$")

private fun htmlEscape(value: String): String =
    value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

private fun page(title: String, body: String): String = """
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1">
<title>${htmlEscape(title)}</title>
<style>
  *{box-sizing:border-box;margin:0;padding:0}
  body{font-family:-apple-system,BlinkMacSystemFont,"PingFang SC","Microsoft YaHei",sans-serif;background:#f5f6f7;color:#1a1a1a;min-height:100vh;display:flex;align-items:center;justify-content:center;padding:24px}
  .card{background:#fff;border-radius:16px;padding:32px 24px;width:100%;max-width:420px;box-shadow:0 8px 32px rgba(0,0,0,.06)}
  .logo{width:56px;height:56px;border-radius:14px;background:linear-gradient(135deg,#07C160,#05a050);margin:0 auto 16px;display:flex;align-items:center;justify-content:center;color:#fff;font-size:24px;font-weight:700}
  h1{font-size:19px;text-align:center;margin-bottom:8px}
  p{font-size:14px;color:#666;line-height:1.7;text-align:center}
  .field{margin-top:18px}
  label{display:block;font-size:13px;color:#666;margin-bottom:6px}
  input{width:100%;border:1px solid #e5e6e8;border-radius:10px;padding:12px 14px;font-size:15px;outline:none}
  input:focus{border-color:#07C160}
  .row{display:flex;gap:10px}
  .row input{flex:1}
  .ghost{white-space:nowrap;border:1px solid #07C160;color:#07C160;background:#fff;border-radius:10px;padding:0 14px;font-size:14px}
  .btn{margin-top:22px;width:100%;border:0;border-radius:12px;padding:14px;font-size:16px;font-weight:600;color:#fff;background:#07C160}
  .btn:disabled{opacity:.5}
  .tip{margin-top:14px;font-size:12px;color:#999;text-align:center;line-height:1.6}
  .ok{width:64px;height:64px;border-radius:50%;background:#e8f9ef;color:#07C160;font-size:34px;display:flex;align-items:center;justify-content:center;margin:0 auto 18px}
  .err{color:#e54d42}
</style>
</head>
<body>
<div class="card">
  <div class="logo">核</div>
  <h1>${htmlEscape(title)}</h1>
  $body
</div>
</body>
</html>
""".trimIndent()

private fun successPage(userName: String): String = page(
    "绑定成功",
    """
<div class="ok">✓</div>
<p>账号 <b>${htmlEscape(userName)}</b> 已绑定微信通知。<br>任务完成、执行失败或需要审批时，将通过本服务号提醒你。</p>
<p class="tip">点击消息卡片可直接进入「核体 - HeTi」小程序对应任务，已绑定微信无需再次登录。</p>
"""
)

private fun errorPage(message: String): String = page(
    "绑定未完成",
    """<p class="err">${htmlEscape(message)}</p><p class="tip">请返回微信重试，或联系管理员。</p>"""
)

private fun disabledPage(): String = page(
    "微信生态已关闭",
    """<p class="err">微信生态功能当前已关闭。</p><p class="tip">请联系管理员在管理后台「系统设置 → 微信生态配置」中开启微信生态总开关。</p>"""
)

private fun enterMiniPage(openlink: String): String {
    val href = htmlEscape(openlink)
    val jsLink = openlink.replace("\\", "\\\\").replace("'", "\\'").replace("</", "<\\/")
    return page(
        "进入核体 - HeTi 小程序",
        """
<div class="ok">✓</div>
<p>即将进入「核体 - HeTi」小程序查看任务执行状态与任务详情。</p>
<p style="margin-top:18px"><a class="btn" style="display:block;text-decoration:none" href="$href">打开小程序</a></p>
<p class="tip">如未自动跳转，请点击上方按钮进入小程序。</p>
<script>setTimeout(function(){ window.location.href = '$jsLink'; }, 300);</script>
"""
    )
}

private fun qrSuccessPage(nickname: String): String = page(
    "扫码成功",
    """
<div class="ok">✓</div>
<p>微信身份已确认（<b>${htmlEscape(nickname)}</b>）。<br>请返回「核体 - HeTi」客户端，登录将自动完成。</p>
<p class="tip">如果客户端未响应，请关闭本页并在客户端刷新二维码。</p>
"""
)

private fun qrBindPage(): String = page(
    "扫码成功",
    """
<div class="ok">✓</div>
<p>首次使用微信扫码登录。<br>请返回「核体 - HeTi」客户端，使用手机号完成绑定后即可登录。</p>
<p class="tip">绑定关系会与微信小程序、服务号按 unionid / 手机号自动打通。</p>
"""
)

private fun bindFormPage(token: String, mpOpenidHint: String): String = page(
    "绑定核体 - HeTi 账号",
    """
<p>首次使用微信通知，请绑定你的手机号账号。</p>
<form id="f" action="/wechat/oauth/bind" method="post">
  <input type="hidden" name="token" value="${htmlEscape(token)}">
  <div class="field">
    <label>手机号</label>
    <input id="phone" name="phone" type="tel" maxlength="11" placeholder="请输入手机号" required>
  </div>
  <div class="field">
    <label>短信验证码</label>
    <div class="row">
      <input id="code" name="smsCode" type="tel" maxlength="6" placeholder="6 位验证码" required>
      <button id="send" class="ghost" type="button">获取验证码</button>
    </div>
  </div>
  <button id="submit" class="btn" type="submit">完成绑定</button>
</form>
<p class="tip">微信标识：${htmlEscape(mpOpenidHint)}</p>
<script>
(async function(){
  var send = document.getElementById('send');
  var timer = 0;
  async function post(url, data){
    var body = Object.keys(data).map(function(k){return encodeURIComponent(k)+'='+encodeURIComponent(data[k]);}).join('&');
    var res = await fetch(url, {method:'POST', headers:{'Content-Type':'application/x-www-form-urlencoded'}, body:body});
    return res.json().catch(function(){return {};});
  }
  send.addEventListener('click', async function(){
    if (timer > 0) return;
    var phone = document.getElementById('phone').value.trim();
    if (!/^1[3-9]\d{9}$/.test(phone)) { alert('请输入正确手机号'); return; }
    send.disabled = true;
    var r = await post('/wechat/oauth/sms', {phone: phone, token: ${htmlEscape("\"" + token + "\"")}});
    if (r && r.devCode) { document.getElementById('code').value = r.devCode; alert('开发模式验证码：' + r.devCode); }
    else if (r && r.error) { alert(r.message || '发送失败'); send.disabled = false; return; }
    else { alert('验证码已发送'); }
    timer = 60;
    var t = setInterval(function(){ timer--; send.textContent = timer + 's'; if (timer <= 0) { clearInterval(t); send.textContent = '获取验证码'; send.disabled = false; } }, 1000);
  });
})();
</script>
"""
)

private fun verifyBindSms(phone: String, code: String): Boolean {
    if (!SmsService.enabled()) return false
    val row = Db.one(
        "SELECT id FROM sms_code WHERE phone=? AND code=? AND purpose='bind' AND used=FALSE AND expires_at>? ORDER BY created_at DESC",
        phone, code, Db.now()
    ) { it.getString(1) }
    if (row != null) {
        Db.exec("UPDATE sms_code SET used=TRUE WHERE id=?", row)
        return true
    }
    val provider = Db.setting("smsProvider", Cfg.smsProvider)
    val keyId = Db.setting("aliyunSmsKeyId", Cfg.aliSmsKeyId)
    val configured = provider == "aliyun" && keyId.isNotBlank()
    return !configured && code == "123456"
}

private fun resolveUser(phone: String): Triple<String, String, String> {
    val existing = Db.one("SELECT id,phone,nickname FROM app_user WHERE phone=?", phone) {
        Triple(it.getString(1), it.getString(2), it.getString(3))
    }
    if (existing != null) return existing
    val id = Db.uuid()
    val nickname = "用户${phone.takeLast(4)}"
    Db.exec(
        "INSERT INTO app_user(id,phone,nickname,status,created_at) VALUES(?,?,?,?,?)",
        id, phone, nickname, "active", Db.now()
    )
    return Triple(id, phone, nickname)
}

fun Route.wechatRoutes() {
    get("/mp") {
        if (!WeChatService.enabled()) {
            call.respond(HttpStatusCode.Forbidden, "wechat disabled")
            return@get
        }
        val q = call.request.queryParameters
        val signature = q["signature"].orEmpty()
        val timestamp = q["timestamp"].orEmpty()
        val nonce = q["nonce"].orEmpty()
        val echostr = q["echostr"].orEmpty()
        if (WeChatService.verifySignature(signature, timestamp, nonce)) {
            call.respondText(echostr, ContentType.Text.Plain)
        } else {
            log.warn("微信服务器校验失败 signature={} timestamp={} nonce={}", signature, timestamp, nonce)
            call.respond(HttpStatusCode.Forbidden, "invalid signature")
        }
    }

    post("/mp") {
        if (!WeChatService.enabled()) {
            call.respond(HttpStatusCode.Forbidden, "wechat disabled")
            return@post
        }
        val q = call.request.queryParameters
        if (!WeChatService.verifySignature(q["signature"].orEmpty(), q["timestamp"].orEmpty(), q["nonce"].orEmpty())) {
            call.respond(HttpStatusCode.Forbidden, "invalid signature")
            return@post
        }
        val raw = call.receiveText()
        log.info("收到服务号事件: {}", raw.take(500))
        // 服务号仅做通知出口；事件（关注/取关/菜单点击）在此记录，菜单跳转由微信后台配置。
        call.respondText("success", ContentType.Text.Plain)
    }

    // ------------------------------------------------------------ 服务号菜单 URL：进入小程序（受总开关控制）
    get("/enter") {
        if (!WeChatService.enabled()) {
            call.respondText(disabledPage(), ContentType.Text.Html)
            return@get
        }
        val openlink = WeChatService.miniEntryScheme()
        if (openlink == null) {
            call.respondText(
                errorPage("小程序入口暂不可用，请在管理后台确认已配置小程序 AppID / Secret。"),
                ContentType.Text.Html
            )
            return@get
        }
        call.respondText(enterMiniPage(openlink), ContentType.Text.Html)
    }

    // ------------------------------------------------------------ 微信开放平台扫码登录回调
    get("/qr/callback") {
        if (!WeChatService.enabled()) {
            call.respondText(disabledPage(), ContentType.Text.Html)
            return@get
        }
        val state = call.request.queryParameters["state"].orEmpty()
        val code = call.request.queryParameters["code"].orEmpty()
        if (state.isBlank()) {
            call.respondText(errorPage("缺少登录状态，请在客户端重新获取二维码"), ContentType.Text.Html)
            return@get
        }
        if (code.isBlank()) {
            call.respondText(errorPage("微信授权已取消或失败，请在客户端重新获取二维码"), ContentType.Text.Html)
            return@get
        }
        when (val result = WeChatQrService.callback(state, code)) {
            is WeChatQrService.CallbackResult.Authorized ->
                call.respondText(qrSuccessPage(result.nickname), ContentType.Text.Html)
            WeChatQrService.CallbackResult.NeedBind ->
                call.respondText(qrBindPage(), ContentType.Text.Html)
            is WeChatQrService.CallbackResult.Failed ->
                call.respondText(errorPage(result.message), ContentType.Text.Html)
        }
    }

    // ------------------------------------------------------------ 服务号网页授权绑定
    get("/oauth") {
        if (!WeChatService.enabled()) {
            call.respondText(disabledPage(), ContentType.Text.Html)
            return@get
        }
        val redirectUri = WeChatService.bindUrl() + "/callback"
        val authorize = WeChatService.oauthAuthorizeUrl(redirectUri)
        if (authorize == null) {
            call.respondText(
                page(
                    "微信绑定未配置",
                    """<p>后台尚未配置服务号 AppID / AppSecret。请在管理后台「系统设置 → 微信生态配置」中填写后重试。</p>"""
                ),
                ContentType.Text.Html
            )
            return@get
        }
        call.respondRedirect(authorize)
    }

    get("/oauth/callback") {
        if (!WeChatService.enabled()) {
            call.respondText(disabledPage(), ContentType.Text.Html)
            return@get
        }
        val code = call.request.queryParameters["code"].orEmpty()
        if (code.isBlank()) {
            call.respondText(errorPage("缺少微信授权 code"), ContentType.Text.Html)
            return@get
        }
        val session = WeChatService.oauthCode2Session(code)
        if (session == null) {
            call.respondText(errorPage("微信授权失败，请确认后台服务号配置与授权回调域名"), ContentType.Text.Html)
            return@get
        }
        val mpOpenid = session.first
        val unionid = session.second
        // 同一开放平台 unionid 或已绑定的服务号 openid 可直接登录
        val bound = if (!unionid.isNullOrBlank()) WeChatService.userByUnionid(unionid) else null
        if (bound != null) {
            WeChatService.linkMpOpenid(bound.first, mpOpenid, unionid)
            val name = Db.one("SELECT nickname FROM app_user WHERE id=?", bound.first) { it.getString(1) } ?: "HeTi 用户"
            call.respondText(successPage(name), ContentType.Text.Html)
            return@get
        }
        val byMp = WeChatService.userByMpOpenid(mpOpenid)
        if (byMp != null) {
            val name = Db.one("SELECT nickname FROM app_user WHERE id=?", byMp.first) { it.getString(1) } ?: "HeTi 用户"
            call.respondText(successPage(name), ContentType.Text.Html)
            return@get
        }
        val token = WeChatService.bindToken(mpOpenid, unionid)
        call.respondText(bindFormPage(token, mpOpenid.take(8) + "…"), ContentType.Text.Html)
    }

    post("/oauth/sms") {
        if (!WeChatService.enabled()) {
            call.respond(HttpStatusCode.Forbidden, obj("error" to "wechat_disabled", "message" to "微信生态功能当前已关闭"))
            return@post
        }
        if (!SmsService.enabled()) {
            call.respond(HttpStatusCode.BadRequest, obj("error" to "sms_disabled", "message" to "短信通道未启用，请先在小程序使用账号密码绑定微信"))
            return@post
        }
        val p = call.receiveParameters()
        val phone = p["phone"]?.trim().orEmpty()
        val token = p["token"]?.trim().orEmpty()
        if (!phoneRegex.matches(phone)) {
            call.respond(HttpStatusCode.BadRequest, obj("error" to "invalid_phone", "message" to "手机号格式不正确"))
            return@post
        }
        if (WeChatService.verifyBindToken(token) == null) {
            call.respond(HttpStatusCode.BadRequest, obj("error" to "invalid_token", "message" to "绑定链接已过期，请重新打开"))
            return@post
        }
        val recent = Db.count("SELECT COUNT(*) FROM sms_code WHERE phone=? AND created_at>?", phone, Db.now() - 60_000)
        if (recent > 0) {
            call.respond(HttpStatusCode.TooManyRequests, obj("error" to "too_frequent", "message" to "发送过于频繁，请 60 秒后重试"))
            return@post
        }
        val providerConfigured = Db.setting("smsProvider", Cfg.smsProvider) == "aliyun" &&
            Db.setting("aliyunSmsKeyId", Cfg.aliSmsKeyId).isNotBlank()
        val code = if (providerConfigured) (100000..999999).random().toString() else "123456"
        Db.exec(
            "INSERT INTO sms_code(id,phone,code,purpose,expires_at,used,created_at) VALUES(?,?,?,?,?,FALSE,?)",
            Db.uuid(), phone, code, "bind", Db.now() + 5 * 60_000L, Db.now()
        )
        val realSent = SmsService.send(phone, code)
        call.respond(
            obj(
                "message" to if (realSent) "验证码已发送" else "开发模式：验证码为 123456",
                "devCode" to if (realSent) "" else code
            )
        )
    }

    post("/oauth/bind") {
        if (!WeChatService.enabled()) {
            call.respondText(disabledPage(), ContentType.Text.Html)
            return@post
        }
        val p = call.receiveParameters()
        val token = p["token"]?.trim().orEmpty()
        val phone = p["phone"]?.trim().orEmpty()
        val smsCode = p["smsCode"]?.trim().orEmpty()
        val session = WeChatService.verifyBindToken(token)
        if (session == null) {
            call.respondText(errorPage("绑定链接已过期，请重新打开绑定页面"), ContentType.Text.Html)
            return@post
        }
        if (!phoneRegex.matches(phone)) {
            call.respondText(errorPage("手机号格式不正确"), ContentType.Text.Html)
            return@post
        }
        if (!verifyBindSms(phone, smsCode)) {
            call.respondText(errorPage("验证码错误或已过期"), ContentType.Text.Html)
            return@post
        }
        val user = resolveUser(phone)
        WeChatService.linkMpOpenid(user.first, session.first, session.second)
        Db.exec("UPDATE app_user SET last_login_at=? WHERE id=?", Db.now(), user.first)
        call.respondText(successPage(user.third), ContentType.Text.Html)
    }
}

package ai.heti.service

import ai.heti.db.Db
import org.slf4j.LoggerFactory
import java.security.SecureRandom

private val log = LoggerFactory.getLogger("HeTi.WeChatQr")
private val random = SecureRandom()

object WeChatQrService {
    private const val TTL_MS = 5 * 60_000L

    private fun token(): String {
        val bytes = ByteArray(24)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    data class Session(
        val state: String,
        val status: String,
        val webOpenid: String?,
        val unionid: String?,
        val userId: String?,
        val bindTicket: String?,
        val expiresAt: Long
    )

    data class Started(val state: String, val qrUrl: String, val expiresIn: Long)

    sealed class CallbackResult {
        data class Authorized(val nickname: String) : CallbackResult()
        data object NeedBind : CallbackResult()
        data class Failed(val message: String) : CallbackResult()
    }

    fun start(): Started? {
        if (!WeChatService.qrLoginEnabled()) return null
        cleanup()
        val state = token()
        val qrUrl = WeChatService.webQrConnectUrl(WeChatService.qrRedirectUri(), state) ?: return null
        val now = Db.now()
        Db.exec(
            "INSERT INTO wechat_login_session(state,status,expires_at,created_at,updated_at) VALUES(?,?,?,?,?)",
            state, "pending", now + TTL_MS, now, now
        )
        log.info("创建微信扫码登录会话 state={}", state.take(8))
        return Started(state, qrUrl, TTL_MS / 1000)
    }

    fun get(state: String): Session? =
        Db.one(
            "SELECT state,status,web_openid,unionid,user_id,bind_ticket,expires_at FROM wechat_login_session WHERE state=?",
            state
        ) {
            Session(
                it.getString(1), it.getString(2), it.getString(3), it.getString(4),
                it.getString(5), it.getString(6), it.getLong(7)
            )
        }

    fun callback(state: String, code: String): CallbackResult {
        val session = get(state) ?: return CallbackResult.Failed("登录二维码不存在或已过期，请在客户端重新获取。")
        if (session.expiresAt < Db.now()) {
            expire(state)
            return CallbackResult.Failed("登录二维码已过期，请在客户端重新获取。")
        }
        if (session.status == "authorized" || session.status == "consumed") {
            return CallbackResult.Failed("该二维码已完成登录，请返回客户端。")
        }
        if (session.status != "pending" && session.status != "need_bind") {
            return CallbackResult.Failed("登录状态已失效，请重新扫码。")
        }
        val wx = WeChatService.webCode2Session(code)
            ?: return CallbackResult.Failed("微信授权失败，请确认开放平台配置与回调地址。")
        val webOpenid = wx.first
        val unionid = wx.second
        val bound = (if (!unionid.isNullOrBlank()) WeChatService.userByUnionid(unionid) else null)
            ?: WeChatService.userByWebOpenid(webOpenid)
        val now = Db.now()
        if (bound != null) {
            WeChatService.linkWebOpenid(bound.first, webOpenid, unionid)
            Db.exec(
                "UPDATE wechat_login_session SET status='authorized', web_openid=?, unionid=?, user_id=?, bind_ticket=NULL, updated_at=? WHERE state=?",
                webOpenid, unionid, bound.first, now, state
            )
            val name = Db.one("SELECT nickname FROM app_user WHERE id=?", bound.first) { it.getString(1) } ?: "HeTi 用户"
            log.info("微信扫码登录已确认 user={}", bound.first)
            return CallbackResult.Authorized(name)
        }
        val ticket = token()
        Db.exec(
            "UPDATE wechat_login_session SET status='need_bind', web_openid=?, unionid=?, bind_ticket=?, updated_at=? WHERE state=?",
            webOpenid, unionid, ticket, now, state
        )
        log.info("微信扫码首次登录，等待手机号绑定 state={}", state.take(8))
        return CallbackResult.NeedBind
    }

    fun completeBind(state: String, userId: String): Boolean =
        Db.exec(
            "UPDATE wechat_login_session SET status='consumed', user_id=?, bind_ticket=NULL, updated_at=? WHERE state=? AND status='need_bind'",
            userId, Db.now(), state
        ) > 0

    /** 取走一次已授权的登录会话，确保 token 只下发一次。 */
    fun consumeAuthorized(state: String): Session? {
        val session = get(state) ?: return null
        if (session.status != "authorized" || session.expiresAt < Db.now()) return null
        val changed = Db.exec(
            "UPDATE wechat_login_session SET status='consumed', updated_at=? WHERE state=? AND status='authorized'",
            Db.now(), state
        )
        return if (changed > 0) session else null
    }

    fun expire(state: String) {
        Db.exec(
            "UPDATE wechat_login_session SET status='expired', updated_at=? WHERE state=? AND status<>'consumed'",
            Db.now(), state
        )
    }

    fun remainingSeconds(session: Session): Long =
        ((session.expiresAt - Db.now()).coerceAtLeast(0L) / 1000)

    private fun cleanup() {
        Db.exec("DELETE FROM wechat_login_session WHERE updated_at < ?", Db.now() - 24 * 3600_000L)
    }
}

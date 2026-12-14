package ai.heti.routes

import ai.heti.service.WeChatService
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("HeTi.WeChat")

fun Route.wechatRoutes() {
    get("/mp") {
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
}

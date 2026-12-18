package ai.heti

import ai.heti.db.Db
import ai.heti.routes.adminRoutes
import ai.heti.routes.mobileRoutes
import ai.heti.routes.wechatRoutes
import ai.heti.security.bearerToken
import ai.heti.service.ArtifactStore
import ai.heti.service.GatewayHub
import ai.heti.util.J
import ai.heti.util.obj
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.calllogging.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.cors.routing.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.request.httpMethod
import io.ktor.server.request.uri
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import kotlin.time.Duration.Companion.seconds
import org.slf4j.LoggerFactory

private val mainLog = LoggerFactory.getLogger("HeTi.Main")

fun main() {
    Db.init()
    ArtifactStore.ensureAllDemoBlobs()
    // 服务重启后没有任何设备长连接在线，先统一复位设备状态，等待客户端 WS 重连后实时上线
    Db.exec("UPDATE device SET status='offline'")
    embeddedServer(Netty, port = Cfg.port, host = "0.0.0.0") { module() }.start(wait = true)
}

fun Application.module() {
    install(ContentNegotiation) { json(J) }
    install(CORS) {
        anyHost()
        allowHeader(HttpHeaders.Authorization)
        allowHeader(HttpHeaders.ContentType)
        allowMethod(HttpMethod.Get)
        allowMethod(HttpMethod.Post)
        allowMethod(HttpMethod.Put)
        allowMethod(HttpMethod.Delete)
        allowMethod(HttpMethod.Options)
    }
    install(CallLogging)
    install(WebSockets) {
        pingPeriod = 30.seconds
        timeout = 75.seconds
        maxFrameSize = 8L * 1024 * 1024
        masking = false
    }
    install(StatusPages) {
        exception<Throwable> { call, cause ->
            mainLog.error("未处理异常 {} {}", call.request.httpMethod.value, call.request.uri, cause)
            call.respond(
                HttpStatusCode.InternalServerError,
                obj("error" to "internal_error", "message" to (cause.message ?: "服务内部错误"))
            )
        }
        status(HttpStatusCode.NotFound) { call, status ->
            if (call.request.uri.startsWith("/api") || call.request.uri.startsWith("/wechat")) {
                call.respond(status, obj("error" to "not_found", "message" to "接口不存在"))
            }
        }
    }

    routing {
        get("/healthz") {
            call.respond(
                obj(
                    "status" to "ok",
                    "service" to "heti-admin",
                    "profile" to Cfg.profile,
                    "onlineDevices" to GatewayHub.onlineCount(),
                    "time" to Db.now()
                )
            )
        }

        route("/api") {
            adminRoutes()
            mobileRoutes()
            get("/public/config") {
                call.respond(
                    obj(
                        "siteName" to Db.setting("siteName", "核体 - HeTi"),
                        "gatewayBaseUrl" to Db.setting("gatewayBaseUrl", "http://127.0.0.1:${Cfg.port}"),
                        "noticeText" to Db.setting("noticeText", "")
                    )
                )
            }
            get("/meta") {
                call.respond(obj("name" to "核体 - HeTi API", "version" to "1.0.0", "license" to "MIT (OpenCode derived)"))
            }
        }

        route("/wechat") { wechatRoutes() }

        webSocket("/ws/device") {
            val deviceId = call.request.queryParameters["deviceId"]
            val token = call.request.queryParameters["token"] ?: call.bearerToken()
            val hash = token?.let { Db.sha256(it) }
            val ok = deviceId != null && hash != null && Db.count(
                "SELECT COUNT(*) FROM device WHERE device_id = ? AND token_hash = ? AND enabled = TRUE",
                deviceId, hash
            ) > 0
            if (!ok) {
                close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "invalid device credential"))
                return@webSocket
            }
            GatewayHub.onConnect(deviceId!!, this)
            try {
                for (frame in incoming) {
                    if (frame is Frame.Text) GatewayHub.onFrame(deviceId, frame.readText())
                }
            } finally {
                GatewayHub.onClose(deviceId)
            }
        }

        get("/") { call.respondRedirect("/admin/") }
        get("/admin") { call.respondRedirect("/admin/") }
        get("/admin/{path...}") { serveAdmin(call) }
    }

    mainLog.info("核体 - HeTi 服务已启动: http://127.0.0.1:{}/admin/ （profile={}）", Cfg.port, Cfg.profile)
}

private suspend fun serveAdmin(call: ApplicationCall) {
    val segments = call.parameters.getAll("path").orEmpty()
    val requested = segments.joinToString("/").trim('/')
    val loader = Thread.currentThread().contextClassLoader
    fun resource(path: String): ByteArray? =
        loader.getResourceAsStream(path)?.use { it.readBytes() }

    val direct = requested.takeIf { it.isNotEmpty() }
        ?.let { "static/$it" }
        ?.takeIf { !it.contains("..") }
        ?.let { resource(it) }

    if (direct != null) {
        val name = requested.substringAfterLast('/')
        call.respondBytes(direct, ContentType.defaultForFilePath(name))
        return
    }

    // SPA fallback
    val index = resource("static/index.html")
    if (index != null) {
        call.respondBytes(index, ContentType.Text.Html)
    } else {
        call.respondText(
            "管理后台前端尚未构建。请执行: cd admin-ui && npm install && npm run build，然后重新构建 JAR。",
            ContentType.Text.Plain,
            HttpStatusCode.ServiceUnavailable
        )
    }
}

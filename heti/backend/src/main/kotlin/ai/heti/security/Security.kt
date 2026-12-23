package ai.heti.security

import ai.heti.Cfg
import ai.heti.db.Db
import com.auth0.jwt.JWT
import com.auth0.jwt.JWTVerifier
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import org.mindrot.jbcrypt.BCrypt
import java.util.Date

object Security {
    private val algo = Algorithm.HMAC256(Cfg.jwtSecret)

    private val verifier: JWTVerifier = JWT.require(algo)
        .withIssuer("heti")
        .acceptLeeway(30)
        .build()

    fun sign(subject: String, type: String, hours: Long = Cfg.jwtHours): String =
        JWT.create()
            .withIssuer("heti")
            .withSubject(subject)
            .withClaim("typ", type)
            .withIssuedAt(Date())
            .withExpiresAt(Date(System.currentTimeMillis() + hours * 3600_000L))
            .sign(algo)

    fun verify(token: String): com.auth0.jwt.interfaces.DecodedJWT? =
        try {
            verifier.verify(token)
        } catch (_: Exception) {
            null
        }

    fun hash(pw: String): String = BCrypt.hashpw(pw, BCrypt.gensalt(10))
    fun check(pw: String, hash: String): Boolean =
        try { BCrypt.checkpw(pw, hash) } catch (_: Exception) { false }
}

fun ApplicationCall.bearerToken(): String? =
    request.headers["Authorization"]
        ?.trim()
        ?.removePrefix("Bearer")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

/** 管理端鉴权；失败时已写出 401，返回 null。 */
suspend fun ApplicationCall.requireAdmin(): String? {
    val claims = bearerToken()?.let { Security.verify(it) }
    if (claims == null || claims.getClaim("typ").asString() != "admin") {
        respond(HttpStatusCode.Unauthorized, mapOf("error" to "unauthorized", "message" to "登录已失效"))
        return null
    }
    return claims.subject
}

/**
 * 管理端鉴权 + 模块权限校验。
 * 未登录写出 401、无该模块权限写出 403，两种情况均返回 null。
 */
suspend fun ApplicationCall.requireAdmin(module: String): String? {
    val adminId = requireAdmin() ?: return null
    if (!requireModule(adminId, module)) return null
    return adminId
}

/** 管理端鉴权 + 模块权限 + 超管校验。 */
suspend fun ApplicationCall.requireAdminSuper(module: String): String? {
    val adminId = requireAdmin(module) ?: return null
    if (!requireSuper(adminId)) return null
    return adminId
}

/** 移动端用户鉴权；失败时已写出 401，返回 null。 */
suspend fun ApplicationCall.requireUser(): String? {
    val claims = bearerToken()?.let { Security.verify(it) }
    if (claims == null || claims.getClaim("typ").asString() != "user") {
        respond(HttpStatusCode.Unauthorized, mapOf("error" to "unauthorized", "message" to "登录已失效"))
        return null
    }
    return claims.subject
}

/** 智能体客户端（设备）鉴权。 */
suspend fun ApplicationCall.requireDevice(): String? {
    val token = bearerToken() ?: run {
        respond(HttpStatusCode.Unauthorized, mapOf("error" to "unauthorized"))
        return null
    }
    val hash = Db.sha256(token)
    val deviceId = Db.one("SELECT device_id FROM device WHERE token_hash = ? AND enabled = TRUE", hash) { it.getString(1) }
    if (deviceId == null) {
        respond(HttpStatusCode.Unauthorized, mapOf("error" to "invalid_device_token"))
        return null
    }
    return deviceId
}

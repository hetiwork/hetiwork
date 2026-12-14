package ai.heti.util

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import kotlinx.serialization.json.*

val J: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
    isLenient = true
}

fun Any?.toJson(): JsonElement = when (this) {
    null -> JsonNull
    is JsonElement -> this
    is String -> JsonPrimitive(this)
    is Boolean -> JsonPrimitive(this)
    is Number -> JsonPrimitive(this)
    is Map<*, *> -> buildJsonObject { forEach { (k, v) -> put(k.toString(), v.toJson()) } }
    is Iterable<*> -> buildJsonArray { forEach { add(it.toJson()) } }
    is Array<*> -> buildJsonArray { forEach { add(it.toJson()) } }
    else -> JsonPrimitive(this.toString())
}

fun obj(vararg pairs: Pair<String, Any?>): JsonObject =
    buildJsonObject { pairs.forEach { (k, v) -> put(k, v.toJson()) } }

fun arr(items: Iterable<Any?>): JsonArray = buildJsonArray { items.forEach { add(it.toJson()) } }

fun paged(items: List<Any?>, total: Long, page: Int, size: Int): JsonObject = obj(
    "items" to arr(items),
    "total" to total,
    "page" to page,
    "size" to size
)

suspend fun ApplicationCall.bodyJson(): JsonObject? =
    try {
        val text = receiveText()
        if (text.isBlank()) JsonObject(emptyMap())
        else J.parseToJsonElement(text).jsonObject
    } catch (_: Exception) {
        null
    }

suspend fun ApplicationCall.badRequest(msg: String) {
    respond(HttpStatusCode.BadRequest, obj("error" to "bad_request", "message" to msg))
}

suspend fun ApplicationCall.notFound(msg: String = "资源不存在") {
    respond(HttpStatusCode.NotFound, obj("error" to "not_found", "message" to msg))
}

suspend fun ApplicationCall.ok(vararg pairs: Pair<String, Any?>) {
    respond(HttpStatusCode.OK, obj(*pairs))
}

fun JsonObject.str(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull
fun JsonObject.bool(key: String): Boolean? = this[key]?.jsonPrimitive?.booleanOrNull
fun JsonObject.int(key: String): Int? = this[key]?.jsonPrimitive?.intOrNull
fun JsonObject.long(key: String): Long? = this[key]?.jsonPrimitive?.longOrNull
fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

fun ApplicationCall.q(name: String, def: String = ""): String =
    request.queryParameters[name]?.takeIf { it.isNotBlank() } ?: def

fun ApplicationCall.qInt(name: String, def: Int): Int =
    request.queryParameters[name]?.toIntOrNull() ?: def

fun formatPhone(phone: String): String =
    if (phone.length == 11) "${phone.take(3)}****${phone.takeLast(4)}" else phone

fun maskSecret(value: String): String =
    when {
        value.isBlank() -> ""
        value.length <= 6 -> "******"
        else -> value.take(3) + "****" + value.takeLast(3)
    }

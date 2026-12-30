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

// ---------------------------------------------------------------------------
// 外部 API 返回值解析：默认读取 data / 列表数组字段，支持手动指定 JSON 路径
// ---------------------------------------------------------------------------

private val API_DATA_PATH_KEYS = listOf("data", "list", "items", "records", "rows", "result", "results", "content", "payload")

private fun jsonSampleText(el: JsonElement?): String = when (el) {
    null, is JsonNull -> ""
    is JsonPrimitive -> el.contentOrNull ?: el.toString()
    is JsonObject, is JsonArray -> el.toString().take(300)
}

private fun jsonFieldType(el: JsonElement?): String = when (el) {
    is JsonObject -> "object"
    is JsonArray -> "array"
    is JsonPrimitive -> when {
        el.isString -> "string"
        el.booleanOrNull != null -> "boolean"
        el.doubleOrNull != null || el.longOrNull != null -> "number"
        else -> "string"
    }
    else -> "string"
}

private fun navigateJsonPath(root: JsonElement, path: String): JsonElement? {
    var cur: JsonElement = root
    for (seg in path.split('.').map { it.trim() }.filter { it.isNotEmpty() }) {
        cur = when (cur) {
            is JsonObject -> cur[seg] ?: return null
            is JsonArray -> {
                val idx = seg.toIntOrNull() ?: return null
                cur.getOrNull(idx) ?: return null
            }
            else -> return null
        }
    }
    return cur
}

fun extractApiDataSnapshot(rawBody: String, rootPath: String? = null): JsonObject {
    val trimmed = rawBody.trim()
    if (trimmed.isEmpty()) return obj("success" to false, "error" to "响应为空", "rootPath" to "", "kind" to "empty", "fields" to arr(emptyList<Any?>()), "preview" to JsonNull, "rowCount" to 0)
    val parsed = runCatching { J.parseToJsonElement(trimmed) }.getOrNull()
        ?: return obj("success" to false, "error" to "响应不是合法 JSON", "rootPath" to "", "kind" to "raw", "fields" to arr(emptyList<Any?>()), "preview" to JsonNull, "rowCount" to 0)
    var target: JsonElement = parsed
    var path = ""
    val manual = rootPath?.trim().orEmpty()
    if (manual.isNotEmpty()) {
        val found = navigateJsonPath(parsed, manual)
            ?: return obj("success" to false, "error" to "未找到指定数据路径：$manual", "rootPath" to manual, "kind" to "missing", "fields" to arr(emptyList<Any?>()), "preview" to JsonNull, "rowCount" to 0)
        target = found
        path = manual
    } else if (parsed is JsonObject) {
        val hit = API_DATA_PATH_KEYS.firstNotNullOfOrNull { k ->
            parsed[k]?.takeIf { it !is JsonNull }?.let { k to it }
        }
        if (hit != null) {
            path = hit.first
            target = hit.second
        }
        // data 内部若是常见的列表包装（如 data:{items:[...]}），再向下读取一层数组
        if (target is JsonObject) {
            val inner = listOf("list", "items", "records", "rows", "results", "result").firstNotNullOfOrNull { k ->
                target[k]?.takeIf { it is JsonArray && it.isNotEmpty() }?.let { k to it }
            }
            if (inner != null) {
                path = if (path.isEmpty()) inner.first else "$path.${inner.first}"
                target = inner.second
            }
        }
    }
    val fields = mutableListOf<JsonObject>()
    val previewRows = mutableListOf<JsonObject>()
    when (target) {
        is JsonArray -> {
            val objects = target.mapNotNull { it as? JsonObject }
            if (objects.isEmpty()) {
                val first = target.firstOrNull()
                if (first != null) {
                    fields.add(obj("name" to "value", "type" to jsonFieldType(first), "sample" to jsonSampleText(first)))
                }
            } else {
                val keys = LinkedHashSet<String>()
                objects.take(20).forEach { keys.addAll(it.keys) }
                for (key in keys) {
                    val sampleEl = objects.firstNotNullOfOrNull { it[key] }
                    fields.add(obj("name" to key, "type" to jsonFieldType(sampleEl), "sample" to jsonSampleText(sampleEl)))
                }
                objects.take(20).forEach { item ->
                    previewRows.add(JsonObject(item.mapValues { (_, v) -> JsonPrimitive(jsonSampleText(v)) }))
                }
            }
        }
        is JsonObject -> {
            for ((key, value) in target) {
                fields.add(obj("name" to key, "type" to jsonFieldType(value), "sample" to jsonSampleText(value)))
            }
            previewRows.add(JsonObject(target.mapValues { (_, v) -> JsonPrimitive(jsonSampleText(v)) }))
        }
        is JsonPrimitive -> {
            fields.add(obj("name" to "value", "type" to jsonFieldType(target), "sample" to jsonSampleText(target)))
            previewRows.add(obj("value" to jsonSampleText(target)))
        }
        else -> {}
    }
    val preview: JsonElement = when (target) {
        is JsonArray -> JsonArray(target.take(20))
        else -> target
    }
    val kind = when (target) {
        is JsonArray -> "array"
        is JsonObject -> "object"
        is JsonPrimitive -> "primitive"
        else -> "unknown"
    }
    return obj(
        "success" to true,
        "rootPath" to path,
        "kind" to kind,
        "fields" to arr(fields),
        "preview" to preview,
        "previewRows" to arr(previewRows),
        "rowCount" to (if (target is JsonArray) target.size else 1),
        "error" to ""
    )
}

/** 去除 Markdown/HTML 格式字符并按字符数截断（默认 500 字），用于模板消息内容与任务摘要。 */
fun plainTextSummary(text: String?, limit: Int = 500): String {
    if (text.isNullOrBlank()) return ""
    var s = text
    s = s.replace(Regex("```[A-Za-z0-9_+-]*"), " ")
    s = s.replace(Regex("!\\[([^\\]]*)]\\([^)]*\\)")) { it.groupValues[1] }
    s = s.replace(Regex("\\[([^\\]]*)]\\([^)]*\\)")) { it.groupValues[1] }
    s = s.replace(Regex("<[^>]+>"), " ")
    s = s.replace(Regex("(?m)^\\s{0,3}#{1,6}\\s*"), "")
    s = s.replace(Regex("(?m)^\\s{0,3}>\\s*"), "")
    s = s.replace(Regex("(?m)^\\s{0,3}([-*+]|\\d+[.)])\\s+"), "")
    s = s.replace(Regex("(?m)^\\s*\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?\\s*$"), "")
    s = s.replace(Regex("(?m)^\\s*([-*_]\\s*){3,}$"), "")
    s = s.replace(Regex("[`*_~|]+"), " ")
    s = s.replace(Regex("\\s+"), " ").trim()
    return if (s.length <= limit) s else s.take(limit)
}

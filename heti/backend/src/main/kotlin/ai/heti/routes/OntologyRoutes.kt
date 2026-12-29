package ai.heti.routes

import ai.heti.db.Db
import ai.heti.security.Crypto
import ai.heti.security.adminModuleAllowed
import ai.heti.security.adminScopeOrgIds
import ai.heti.security.orgScopeClause
import ai.heti.security.requireAdmin
import ai.heti.security.requireUser
import ai.heti.security.userResourceOrgIds
import ai.heti.util.*
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.json.*
import java.sql.Connection
import java.sql.DatabaseMetaData
import java.sql.DriverManager
import java.util.concurrent.ConcurrentHashMap

private data class LiveDbCacheEntry(val expiresAt: Long, val resources: List<JsonObject>)
private val liveDbCache = ConcurrentHashMap<String, LiveDbCacheEntry>()

internal data class DbTemplateRuntime(
    val dbType: String,
    val host: String,
    val port: Int,
    val database: String,
    val username: String,
    val passwordEnc: String?,
    val semanticJson: String?
)

/** 使用已保存的数据库密码实时遍历表/视图与字段信息；连接失败时返回空列表，由语义目录兜底。 */
private fun liveDbResources(
    templateId: String,
    templateName: String,
    description: String,
    dbType: String,
    host: String,
    port: Int,
    database: String,
    username: String,
    password: String
): List<JsonObject> {
    if (password.isBlank() || host.isBlank() || database.isBlank()) return emptyList()
    val type = dbType.lowercase()
    val (driver, url) = when (type) {
        "postgresql", "postgres" -> "org.postgresql.Driver" to "jdbc:postgresql://$host:$port/$database"
        "mysql", "mariadb" -> "com.mysql.cj.jdbc.Driver" to
            "jdbc:mysql://$host:$port/$database?useSSL=false&connectTimeout=3000&socketTimeout=5000"
        else -> return emptyList()
    }
    val cacheKey = "$templateId|$type|$host|$port|$database|$username|${password.hashCode()}"
    val cached = liveDbCache[cacheKey]
    if (cached != null && cached.expiresAt > System.currentTimeMillis()) return cached.resources
    val out = mutableListOf<JsonObject>()
    try {
        Class.forName(driver)
        DriverManager.setLoginTimeout(3)
        DriverManager.getConnection(url, username, password).use { conn ->
            conn.isReadOnly = true
            val md = conn.metaData
            val seen = mutableSetOf<String>()
            md.getTables(null, null, "%", arrayOf("TABLE", "VIEW")).use { rs ->
                var count = 0
                while (rs.next() && count < 300) {
                    val schema = rs.getString("TABLE_SCHEM") ?: ""
                    val catalog = rs.getString("TABLE_CAT") ?: ""
                    val tableName = rs.getString("TABLE_NAME") ?: continue
                    val tableType = (rs.getString("TABLE_TYPE") ?: "").uppercase()
                    val schemaLower = schema.lowercase()
                    if (schemaLower in setOf("pg_catalog", "information_schema", "mysql", "performance_schema", "sys")) continue
                    if ((type == "mysql" || type == "mariadb") && catalog.isNotBlank() && catalog != database) continue
                    val kind = if (tableType.contains("VIEW")) "db_view" else "db_table"
                    val fullName = if (schemaLower.isBlank() || schemaLower == "public" || schemaLower == database.lowercase()) {
                        tableName
                    } else "$schema.$tableName"
                    if (!seen.add(fullName.lowercase())) continue
                    count++
                    val fields = mutableListOf<JsonObject>()
                    runCatching {
                        md.getColumns(null, schema, tableName, "%").use { cs ->
                            var fi = 0
                            while (cs.next() && fi < 120) {
                                val columnName = cs.getString("COLUMN_NAME") ?: continue
                                fields.add(
                                    obj(
                                        "id" to "field-${fi + 1}",
                                        "name" to columnName,
                                        "type" to (cs.getString("TYPE_NAME") ?: ""),
                                        "note" to (cs.getString("REMARKS") ?: ""),
                                        "nullable" to (cs.getInt("NULLABLE") != DatabaseMetaData.columnNoNulls),
                                        "primaryKey" to false,
                                        "sample" to "",
                                        "rules" to "",
                                        "enumValues" to arr(emptyList<String>()),
                                        "min" to "",
                                        "max" to ""
                                    )
                                )
                                fi++
                            }
                        }
                    }
                    out.add(
                        obj(
                            "id" to "db:$templateId:live:$fullName",
                            "kind" to kind,
                            "name" to fullName,
                            "note" to description,
                            "sourceId" to templateId,
                            "sourceName" to templateName,
                            "sourceKind" to "db",
                            "sql" to "",
                            "fields" to arr(fields),
                            "relations" to arr(emptyList<Any?>()),
                            "orgName" to ""
                        )
                    )
                }
            }
        }
    } catch (_: Exception) {
        // 连接不可用时回落到语义目录中的表/视图/自定义 SQL
    }
    liveDbCache[cacheKey] = LiveDbCacheEntry(System.currentTimeMillis() + 60_000, out)
    return out
}

internal fun ontologyQueryPage(call: ApplicationCall): Pair<Int, Int> =
    call.qInt("page", 1).coerceAtLeast(1) to call.qInt("size", 12).coerceIn(1, 100)

private data class OntologyOrgDecision(val ok: Boolean, val orgId: String?)

private fun ontologyResolveOrg(raw: String?, scope: Set<String>?): OntologyOrgDecision {
    val orgId = raw?.trim()?.takeIf { it.isNotEmpty() && it != "none" && it != "public" }
    if (orgId == null) return OntologyOrgDecision(scope == null, null)
    if (scope != null && orgId !in scope) return OntologyOrgDecision(false, null)
    if (Db.count("SELECT COUNT(*) FROM org_node WHERE id=?", orgId) == 0L) return OntologyOrgDecision(false, null)
    return OntologyOrgDecision(true, orgId)
}

private fun ontologyWritable(id: String, scope: Set<String>?): Boolean {
    if (scope == null) return true
    val orgId = Db.one("SELECT org_id FROM model_ontology WHERE id=?", id) { it.getString(1) }
    return !orgId.isNullOrBlank() && orgId in scope
}

private fun emptyGraph(): JsonObject = buildJsonObject {
    put("nodes", JsonArray(emptyList()))
    put("edges", JsonArray(emptyList()))
}

internal fun parseGraph(raw: String?): JsonObject {
    if (raw.isNullOrBlank()) return emptyGraph()
    return runCatching { J.parseToJsonElement(raw).jsonObject }.getOrNull() ?: emptyGraph()
}

private fun normalizeGraph(raw: JsonElement?): JsonObject {
    val source = when (raw) {
        null, is JsonNull -> emptyGraph()
        is JsonObject -> raw
        is JsonPrimitive -> parseGraph(raw.contentOrNull)
        else -> emptyGraph()
    }
    return buildJsonObject {
        put("nodes", source["nodes"] as? JsonArray ?: JsonArray(emptyList()))
        put("edges", source["edges"] as? JsonArray ?: JsonArray(emptyList()))
    }
}

private fun graphCounts(graph: JsonObject): Pair<Int, Int> {
    val n = (graph["nodes"] as? JsonArray)?.size ?: 0
    val e = (graph["edges"] as? JsonArray)?.size ?: 0
    return n to e
}

internal fun parseJsonAny(raw: String?): JsonElement? {
    if (raw.isNullOrBlank()) return null
    return runCatching { J.parseToJsonElement(raw) }.getOrNull()
}

private fun jsonText(el: JsonElement?): String = when (el) {
    null, is JsonNull -> ""
    is JsonPrimitive -> el.contentOrNull ?: ""
    else -> el.toString()
}

private fun fieldEnumValues(el: JsonElement?): List<String> = when (el) {
    is JsonArray -> el.mapNotNull { it.jsonPrimitive.contentOrNull }
    is JsonPrimitive -> el.contentOrNull.orEmpty().split(',', '，', '|').map { it.trim() }.filter { it.isNotEmpty() }
    else -> emptyList()
}

private fun ontologyField(f: JsonObject, index: Int): JsonObject = obj(
    "id" to "field-${index + 1}",
    "name" to (f.str("name") ?: f.str("column") ?: f.str("field") ?: "字段${index + 1}"),
    "type" to (f.str("type") ?: f.str("dataType") ?: f.str("data_type") ?: ""),
    "note" to (f.str("description") ?: f.str("note") ?: f.str("comment") ?: ""),
    "nullable" to (f.bool("nullable") ?: true),
    "primaryKey" to (f.bool("primaryKey") ?: f.bool("primary_key") ?: false),
    "sample" to (f.str("sample") ?: f.str("sampleValue") ?: f.str("example") ?: ""),
    "rules" to (f.str("rules") ?: f.str("rule") ?: f.str("constraint") ?: ""),
    "enumValues" to arr(fieldEnumValues(f["enumValues"] ?: f["enums"] ?: f["enum"])),
    "min" to (f.str("min") ?: f.str("minValue") ?: f.str("min_value") ?: ""),
    "max" to (f.str("max") ?: f.str("maxValue") ?: f.str("max_value") ?: "")
)

private fun ontologyFields(el: JsonElement?): JsonArray {
    val list = el as? JsonArray ?: return JsonArray(emptyList())
    return JsonArray(list.mapIndexedNotNull { idx, item ->
        val o = item as? JsonObject ?: return@mapIndexedNotNull null
        ontologyField(o, idx)
    })
}

private fun dbTemplateResources(
    templateId: String,
    templateName: String,
    description: String,
    semanticJson: String?
): List<JsonObject> {
    val root = parseJsonAny(semanticJson) as? JsonObject ?: return emptyList()
    val out = mutableListOf<JsonObject>()
    val tables = root["tables"] as? JsonArray
    tables?.forEachIndexed { index, item ->
        val t = item as? JsonObject ?: return@forEachIndexed
        val name = t.str("name") ?: t.str("table") ?: "数据表 ${index + 1}"
        val rawType = (t.str("type") ?: "table").lowercase()
        val sqlBody = t.str("sql") ?: t.str("query") ?: ""
        val kind = when {
            rawType.contains("view") -> "db_view"
            rawType.contains("sql") || rawType.contains("query") || sqlBody.isNotBlank() -> "db_sql"
            else -> "db_table"
        }
        out.add(
            obj(
                "id" to "db:$templateId:${t.str("id") ?: index}",
                "kind" to kind,
                "name" to name,
                "note" to ((t.str("description") ?: t.str("note"))?.takeIf { it.isNotBlank() } ?: description),
                "sourceId" to templateId,
                "sourceName" to templateName,
                "sourceKind" to "db",
                "sql" to sqlBody,
                "fields" to ontologyFields(t["fields"]),
                "relations" to (t["relations"] as? JsonArray ?: JsonArray(emptyList())),
                "orgName" to ""
            )
        )
    }
    val customs = (root["customSql"] as? JsonArray) ?: (root["queries"] as? JsonArray)
    customs?.forEachIndexed { index, item ->
        val q = item as? JsonObject ?: return@forEachIndexed
        val name = q.str("name") ?: q.str("title") ?: "自定义 SQL ${index + 1}"
        val sqlId = q.str("id") ?: "legacy-$index"
        out.add(
            obj(
                "id" to "db:$templateId:sql:$sqlId",
                "customSqlId" to sqlId,
                "kind" to "db_sql",
                "name" to name,
                "note" to ((q.str("description") ?: q.str("note"))?.takeIf { it.isNotBlank() } ?: description),
                "sourceId" to templateId,
                "sourceName" to templateName,
                "sourceKind" to "db",
                "sql" to (q.str("sql") ?: q.str("query") ?: ""),
                "fields" to ontologyFields(q["fields"]),
                "relations" to JsonArray(emptyList()),
                "orgName" to ""
            )
        )
    }
    return out
}

internal fun dbConnectionParts(dbType: String, host: String, port: Int, database: String): Pair<String, String>? {
    return when (dbType.lowercase()) {
        "postgresql", "postgres" -> "org.postgresql.Driver" to "jdbc:postgresql://$host:$port/$database"
        "mysql", "mariadb" -> "com.mysql.cj.jdbc.Driver" to
            "jdbc:mysql://$host:$port/$database?useSSL=false&connectTimeout=3000&socketTimeout=5000"
        else -> null
    }
}

private fun inferSqlFields(
    dbType: String, host: String, port: Int, database: String,
    username: String, password: String, sql: String
): JsonArray {
    if (password.isBlank() || host.isBlank() || database.isBlank()) return JsonArray(emptyList())
    val parts = dbConnectionParts(dbType, host, port, database) ?: return JsonArray(emptyList())
    return try {
        Class.forName(parts.first)
        DriverManager.setLoginTimeout(3)
        DriverManager.getConnection(parts.second, username, password).use { conn ->
            conn.isReadOnly = true
            conn.createStatement().use { st ->
                st.maxRows = 1
                st.queryTimeout = 6
                st.executeQuery(sql).use { rs ->
                    val meta = rs.metaData
                    val fields = mutableListOf<JsonObject>()
                    for (i in 1..meta.columnCount) {
                        fields.add(
                            obj(
                                "id" to "field-${fields.size + 1}",
                                "name" to (meta.getColumnLabel(i) ?: meta.getColumnName(i) ?: "field_$i"),
                                "type" to (meta.getColumnTypeName(i) ?: ""),
                                "note" to "",
                                "nullable" to (meta.isNullable(i) != DatabaseMetaData.columnNoNulls),
                                "primaryKey" to false,
                                "sample" to "",
                                "rules" to "",
                                "enumValues" to arr(emptyList<String>()),
                                "min" to "",
                                "max" to ""
                            )
                        )
                    }
                    JsonArray(fields)
                }
            }
        }
    } catch (_: Exception) {
        JsonArray(emptyList())
    }
}

private fun readSemanticRoot(raw: String?): JsonObject {
    val parsed = parseJsonAny(raw) as? JsonObject
    if (parsed != null) return parsed
    return buildJsonObject {
        put("tables", JsonArray(emptyList()))
        put("customSql", JsonArray(emptyList()))
    }
}

private fun writeSemanticCustomSql(root: JsonObject, customs: JsonArray): String {
    return buildJsonObject {
        root.forEach { (k, v) -> if (k != "customSql" && k != "queries") put(k, v) }
        put("customSql", customs)
    }.toString()
}

private fun ontologyDbTemplateWritable(id: String, scope: Set<String>?): Boolean {
    if (Db.count("SELECT COUNT(*) FROM db_template WHERE id=?", id) == 0L) return false
    if (scope == null) return true
    val orgId = Db.one("SELECT org_id FROM db_template WHERE id=?", id) { it.getString(1) }
    return !orgId.isNullOrBlank() && orgId in scope
}

private fun ontologyDbTemplateReadable(id: String, scope: Set<String>?): Boolean {
    if (Db.count("SELECT COUNT(*) FROM db_template WHERE id=?", id) == 0L) return false
    if (scope == null) return true
    val orgId = Db.one("SELECT org_id FROM db_template WHERE id=?", id) { it.getString(1) }
    return orgId.isNullOrBlank() || orgId in scope
}

internal fun loadDbTemplateRuntime(id: String): DbTemplateRuntime? = Db.one(
    "SELECT db_type,host,port,database_name,username,password_enc,semantic_json FROM db_template WHERE id=?",
    id
) {
    DbTemplateRuntime(
        it.getString(1) ?: "", it.getString(2) ?: "",
        (it.getObject(3) as? Int) ?: 0, it.getString(4) ?: "",
        it.getString(5) ?: "", it.getString(6), it.getString(7)
    )
}

private fun executePagedSelect(conn: Connection, baseSql: String, page: Int, size: Int): JsonObject {
    val sql = baseSql.trim().trimEnd(';')
    val p = page.coerceAtLeast(1)
    val s = size.coerceIn(1, 200)
    val started = System.currentTimeMillis()
    val total: Long? = runCatching {
        conn.createStatement().use { st ->
            st.queryTimeout = 8
            st.executeQuery("SELECT COUNT(*) AS cnt FROM ($sql) heti_count").use { rs ->
                if (rs.next()) rs.getLong(1) else null
            }
        }
    }.getOrNull()
    val columns = mutableListOf<String>()
    val rows = mutableListOf<JsonArray>()
    conn.createStatement().use { st ->
        st.maxRows = s
        st.queryTimeout = 15
        st.executeQuery("SELECT * FROM ($sql) heti_page LIMIT $s OFFSET ${(p - 1) * s}").use { rs ->
            val meta = rs.metaData
            for (i in 1..meta.columnCount) columns += meta.getColumnLabel(i)
            while (rs.next()) {
                rows += JsonArray((1..meta.columnCount).map { i ->
                    val v = rs.getObject(i)
                    if (v == null) JsonNull else JsonPrimitive(v.toString())
                })
            }
        }
    }
    return obj(
        "success" to true,
        "columns" to arr(columns),
        "rows" to JsonArray(rows),
        "total" to total,
        "page" to p,
        "size" to s,
        "elapsedMs" to (System.currentTimeMillis() - started)
    )
}

private fun validateSqlAgainstDb(tpl: DbTemplateRuntime, password: String, sql: String): Pair<JsonArray, String?> {
    val parts = dbConnectionParts(tpl.dbType, tpl.host, tpl.port, tpl.database)
        ?: return JsonArray(emptyList()) to "当前数据库类型暂不支持 SQL 在线检查/预览（支持 PostgreSQL / MySQL）"
    if (password.isBlank()) return JsonArray(emptyList()) to "该数据库连接尚未保存密码，无法连接数据库检查语法"
    if (tpl.host.isBlank() || tpl.database.isBlank()) return JsonArray(emptyList()) to "数据库连接信息不完整"
    return try {
        Class.forName(parts.first)
        DriverManager.setLoginTimeout(3)
        DriverManager.getConnection(parts.second, tpl.username, password).use { conn ->
            conn.isReadOnly = true
            conn.createStatement().use { st ->
                st.maxRows = 1
                st.queryTimeout = 8
                st.executeQuery(sql.trim().trimEnd(';')).use { rs ->
                    val meta = rs.metaData
                    val fields = mutableListOf<JsonObject>()
                    for (i in 1..meta.columnCount) {
                        fields.add(
                            obj(
                                "id" to "field-${fields.size + 1}",
                                "name" to (meta.getColumnLabel(i) ?: meta.getColumnName(i) ?: "field_$i"),
                                "type" to (meta.getColumnTypeName(i) ?: ""),
                                "note" to "",
                                "nullable" to (meta.isNullable(i) != DatabaseMetaData.columnNoNulls),
                                "primaryKey" to false,
                                "sample" to "",
                                "rules" to "",
                                "enumValues" to arr(emptyList<String>()),
                                "min" to "",
                                "max" to ""
                            )
                        )
                    }
                    JsonArray(fields) to null
                }
            }
        }
    } catch (e: Exception) {
        JsonArray(emptyList()) to (e.message ?: "SQL 语法或执行检查失败")
    }
}

internal fun isReadOnlyViewSql(sql: String): Boolean {
    val cleaned = sql.trimStart()
        .replace(Regex("^(--[^\\n]*\\n\\s*|/\\*[\\s\\S]*?\\*/\\s*)+"), "")
        .uppercase()
    return cleaned.startsWith("SELECT") || cleaned.startsWith("WITH") || cleaned.startsWith("EXPLAIN")
}

private fun endpointResource(
    connectorId: String,
    connectorName: String,
    baseUrl: String,
    endpoint: JsonObject,
    index: Int
): JsonObject {
    val name = endpoint.str("name") ?: endpoint.str("path") ?: "接口 ${index + 1}"
    val fields = mutableListOf<JsonObject>()
    val params = endpoint["params"] as? JsonArray
    params?.forEachIndexed { pi, p ->
        val po = p as? JsonObject ?: return@forEachIndexed
        fields.add(
            obj(
                "id" to "field-${fields.size + 1}",
                "name" to (po.str("name") ?: "参数${pi + 1}"),
                "type" to (po.str("type") ?: "string"),
                "note" to (po.str("description") ?: po.str("note") ?: (po.str("in")?.let { "入参($it)" } ?: "入参")),
                "nullable" to (po.bool("required")?.let { !it } ?: true),
                "primaryKey" to false,
                "sample" to (po.str("sample") ?: po.str("example") ?: ""),
                "rules" to (po.str("rules") ?: po.str("constraint") ?: ""),
                "enumValues" to arr(fieldEnumValues(po["enumValues"] ?: po["enum"])),
                "min" to (po.str("min") ?: ""),
                "max" to (po.str("max") ?: "")
            )
        )
    }
    val response = endpoint["response"]
        ?: parseJsonAny(endpoint.str("response"))
    if (response is JsonObject) {
        response.forEach { (k, v) ->
            val (typeName, sampleText) = when (v) {
                is JsonObject -> "object" to ""
                is JsonArray -> "array" to ""
                is JsonPrimitive -> when {
                    v.booleanOrNull != null -> "boolean" to v.content
                    v.longOrNull != null -> "number" to v.content
                    else -> "string" to v.content
                }
                else -> "any" to ""
            }
            fields.add(
                obj(
                    "id" to "field-${fields.size + 1}",
                    "name" to k,
                    "type" to typeName,
                    "note" to "响应字段",
                    "nullable" to true,
                    "primaryKey" to false,
                    "sample" to sampleText,
                    "rules" to "",
                    "enumValues" to arr(emptyList<String>()),
                    "min" to "",
                    "max" to ""
                )
            )
        }
    } else if (response is JsonArray) {
        response.firstOrNull()?.let { first ->
            if (first is JsonObject) {
                first.forEach { (k, v) ->
                    fields.add(
                        obj(
                            "id" to "field-${fields.size + 1}",
                            "name" to k,
                            "type" to (if (v is JsonPrimitive) (if (v.longOrNull != null) "number" else "string") else "any"),
                            "note" to "响应列表字段",
                            "nullable" to true,
                            "primaryKey" to false,
                            "sample" to (if (v is JsonPrimitive) v.content else ""),
                            "rules" to "",
                            "enumValues" to arr(emptyList<String>()),
                            "min" to "",
                            "max" to ""
                        )
                    )
                }
            }
        }
    }
    return obj(
        "id" to "api:$connectorId:${endpoint.str("id") ?: index}",
        "kind" to "api_endpoint",
        "name" to name,
        "note" to (endpoint.str("description") ?: endpoint.str("purpose") ?: ""),
        "sourceId" to connectorId,
        "sourceName" to connectorName,
        "sourceKind" to "api",
        "method" to (endpoint.str("method") ?: "GET").uppercase(),
        "path" to (endpoint.str("path") ?: "/"),
        "baseUrl" to baseUrl,
        "fields" to JsonArray(fields),
        "relations" to JsonArray(emptyList()),
        "orgName" to ""
    )
}

private fun buildOntologyResourceCenter(scope: Set<String>?): JsonObject {
    val dbWhere = if (scope == null) " WHERE t.enabled=TRUE" else
        " WHERE t.enabled=TRUE AND " + orgScopeClause("t.org_id", scope).first
    val dbArgs = if (scope == null) emptyList<Any?>() else orgScopeClause("t.org_id", scope).second
    val dbResources = mutableListOf<JsonObject>()
    Db.list(
        "SELECT t.id,t.name,t.description,t.note,t.semantic_json,t.db_type,t.host,t.port,t.database_name,t.username,t.password_enc,t.org_id,o.name" +
            " FROM db_template t LEFT JOIN org_node o ON o.id=t.org_id$dbWhere ORDER BY t.created_at DESC",
        *dbArgs.toTypedArray()
    ) {
        val id = it.getString(1)
        val name = it.getString(2)
        val desc = it.getString(3)?.takeIf { s -> s.isNotBlank() } ?: (it.getString(4) ?: "")
        val semantic = it.getString(5)
        val orgName = it.getString(13) ?: ""
        val seenNames = mutableSetOf<String>()
        dbTemplateResources(id, name, desc, semantic).forEach { res ->
            res.str("name")?.lowercase()?.let { n -> seenNames.add(n) }
            dbResources.add(JsonObject(res + mapOf("orgName" to JsonPrimitive(orgName))))
        }
        // 已保存密码时实时遍历数据库表 / 视图，与语义目录中的表/视图/自定义 SQL 合并去重
        val password = Crypto.decrypt(it.getString(11)) ?: ""
        val port = (it.getObject(8) as? Int) ?: 0
        liveDbResources(
            id, name, desc, it.getString(6) ?: "", it.getString(7) ?: "", port,
            it.getString(9) ?: "", it.getString(10) ?: "", password
        ).forEach { res ->
            val key = res.str("name")?.lowercase() ?: ""
            if (key.isEmpty() || seenNames.add(key)) {
                dbResources.add(JsonObject(res + mapOf("orgName" to JsonPrimitive(orgName))))
            }
        }
    }

    val apiWhere = if (scope == null) " WHERE c.enabled=TRUE" else
        " WHERE c.enabled=TRUE AND " + orgScopeClause("c.org_id", scope).first
    val apiArgs = if (scope == null) emptyList<Any?>() else orgScopeClause("c.org_id", scope).second
    val apiResources = mutableListOf<JsonObject>()
    Db.list(
        "SELECT c.id,c.name,c.base_url,c.endpoints,c.org_id,o.name FROM api_connector c" +
            " LEFT JOIN org_node o ON o.id=c.org_id$apiWhere ORDER BY c.created_at DESC",
        *apiArgs.toTypedArray()
    ) {
        val id = it.getString(1)
        val name = it.getString(2)
        val baseUrl = it.getString(3) ?: ""
        val rawEndpoints = parseJsonAny(it.getString(4))
        val orgName = it.getString(6) ?: ""
        val endpoints = rawEndpoints as? JsonArray
        endpoints?.forEachIndexed { idx, el ->
            val ep = el as? JsonObject ?: return@forEachIndexed
            val res = endpointResource(id, name, baseUrl, ep, idx)
            apiResources.add(JsonObject(res + mapOf("orgName" to JsonPrimitive(orgName))))
        }
    }

    val docWhere = if (scope == null) " WHERE d.status='published'" else
        " WHERE d.status='published' AND " + orgScopeClause("d.org_id", scope).first
    val docArgs = if (scope == null) emptyList<Any?>() else orgScopeClause("d.org_id", scope).second
    val docResources = mutableListOf<JsonObject>()
    Db.list(
        "SELECT d.id,d.title,d.summary,d.org_id,o.name FROM doc d" +
            " LEFT JOIN org_node o ON o.id=d.org_id$docWhere ORDER BY d.updated_at DESC",
        *docArgs.toTypedArray()
    ) {
        val docId = it.getString(1)
        val title = it.getString(2)
        val docSummary = it.getString(3) ?: ""
        val orgName = it.getString(5) ?: ""
        val versionId = Db.one(
            "SELECT id FROM doc_version WHERE doc_id=? AND status='published' ORDER BY published_at DESC NULLS LAST, created_at DESC LIMIT 1",
            docId
        ) { it.getString(1) }
        if (versionId != null) {
            Db.list(
                "SELECT id,heading_path,summary,left(content,600),tokens FROM doc_section WHERE version_id=? ORDER BY ord LIMIT 100",
                versionId
            ) {
                val sectionId = it.getString(1)
                val heading = it.getString(2) ?: "正文"
                val summary = it.getString(3)?.takeIf { s -> s.isNotBlank() } ?: docSummary
                val preview = it.getString(4) ?: ""
                val tokens = it.getInt(5)
                docResources.add(
                    obj(
                        "id" to "doc:$docId:$sectionId",
                        "kind" to "doc_section",
                        "name" to heading,
                        "note" to summary,
                        "sourceId" to docId,
                        "sourceName" to title,
                        "sourceKind" to "doc",
                        "sectionId" to sectionId,
                        "preview" to preview,
                        "tokens" to tokens,
                        "fields" to arr(
                            listOf(
                                obj(
                                    "id" to "field-1",
                                    "name" to "content",
                                    "type" to "text",
                                    "note" to "文档分片正文",
                                    "nullable" to false,
                                    "primaryKey" to false,
                                    "sample" to preview,
                                    "rules" to "",
                                    "enumValues" to arr(emptyList<String>()),
                                    "min" to "",
                                    "max" to ""
                                )
                            )
                        ),
                        "relations" to arr(emptyList<Any?>()),
                        "orgName" to orgName
                    )
                )
            }
        }
    }

    return obj(
        "databases" to arr(dbResources),
        "apis" to arr(apiResources),
        "documents" to arr(docResources)
    )
}

private fun filterGraphForUser(graph: JsonObject, dbIds: Set<String>, apiIds: Set<String>, docIds: Set<String>): JsonObject {
    val nodes = graph["nodes"] as? JsonArray ?: JsonArray(emptyList())
    val kept = nodes.mapNotNull { el ->
        val n = el as? JsonObject ?: return@mapNotNull null
        val kind = (n.str("kind") ?: "").lowercase()
        val sourceId = n.str("sourceId") ?: ""
        val allowed = when {
            sourceId.isBlank() -> true
            kind.startsWith("db") -> sourceId in dbIds
            kind.startsWith("api") || kind == "action" -> sourceId in apiIds
            kind.startsWith("doc") -> sourceId in docIds
            else -> true
        }
        if (allowed) n else null
    }
    val ids = kept.mapNotNull { it.str("id") }.toSet()
    val edges = (graph["edges"] as? JsonArray ?: JsonArray(emptyList())).filter { el ->
        val e = el as? JsonObject ?: return@filter false
        (e.str("from") in ids) && (e.str("to") in ids)
    }
    return buildJsonObject {
        put("nodes", JsonArray(kept))
        put("edges", JsonArray(edges))
    }
}

fun Route.ontologyAdminRoutes() {
    route("/ontologies") {
        get {
            val adminId = call.requireAdmin("ontology") ?: return@get
            val scope = adminScopeOrgIds(adminId)
            val (page, size) = ontologyQueryPage(call)
            val keyword = call.q("keyword").trim()
            val orgFilter = call.q("orgId").trim()
            val where = StringBuilder(" WHERE 1=1")
            val args = mutableListOf<Any?>()
            if (scope != null) {
                val (clause, clauseArgs) = orgScopeClause("o.org_id", scope)
                where.append(" AND ").append(clause)
                args.addAll(clauseArgs)
            }
            if (keyword.isNotEmpty()) {
                where.append(" AND (o.name LIKE ? OR o.description LIKE ? OR o.semantic_description LIKE ?)")
                repeat(3) { args.add("%$keyword%") }
            }
            if (orgFilter.isNotEmpty()) {
                if (orgFilter == "none" || orgFilter == "public") where.append(" AND o.org_id IS NULL")
                else { where.append(" AND o.org_id = ?"); args.add(orgFilter) }
            }
            val total = Db.count("SELECT COUNT(*) FROM model_ontology o$where", *args.toTypedArray())
            val items = Db.list(
                "SELECT o.id,o.name,o.description,o.semantic_description,o.enabled,o.org_id,n.name,o.created_at,o.updated_at,o.graph_json,o.owner,o.version,o.status,o.published_at,o.reviewed_at" +
                    " FROM model_ontology o LEFT JOIN org_node n ON n.id=o.org_id$where ORDER BY o.updated_at DESC LIMIT ? OFFSET ?",
                *args.toTypedArray(), size, (page - 1) * size
            ) {
                val graph = parseGraph(it.getString(10))
                val (nodeCount, edgeCount) = graphCounts(graph)
                val summary = ontologyGovernanceSummary(
                    it.getString(2) ?: "", it.getString(3) ?: "", it.getString(4) ?: "",
                    it.getString(11) ?: "", graph
                )
                obj(
                    "id" to it.getString(1), "name" to it.getString(2),
                    "description" to (it.getString(3) ?: ""), "semanticDescription" to (it.getString(4) ?: ""),
                    "enabled" to it.getBoolean(5), "orgId" to it.getString(6),
                    "orgName" to (it.getString(7) ?: ""), "createdAt" to it.getLong(8),
                    "updatedAt" to it.getLong(9), "nodeCount" to nodeCount, "edgeCount" to edgeCount,
                    "owner" to (it.getString(11) ?: ""), "version" to (it.getString(12) ?: "v1.0"),
                    "status" to (it.getString(13) ?: "published"), "publishedAt" to it.getObject(14),
                    "reviewedAt" to it.getObject(15),
                    "governanceScore" to summary.str("score"),
                    "governanceLevel" to summary.str("level"),
                    "blockerCount" to summary.int("blockerCount"),
                    "warningCount" to summary.int("warningCount")
                )
            }
            call.respond(paged(items, total, page, size))
        }

        get("/{id}") {
            val adminId = call.requireAdmin("ontology") ?: return@get
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@get call.badRequest("缺少业务模型本体 ID")
            if (scope != null) {
                val orgId = Db.one("SELECT org_id FROM model_ontology WHERE id=?", id) { it.getString(1) }
                if (orgId != null && orgId.isNotBlank() && orgId !in scope) return@get call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无权访问该业务模型本体"))
            }
            val row = Db.one(
                "SELECT o.id,o.name,o.description,o.semantic_description,o.enabled,o.org_id,n.name,o.created_at,o.updated_at,o.graph_json,o.owner,o.version,o.status,o.published_at,o.reviewed_at" +
                    " FROM model_ontology o LEFT JOIN org_node n ON n.id=o.org_id WHERE o.id=?", id
            ) {
                val graph = parseGraph(it.getString(10))
                val owner = it.getString(11) ?: ""
                obj(
                    "id" to it.getString(1), "name" to it.getString(2),
                    "description" to (it.getString(3) ?: ""), "semanticDescription" to (it.getString(4) ?: ""),
                    "enabled" to it.getBoolean(5), "orgId" to it.getString(6),
                    "orgName" to (it.getString(7) ?: ""), "createdAt" to it.getLong(8),
                    "updatedAt" to it.getLong(9), "graph" to graph,
                    "owner" to owner, "version" to (it.getString(12) ?: "v1.0"),
                    "status" to (it.getString(13) ?: "published"), "publishedAt" to it.getObject(14),
                    "reviewedAt" to it.getObject(15),
                    "governance" to ontologyGovernanceReport(
                        it.getString(1) ?: "", it.getString(2) ?: "", it.getString(3) ?: "",
                        it.getString(4) ?: "", owner, graph
                    )
                )
            } ?: return@get call.notFound("业务模型本体不存在")
            call.respond(row)
        }

        post {
            val adminId = call.requireAdmin("ontology") ?: return@post
            val scope = adminScopeOrgIds(adminId)
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val name = b.str("name")?.trim().orEmpty()
            if (name.isEmpty()) return@post call.badRequest("业务模型本体名称不能为空")
            val decision = ontologyResolveOrg(b.str("orgId"), scope)
            if (!decision.ok) return@post call.badRequest("组织不存在或无权在该组织下维护资源")
            if (scope != null && decision.orgId == null) return@post call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "请选择所属组织（公共资源仅超级管理员可维护）"))
            val id = Db.uuid()
            val graph = normalizeGraph(b["graph"])
            val now = Db.now()
            val status = if (b.str("status") == "published") "published" else "draft"
            Db.exec(
                "INSERT INTO model_ontology(id,name,description,semantic_description,graph_json,enabled,org_id,created_by,created_at,updated_at,owner,version,status,published_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, name.take(200), b.str("description").orEmpty(), b.str("semanticDescription").orEmpty(),
                graph.toString(), b.bool("enabled") ?: true, decision.orgId, adminId, now, now,
                b.str("owner").orEmpty().take(128), (b.str("version") ?: "v1.0").take(32), status,
                if (status == "published") now else null
            )
            call.respond(HttpStatusCode.Created, obj("id" to id, "message" to "业务模型本体已创建"))
        }

        put("/{id}") {
            val adminId = call.requireAdmin("ontology") ?: return@put
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@put call.badRequest("缺少业务模型本体 ID")
            if (!ontologyWritable(id, scope)) return@put call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无权操作该业务模型本体"))
            val b = call.bodyJson() ?: return@put call.badRequest("请求体格式错误")
            val name = b.str("name")?.trim()
            if (name != null && name.isEmpty()) return@put call.badRequest("业务模型本体名称不能为空")
            if (b.containsKey("orgId")) {
                val decision = ontologyResolveOrg(b.str("orgId"), scope)
                if (!decision.ok) return@put call.badRequest("组织不存在或无权在该组织下维护资源")
                if (scope != null && decision.orgId == null) return@put call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "公共资源仅超级管理员可维护"))
                Db.exec("UPDATE model_ontology SET org_id=? WHERE id=?", decision.orgId, id)
            }
            name?.let { Db.exec("UPDATE model_ontology SET name=? WHERE id=?", it.take(200), id) }
            b.str("description")?.let { Db.exec("UPDATE model_ontology SET description=? WHERE id=?", it, id) }
            b.str("semanticDescription")?.let { Db.exec("UPDATE model_ontology SET semantic_description=? WHERE id=?", it, id) }
            if (b.containsKey("graph")) {
                Db.exec("UPDATE model_ontology SET graph_json=? WHERE id=?", normalizeGraph(b["graph"]).toString(), id)
            }
            b.str("owner")?.let { Db.exec("UPDATE model_ontology SET owner=? WHERE id=?", it.take(128), id) }
            b.str("version")?.let { Db.exec("UPDATE model_ontology SET version=? WHERE id=?", it.take(32).ifBlank { "v1.0" }, id) }
            b.bool("enabled")?.let { Db.exec("UPDATE model_ontology SET enabled=? WHERE id=?", it, id) }
            Db.exec("UPDATE model_ontology SET updated_at=? WHERE id=?", Db.now(), id)
            call.ok("message" to "业务模型本体已保存")
        }

        delete("/{id}") {
            val adminId = call.requireAdmin("ontology") ?: return@delete
            val scope = adminScopeOrgIds(adminId)
            val id = call.parameters["id"] ?: return@delete call.badRequest("缺少业务模型本体 ID")
            if (!ontologyWritable(id, scope)) return@delete call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无权操作该业务模型本体"))
            Db.exec("DELETE FROM model_ontology WHERE id=?", id)
            call.ok("message" to "已删除")
        }
    }

    get("/ontology/resources") {
        val adminId = call.requireAdmin("ontology") ?: return@get
        val scope = adminScopeOrgIds(adminId)
        call.respond(buildOntologyResourceCenter(scope))
    }

    // 数据库资源：读取当前数据库连接的表/视图结构与列信息（用于自定义 SQL 选择、提示和分页预览）
    get("/ontology/db-templates/{id}/schema") {
        val adminId = call.requireAdmin("ontology") ?: return@get
        val scope = adminScopeOrgIds(adminId)
        val id = call.parameters["id"] ?: return@get call.badRequest("缺少数据库连接 ID")
        if (!ontologyDbTemplateReadable(id, scope)) {
            return@get call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无权访问该数据库连接"))
        }
        val tpl = loadDbTemplateRuntime(id) ?: return@get call.notFound("数据库连接不存在")
        val password = Crypto.decrypt(tpl.passwordEnc) ?: ""
        val tables = liveDbResources(id, "", "", tpl.dbType, tpl.host, tpl.port, tpl.database, tpl.username, password)
            .map { res ->
                obj(
                    "name" to (res.str("name") ?: ""),
                    "kind" to (res.str("kind") ?: "db_table"),
                    "columns" to (res["fields"] as? JsonArray ?: JsonArray(emptyList()))
                )
            }
        call.respond(
            obj(
                "templateId" to id,
                "tables" to arr(tables),
                "linked" to password.isNotBlank(),
                "message" to if (password.isBlank()) "该数据库连接未保存密码，无法读取表/视图结构" else ""
            )
        )
    }

    post("/ontology/db-templates/{id}/table-preview") {
        val adminId = call.requireAdmin("ontology") ?: return@post
        val scope = adminScopeOrgIds(adminId)
        val id = call.parameters["id"] ?: return@post call.badRequest("缺少数据库连接 ID")
        if (!ontologyDbTemplateReadable(id, scope)) {
            return@post call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无权访问该数据库连接"))
        }
        val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
        val table = b.str("table")?.trim().orEmpty()
        if (table.isEmpty()) return@post call.badRequest("请选择表或视图")
        val page = b.int("page") ?: 1
        val size = b.int("size") ?: 10
        val tpl = loadDbTemplateRuntime(id) ?: return@post call.notFound("数据库连接不存在")
        val password = Crypto.decrypt(tpl.passwordEnc) ?: ""
        if (password.isBlank()) return@post call.respond(obj("success" to false, "error" to "该数据库连接尚未保存密码"))
        val resources = liveDbResources(id, "", "", tpl.dbType, tpl.host, tpl.port, tpl.database, tpl.username, password)
        if (resources.none { it.str("name") == table }) {
            return@post call.respond(HttpStatusCode.BadRequest, obj("error" to "bad_request", "message" to "未在当前数据库中找到该表或视图"))
        }
        val parts = dbConnectionParts(tpl.dbType, tpl.host, tpl.port, tpl.database)
            ?: return@post call.respond(obj("success" to false, "error" to "当前数据库类型暂不支持分页预览（支持 PostgreSQL / MySQL）"))
        val quote = if (tpl.dbType.startsWith("mysql")) "`" else "\""
        val quoted = table.split(".").joinToString(".") { part ->
            quote + part.replace(quote, quote + quote) + quote
        }
        try {
            Class.forName(parts.first)
            DriverManager.setLoginTimeout(3)
            DriverManager.getConnection(parts.second, tpl.username, password).use { conn ->
                conn.isReadOnly = true
                call.respond(executePagedSelect(conn, "SELECT * FROM $quoted", page, size))
            }
        } catch (e: Exception) {
            call.respond(obj("success" to false, "error" to (e.message ?: "读取表/视图数据失败")))
        }
    }

    // 数据库资源：手动维护基于只读 SQL 的自定义查询视图（存放在 db_template.semantic_json.customSql）
    route("/ontology/custom-sql") {
        post("/validate") {
            val adminId = call.requireAdmin("ontology") ?: return@post
            val scope = adminScopeOrgIds(adminId)
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val templateId = b.str("templateId")?.trim().orEmpty()
            val sql = b.str("sql")?.trim().orEmpty()
            if (sql.isEmpty()) return@post call.badRequest("SQL 不能为空")
            if (!isReadOnlyViewSql(sql)) {
                return@post call.respond(obj("valid" to false, "error" to "仅支持 SELECT / WITH / EXPLAIN 只读查询"))
            }
            if (templateId.isNotEmpty() && !ontologyDbTemplateReadable(templateId, scope)) {
                return@post call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无权访问该数据库连接"))
            }
            val tpl = if (templateId.isNotEmpty()) loadDbTemplateRuntime(templateId) else null
            if (tpl == null) {
                return@post call.respond(obj("valid" to true, "fields" to arr(emptyList<Any?>()), "warning" to "未选择数据库连接，已通过基础只读语法检查"))
            }
            val password = Crypto.decrypt(tpl.passwordEnc) ?: ""
            val (fields, error) = validateSqlAgainstDb(tpl, password, sql)
            if (error != null) {
                call.respond(obj("valid" to false, "error" to error, "fields" to arr(emptyList<Any?>())))
            } else {
                call.respond(obj("valid" to true, "fields" to fields, "message" to "语法检查通过"))
            }
        }

        post("/preview") {
            val adminId = call.requireAdmin("ontology") ?: return@post
            val scope = adminScopeOrgIds(adminId)
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val templateId = b.str("templateId")?.trim().orEmpty()
            val sql = b.str("sql")?.trim().orEmpty()
            val page = b.int("page") ?: 1
            val size = b.int("size") ?: 10
            if (templateId.isEmpty()) return@post call.badRequest("请选择数据库连接")
            if (sql.isEmpty()) return@post call.badRequest("SQL 不能为空")
            if (!isReadOnlyViewSql(sql)) return@post call.badRequest("仅支持 SELECT / WITH / EXPLAIN 只读查询")
            if (!ontologyDbTemplateReadable(templateId, scope)) {
                return@post call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无权访问该数据库连接"))
            }
            val tpl = loadDbTemplateRuntime(templateId) ?: return@post call.notFound("数据库连接不存在")
            val password = Crypto.decrypt(tpl.passwordEnc) ?: ""
            if (password.isBlank()) return@post call.respond(obj("success" to false, "error" to "该数据库连接尚未保存密码"))
            val parts = dbConnectionParts(tpl.dbType, tpl.host, tpl.port, tpl.database)
                ?: return@post call.respond(obj("success" to false, "error" to "当前数据库类型暂不支持执行预览（支持 PostgreSQL / MySQL）"))
            try {
                Class.forName(parts.first)
                DriverManager.setLoginTimeout(3)
                DriverManager.getConnection(parts.second, tpl.username, password).use { conn ->
                    conn.isReadOnly = true
                    call.respond(executePagedSelect(conn, sql, page, size))
                }
            } catch (e: Exception) {
                call.respond(obj("success" to false, "error" to (e.message ?: "SQL 执行失败")))
            }
        }

        post {
            val adminId = call.requireAdmin("ontology") ?: return@post
            val scope = adminScopeOrgIds(adminId)
            val b = call.bodyJson() ?: return@post call.badRequest("请求体格式错误")
            val templateId = b.str("templateId")?.trim().orEmpty()
            val name = b.str("name")?.trim().orEmpty()
            val description = b.str("description")?.trim().orEmpty()
            val sql = b.str("sql")?.trim().orEmpty()
            if (templateId.isEmpty()) return@post call.badRequest("请选择数据库连接")
            if (name.isEmpty()) return@post call.badRequest("自定义查询视图名称不能为空")
            if (sql.isEmpty()) return@post call.badRequest("SQL 不能为空")
            if (!isReadOnlyViewSql(sql)) return@post call.badRequest("自定义查询视图仅支持 SELECT / WITH 只读查询")
            if (!ontologyDbTemplateWritable(templateId, scope)) {
                return@post call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无权维护该数据库连接的自定义查询视图"))
            }
            val tpl = Db.one(
                "SELECT db_type,host,port,database_name,username,password_enc,semantic_json FROM db_template WHERE id=?",
                templateId
            ) {
                DbTemplateRuntime(
                    it.getString(1) ?: "", it.getString(2) ?: "",
                    (it.getObject(3) as? Int) ?: 0, it.getString(4) ?: "",
                    it.getString(5) ?: "", it.getString(6), it.getString(7)
                )
            } ?: return@post call.notFound("数据库连接不存在")
            val password = Crypto.decrypt(tpl.passwordEnc) ?: ""
            val fields = inferSqlFields(tpl.dbType, tpl.host, tpl.port, tpl.database, tpl.username, password, sql)
            val id = Db.uuid()
            val item = obj(
                "id" to id,
                "name" to name.take(200),
                "description" to description,
                "sql" to sql,
                "fields" to fields,
                "createdAt" to Db.now()
            )
            val root = readSemanticRoot(tpl.semanticJson)
            val existing = (root["customSql"] as? JsonArray) ?: JsonArray(emptyList())
            val updated = JsonArray(existing + item)
            Db.exec("UPDATE db_template SET semantic_json=? WHERE id=?", writeSemanticCustomSql(root, updated), templateId)
            call.respond(
                HttpStatusCode.Created,
                obj(
                    "id" to id,
                    "fields" to fields,
                    "fieldsInferred" to fields.isNotEmpty(),
                    "message" to if (fields.isNotEmpty()) "自定义查询视图已保存并自动识别字段" else "自定义查询视图已保存；未能自动识别字段（请检查数据库密码或 SQL），可在画布属性中补充字段"
                )
            )
        }

        put("/{templateId}/{sqlId}") {
            val adminId = call.requireAdmin("ontology") ?: return@put
            val scope = adminScopeOrgIds(adminId)
            val templateId = call.parameters["templateId"] ?: return@put call.badRequest("缺少数据库连接 ID")
            val sqlId = call.parameters["sqlId"] ?: return@put call.badRequest("缺少自定义查询视图 ID")
            if (!ontologyDbTemplateWritable(templateId, scope)) {
                return@put call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无权维护该数据库连接的自定义查询视图"))
            }
            val b = call.bodyJson() ?: return@put call.badRequest("请求体格式错误")
            val name = b.str("name")?.trim().orEmpty()
            val description = b.str("description")?.trim().orEmpty()
            val sql = b.str("sql")?.trim().orEmpty()
            if (name.isEmpty()) return@put call.badRequest("自定义查询视图名称不能为空")
            if (sql.isEmpty()) return@put call.badRequest("SQL 不能为空")
            if (!isReadOnlyViewSql(sql)) return@put call.badRequest("自定义查询视图仅支持 SELECT / WITH 只读查询")
            val tpl = Db.one(
                "SELECT db_type,host,port,database_name,username,password_enc,semantic_json FROM db_template WHERE id=?",
                templateId
            ) {
                DbTemplateRuntime(
                    it.getString(1) ?: "", it.getString(2) ?: "",
                    (it.getObject(3) as? Int) ?: 0, it.getString(4) ?: "",
                    it.getString(5) ?: "", it.getString(6), it.getString(7)
                )
            } ?: return@put call.notFound("数据库连接不存在")
            val root = readSemanticRoot(tpl.semanticJson)
            val existing = ((root["customSql"] as? JsonArray) ?: JsonArray(emptyList())).toMutableList()
            val idx = existing.indexOfFirst { (it as? JsonObject)?.str("id") == sqlId }
            if (idx < 0) return@put call.notFound("自定义查询视图不存在")
            val old = existing[idx] as JsonObject
            val password = Crypto.decrypt(tpl.passwordEnc) ?: ""
            val fields = inferSqlFields(tpl.dbType, tpl.host, tpl.port, tpl.database, tpl.username, password, sql)
            val fallbackFields = old["fields"] as? JsonArray ?: JsonArray(emptyList())
            existing[idx] = obj(
                "id" to sqlId,
                "name" to name.take(200),
                "description" to description,
                "sql" to sql,
                "fields" to if (fields.isNotEmpty()) fields else fallbackFields,
                "createdAt" to (old.long("createdAt") ?: Db.now())
            )
            Db.exec("UPDATE db_template SET semantic_json=? WHERE id=?", writeSemanticCustomSql(root, JsonArray(existing)), templateId)
            call.ok("message" to "自定义查询视图已更新")
        }

        delete("/{templateId}/{sqlId}") {
            val adminId = call.requireAdmin("ontology") ?: return@delete
            val scope = adminScopeOrgIds(adminId)
            val templateId = call.parameters["templateId"] ?: return@delete call.badRequest("缺少数据库连接 ID")
            val sqlId = call.parameters["sqlId"] ?: return@delete call.badRequest("缺少自定义查询视图 ID")
            if (!ontologyDbTemplateWritable(templateId, scope)) {
                return@delete call.respond(HttpStatusCode.Forbidden, obj("error" to "forbidden", "message" to "无权维护该数据库连接的自定义查询视图"))
            }
            val raw = Db.one("SELECT semantic_json FROM db_template WHERE id=?", templateId) { it.getString(1) }
                ?: return@delete call.notFound("数据库连接不存在")
            val root = readSemanticRoot(raw)
            val existing = ((root["customSql"] as? JsonArray) ?: JsonArray(emptyList())).toMutableList()
            val removed = existing.removeAll { (it as? JsonObject)?.str("id") == sqlId }
            if (!removed) return@delete call.notFound("自定义查询视图不存在")
            Db.exec("UPDATE db_template SET semantic_json=? WHERE id=?", writeSemanticCustomSql(root, JsonArray(existing)), templateId)
            call.ok("message" to "自定义查询视图已删除")
        }
    }
}

fun Route.ontologyMobileRoutes() {
    route("/ontology") {
        get {
            val uid = call.requireUser() ?: return@get
            val orgIds = userResourceOrgIds(uid)
            val (ontologyClause, ontologyArgs) = orgScopeClause("o.org_id", orgIds)
            val ontologies = Db.list(
                "SELECT o.id,o.name,o.description,o.semantic_description,o.graph_json,o.updated_at,o.owner,o.version FROM model_ontology o" +
                    " WHERE o.enabled=TRUE AND o.status='published' AND $ontologyClause ORDER BY o.updated_at DESC",
                *ontologyArgs.toTypedArray()
            ) {
                obj(
                    "id" to it.getString(1), "name" to it.getString(2),
                    "description" to (it.getString(3) ?: ""), "semanticDescription" to (it.getString(4) ?: ""),
                    "updatedAt" to it.getLong(6), "owner" to (it.getString(7) ?: ""),
                    "version" to (it.getString(8) ?: "v1.0"), "_graph" to parseGraph(it.getString(5))
                )
            }

            val (dbClause, dbArgs) = orgScopeClause("org_id", orgIds)
            val dbIds = Db.list("SELECT id FROM db_template WHERE enabled=TRUE AND $dbClause", *dbArgs.toTypedArray()) { it.getString(1) }.toSet()
            val (apiClause, apiArgs) = orgScopeClause("org_id", orgIds)
            val apiIds = Db.list("SELECT id FROM api_connector WHERE enabled=TRUE AND $apiClause", *apiArgs.toTypedArray()) { it.getString(1) }.toSet()
            val (docClause, docArgs) = orgScopeClause("org_id", orgIds)
            val docIds = Db.list("SELECT id FROM doc WHERE status='published' AND $docClause", *docArgs.toTypedArray()) { it.getString(1) }.toSet()

            val result = ontologies.map { o ->
                val graph = filterGraphForUser(o.obj("_graph") ?: emptyGraph(), dbIds, apiIds, docIds)
                buildJsonObject {
                    o.forEach { (k, v) -> if (!k.startsWith("_")) put(k, v) }
                    put("graph", graph)
                }
            }
            call.respond(obj("ontologies" to arr(result), "syncedAt" to Db.now()))
        }
    }
}

package ai.heti.service

import kotlinx.serialization.json.*
import java.sql.DriverManager

object SemanticDraft {
    fun generate(dbType: String, host: String, port: Int, database: String, username: String, password: String): String {
        val type = dbType.lowercase()
        val (url, driver) = when (type) {
            "postgres", "postgresql" -> ("jdbc:postgresql://$host:$port/$database" to "org.postgresql.Driver")
            "mysql", "mariadb" -> ("jdbc:mysql://$host:$port/$database?useSSL=false&connectTimeout=5000&socketTimeout=8000" to "com.mysql.cj.jdbc.Driver")
            else -> throw IllegalArgumentException("自动生成仅支持 PostgreSQL / MySQL，其他类型请手动填写语义目录")
        }
        Class.forName(driver)
        DriverManager.setLoginTimeout(8)
        DriverManager.getConnection(url, username, password).use { conn ->
            val schema = if (type.startsWith("postgres")) "public" else database
            val tables = mutableListOf<JsonObject>()
            val columns = mutableMapOf<String, MutableList<JsonObject>>()
            val relations = mutableMapOf<String, MutableList<JsonObject>>()

            conn.prepareStatement(
                "SELECT table_name, table_type FROM information_schema.tables WHERE table_schema=? AND table_type IN ('BASE TABLE','VIEW') ORDER BY table_name"
            ).use { ps ->
                ps.setString(1, schema)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        tables.add(buildJsonObject {
                            put("name", rs.getString(1))
                            put("type", if (rs.getString(2) == "VIEW") "view" else "table")
                            put("description", "")
                        })
                    }
                }
            }
            conn.prepareStatement(
                "SELECT table_name, column_name, data_type, is_nullable FROM information_schema.columns WHERE table_schema=? ORDER BY table_name, ordinal_position"
            ).use { ps ->
                ps.setString(1, schema)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        val t = rs.getString(1)
                        columns.getOrPut(t) { mutableListOf() }.add(buildJsonObject {
                            put("name", rs.getString(2))
                            put("type", rs.getString(3))
                            put("nullable", rs.getString(4) == "YES")
                            put("description", "")
                        })
                    }
                }
            }
            runCatching {
                conn.prepareStatement(
                    "SELECT tc.table_name, kcu.column_name, ccu.table_name, ccu.column_name " +
                        "FROM information_schema.table_constraints tc " +
                        "JOIN information_schema.key_column_usage kcu ON tc.constraint_name=kcu.constraint_name AND tc.table_schema=kcu.table_schema " +
                        "JOIN information_schema.constraint_column_usage ccu ON ccu.constraint_name=tc.constraint_name AND ccu.table_schema=tc.table_schema " +
                        "WHERE tc.constraint_type='FOREIGN KEY' AND tc.table_schema=?"
                ).use { ps ->
                    ps.setString(1, schema)
                    ps.executeQuery().use { rs ->
                        while (rs.next()) {
                            val t = rs.getString(1)
                            relations.getOrPut(t) { mutableListOf() }.add(buildJsonObject {
                                put("column", rs.getString(2))
                                put("referencesTable", rs.getString(3))
                                put("referencesColumn", rs.getString(4))
                                put("description", "")
                            })
                        }
                    }
                }
            }

            val full = buildJsonArray {
                tables.forEach { t ->
                    val name = t["name"]!!.jsonPrimitive.content
                    add(buildJsonObject {
                        put("name", name)
                        put("type", t["type"]!!.jsonPrimitive.content)
                        put("description", "")
                        put("fields", buildJsonArray { columns[name]?.forEach { add(it) } })
                        put("relations", buildJsonArray { relations[name]?.forEach { add(it) } })
                    })
                }
            }
            return buildJsonObject {
                put("generatedAt", System.currentTimeMillis())
                put("provider", type)
                put("database", database)
                put("tables", full)
                put("notes", "自动草稿：请补充表/字段语义与关系说明后保存")
            }.toString()
        }
    }
}

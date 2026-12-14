package ai.heti.db

import ai.heti.Cfg
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.mindrot.jbcrypt.BCrypt
import org.slf4j.LoggerFactory
import java.sql.Connection
import java.sql.ResultSet
import java.util.UUID
import java.util.concurrent.ThreadLocalRandom

object Db {
    private val log = LoggerFactory.getLogger(Db::class.java)
    lateinit var ds: HikariDataSource
        private set

    fun init() {
        val cfg = HikariConfig().apply {
            jdbcUrl = Cfg.dbUrl
            username = Cfg.dbUser
            password = Cfg.dbPassword
            maximumPoolSize = 10
            minimumIdle = 1
            connectionTimeout = 10_000
            poolName = "heti-pool"
            driverClassName = "org.postgresql.Driver"
        }
        require(Cfg.dbUrl.startsWith("jdbc:postgresql:")) { "仅支持 PostgreSQL 数据源，当前 HETI_DB_URL=${Cfg.dbUrl}" }
        ds = HikariDataSource(cfg)
        log.info("数据库已连接: {} (profile={})", Cfg.dbUrl.substringBefore('?'), Cfg.profile)
        migrate()
        seed()
    }

    private fun migrate() {
        val script = javaClass.classLoader.getResourceAsStream("schema.sql")!!
            .bufferedReader().readText()
        val statements = script.split(";").map { it.trim() }.filter { it.isNotEmpty() }
        ds.connection.use { c ->
            c.createStatement().use { st ->
                statements.forEach { st.execute(it) }
            }
        }
        log.info("数据库结构已就绪（{} 条 DDL）", statements.size)
    }

    fun <T> list(sql: String, vararg args: Any?, map: (ResultSet) -> T): List<T> =
        ds.connection.use { c ->
            c.prepareStatement(sql).use { ps ->
                bind(ps, args)
                ps.executeQuery().use { rs ->
                    val out = ArrayList<T>()
                    while (rs.next()) out.add(map(rs))
                    out
                }
            }
        }

    fun <T> one(sql: String, vararg args: Any?, map: (ResultSet) -> T): T? =
        list(sql, *args, map = map).firstOrNull()

    fun exec(sql: String, vararg args: Any?): Int =
        ds.connection.use { c ->
            c.prepareStatement(sql).use { ps ->
                bind(ps, args)
                ps.executeUpdate()
            }
        }

    fun <T> tx(block: (Connection) -> T): T = ds.connection.use { c ->
        c.autoCommit = false
        try {
            val r = block(c)
            c.commit()
            r
        } catch (e: Exception) {
            c.rollback()
            throw e
        } finally {
            c.autoCommit = true
        }
    }

    private fun bind(ps: java.sql.PreparedStatement, args: Array<out Any?>) {
        args.forEachIndexed { i, a ->
            when (a) {
                null -> ps.setObject(i + 1, null)
                is String -> ps.setString(i + 1, a)
                is Long -> ps.setLong(i + 1, a)
                is Int -> ps.setInt(i + 1, a)
                is Boolean -> ps.setBoolean(i + 1, a)
                is Double -> ps.setDouble(i + 1, a)
                else -> ps.setObject(i + 1, a)
            }
        }
    }

    fun uuid(): String = UUID.randomUUID().toString()
    fun now(): Long = System.currentTimeMillis()

    fun count(sql: String, vararg args: Any?): Long =
        one(sql, *args) { it.getLong(1) } ?: 0L

    fun setting(key: String, def: String = ""): String =
        one("SELECT setting_value FROM system_setting WHERE setting_key = ?", key) { it.getString(1) } ?: def

    fun putSetting(key: String, value: String) {
        if (exec("UPDATE system_setting SET setting_value = ?, updated_at = ? WHERE setting_key = ?", value, now(), key) == 0) {
            exec("INSERT INTO system_setting(setting_key, setting_value, updated_at) VALUES(?,?,?)", key, value, now())
        }
    }

    // ---------------------------------------------------------------- seed
    private fun seed() {
        if (count("SELECT COUNT(*) FROM admin_user") > 0) return
        log.info("首次启动，写入演示数据…")
        val t = now()
        val day = 24 * 3600_000L
        val users = listOf(
            Triple("13800138000", "张三", "active"),
            Triple("13900139000", "李四", "active"),
            Triple("13700137000", "王五", "active"),
            Triple("13600136000", "赵六", "disabled"),
            Triple("13500135000", "孙七", "active")
        ).mapIndexed { i, u ->
            val id = uuid()
            exec(
                "INSERT INTO admin_user(id,username,password_hash,name,role,status,created_at) VALUES(?,?,?,?,?,?,?)",
                uuid(), if (i == 0) "admin" else "ops$i", BCrypt.hashpw(if (i == 0) "admin123" else "ops123456", BCrypt.gensalt()),
                if (i == 0) "系统管理员" else "运营专员 $i", if (i == 0) "superadmin" else "admin", "active", t - (30L - i) * day
            )
            exec(
                "INSERT INTO app_user(id,phone,password_hash,nickname,status,created_at,last_login_at) VALUES(?,?,?,?,?,?,?)",
                id, u.first, BCrypt.hashpw("123456", BCrypt.gensalt()), u.second, u.third,
                t - (20L - i) * day, t - i * 3600_000L
            )
            Triple(id, u.first, u.second)
        }

        val deviceSpecs = listOf(
            "DEV-WIN-8821" to Triple("Windows 工作站", "windows", "online"),
            "DEV-MAC-4471" to Triple("MacBook Pro M3", "macos", "online"),
            "DEV-KYLIN-3302" to Triple("麒麟分析工作站", "linux-arm64", "offline"),
            "DEV-WIN-9910" to Triple("ThinkPad X1", "windows", "offline")
        )
        val deviceIds = deviceSpecs.mapIndexed { i, (devId, spec) ->
            exec(
                "INSERT INTO device(id,user_id,device_id,name,platform,app_version,public_key,token_hash,status,enabled,last_seen,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
                uuid(), users[i % users.size].first, devId, spec.first, spec.second, "1.0.$i",
                null, sha256("seed-token-$devId"), spec.third, true,
                if (spec.third == "online") t - 60_000L else t - (i + 1) * day, t - (15L - i) * day
            )
            devId
        }

        val taskTitles = listOf(
            "整理 Q3 销售数据并生成季度报告" to "Completed",
            "解析客户合同并输出风险清单" to "Running",
            "对生产库执行只读巡检" to "Completed",
            "生成产品发布会 PPT" to "WaitingApproval",
            "把会议录音纪要整理成 Word 文档" to "Completed",
            "排查订单服务接口超时" to "Failed",
            "汇总本周 CRM 新增商机" to "Completed",
            "批量生成员工培训手册" to "Cancelled",
            "分析竞品定价策略" to "Running",
            "从数据库导出月度活跃用户报表" to "Completed",
            "编写接口联调测试用例" to "Pending",
            "整理差旅报销 Excel 模板" to "Completed"
        )
        val artifactSamples = mapOf(
            "整理 Q3 销售数据并生成季度报告" to """[{"name":"Q3销售分析报告.docx","type":"OfficeDocument","summary":"含 6 张图表与结论建议"},{"name":"q3-sales.csv","type":"Dataset","summary":"12,480 行明细数据"}]""",
            "生成产品发布会 PPT" to """[{"name":"产品发布会.pptx","type":"OfficeDocument","summary":"24 页，含产品架构图"}]""",
            "对生产库执行只读巡检" to """[{"name":"巡检报告.md","type":"Report","summary":"发现 2 个慢查询"},{"name":"慢查询数据集","type":"Dataset","summary":"38 行"}]""",
            "把会议录音纪要整理成 Word 文档" to """[{"name":"会议纪要.docx","type":"OfficeDocument","summary":"8 页，含待办清单"}]"""
        )
        taskTitles.forEachIndexed { i, (title, status) ->
            val id = uuid()
            val created = t - (i + 1) * 7 * 3600_000L - ThreadLocalRandom.current().nextLong(0, 3_600_000)
            exec(
                "INSERT INTO task(id,user_id,device_id,title,prompt,status,model,pinned,artifacts_json,source,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
                id, users[i % users.size].first, deviceIds[i % deviceIds.size], title,
                "请完成：$title。要求结构清晰、数据准确，并输出可下载的交付物。",
                status, listOf("deepseek-chat", "claude-sonnet-4", "gpt-4.1", "qwen-max")[i % 4],
                i < 2, artifactSamples[title], if (i % 3 == 0) "desktop" else "mobile",
                created, created + (i + 1) * 40 * 60_000L
            )
            if (i < 4) {
                exec("INSERT INTO message(id,task_id,role,content,created_at) VALUES(?,?,?,?,?)",
                    uuid(), id, "user", "请完成：$title", created)
                exec("INSERT INTO message(id,task_id,role,content,created_at) VALUES(?,?,?,?,?)",
                    uuid(), id, "assistant", "已收到任务，正在调用工具处理，处理完成后会将交付物回传。", created + 30_000)
            }
        }

        listOf(
            "任务完成：整理 Q3 销售数据并生成季度报告" to "任务已完成，耗时 4 分 12 秒，产出 1 份 Word 文档、1 个数据集。",
            "需要审批：生成产品发布会 PPT" to "智能体请求访问外部设计素材库，请在小程序中确认。",
            "任务失败：排查订单服务接口超时" to "数据库连接超时，已自动重试 3 次。",
            "系统通知：模型预设更新" to "新增 DeepSeek-V3 与 Kimi K2 预设，可在设置中切换。"
        ).forEachIndexed { i, n ->
            exec("INSERT INTO notification(id,user_id,title,content,type,channel,status,created_at) VALUES(?,?,?,?,?,?,?,?)",
                uuid(), users[i % users.size].first, n.first, n.second,
                listOf("task_done", "approval", "task_failed", "system")[i], "inbox", "sent", t - i * 3600_000L)
        }

        listOf(
            listOf("openai", "OpenAI", "https://api.openai.com/v1", "gpt-4.1", true),
            listOf("anthropic", "Anthropic", "https://api.anthropic.com", "claude-sonnet-4", true),
            listOf("google", "Google Gemini", "https://generativelanguage.googleapis.com", "gemini-2.5-pro", true),
            listOf("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat", true),
            listOf("qwen", "通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-max", true),
            listOf("kimi", "Kimi", "https://api.moonshot.cn/v1", "kimi-k2", false),
            listOf("glm", "智谱 GLM", "https://open.bigmodel.cn/api/paas/v4", "glm-4.5", true),
            listOf("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "openrouter/auto", false),
            listOf("ollama", "本地 Ollama", "http://127.0.0.1:11434/v1", "qwen3:8b", false)
        ).forEach { m ->
            exec("INSERT INTO model_preset(id,provider,name,base_url,default_model,api_key_mask,enabled,created_at) VALUES(?,?,?,?,?,?,?,?)",
                uuid(), m[0], m[1], m[2], m[3], if (m[0] == "ollama") "" else "sk-****", m[4] as Boolean, t)
        }

        exec("INSERT INTO api_connector(id,name,base_url,auth_type,auth_mask,endpoints,enabled,created_at) VALUES(?,?,?,?,?,?,?,?)",
            uuid(), "CRM 客户系统", "https://crm.example.com/api", "bearer", "tk-****",
            """[{"name":"查询客户","method":"GET","path":"/customers/{id}","description":"按客户 ID 查询基本信息"}]""", true, t)
        exec("INSERT INTO api_connector(id,name,base_url,auth_type,auth_mask,endpoints,enabled,created_at) VALUES(?,?,?,?,?,?,?,?)",
            uuid(), "ERP 订单系统", "https://erp.example.com/api", "apiKey", "ak-****",
            """[{"name":"查询订单","method":"GET","path":"/orders?no={orderNo}","description":"按订单号查询订单状态"}]""", true, t)

        listOf(
            listOf("生产分析库", "postgresql", "192.168.0.14", 5432, "analytics", "postgres", true),
            listOf("订单业务库", "mysql", "192.168.0.21", 3306, "orders", "heti_ro", true),
            listOf("历史归档库", "sqlserver", "192.168.0.31", 1433, "archive", "reader", true)
        ).forEach { d ->
            exec("INSERT INTO db_template(id,name,db_type,host,port,database_name,username,read_only,enabled,note,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                uuid(), d[0], d[1], d[2], d[3], d[4], d[5], d[6], true, "由数据平台组维护", t)
        }
        repeat(6) { i ->
            exec("INSERT INTO db_audit(id,user_id,device_id,connection_id,connection_name,action,sql_digest,duration_ms,status,row_count,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                uuid(), users[i % users.size].first, deviceIds[i % deviceIds.size], null, "生产分析库",
                listOf("query", "inspect")[i % 2], "SELECT * FROM orders WHERE created_at > ? LIMIT 500",
                ThreadLocalRandom.current().nextLong(40, 900), "success", ThreadLocalRandom.current().nextInt(20, 500), t - i * 5400_000L)
        }

        putSetting("siteName", "核体运营中心")
        putSetting("gatewayBaseUrl", "http://127.0.0.1:${Cfg.port}")
        putSetting("smsProvider", "mock")
        putSetting("noticeText", "欢迎使用核体 HeTi 运营平台")
        putSetting("wechat.miniProgramAppId", "")
        putSetting("wechat.miniProgramSecret", "")
        putSetting("wechat.serviceAppId", "")
        putSetting("wechat.serviceAppSecret", "")
        putSetting("wechat.serviceToken", "heti")
        log.info("演示数据写入完成：5 用户 / 4 设备 / 12 任务 / 9 模型预设")
    }

    fun sha256(text: String): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        return md.digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}

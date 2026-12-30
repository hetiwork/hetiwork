package ai.heti.db

import ai.heti.Cfg
import ai.heti.service.AuditLog
import ai.heti.util.J
import ai.heti.util.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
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
        ensureModelPresets()
        ensureSuperAdmin()
    }

    /** 保底超管：若不存在 is_super = TRUE 的账号，把最早创建的账号置为超管。 */
    private fun ensureSuperAdmin() {
        if (count("SELECT COUNT(*) FROM admin_user WHERE is_super = TRUE") > 0L) return
        val id = one("SELECT id FROM admin_user ORDER BY created_at ASC LIMIT 1") { it.getString(1) } ?: return
        exec("UPDATE admin_user SET is_super = TRUE WHERE id = ?", id)
        log.info("已将最早创建的账号设为超级管理员: {}", id)
    }

    private fun migrate() {
        val script = javaClass.classLoader.getResourceAsStream("schema.sql")!!
            .bufferedReader().readText()
        val statements = script.split(";").map { it.trim() }.filter { it.isNotEmpty() }
        val migrations = listOf(
            "ALTER TABLE app_user ADD COLUMN IF NOT EXISTS org_id VARCHAR(36)",
            "ALTER TABLE model_preset ADD COLUMN IF NOT EXISTS api_key_enc TEXT",
            "ALTER TABLE api_connector ADD COLUMN IF NOT EXISTS auth_config_enc TEXT",
            "ALTER TABLE db_template ADD COLUMN IF NOT EXISTS password_mask VARCHAR(64)",
            "ALTER TABLE db_template ADD COLUMN IF NOT EXISTS password_enc TEXT",
            "ALTER TABLE db_template ADD COLUMN IF NOT EXISTS description TEXT",
            "ALTER TABLE db_template ADD COLUMN IF NOT EXISTS semantic_json TEXT",
            "ALTER TABLE task ALTER COLUMN id TYPE VARCHAR(64)",
            "ALTER TABLE message ALTER COLUMN id TYPE VARCHAR(64)",
            "ALTER TABLE message ALTER COLUMN task_id TYPE VARCHAR(64)",
            "ALTER TABLE device_command ALTER COLUMN task_id TYPE VARCHAR(64)",
            "ALTER TABLE artifact_blob ALTER COLUMN task_id TYPE VARCHAR(64)",
            "ALTER TABLE audit_event ALTER COLUMN task_id TYPE VARCHAR(64)",
            "ALTER TABLE db_audit ALTER COLUMN connection_id TYPE VARCHAR(64)",
            "ALTER TABLE wechat_binding ADD COLUMN IF NOT EXISTS mp_openid VARCHAR(128)",
            "ALTER TABLE wechat_binding ADD COLUMN IF NOT EXISTS web_openid VARCHAR(128)",
            "ALTER TABLE wechat_binding ALTER COLUMN openid DROP NOT NULL",
            "CREATE INDEX IF NOT EXISTS idx_wechat_binding_user ON wechat_binding(user_id)",
            "CREATE INDEX IF NOT EXISTS idx_wechat_binding_unionid ON wechat_binding(unionid)",
            "CREATE UNIQUE INDEX IF NOT EXISTS idx_wechat_binding_mp_openid ON wechat_binding(mp_openid) WHERE mp_openid IS NOT NULL",
            "CREATE UNIQUE INDEX IF NOT EXISTS idx_wechat_binding_web_openid ON wechat_binding(web_openid) WHERE web_openid IS NOT NULL",
            "INSERT INTO admin_module(admin_id, module) SELECT DISTINCT admin_id, 'ontology' FROM admin_module WHERE module IN ('documents','api','db') ON CONFLICT DO NOTHING",
            "ALTER TABLE model_ontology ADD COLUMN IF NOT EXISTS owner VARCHAR(128)",
            "ALTER TABLE model_ontology ADD COLUMN IF NOT EXISTS version VARCHAR(32) NOT NULL DEFAULT 'v1.0'",
            "ALTER TABLE model_ontology ADD COLUMN IF NOT EXISTS status VARCHAR(20) NOT NULL DEFAULT 'published'",
            "ALTER TABLE model_ontology ADD COLUMN IF NOT EXISTS published_at BIGINT",
            "ALTER TABLE model_ontology ADD COLUMN IF NOT EXISTS reviewed_at BIGINT",
            "ALTER TABLE task ADD COLUMN IF NOT EXISTS summary TEXT"
        )
        ds.connection.use { c ->
            c.createStatement().use { st ->
                statements.forEach { st.execute(it) }
                migrations.forEach { st.execute(it) }
            }
        }
        log.info("数据库结构已就绪（{} 条 DDL + {} 条迁移）", statements.size, migrations.size)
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

    private data class ModelPresetSeed(
        val provider: String,
        val name: String,
        val baseUrl: String,
        val defaultModel: String,
        val enabled: Boolean = true,
    )

    /** 模型预设种子：国际厂商 + 国内常用大模型厂商名称与接入地址。 */
    private val modelPresetSeeds = listOf(
        ModelPresetSeed("openai", "OpenAI", "https://api.openai.com/v1", "gpt-4.1"),
        ModelPresetSeed("anthropic", "Anthropic", "https://api.anthropic.com", "claude-sonnet-4"),
        ModelPresetSeed("google", "Google Gemini", "https://generativelanguage.googleapis.com", "gemini-2.5-pro"),
        ModelPresetSeed("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
        ModelPresetSeed("qwen", "通义千问（阿里云百炼）", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-max"),
        ModelPresetSeed("kimi", "月之暗面 Kimi（Moonshot）", "https://api.moonshot.cn/v1", "kimi-k2", enabled = false),
        ModelPresetSeed("glm", "智谱 GLM（BigModel）", "https://open.bigmodel.cn/api/paas/v4", "glm-4.5"),
        ModelPresetSeed("baidu", "百度千帆（文心一言）", "https://qianfan.baidubce.com/v2", "ernie-4.5-turbo-128k"),
        ModelPresetSeed("doubao", "字节豆包（火山方舟）", "https://ark.cn-beijing.volces.com/api/v3", "doubao-1-5-pro-32k-250115"),
        ModelPresetSeed("hunyuan", "腾讯混元（Hunyuan）", "https://api.hunyuan.cloud.tencent.com/v1", "hunyuan-turbos-latest"),
        ModelPresetSeed("spark", "讯飞星火（Spark）", "https://spark-api-open.xf-yun.com/v1", "4.0Ultra"),
        ModelPresetSeed("minimax", "MiniMax（稀宇科技）", "https://api.minimax.chat/v1", "MiniMax-Text-01"),
        ModelPresetSeed("stepfun", "阶跃星辰（StepFun）", "https://api.stepfun.com/v1", "step-2-16k"),
        ModelPresetSeed("baichuan", "百川智能（Baichuan）", "https://api.baichuan-ai.com/v1", "Baichuan4"),
        ModelPresetSeed("yi", "零一万物（Yi）", "https://api.lingyiwanwu.com/v1", "yi-large"),
        ModelPresetSeed("siliconflow", "硅基流动（SiliconFlow）", "https://api.siliconflow.cn/v1", "deepseek-ai/DeepSeek-V3"),
        ModelPresetSeed("sensenova", "商汤日日新（SenseNova）", "https://api.sensenova.cn/compatible-mode/v1", "SenseChat-5"),
        ModelPresetSeed("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "openrouter/auto", enabled = false),
        ModelPresetSeed("ollama", "本地 Ollama", "http://127.0.0.1:11434/v1", "qwen3:8b", enabled = false),
    )

    /** 对已有数据库幂等补齐缺失的模型厂商预设（不覆盖用户已配置的密钥/模型）。 */
    private fun ensureModelPresets() {
        val t = now()
        var added = 0
        modelPresetSeeds.forEach { m ->
            if (count("SELECT COUNT(*) FROM model_preset WHERE provider=?", m.provider) == 0L) {
                exec(
                    "INSERT INTO model_preset(id,provider,name,base_url,default_model,api_key_mask,enabled,created_at) VALUES(?,?,?,?,?,?,?,?)",
                    uuid(), m.provider, m.name, m.baseUrl, m.defaultModel,
                    if (m.provider == "ollama") "" else "sk-****", m.enabled, t
                )
                added++
            }
        }
        if (added > 0) log.info("已补充模型预设厂商 {} 个", added)
    }

    // ---------------------------------------------------------------- seed
    private fun seed() {
        if (count("SELECT COUNT(*) FROM admin_user") > 0) {
            seedRichDemo()
            return
        }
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

        modelPresetSeeds.forEach { m ->
            exec("INSERT INTO model_preset(id,provider,name,base_url,default_model,api_key_mask,enabled,created_at) VALUES(?,?,?,?,?,?,?,?)",
                uuid(), m.provider, m.name, m.baseUrl, m.defaultModel, if (m.provider == "ollama") "" else "sk-****", m.enabled, t)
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

        putSetting("siteName", "核体 - HeTi")
        putSetting("gatewayBaseUrl", "http://127.0.0.1:${Cfg.port}")
        putSetting("smsProvider", "none")
        putSetting("noticeText", "欢迎使用核体 - HeTi 运营平台")
        putSetting("wechat.enabled", "true")
        putSetting("wechat.miniProgramAppId", "")
        putSetting("wechat.miniProgramSecret", "")
        putSetting("wechat.serviceAppId", "")
        putSetting("wechat.serviceAppSecret", "")
        putSetting("wechat.serviceToken", "heti")
        log.info("演示数据写入完成：5 用户 / 4 智能体客户端 / 12 任务 / 9 模型预设")
        seedRichDemo()
    }

    /** 追加任务与多轮聊天数据（幂等：通过 system_setting 标记只执行一次）。 */
    private fun seedRichDemo() {
        val t = now()
        ensureOrgDemo()
        if (count("SELECT COUNT(*) FROM db_template WHERE name=?", "运营管理库（只读）") == 0L) {
            exec(
                "INSERT INTO db_template(id,name,db_type,host,port,database_name,username,read_only,enabled,note,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                uuid(), "运营管理库（只读）", "postgresql", "192.168.0.14", 5432, "Heti-Business", "postgres", true, true,
                "核体运营平台数据库，可在后台在线预览只读数据", t
            )
        }
        if (setting("seed.demo.rich") == "1") {
            seedAuditDemo()
            return
        }
        val users = list("SELECT id FROM app_user WHERE status='active' ORDER BY created_at") { it.getString(1) }
        val devices = list("SELECT device_id FROM device ORDER BY created_at") { it.getString(1) }
        if (users.isEmpty() || devices.isEmpty()) return
        val statuses = listOf("Completed", "Running", "Completed", "WaitingApproval", "Completed", "Failed", "Completed", "Pending", "Running", "Completed", "Cancelled", "Completed")
        val models = listOf("deepseek-chat", "claude-sonnet-4", "gpt-4.1", "qwen-max", "glm-4.5")
        val titles = listOf(
            "汇总本周 CRM 新增商机并生成周报",
            "排查订单服务接口超时并输出复盘报告",
            "生成产品发布会演示文稿",
            "从数据库导出月度活跃用户报表",
            "整理会议录音纪要并输出 Word 文档",
            "分析竞品定价策略并给出建议",
            "批量生成新员工培训手册",
            "解析客户合同并输出风险条款清单",
            "编写订单服务接口联调测试用例",
            "巡检生产库慢查询并生成巡检报告",
            "整理差旅报销 Excel 模板",
            "核对供应商对账单差异明细",
            "生成季度经营分析 PPT",
            "梳理客服工单高频问题清单",
            "整理项目里程碑与交付清单",
            "生成门店巡检问题汇总表",
            "分析广告投放 ROI 并给出优化方案",
            "将产品需求文档转换为结构化数据集",
            "汇总本月退款订单原因分布",
            "生成研发周会纪要并跟踪待办",
            "整理海外站点汇率与售价对照表",
            "分析会员复购率变化趋势",
            "生成供应商准入评估报告",
            "整理年度OKR复盘与下季度规划"
        )
        val userPrompts = listOf(
            "请完成：%s。要求结构清晰、数据准确，并输出可下载的交付物。",
            "帮我处理一下「%s」，重点输出结论和后续建议。",
            "基于最近的数据完成「%s」，需要给出过程摘要与交付文档。",
        )
        titles.forEachIndexed { i, title ->
            val id = uuid()
            val created = t - (i + 1) * 5 * 3600_000L - ThreadLocalRandom.current().nextLong(0, 1_800_000)
            val updated = created + (i + 1) * 7 * 60_000L
            val status = statuses[i % statuses.size]
            val artifacts = when {
                i % 3 == 0 -> """[{"name":"${title.take(8)}.docx","type":"OfficeDocument","summary":"含结论与数据附表"}]"""
                i % 5 == 1 -> """[{"name":"数据明细.csv","type":"Dataset","summary":"426 行明细数据"},{"name":"分析报告.md","type":"Report","summary":"含 4 条关键结论"}]"""
                else -> null
            }
            exec(
                "INSERT INTO task(id,user_id,device_id,title,prompt,status,model,pinned,artifacts_json,source,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
                id, users[i % users.size], devices[i % devices.size], title,
                String.format(userPrompts[i % userPrompts.size], title), status, models[i % models.size],
                i < 3, artifacts, if (i % 2 == 0) "mobile" else "desktop", created, updated
            )
            val chat = listOf(
                Triple("user", String.format(userPrompts[i % userPrompts.size], title), created),
                Triple("assistant", "已收到任务，正在拆解步骤并调用工具处理：\n\n1. 读取相关数据与历史上下文；\n2. 使用只读查询与文档工具完成处理；\n3. 生成交付物并回传聊天框。", created + 30_000),
                Triple("user", "请把关键结论放在最前面，并附上可下载文件。", created + 80_000),
                Triple("assistant", "已完成「$title」。\n\n**核心结论**\n- 整体完成度符合预期，异常项已单独标注；\n- 关键指标已核对，可直接用于汇报；\n- 交付物已通过聊天框卡片返回，并同步更新任务标签。", updated)
            )
            chat.forEach { (role, content, at) ->
                exec("INSERT INTO message(id,task_id,role,content,created_at) VALUES(?,?,?,?,?)", uuid(), id, role, content, at)
            }
        }
        // 为原有任务补齐多轮对话，便于查看聊天记录
        val existing = list("SELECT id, title, prompt, status, user_id, device_id, model, created_at FROM task WHERE id NOT IN (SELECT DISTINCT task_id FROM message) OR (SELECT COUNT(*) FROM message m WHERE m.task_id = task.id) < 4") {
            listOf(it.getString(1), it.getString(2), it.getString(3) ?: "", it.getString(4), it.getLong(8).toString(), it.getString(7) ?: "deepseek-chat")
        }
        existing.forEachIndexed { i, row ->
            val id = row[0]
            val count = count("SELECT COUNT(*) FROM message WHERE task_id=?", id).toInt()
            val base = (row[4].toLongOrNull() ?: System.currentTimeMillis()) + count * 45_000L
            if (count == 0) {
                exec("INSERT INTO message(id,task_id,role,content,created_at) VALUES(?,?,?,?,?)", uuid(), id, "user", row[2].ifBlank { "请完成：${row[1]}" }, base)
            }
            val additions = listOf(
                Triple("assistant", "已收到任务，正在分析需求并调用相关工具处理。", 1),
                Triple("user", "如果涉及数据库或外部系统，请只做只读查询并列出依据。", 1),
                Triple("assistant", "处理完成：**${row[1]}**。\n\n- 已汇总关键数据并核对异常项；\n- 已将结果整理为交付物卡片返回；\n- 任务状态：${row[3]}。", 1)
            )
            var idx = count
            additions.forEach { (role, content, _) ->
                if (idx < 4) {
                    exec("INSERT INTO message(id,task_id,role,content,created_at) VALUES(?,?,?,?,?)", uuid(), id, role, content, base + idx * 30_000L)
                    idx++
                }
            }
        }
        putSetting("seed.demo.rich", "1")
        log.info("已追加演示任务与多轮聊天数据（当前任务总数 {}）", count("SELECT COUNT(*) FROM task"))
        seedAuditDemo()
    }

    /** 写入用户审计演示事件（幂等）。 */
    private fun seedAuditDemo() {
        if (setting("seed.audit.v1") == "1") return
        val tasks = list(
            "SELECT id,user_id,device_id,title,prompt,model,created_at,artifacts_json,status FROM task ORDER BY created_at DESC LIMIT 80"
        ) {
            TaskSeed(
                it.getString(1), it.getString(2), it.getString(3), it.getString(4),
                it.getString(5) ?: "", it.getString(6) ?: "deepseek-chat", it.getLong(7),
                it.getString(8), it.getString(9) ?: "Pending"
            )
        }
        if (tasks.isEmpty()) return
        val connectors = list("SELECT name,endpoints FROM api_connector WHERE enabled=TRUE") {
            it.getString(1) to (it.getString(2) ?: "[]")
        }
        val dbs = list("SELECT name,db_type FROM db_template WHERE enabled=TRUE") { it.getString(1) to it.getString(2) }
        val rnd = ThreadLocalRandom.current()
        val fileNames = listOf("需求说明.docx", "销售明细.xlsx", "现场照片.png", "会议纪要.docx", "客户合同.pdf")
        val sqls = listOf(
            "SELECT region, SUM(amount) AS total FROM orders WHERE quarter='Q3' GROUP BY region",
            "SELECT COUNT(*) FROM task WHERE status='Completed'",
            "SELECT * FROM audit_event WHERE created_at > ? ORDER BY created_at DESC LIMIT 500",
            "SELECT customer_id, COUNT(*) AS orders FROM orders GROUP BY customer_id ORDER BY orders DESC",
            "SELECT database_name, table_name FROM information_schema.tables LIMIT 200"
        )
        // 智能体客户端注册事件
        list("SELECT user_id,device_id,name,platform,created_at FROM device") { listOf(it.getString(1), it.getString(2), it.getString(3), it.getString(4), it.getLong(5).toString()) }
            .forEach { d ->
                AuditLog.record(
                    d[0], d[1], null, "client", "注册智能体客户端", d[2], "平台：${d[3]}",
                    createdAt = d[4].toLongOrNull() ?: now()
                )
            }
        tasks.forEachIndexed { i, task ->
            val base = task.createdAt
            val model = task.model
            val promptTokens = 900L + rnd.nextInt(2800)
            val completionTokens = 260L + rnd.nextInt(1400)
            AuditLog.record(task.userId, task.deviceId, task.id, "task", "创建任务", task.title, task.prompt, model, createdAt = base)
            AuditLog.record(task.userId, task.deviceId, task.id, "instruction", "发送指令", task.title, task.prompt.ifBlank { "请完成：${task.title}" }, createdAt = base + 15_000)
            AuditLog.record(
                task.userId, task.deviceId, task.id, "llm", "调用大模型", model, "模型调用完成，生成最终回复",
                model, promptTokens, completionTokens, promptTokens + completionTokens, 800L + rnd.nextInt(3200),
                createdAt = base + 40_000
            )
            if (i % 2 == 0) {
                val fn = fileNames[i % fileNames.size]
                AuditLog.record(
                    task.userId, task.deviceId, task.id, "file", "上传文件", fn,
                    "类型：${fn.substringAfterLast('.', "file").uppercase()} · 大小：${40 + rnd.nextInt(600)} KB",
                    createdAt = base + 25_000
                )
            }
            if (i % 2 == 1 || i % 3 == 0) {
                val conn = connectors[i % connectors.size.coerceAtLeast(1)]
                val epName = if (connectors.isEmpty()) "CRM 客户系统" else conn.first
                val ep = if (connectors.isEmpty()) "GET /customers/{id}" else
                    runCatching { (J.parseToJsonElement(conn.second) as JsonArray).firstOrNull()?.jsonPrimitive?.contentOrNull }.getOrNull() ?: "GET /"
                val ok = i % 7 != 0
                AuditLog.record(
                    task.userId, task.deviceId, task.id, "api", "调用外部 API", "$epName · $ep",
                    if (ok) "HTTP 200 · 响应耗时 ${60 + rnd.nextInt(400)}ms" else "HTTP 504 · 请求超时",
                    durationMs = (60 + rnd.nextInt(400)).toLong(), status = if (ok) "success" else "failed",
                    createdAt = base + 55_000
                )
            }
            if (i % 2 == 0 || i % 3 == 1) {
                val db = if (dbs.isEmpty()) ("分析库" to "postgresql") else dbs[i % dbs.size]
                val sql = sqls[i % sqls.size]
                AuditLog.record(
                    task.userId, task.deviceId, task.id, "db", "执行 SQL 查询", "${db.first} · ${db.second}", sql,
                    durationMs = (30 + rnd.nextInt(600)).toLong(), createdAt = base + 70_000
                )
            }
            val arr = runCatching { J.parseToJsonElement(task.artifactsJson ?: "[]") as? JsonArray }.getOrNull()
            arr?.forEachIndexed { j, el ->
                val o = el as? JsonObject ?: return@forEachIndexed
                val name = o.str("name") ?: return@forEachIndexed
                val at = base + 90_000 + j * 5_000
                AuditLog.record(task.userId, task.deviceId, task.id, "artifact", "生成交付物", name, o.str("summary") ?: "交付物已生成", createdAt = at)
                if ((i + j) % 2 == 0) {
                    AuditLog.record(task.userId, task.deviceId, task.id, "view", "在线查看交付物", name, "在线预览交付物内容", createdAt = at + 20_000)
                }
                if ((i + j) % 3 == 0) {
                    AuditLog.record(task.userId, task.deviceId, task.id, "download", "下载交付物", name, "下载到本地", createdAt = at + 45_000)
                }
            }
            if (task.status in setOf("Completed", "Failed", "Cancelled")) {
                AuditLog.record(
                    task.userId, task.deviceId, task.id, "task",
                    if (task.status == "Completed") "任务完成" else if (task.status == "Failed") "任务失败" else "任务取消",
                    task.title, "状态：${task.status}", createdAt = base + 180_000
                )
            }
        }
        putSetting("seed.audit.v1", "1")
        log.info("已写入用户审计演示事件：{} 条", count("SELECT COUNT(*) FROM audit_event"))
    }

    private data class TaskSeed(
        val id: String, val userId: String, val deviceId: String?, val title: String,
        val prompt: String, val model: String, val createdAt: Long, val artifactsJson: String?, val status: String,
    )

    /** 默认组织树与用户归属（幂等）。 */
    private fun ensureOrgDemo() {
        if (count("SELECT COUNT(*) FROM org_node") == 0L) {
            val t = now()
            val root = uuid()
            exec("INSERT INTO org_node(id,parent_id,name,sort_order,created_at) VALUES(?,?,?,?,?)", root, null, "核体科技", 0, t)
            val children = listOf("产品研发部", "市场运营部", "客户成功部", "综合管理部")
            val ids = children.mapIndexed { i, name ->
                val id = uuid()
                exec("INSERT INTO org_node(id,parent_id,name,sort_order,created_at) VALUES(?,?,?,?,?)", id, root, name, i, t)
                id
            }
            val users = list("SELECT id FROM app_user ORDER BY created_at") { it.getString(1) }
            users.forEachIndexed { i, uid ->
                exec("UPDATE app_user SET org_id=? WHERE id=?", ids[i % ids.size], uid)
            }
            log.info("已初始化默认组织树：{} 个部门", children.size + 1)
        }
    }

    fun sha256(text: String): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        return md.digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}

package ai.heti

object Cfg {
    val port: Int = env("HETI_PORT", "18080").toInt()
    val profile: String = env("HETI_PROFILE", "pg")

    // 开发环境与生产环境统一使用 PostgreSQL（不再提供 H2 模式）。
    val dbUrl: String = env("HETI_DB_URL", "jdbc:postgresql://192.168.0.14:5432/Heti-Agent")
    val dbUser: String = env("HETI_DB_USER", "postgres")
    val dbPassword: String = env("HETI_DB_PASSWORD", "tockdata888")

    val jwtSecret: String = env("HETI_JWT_SECRET", "heti-dev-secret-change-in-production-9f3a2c")
    val jwtHours: Long = env("HETI_JWT_HOURS", "72").toLong()

    // 阿里云短信（未配置时自动降级为开发模式：固定验证码 123456）
    val smsProvider: String = env("HETI_SMS_PROVIDER", "none")
    val aliSmsKeyId: String = env("HETI_ALIYUN_SMS_KEY_ID", "")
    val aliSmsKeySecret: String = env("HETI_ALIYUN_SMS_KEY_SECRET", "")
    val aliSmsSignName: String = env("HETI_ALIYUN_SMS_SIGN", "")
    val aliSmsTemplateCode: String = env("HETI_ALIYUN_SMS_TEMPLATE", "")

    // 微信
    val wxEnabled: String = env("HETI_WX_ENABLED", "true")
    val wxMiniAppId: String = env("HETI_WX_MINI_APPID", "")
    val wxMiniSecret: String = env("HETI_WX_MINI_SECRET", "")
    val wxServiceAppId: String = env("HETI_WX_SERVICE_APPID", "")
    val wxServiceSecret: String = env("HETI_WX_SERVICE_SECRET", "")
    val wxServiceToken: String = env("HETI_WX_SERVICE_TOKEN", "heti")
    val wxOpenAppId: String = env("HETI_WX_OPEN_APPID", "")
    val wxOpenSecret: String = env("HETI_WX_OPEN_SECRET", "")

    val staticDir: String = env("HETI_STATIC_DIR", "")
}

private fun env(key: String, default: String): String =
    System.getenv(key)?.takeIf { it.isNotBlank() } ?: default

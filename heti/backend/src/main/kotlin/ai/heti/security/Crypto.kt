package ai.heti.security

import ai.heti.Cfg
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 后台敏感配置加密（模型 API Key、外部 API 认证配置、数据库访问密码）。
 * 密钥由 HETI_SECRET_KEY（缺省回退 HETI_JWT_SECRET）经 SHA-256 派生，AES-256-GCM 加密。
 * 密文只用于下发给已登录客户端；管理后台列表接口仅返回掩码。
 */
object Crypto {
    private val key: SecretKeySpec by lazy {
        val raw = (System.getenv("HETI_SECRET_KEY")?.takeIf { it.isNotBlank() } ?: Cfg.jwtSecret).toByteArray()
        SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(raw), "AES")
    }

    fun encrypt(plain: String?): String? {
        if (plain.isNullOrEmpty()) return null
        val iv = ByteArray(12)
        SecureRandom().nextBytes(iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(iv + encrypted)
    }

    fun decrypt(encoded: String?): String? {
        if (encoded.isNullOrBlank()) return null
        return runCatching {
            val all = Base64.getDecoder().decode(encoded)
            val iv = all.copyOfRange(0, 12)
            val cipherText = all.copyOfRange(12, all.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        }.getOrNull()
    }
}

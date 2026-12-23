package com.example.mailapp.security

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * HttpSession（特に Redis セッション保存時）に格納される IMAP パスワードの暗号化・復号化コンポーネント。
 * AES-256-GCM を用いて、セッションストア侵害時の平文パスワード漏洩を防止します。
 *
 * 鍵設定仕様:
 * - 環境変数 (`APP_SESSION_ENCRYPTION_KEY`) またはファイルマウント (`APP_SESSION_ENCRYPTION_KEY_FILE`) に対応
 * - 単一鍵（例: `my-secret`）およびバージョン付き複数鍵（例: `v2:NEW_KEY,v1:OLD_KEY`、先頭が暗号化用プライマリ鍵）に対応
 */
@Component
class SessionPasswordCrypto @Autowired constructor(
    @Value("\${app.session.encryption-key:}") configuredKey: String?,
    @Value("\${app.session.encryption-key-file:}") configuredKeyFile: String?,
    @Value("\${spring.session.store-type:none}") sessionStoreType: String
) {
    private val primaryKeyId: String
    private val primaryKey: SecretKey
    private val keyRing: Map<String, SecretKey>
    private val secureRandom = SecureRandom()

    constructor(configuredKey: String?) : this(configuredKey, null, "none")

    constructor(configuredKey: String?, sessionStoreType: String) : this(configuredKey, null, sessionStoreType)

    init {
        val rawSpec = resolveKeySpec(configuredKey, configuredKeyFile)
        if (!rawSpec.isNullOrBlank()) {
            val parsedRing = parseKeyRing(rawSpec)
            this.keyRing = parsedRing
            val first = parsedRing.entries.first()
            this.primaryKeyId = first.key
            this.primaryKey = first.value
            log.info(
                "Initialized SessionPasswordCrypto with configured encryption key(s): primaryKeyId={}, totalKeys={}",
                primaryKeyId,
                keyRing.size
            )
        } else {
            // 設定がない場合は起動時に安全な256ビットキーを動的生成
            val keyBytes = ByteArray(32)
            SecureRandom().nextBytes(keyBytes)
            val generated = SecretKeySpec(keyBytes, ALGORITHM)
            this.primaryKeyId = DEFAULT_KEY_ID
            this.primaryKey = generated
            this.keyRing = mapOf(DEFAULT_KEY_ID to generated)
            if ("redis".equals(sessionStoreType, ignoreCase = true)) {
                log.warn(
                    "SECURITY/CLUSTER WARNING: spring.session.store-type=redis is enabled without app.session.encryption-key / encryption-key-file. " +
                        "An ephemeral per-container AES key was generated, which will cause session password decryption to fail across multiple containers or restarts!"
                )
            } else {
                log.info("Initialized SessionPasswordCrypto with ephemeral in-memory 256-bit AES key")
            }
        }
    }

    private fun resolveKeySpec(configuredKey: String?, configuredKeyFile: String?): String? {
        if (!configuredKeyFile.isNullOrBlank()) {
            try {
                val path = Path.of(configuredKeyFile.trim())
                if (Files.isReadable(path)) {
                    val fileContent = Files.readString(path, StandardCharsets.UTF_8).trim()
                    if (fileContent.isNotEmpty()) {
                        return fileContent
                    }
                    log.warn("Encryption key file is empty: {}", path)
                } else {
                    log.warn("Encryption key file is not readable: {}", path)
                }
            } catch (e: Exception) {
                log.warn("Failed to read encryption key file ({}): {}", configuredKeyFile, e.message)
            }
        }
        return configuredKey?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun parseKeyRing(rawSpec: String): Map<String, SecretKey> {
        val entries = LinkedHashMap<String, SecretKey>()
        val parts = rawSpec.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        for (part in parts) {
            val colonIdx = part.indexOf(':')
            val (keyId, rawSecret) = if (colonIdx > 0 && colonIdx < part.length - 1) {
                val candidateId = part.substring(0, colonIdx).trim()
                if (KEY_ID_PATTERN.matches(candidateId)) {
                    candidateId to part.substring(colonIdx + 1).trim()
                } else {
                    DEFAULT_KEY_ID to part
                }
            } else {
                DEFAULT_KEY_ID to part
            }
            if (rawSecret.isNotEmpty() && !entries.containsKey(keyId)) {
                entries[keyId] = toAesKey(rawSecret)
            }
        }
        if (entries.isEmpty()) {
            throw IllegalStateException("No valid session encryption keys found")
        }
        return entries
    }

    private fun toAesKey(rawSecret: String): SecretKey {
        var keyBytes = try {
            Base64.getDecoder().decode(rawSecret)
        } catch (e: Exception) {
            rawSecret.toByteArray(StandardCharsets.UTF_8)
        }
        if (keyBytes.size != 16 && keyBytes.size != 24 && keyBytes.size != 32) {
            try {
                val md = MessageDigest.getInstance("SHA-256")
                keyBytes = md.digest(keyBytes)
            } catch (ex: Exception) {
                throw IllegalStateException("Failed to initialize session encryption key", ex)
            }
        }
        return SecretKeySpec(keyBytes, ALGORITHM)
    }

    /**
     * パスワードを AES-256-GCM で暗号化（鍵バージョンID付き: `ENC:<keyId>:<base64>`）
     */
    fun encrypt(plaintext: String?): String? {
        if (plaintext == null) {
            return null
        }
        return try {
            val iv = ByteArray(GCM_IV_LENGTH_BYTES)
            secureRandom.nextBytes(iv)

            val cipher = Cipher.getInstance(TRANSFORMATION)
            val spec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
            cipher.init(Cipher.ENCRYPT_MODE, primaryKey, spec)

            val cipherText = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))

            val byteBuffer = ByteBuffer.allocate(iv.size + cipherText.size)
            byteBuffer.put(iv)
            byteBuffer.put(cipherText)

            "$PREFIX$primaryKeyId:${Base64.getEncoder().encodeToString(byteBuffer.array())}"
        } catch (e: Exception) {
            log.error("Failed to encrypt session password: {}", e.message)
            throw IllegalStateException("パスワードの暗号化に失敗しました", e)
        }
    }

    /**
     * 暗号化されたパスワードを復号化（`ENC:<keyId>:<base64>` および旧 `ENC:<base64>` の両方に対応）
     */
    fun decrypt(encryptedText: String?): String? {
        if (encryptedText == null) {
            return null
        }
        // プレフィックスがない場合は平文（後方互換・マイグレーション用）
        if (!encryptedText.startsWith(PREFIX)) {
            return encryptedText
        }
        return try {
            val payload = encryptedText.substring(PREFIX.length)
            val colonIdx = payload.indexOf(':')
            val (targetKey, rawBase64) = if (colonIdx > 0 && colonIdx < payload.length - 1) {
                val keyId = payload.substring(0, colonIdx)
                val key = keyRing[keyId]
                    ?: throw IllegalStateException("Unknown encryption keyId: $keyId")
                key to payload.substring(colonIdx + 1)
            } else {
                // 旧フォーマット (ENC:<base64>) 互換
                (keyRing[DEFAULT_KEY_ID] ?: primaryKey) to payload
            }

            val decoded = Base64.getDecoder().decode(rawBase64)

            val byteBuffer = ByteBuffer.wrap(decoded)
            val iv = ByteArray(GCM_IV_LENGTH_BYTES)
            byteBuffer.get(iv)

            val cipherText = ByteArray(byteBuffer.remaining())
            byteBuffer.get(cipherText)

            val cipher = Cipher.getInstance(TRANSFORMATION)
            val spec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
            cipher.init(Cipher.DECRYPT_MODE, targetKey, spec)

            val plainTextBytes = cipher.doFinal(cipherText)
            String(plainTextBytes, StandardCharsets.UTF_8)
        } catch (e: Exception) {
            log.warn("Failed to decrypt session password: {}", e.message)
            null
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(SessionPasswordCrypto::class.java)

        private const val ALGORITHM = "AES"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val GCM_IV_LENGTH_BYTES = 12
        private const val PREFIX = "ENC:"
        private const val DEFAULT_KEY_ID = "v1"
        private val KEY_ID_PATTERN = Regex("^[A-Za-z0-9_-]{1,32}$")
    }
}

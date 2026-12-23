package com.example.mailapp.service

import com.example.mailapp.dto.UserAccountSession
import com.example.mailapp.security.SessionPasswordCrypto
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Service
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/**
 * アプリユーザー単位（例: keycloak:<sub>）にメールアカウント接続情報を暗号化保存する Vault。
 * ユーザー名（メールアドレス）およびパスワード/トークンの全体を単一の AES-256-GCM 暗号文として
 * Redis（またはインメモリフォールバック）へ保存し、スライディング TTL を適用する。
 */
@Service
class MailAccountVaultService @Autowired constructor(
    private val passwordCrypto: SessionPasswordCrypto,
    private val objectMapper: ObjectMapper,
    @Autowired(required = false) private val stringRedisTemplate: StringRedisTemplate? = null,
    @Value("\${app.vault.ttl:30d}") vaultTtl: Duration = Duration.ofDays(30)
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    data class VaultAccountEntry(
        var id: String = "",
        var serverId: String = "default",
        var username: String = "",
        var password: String = "",
        var authType: String = "PASSWORD",
        var oauthProvider: String? = null,
        var refreshToken: String? = null,
        var tokenExpiresAt: Long = 0L
    )

    private val vaultTtl: Duration = vaultTtl
    private val inMemoryVault = ConcurrentHashMap<String, String>()

    fun loadAccounts(appUserId: String): MutableMap<String, UserAccountSession> {
        if (appUserId.isBlank()) return LinkedHashMap()
        val key = buildKey(appUserId)
        val encryptedBlob = readBlob(key) ?: return LinkedHashMap()
        val json = passwordCrypto.decrypt(encryptedBlob)
        if (json.isNullOrBlank()) {
            log.warn("Failed to decrypt mail account vault for user [{}]", appUserId)
            return LinkedHashMap()
        }
        return try {
            val entries: List<VaultAccountEntry> = objectMapper.readValue(
                json,
                object : TypeReference<List<VaultAccountEntry>>() {}
            )
            val now = System.currentTimeMillis()
            val result = LinkedHashMap<String, UserAccountSession>()
            for (entry in entries) {
                if (entry.id.isBlank() || entry.username.isBlank()) continue
                val encPass = passwordCrypto.encrypt(entry.password)
                val encRefresh = entry.refreshToken?.takeIf { it.isNotBlank() }?.let { passwordCrypto.encrypt(it) }
                result[entry.id] = UserAccountSession(
                    id = entry.id,
                    serverId = entry.serverId.ifBlank { "default" },
                    username = entry.username,
                    encryptedPassword = encPass,
                    loginTime = now,
                    authType = entry.authType.ifBlank { "PASSWORD" },
                    oauthProvider = entry.oauthProvider,
                    encryptedRefreshToken = encRefresh,
                    tokenExpiresAt = entry.tokenExpiresAt
                )
            }
            refreshTtl(key)
            result
        } catch (e: Exception) {
            log.warn("Failed to parse decrypted vault for user [{}]: {}", appUserId, e.message)
            LinkedHashMap()
        }
    }

    fun saveAccounts(appUserId: String, accounts: Map<String, UserAccountSession>) {
        if (appUserId.isBlank()) return
        val key = buildKey(appUserId)
        if (accounts.isEmpty()) {
            deleteBlob(key)
            return
        }
        val entries = accounts.values.mapNotNull { acc ->
            val id = acc.id?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val username = acc.username?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val plainPassword = acc.encryptedPassword?.let { passwordCrypto.decrypt(it) } ?: return@mapNotNull null
            val plainRefresh = acc.encryptedRefreshToken?.let { passwordCrypto.decrypt(it) }
            VaultAccountEntry(
                id = id,
                serverId = acc.serverId ?: "default",
                username = username,
                password = plainPassword,
                authType = acc.authType.ifBlank { "PASSWORD" },
                oauthProvider = acc.oauthProvider,
                refreshToken = plainRefresh,
                tokenExpiresAt = acc.tokenExpiresAt
            )
        }
        if (entries.isEmpty()) {
            deleteBlob(key)
            return
        }
        val json = objectMapper.writeValueAsString(entries)
        val encryptedBlob = passwordCrypto.encrypt(json) ?: return
        writeBlob(key, encryptedBlob)
    }

    internal fun readRawStoredValue(appUserId: String): String? = readBlob(buildKey(appUserId))

    private fun buildKey(appUserId: String): String = "$KEY_PREFIX$appUserId"

    private fun readBlob(key: String): String? {
        if (stringRedisTemplate != null) {
            try {
                return stringRedisTemplate.opsForValue().get(key)
            } catch (e: Exception) {
                log.warn("Redis vault read failed for key [{}]: {}", key, e.message)
            }
        }
        return inMemoryVault[key]
    }

    private fun writeBlob(key: String, encryptedBlob: String) {
        if (stringRedisTemplate != null) {
            try {
                if (!vaultTtl.isZero && !vaultTtl.isNegative) {
                    stringRedisTemplate.opsForValue().set(key, encryptedBlob, vaultTtl)
                } else {
                    stringRedisTemplate.opsForValue().set(key, encryptedBlob)
                }
                return
            } catch (e: Exception) {
                log.warn("Redis vault write failed for key [{}]: {}", key, e.message)
            }
        }
        inMemoryVault[key] = encryptedBlob
    }

    private fun refreshTtl(key: String) {
        if (stringRedisTemplate == null || vaultTtl.isZero || vaultTtl.isNegative) return
        try {
            stringRedisTemplate.expire(key, vaultTtl)
        } catch (e: Exception) {
            log.debug("Ignored vault TTL refresh failure for key [{}]: {}", key, e.message)
        }
    }

    private fun deleteBlob(key: String) {
        if (stringRedisTemplate != null) {
            try {
                stringRedisTemplate.delete(key)
                return
            } catch (e: Exception) {
                log.warn("Redis vault delete failed for key [{}]: {}", key, e.message)
            }
        }
        inMemoryVault.remove(key)
    }

    companion object {
        private val log = LoggerFactory.getLogger(MailAccountVaultService::class.java)
        private const val KEY_PREFIX = "mail:vault:"
    }
}

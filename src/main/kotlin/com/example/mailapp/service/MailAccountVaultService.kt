package com.example.mailapp.service

import com.example.mailapp.dto.UserAccountSession
import com.example.mailapp.security.SessionPasswordCrypto
import com.example.mailapp.service.cache.MailAccountVaultRepository
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import tools.jackson.core.type.TypeReference
import tools.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service

/**
 * アプリユーザー単位（例: keycloak:<sub>）にメールアカウント接続情報を暗号化保存する Vault。
 * ユーザー名（メールアドレス）およびパスワード/トークンの全体を単一の AES-256-GCM 暗号文として
 * `cache.type` に従い [MailAccountVaultRepository]（Redis / インメモリ）へ保存し、スライディング TTL を適用する。
 */
@Service
class MailAccountVaultService @Autowired constructor(
    private val passwordCrypto: SessionPasswordCrypto,
    private val objectMapper: ObjectMapper,
    private val vaultRepository: MailAccountVaultRepository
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

    fun loadAccounts(appUserId: String): MutableMap<String, UserAccountSession> {
        if (appUserId.isBlank()) return LinkedHashMap()
        val encryptedBlob = vaultRepository.get(appUserId) ?: return LinkedHashMap()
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
            vaultRepository.refreshTtl(appUserId)
            result
        } catch (e: Exception) {
            log.warn("Failed to parse decrypted vault for user [{}]: {}", appUserId, e.message)
            LinkedHashMap()
        }
    }

    fun saveAccounts(appUserId: String, accounts: Map<String, UserAccountSession>) {
        if (appUserId.isBlank()) return
        if (accounts.isEmpty()) {
            vaultRepository.delete(appUserId)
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
            vaultRepository.delete(appUserId)
            return
        }
        val json = objectMapper.writeValueAsString(entries)
        val encryptedBlob = passwordCrypto.encrypt(json) ?: return
        vaultRepository.put(appUserId, encryptedBlob)
    }

    /**
     * 失効したリフレッシュトークンを持つアカウントを取り除く。
     * 別端末の再ログインで新しいトークンが保存済みの場合は残す。
     */
    fun removeRevokedAccount(appUserId: String, accountId: String, revokedRefreshToken: String) {
        val accounts = loadAccounts(appUserId)
        val stored = accounts[accountId]?.encryptedRefreshToken?.let { passwordCrypto.decrypt(it) }
        if (stored == revokedRefreshToken) {
            accounts.remove(accountId)
            saveAccounts(appUserId, accounts)
        }
    }

    internal fun readRawStoredValue(appUserId: String): String? = vaultRepository.get(appUserId)

    companion object {
        private val log = LoggerFactory.getLogger(MailAccountVaultService::class.java)
    }
}

package com.example.mailapp.service

import com.example.mailapp.dto.UserAccountSession
import com.example.mailapp.security.SessionPasswordCrypto
import com.example.mailapp.service.cache.InMemoryMailAccountVaultRepository
import tools.jackson.databind.json.JsonMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Duration

internal class MailAccountVaultServiceTest {

    @Test
    @DisplayName("ユーザー名とパスワードの両方を AES-256-GCM で暗号化して保存し、復号・復元できる")
    fun saveAndLoadEncryptsUsernameAndPassword() {
        val crypto = SessionPasswordCrypto("test-vault-encryption-key-32bytes!!")
        val repo = InMemoryMailAccountVaultRepository(Duration.ofDays(30))
        val vault = MailAccountVaultService(crypto, JsonMapper.builder().findAndAddModules().build(), repo)

        val acc = UserAccountSession(
            id = "default:user@example.com",
            serverId = "default",
            username = "user@example.com",
            encryptedPassword = crypto.encrypt("imap-secret-pass"),
            loginTime = System.currentTimeMillis(),
            authType = "PASSWORD"
        )
        vault.saveAccounts("keycloak:sub-123", mapOf(acc.id!! to acc))

        val rawStored = vault.readRawStoredValue("keycloak:sub-123")
        assertNotNull(rawStored)
        assertFalse(rawStored!!.contains("user@example.com"))
        assertFalse(rawStored.contains("imap-secret-pass"))

        val loaded = vault.loadAccounts("keycloak:sub-123")
        assertEquals(1, loaded.size)
        val restored = loaded["default:user@example.com"]!!
        assertEquals("user@example.com", restored.username)
        assertEquals("imap-secret-pass", crypto.decrypt(restored.encryptedPassword))
        assertEquals("PASSWORD", restored.authType)

        vault.saveAccounts("keycloak:sub-123", emptyMap())
        assertNull(vault.readRawStoredValue("keycloak:sub-123"))
        assertTrue(vault.loadAccounts("keycloak:sub-123").isEmpty())
    }

    @Test
    @DisplayName("インメモリ Vault も読み込み時にスライディング TTL を延長し、期限切れ後は消去する")
    fun inMemoryVaultAppliesSlidingTtl() {
        var nowMs = 1_000L
        val ttl = Duration.ofMinutes(10)
        val crypto = SessionPasswordCrypto("test-vault-encryption-key-32bytes!!")
        val repo = InMemoryMailAccountVaultRepository.withClock(ttl) { nowMs }
        val vault = MailAccountVaultService(crypto, JsonMapper.builder().findAndAddModules().build(), repo)

        val acc = UserAccountSession(
            id = "default:user@example.com",
            serverId = "default",
            username = "user@example.com",
            encryptedPassword = crypto.encrypt("secret"),
            loginTime = nowMs,
            authType = "PASSWORD"
        )
        vault.saveAccounts("keycloak:sub-ttl", mapOf(acc.id!! to acc))

        // 8 分後に読み込むと TTL が延長される（保存時点から 18 分後まで有効）
        nowMs += Duration.ofMinutes(8).toMillis()
        assertEquals(1, vault.loadAccounts("keycloak:sub-ttl").size)

        // さらに 8 分後（保存から 16 分後）でも延長済みなので残っている
        nowMs += Duration.ofMinutes(8).toMillis()
        assertEquals(1, vault.loadAccounts("keycloak:sub-ttl").size)

        // 最後の読み込みから 10 分超経過で失効する
        nowMs += Duration.ofMinutes(10).toMillis() + 1L
        assertTrue(vault.loadAccounts("keycloak:sub-ttl").isEmpty())
        assertNull(vault.readRawStoredValue("keycloak:sub-ttl"))
    }
}

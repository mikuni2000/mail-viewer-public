package com.example.mailapp.service

import com.example.mailapp.dto.UserAccountSession
import com.example.mailapp.security.SessionPasswordCrypto
import com.fasterxml.jackson.databind.ObjectMapper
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
        val vault = MailAccountVaultService(crypto, ObjectMapper(), null, Duration.ofDays(30))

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
}

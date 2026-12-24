package com.example.mailapp.security

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

internal class SessionPasswordCryptoTest {

    @Test
    @DisplayName("平文パスワードが暗号化され、正しく復号化できること")
    fun testEncryptAndDecrypt() {
        val crypto = SessionPasswordCrypto("")
        val originalPassword = "MySecretPass!@#2026"

        val encrypted = crypto.encrypt(originalPassword)
        assertNotNull(encrypted)
        assertTrue(encrypted!!.startsWith("ENC:"))
        assertNotEquals(originalPassword, encrypted)

        val decrypted = crypto.decrypt(encrypted)
        assertEquals(originalPassword, decrypted)
    }

    @Test
    @DisplayName("カスタム暗号化キー（文字列）で初期化して正常に暗号化・復号化できること")
    fun testConfiguredKey() {
        val crypto = SessionPasswordCrypto("custom-32-byte-secret-key-12345")
        val originalPassword = "AppSpecificPassword123"

        val encrypted = crypto.encrypt(originalPassword)
        assertEquals(originalPassword, crypto.decrypt(encrypted))
    }

    @Test
    @DisplayName("プレフィックスのない平文文字列は後方互換でそのまま復号されること")
    fun testPlaintextFallback() {
        val crypto = SessionPasswordCrypto("")
        val plain = "LegacyPlainPassword"

        assertEquals(plain, crypto.decrypt(plain))
    }

    @Test
    @DisplayName("null入力時はnullが返却されること")
    fun testNullHandling() {
        val crypto = SessionPasswordCrypto("")
        assertNull(crypto.encrypt(null))
        assertNull(crypto.decrypt(null))
    }

    @Test
    @DisplayName("Redisセッションモードで未設定キー時はコンテナごとに別キーとなり復号不可となること（共通キー設定時は復号可能）")
    fun testMultiContainerKeyConsistency() {
        val ephemeralContainerA = SessionPasswordCrypto("", "redis")
        val ephemeralContainerB = SessionPasswordCrypto("", "redis")
        val encryptedByA = ephemeralContainerA.encrypt("secret")
        assertNull(ephemeralContainerB.decrypt(encryptedByA))

        val sharedContainerA = SessionPasswordCrypto("shared-cluster-aes-key-2026", "redis")
        val sharedContainerB = SessionPasswordCrypto("shared-cluster-aes-key-2026", "redis")
        val sharedEncrypted = sharedContainerA.encrypt("secret")
        assertEquals("secret", sharedContainerB.decrypt(sharedEncrypted))
    }

    @Test
    @DisplayName("バージョン付き複数鍵（ローテーション）で旧鍵暗号文も新鍵構成で復号できること")
    fun testKeyRotationAndVersionedKeys() {
        val oldKeyCrypto = SessionPasswordCrypto("old-key-material-2025", "redis")
        val legacyEncrypted = oldKeyCrypto.encrypt("rotate-me")
        assertNotNull(legacyEncrypted)
        assertTrue(legacyEncrypted!!.startsWith("ENC:v1:"))

        val rotatedCrypto = SessionPasswordCrypto("v2:new-key-material-2026,v1:old-key-material-2025", "redis")
        // 旧鍵で暗号化したデータを復号できる
        assertEquals("rotate-me", rotatedCrypto.decrypt(legacyEncrypted))

        // 新規暗号化はプライマリ鍵 (v2) が使われる
        val newEncrypted = rotatedCrypto.encrypt("rotate-me-2")
        assertNotNull(newEncrypted)
        assertTrue(newEncrypted!!.startsWith("ENC:v2:"))
        assertEquals("rotate-me-2", rotatedCrypto.decrypt(newEncrypted))
        // 旧鍵のみのインスタンスでは v2 を復号できない
        assertNull(oldKeyCrypto.decrypt(newEncrypted))
    }

    @Test
    @DisplayName("ファイルマウントされた鍵ファイルを優先して読み込めること")
    fun testKeyFileLoading(@org.junit.jupiter.api.io.TempDir tempDir: java.nio.file.Path) {
        val keyFile = tempDir.resolve("session-encryption-key")
        java.nio.file.Files.writeString(keyFile, "v2:file-new-key,v1:file-old-key\n")

        val cryptoFromFile = SessionPasswordCrypto("fallback-env-key", keyFile.toString(), "redis")
        val encrypted = cryptoFromFile.encrypt("file-secret")
        assertNotNull(encrypted)
        assertTrue(encrypted!!.startsWith("ENC:v2:"))

        val sameFileCrypto = SessionPasswordCrypto("", keyFile.toString(), "redis")
        assertEquals("file-secret", sameFileCrypto.decrypt(encrypted))
    }
}

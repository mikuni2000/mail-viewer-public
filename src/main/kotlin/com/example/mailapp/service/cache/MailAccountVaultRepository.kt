package com.example.mailapp.service.cache

/**
 * アプリユーザー単位（例: keycloak:<sub>）の暗号化済みメールアカウント Vault ブロブを保持するリポジトリ。
 * スライディング TTL（app.vault.ttl）で管理する。
 */
interface MailAccountVaultRepository {
    fun get(appUserId: String): String?
    fun put(appUserId: String, encryptedBlob: String)
    fun refreshTtl(appUserId: String)
    fun delete(appUserId: String)
}

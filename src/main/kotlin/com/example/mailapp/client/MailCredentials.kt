package com.example.mailapp.client

import com.example.mailapp.security.SessionAccountResolver.AuthenticatedAccount

/**
 * メールサーバー操作時の認証・接続先コンテキスト。
 */
@JvmRecord
data class MailCredentials(
    val serverId: String?,
    val username: String,
    val password: String
) {
    companion object {
        fun defaultServer(username: String, password: String): MailCredentials =
            MailCredentials(serverId = null, username = username, password = password)

        fun of(serverId: String?, username: String, password: String): MailCredentials {
            val normalizedServerId = serverId?.trim()?.takeUnless {
                it.isEmpty() || "default".equals(it, ignoreCase = true)
            }
            return MailCredentials(normalizedServerId, username, password)
        }
    }
}

fun AuthenticatedAccount.toCredentials(): MailCredentials =
    MailCredentials(
        serverId = if (isDefaultServer()) null else serverId(),
        username = username() ?: "",
        password = password
    )

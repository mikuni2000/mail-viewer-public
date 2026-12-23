package com.example.mailapp.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import java.io.Serializable

/**
 * 1件のログイン履歴エントリ。
 * Redis ZSET のメンバー衝突を避けるため一意な id (UUID) を保持する。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class LoginHistoryEntry(
    var id: String = "",
    var timestamp: Long = 0L,
    var success: Boolean = true,
    var authType: String = "PASSWORD",
    var provider: String? = null,
    var ipAddress: String = "",
    var clientInfo: String = "",
    var reason: String? = null
) : Serializable {
    companion object {
        private const val serialVersionUID = 1L
    }
}

/**
 * アカウント単位のログイン履歴グループ。
 */
data class LoginHistoryGroupDto(
    val key: String,
    val label: String,
    val entries: List<LoginHistoryEntry>
)

/**
 * ログイン履歴 API (/api/login-history) レスポンス DTO。
 */
data class LoginHistoryResponseDto(
    val activeAccount: LoginHistoryGroupDto?,
    val appUser: LoginHistoryGroupDto?,
    val ttlDays: Long,
    val storageType: String
)

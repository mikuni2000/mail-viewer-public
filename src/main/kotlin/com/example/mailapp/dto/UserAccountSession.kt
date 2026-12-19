package com.example.mailapp.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import java.io.Serializable

/**
 * セッション内に保持されるユーザーアカウント接続情報（複数サーバー/複数アカウント対応）
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class UserAccountSession(
    var id: String? = null,
    var serverId: String? = null,
    var username: String? = null,
    var encryptedPassword: String? = null,
    var loginTime: Long = 0L,
    var authType: String = "PASSWORD",
    var oauthProvider: String? = null,
    var encryptedRefreshToken: String? = null,
    var tokenExpiresAt: Long = 0L
) : Serializable {
    init {
        if (id != null || serverId != null || username != null || encryptedPassword != null || loginTime != 0L) {
            if (serverId.isNullOrBlank()) {
                serverId = "default"
            }
        }
        if (authType.isBlank()) {
            authType = "PASSWORD"
        }
    }

    companion object {
        private const val serialVersionUID = 1L
    }
}

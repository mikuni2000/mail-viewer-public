package com.example.mailapp.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import java.io.Serializable

/**
 * OIDC アプリログイン（role=APP_LOGIN）により認証されたアプリユーザーセッション情報。
 * Access Token / Refresh Token は AES-256-GCM で暗号化して保持し、ブラウザには返却しない。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class AppUserSession(
    var userId: String = "",
    var providerId: String = "",
    var sub: String = "",
    var sid: String? = null,
    var displayName: String = "",
    var email: String? = null,
    var encryptedAccessToken: String? = null,
    var encryptedRefreshToken: String? = null,
    var encryptedIdToken: String? = null,
    var tokenExpiresAt: Long = 0L,
    var loginTime: Long = 0L
) : Serializable {
    companion object {
        private const val serialVersionUID = 1L
    }
}

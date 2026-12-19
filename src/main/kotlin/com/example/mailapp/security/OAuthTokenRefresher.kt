package com.example.mailapp.security

import com.example.mailapp.dto.UserAccountSession
import jakarta.servlet.http.HttpSession

/**
 * OAuth 2.0 セッションアカウントのアクセストークン期限を検査し、
 * 必要に応じてリフレッシュトークンを用いて自動更新する契約。
 */
fun interface OAuthTokenRefresher {
    fun refreshIfNeeded(account: UserAccountSession, session: HttpSession): Boolean
}

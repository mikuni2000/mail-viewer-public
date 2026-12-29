package com.example.mailapp.security

import com.example.mailapp.dto.UserAccountSession
import jakarta.servlet.http.HttpSession

/**
 * OAuth 2.0 セッションアカウントのアクセストークン期限を検査し、
 * 必要に応じてリフレッシュトークンを用いて自動更新する契約。
 */
fun interface OAuthTokenRefresher {
    /**
     * @return トークンが有効なら true、失効・拒否により再ログインが必要なら false
     * @throws com.example.mailapp.controller.ServiceUnavailableException 期限切れだが、一時的な障害で更新できない場合
     */
    fun refreshIfNeeded(account: UserAccountSession, session: HttpSession): Boolean
}

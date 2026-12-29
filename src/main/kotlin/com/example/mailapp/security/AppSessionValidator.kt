package com.example.mailapp.security

import jakarta.servlet.http.HttpSession

/**
 * アプリ入口の OIDC セッション（AppUserSession）の失効状態（Back-Channel Logout 等）および
 * トークン有効期限を検証し、必要に応じてリフレッシュする契約。
 */
fun interface AppSessionValidator {
    fun validateAndRefresh(session: HttpSession): Boolean
}

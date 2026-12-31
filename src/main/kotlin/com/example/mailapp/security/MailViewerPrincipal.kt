package com.example.mailapp.security

import com.example.mailapp.controller.ServiceUnavailableException
import com.example.mailapp.dto.AppUserSession
import com.example.mailapp.security.SessionAccountResolver.AuthenticatedAccount

/**
 * Spring Security の SecurityContext にリクエスト単位で保持する認証プリンシパル。
 * NullSecurityContextRepository を使用するため、復号済みパスワードを含む本オブジェクトは HttpSession/Redis へは保存されない。
 */
data class MailViewerPrincipal(
    val mailAccount: AuthenticatedAccount?,
    val appUser: AppUserSession?,
    /** ログイン済みだが、認証サーバーの一時的な障害でメールアカウントを使用できない場合の理由 */
    val mailAccountUnavailable: ServiceUnavailableException? = null
)

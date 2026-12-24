package com.example.mailapp.security

import com.example.mailapp.dto.AppUserSession
import com.example.mailapp.security.SessionAccountResolver.AuthenticatedAccount

/**
 * Spring Security の SecurityContext にリクエスト単位で保持する認証プリンシパル。
 * NullSecurityContextRepository を使用するため、復号済みパスワードを含む本オブジェクトは HttpSession/Redis へは保存されない。
 */
data class MailViewerPrincipal(
    val mailAccount: AuthenticatedAccount?,
    val appUser: AppUserSession?
)

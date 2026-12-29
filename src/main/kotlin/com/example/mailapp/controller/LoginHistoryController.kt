package com.example.mailapp.controller

import com.example.mailapp.dto.LoginHistoryGroupDto
import com.example.mailapp.dto.LoginHistoryResponseDto
import com.example.mailapp.security.MailViewerPrincipal
import com.example.mailapp.security.SessionAccountResolver
import com.example.mailapp.service.LoginHistoryService
import com.example.mailapp.service.OAuthBffService
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.servlet.http.HttpSession
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseEntity
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * ログイン中アカウントのログイン履歴を参照する REST コントローラー。
 */
@RestController
@RequestMapping("/api")
@Tag(name = "LoginHistory", description = "ログイン履歴参照")
class LoginHistoryController @Autowired constructor(
    private val accountResolver: SessionAccountResolver,
    private val loginHistoryService: LoginHistoryService,
    @Autowired(required = false) private val oauthBffService: OAuthBffService? = null
) {

    @GetMapping("/login-history")
    fun getLoginHistory(session: HttpSession): ResponseEntity<LoginHistoryResponseDto> {
        val principal = SecurityContextHolder.getContext().authentication?.principal as? MailViewerPrincipal
        val currentAccount = if (principal != null) {
            principal.mailAccount?.account
                ?: principal.mailAccountUnavailable?.let { accountResolver.resolveAccount(session) }
        } else {
            val appSessionValid = oauthBffService?.validateAndRefresh(session) ?: true
            if (!appSessionValid) {
                throw UnauthorizedException(headers = mapOf(HttpHeaders.CACHE_CONTROL to "no-store"))
            }
            accountResolver.resolveAccount(session)
        }
        val appUser = if (principal != null) {
            principal.appUser
        } else {
            oauthBffService?.getAppUser(session)
        }

        if (currentAccount == null && appUser == null) {
            throw UnauthorizedException(headers = mapOf(HttpHeaders.CACHE_CONTROL to "no-store"))
        }

        val activeGroup = currentAccount?.let { acc ->
            val key = acc.id ?: "${acc.serverId ?: "default"}:${(acc.username ?: "").trim().lowercase()}"
            LoginHistoryGroupDto(
                key = key,
                label = acc.username ?: key,
                entries = loginHistoryService.getHistory(key)
            )
        }

        val appGroup = appUser?.let { user ->
            val key = "app:${user.userId}"
            val label = user.email?.takeIf { it.isNotBlank() } ?: user.displayName.ifBlank { user.userId }
            LoginHistoryGroupDto(
                key = key,
                label = label,
                entries = loginHistoryService.getHistory(key)
            )
        }

        return ResponseEntity.ok()
            .header(HttpHeaders.CACHE_CONTROL, "no-store")
            .body(
                LoginHistoryResponseDto(
                    activeAccount = activeGroup,
                    appUser = appGroup,
                    ttlDays = loginHistoryService.ttlDays(),
                    storageType = loginHistoryService.storageType()
                )
            )
    }
}

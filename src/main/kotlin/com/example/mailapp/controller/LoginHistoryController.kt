package com.example.mailapp.controller

import com.example.mailapp.dto.LoginHistoryGroupDto
import com.example.mailapp.dto.LoginHistoryResponseDto
import com.example.mailapp.security.SessionAccountResolver
import com.example.mailapp.service.LoginHistoryService
import com.example.mailapp.service.OAuthBffService
import jakarta.servlet.http.HttpSession
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * ログイン中アカウントのログイン履歴を参照する REST コントローラー。
 */
@RestController
@RequestMapping("/api")
class LoginHistoryController @Autowired constructor(
    private val accountResolver: SessionAccountResolver,
    private val loginHistoryService: LoginHistoryService,
    @Autowired(required = false) private val oauthBffService: OAuthBffService? = null
) {

    @GetMapping("/login-history")
    fun getLoginHistory(session: HttpSession): ResponseEntity<*> {
        val appSessionValid = oauthBffService?.validateAndRefresh(session) ?: true
        if (!appSessionValid) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(mapOf("error" to "ログインが必要です"))
        }

        val currentAccount = accountResolver.resolveAccount(session)
        val appUser = oauthBffService?.getAppUser(session)

        if (currentAccount == null && appUser == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(mapOf("error" to "ログインが必要です"))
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

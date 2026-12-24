package com.example.mailapp.controller

import com.example.mailapp.service.OAuthBffService
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpSession
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.net.URI

/**
 * RFC 10017 (OAuth 2.0 for Browser-Based Applications) Full BFF エンドポイント。
 */
@RestController
@RequestMapping("/api/oauth2")
@Tag(name = "OAuth", description = "OAuth 2.0 / OIDC Full BFF・Back-Channel Logout")
class OAuthController(
    private val oauthBffService: OAuthBffService
) {

    @GetMapping("/authorize/{providerId}")
    fun authorize(
        @PathVariable providerId: String,
        @RequestParam(required = false) returnTo: String?,
        request: HttpServletRequest,
        session: HttpSession
    ): ResponseEntity<*> {
        return try {
            val targetUri = oauthBffService.startAuthorization(providerId, returnTo, request, session)
            ResponseEntity.status(HttpStatus.FOUND)
                .location(targetUri)
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .build<Void>()
        } catch (e: IllegalArgumentException) {
            ResponseEntity.status(HttpStatus.NOT_FOUND)
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(mapOf("error" to (e.message ?: "指定された OAuth プロバイダーが見つかりません")))
        }
    }

    @GetMapping("/callback/{providerId}")
    fun callback(
        @PathVariable providerId: String,
        @RequestParam(required = false) code: String?,
        @RequestParam(required = false) state: String?,
        @RequestParam(required = false) error: String?,
        @RequestParam(name = "error_description", required = false) errorDescription: String?,
        request: HttpServletRequest,
        session: HttpSession
    ): ResponseEntity<Void> {
        val redirectLocation = oauthBffService.handleCallback(
            providerId = providerId,
            code = code,
            state = state,
            error = error,
            errorDescription = errorDescription,
            request = request,
            session = session
        )
        return ResponseEntity.status(HttpStatus.FOUND)
            .location(URI.create(redirectLocation))
            .header(HttpHeaders.CACHE_CONTROL, "no-store")
            .build()
    }

    /**
     * OIDC Back-Channel Logout 1.0 エンドポイント。
     * IdP（Keycloak 等）からサーバー間通信で logout_token (JWT) を受信し、セッションを即時破棄する。
     */
    @PostMapping(
        "/backchannel-logout/{providerId}",
        consumes = [MediaType.APPLICATION_FORM_URLENCODED_VALUE, MediaType.ALL_VALUE]
    )
    fun backChannelLogout(
        @PathVariable providerId: String,
        @RequestParam("logout_token", required = false) logoutToken: String?
    ): ResponseEntity<*> {
        if (logoutToken.isNullOrBlank()) {
            return ResponseEntity.badRequest()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(mapOf("error" to "invalid_request", "error_description" to "logout_token is required"))
        }
        val ok = oauthBffService.handleBackChannelLogout(providerId, logoutToken)
        return if (ok) {
            ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(mapOf("status" to "ok"))
        } else {
            ResponseEntity.badRequest()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(mapOf("error" to "invalid_request", "error_description" to "Invalid logout_token"))
        }
    }
}

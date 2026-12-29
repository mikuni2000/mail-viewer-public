package com.example.mailapp.controller

import com.example.mailapp.dto.LoginRequest
import com.example.mailapp.dto.LoginResponseDto
import com.example.mailapp.dto.LogoutAccountResponseDto
import com.example.mailapp.dto.LogoutResponseDto
import com.example.mailapp.dto.SessionStatusResponseDto
import com.example.mailapp.dto.SwitchAccountRequest
import com.example.mailapp.dto.SwitchAccountResponseDto
import com.example.mailapp.service.AccountAuthService
import com.example.mailapp.service.ai.MailAiAnalysisService
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpSession
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 認証状態取得・ログイン・マルチアカウント切替・ログアウト用 REST コントローラー。
 */
@RestController
@RequestMapping("/api")
@Tag(name = "Auth", description = "認証・セッション・マルチアカウント管理")
class AuthController @Autowired constructor(
    private val accountAuthService: AccountAuthService,
    @Autowired(required = false) private val mailAiAnalysisService: MailAiAnalysisService? = null
) {

    /**
     * 現在のログイン状態、アカウント一覧、利用可能サーバー設定情報を返す
     */
    @GetMapping("/status")
    fun getStatus(session: HttpSession): ResponseEntity<SessionStatusResponseDto> =
        ResponseEntity.ok(accountAuthService.getStatus(session, mailAiAnalysisService?.isEnabled() == true))

    /**
     * ログイン（ユーザー名・パスワード・サーバーIDでテストし、成功すればセッションに追加・更新）
     */
    @PostMapping("/login")
    fun login(
        @RequestBody req: LoginRequest,
        request: HttpServletRequest,
        session: HttpSession
    ): ResponseEntity<LoginResponseDto> =
        ResponseEntity.ok(accountAuthService.login(req, request, session))

    /**
     * アカウント/タブの切り替え
     */
    @PostMapping("/accounts/switch")
    fun switchAccount(
        @RequestBody(required = false) body: SwitchAccountRequest?,
        session: HttpSession
    ): ResponseEntity<SwitchAccountResponseDto> =
        ResponseEntity.ok(accountAuthService.switchAccount(body, session))

    /**
     * アカウント個別のログアウト / タブ閉じ
     */
    @DeleteMapping("/accounts/{accountId}")
    fun logoutAccount(
        @PathVariable accountId: String,
        session: HttpSession
    ): ResponseEntity<LogoutAccountResponseDto> =
        ResponseEntity.ok(accountAuthService.logoutAccount(accountId, session))

    /**
     * 全アカウントのログアウト (セッション破棄)
     */
    @PostMapping("/logout")
    fun logout(
        request: HttpServletRequest,
        session: HttpSession
    ): ResponseEntity<LogoutResponseDto> =
        ResponseEntity.ok(accountAuthService.logout(session, request))
}

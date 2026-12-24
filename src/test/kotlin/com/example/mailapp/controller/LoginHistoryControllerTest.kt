package com.example.mailapp.controller

import com.example.mailapp.dto.UserAccountSession
import com.example.mailapp.security.SessionAccountResolver
import com.example.mailapp.security.SessionPasswordCrypto
import com.example.mailapp.service.LoginHistoryService
import com.example.mailapp.service.cache.InMemoryLoginHistoryRepository
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.time.Duration

internal class LoginHistoryControllerTest {

    private lateinit var mockMvc: MockMvc
    private lateinit var resolver: SessionAccountResolver
    private lateinit var loginHistoryService: LoginHistoryService

    @BeforeEach
    fun setUp() {
        resolver = SessionAccountResolver(
            SessionPasswordCrypto("test-session-encryption-key-32bytes!!"),
            Duration.ofHours(24)
        )
        loginHistoryService = LoginHistoryService(InMemoryLoginHistoryRepository())
        mockMvc = MockMvcBuilders.standaloneSetup(
            LoginHistoryController(resolver, loginHistoryService, null)
        )
            .setControllerAdvice(GlobalExceptionHandler())
            .build()
    }

    @Test
    @DisplayName("未ログイン時は 401 Unauthorized を返す")
    fun returnsUnauthorizedWhenNotLoggedIn() {
        mockMvc.perform(get("/api/login-history"))
            .andExpect(status().isUnauthorized)
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
    }

    @Test
    @DisplayName("ログイン中はアクティブアカウントのログイン履歴を返す")
    fun returnsLoginHistoryForActiveAccount() {
        val session = MockHttpSession()
        val account = UserAccountSession(
            id = "default:alice@example.com",
            serverId = "default",
            username = "alice@example.com",
            encryptedPassword = resolver.encryptPassword("secret"),
            loginTime = System.currentTimeMillis()
        )
        session.setAttribute(
            SessionAccountResolver.SESSION_ACCOUNTS,
            linkedMapOf(account.id!! to account)
        )
        resolver.setActiveAccountInSession(session, account)

        val req = MockHttpServletRequest().apply { remoteAddr = "192.168.1.10" }
        loginHistoryService.recordMailLogin("default", "alice@example.com", "PASSWORD", null, true, null, req)

        mockMvc.perform(get("/api/login-history").session(session))
            .andExpect(status().isOk)
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
            .andExpect(jsonPath("$.activeAccount.key").value("default:alice@example.com"))
            .andExpect(jsonPath("$.activeAccount.entries.length()").value(1))
            .andExpect(jsonPath("$.activeAccount.entries[0].ipAddress").value("192.168.1.10"))
            .andExpect(jsonPath("$.ttlDays").value(90))
            .andExpect(jsonPath("$.storageType").value("in-memory"))
    }
}

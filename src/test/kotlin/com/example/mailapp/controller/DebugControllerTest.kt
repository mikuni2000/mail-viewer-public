package com.example.mailapp.controller

import com.example.mailapp.config.SecurityConfig
import com.example.mailapp.dto.AppUserSession
import com.example.mailapp.dto.DebugInfoResponseDto
import com.example.mailapp.dto.DebugSectionDto
import com.example.mailapp.security.SessionAccountResolver
import com.example.mailapp.service.DebugInfoService
import com.example.mailapp.service.OAuthBffService
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpSession
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@WebMvcTest(DebugController::class)
@Import(SecurityConfig::class, SessionAccountResolver::class)
internal class DebugControllerTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockitoBean
    private lateinit var debugInfoService: DebugInfoService

    @MockitoBean
    private lateinit var oauthBffService: OAuthBffService

    private fun <T> anyNonNull(type: Class<T>): T {
        any(type)
        @Suppress("UNCHECKED_CAST")
        return null as T
    }

    @BeforeEach
    fun setUp() {
        val dto = DebugInfoResponseDto(
            sections = listOf(
                DebugSectionDto("build", "バックエンド ビルド情報", mapOf("バージョン" to "0.0.1-SNAPSHOT"))
            ),
            env = mapOf("CACHE_TYPE" to "in-memory")
        )
        `when`(debugInfoService.buildDebugInfo(anyNonNull(HttpServletRequest::class.java))).thenReturn(dto)
        `when`(oauthBffService.validateAndRefresh(anyNonNull(HttpSession::class.java))).thenReturn(true)
    }

    @Test
    @DisplayName("GET /api/debug/info - 未ログイン時は 401 Unauthorized を返却する")
    fun testGetDebugInfoUnauthorized() {
        mockMvc.perform(get("/api/debug/info"))
            .andExpect(status().isUnauthorized)
            .andExpect(jsonPath("$.error").value("ログインが必要です"))
    }

    @Test
    @DisplayName("GET /api/debug/info - IMAP ログイン済み (ROLE_MAIL_USER) の場合は 200 OK で返却する")
    fun testGetDebugInfoWithMailUser() {
        val session = MockHttpSession().apply {
            setAttribute(SessionAccountResolver.SESSION_USER, "testuser@example.com")
            setAttribute(SessionAccountResolver.SESSION_PASS, "testpass123")
        }

        mockMvc.perform(get("/api/debug/info").session(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.sections[0].id").value("build"))
            .andExpect(jsonPath("$.sections[0].entries['バージョン']").value("0.0.1-SNAPSHOT"))
            .andExpect(jsonPath("$.env.CACHE_TYPE").value("in-memory"))
    }

    @Test
    @DisplayName("GET /api/debug/info - OIDC アプリユーザーのみ (ROLE_APP_USER) でも 200 OK で返却する")
    fun testGetDebugInfoWithAppUserOnly() {
        val session = MockHttpSession()
        val appUser = AppUserSession(
            userId = "keycloak:sub-1",
            providerId = "keycloak",
            sub = "sub-1",
            sid = "sid-1",
            displayName = "Alice",
            email = "alice@example.com"
        )
        `when`(oauthBffService.getAppUser(session)).thenReturn(appUser)

        mockMvc.perform(get("/api/debug/info").session(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.sections[0].id").value("build"))
    }
}

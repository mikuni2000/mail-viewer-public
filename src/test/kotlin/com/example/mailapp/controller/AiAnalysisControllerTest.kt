package com.example.mailapp.controller

import com.example.mailapp.config.SecurityConfig
import com.example.mailapp.config.WebConfig
import com.example.mailapp.dto.AiMailAnalysisResponse
import com.example.mailapp.dto.AiPromptPreviewDto
import com.example.mailapp.security.CurrentMailAccountArgumentResolver
import com.example.mailapp.security.SessionAccountResolver
import com.example.mailapp.security.SessionAccountResolver.AuthenticatedAccount
import com.example.mailapp.service.ai.MailAiAnalysisService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@WebMvcTest(AiAnalysisController::class)
@Import(SecurityConfig::class, WebConfig::class, SessionAccountResolver::class, CurrentMailAccountArgumentResolver::class)
internal class AiAnalysisControllerTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockitoBean
    private lateinit var mailAiAnalysisService: MailAiAnalysisService

    private lateinit var loggedInSession: MockHttpSession

    @BeforeEach
    fun setUp() {
        loggedInSession = MockHttpSession()
        loggedInSession.setAttribute(SessionAccountResolver.SESSION_USER, "testuser@example.com")
        loggedInSession.setAttribute(SessionAccountResolver.SESSION_PASS, "testpass123")
    }

    private fun <T> anyNonNull(type: Class<T>): T {
        any(type)
        @Suppress("UNCHECKED_CAST")
        return null as T
    }

    @Test
    @DisplayName("POST /api/messages/{uid}/ai-analysis - 未ログイン時は 401 を返す")
    fun testAnalyzeUnauthorized() {
        mockMvc.perform(post("/api/messages/100/ai-analysis").param("folder", "INBOX"))
            .andExpect(status().isUnauthorized)
    }

    @Test
    @DisplayName("POST /api/messages/{uid}/ai-analysis - ログイン時は AI 診断結果を返却する")
    fun testAnalyzeSuccess() {
        val response = AiMailAnalysisResponse(
            phishingScore = 15,
            phishingRank = "安全",
            qualityScore = 85,
            qualityRank = "優良",
            appliedMode = "モード1",
            advice = "安全なメールです",
            securityReasons = listOf("SPF/DKIM/DMARC 合格"),
            qualityReasons = listOf("構成が明瞭"),
            provider = "gemini",
            model = "gemini-3.5-flash-lite",
            cached = false,
            analyzedAt = "2026-12-24T00:00:00Z",
            promptVersion = "v1"
        )
        `when`(
            mailAiAnalysisService.analyzeMessage(
                anyNonNull(AuthenticatedAccount::class.java),
                eq("INBOX") ?: "INBOX",
                eq(100L),
                eq(false)
            )
        ).thenReturn(response)

        mockMvc.perform(
            post("/api/messages/100/ai-analysis")
                .session(loggedInSession)
                .param("folder", "INBOX")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.phishingScore").value(15))
            .andExpect(jsonPath("$.provider").value("gemini"))
    }

    @Test
    @DisplayName("GET /api/messages/{uid}/ai-analysis/prompt - プロンプトプレビューを返却する")
    fun testPromptPreviewSuccess() {
        `when`(
            mailAiAnalysisService.previewPrompt(
                anyNonNull(AuthenticatedAccount::class.java),
                eq("INBOX") ?: "INBOX",
                eq(100L)
            )
        ).thenReturn(AiPromptPreviewDto("v1", "sys", "user"))

        mockMvc.perform(
            get("/api/messages/100/ai-analysis/prompt")
                .session(loggedInSession)
                .param("folder", "INBOX")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.promptVersion").value("v1"))
            .andExpect(jsonPath("$.systemPrompt").value("sys"))
    }
}

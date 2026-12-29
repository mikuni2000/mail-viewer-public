package com.example.mailapp.service

import com.example.mailapp.service.cache.InMemoryLoginHistoryRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest

internal class LoginHistoryServiceTest {

    @Test
    @DisplayName("メールログイン・アプリログインのキー正規化と IP / User-Agent 抽出が行われる")
    fun recordsMailAndAppLoginWithExtractedClientDetails() {
        val repo = InMemoryLoginHistoryRepository()
        val service = LoginHistoryService(repo)

        val req = MockHttpServletRequest().apply {
            addHeader("X-Forwarded-For", "198.51.100.1") // 偽装されうるため使用しない
            addHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120.0.0.0 Safari/537.36")
            remoteAddr = "203.0.113.10"
        }

        service.recordMailLogin("default", " User@Example.com ", "PASSWORD", null, false, "認証失敗", req)
        service.recordAppLogin("keycloak:sub-123", "keycloak", true, null, req)

        val mailHistory = service.getHistory("default:user@example.com")
        assertEquals(1, mailHistory.size)
        assertFalse(mailHistory[0].success)
        assertEquals("認証失敗", mailHistory[0].reason)
        assertEquals("203.0.113.10", mailHistory[0].ipAddress)
        assertEquals("Chrome / Windows", mailHistory[0].clientInfo)

        val appHistory = service.getHistory("app:keycloak:sub-123")
        assertEquals(1, appHistory.size)
        assertTrue(appHistory[0].success)
        assertEquals("OIDC", appHistory[0].authType)
        assertEquals("keycloak", appHistory[0].provider)
        assertNull(appHistory[0].reason)
    }
}

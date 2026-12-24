package com.example.mailapp.service.ai

import com.example.mailapp.client.MailCredentials
import com.example.mailapp.client.MailMessageDetailClient
import com.example.mailapp.config.AiProperties
import com.example.mailapp.dto.AuthStatusDto
import com.example.mailapp.dto.DomainAuthDto
import com.example.mailapp.dto.MailDetailDto
import com.example.mailapp.dto.UserAccountSession
import com.example.mailapp.security.SessionAccountResolver.AuthenticatedAccount
import com.example.mailapp.service.cache.InMemoryAiAnalysisCacheService
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

class MailAiAnalysisServiceTest {

    private val objectMapper = ObjectMapper()

    @Test
    fun `buildAnalysisInput extracts folded headers, links and tracking pixel`() {
        val props = AiProperties()
        val cache = InMemoryAiAnalysisCacheService(Duration.ofDays(1))
        val mailClient = Mockito.mock(MailMessageDetailClient::class.java)
        val service = MailAiAnalysisService(props, emptyList(), mailClient, cache)

        val rawHeaders = """
            Return-Path: <bounce@mailer.example.com>
            Authentication-Results: mx.example.org;
             spf=pass smtp.mailfrom=mailer.example.com;
             dkim=pass header.d=example.com;
             dmarc=pass header.from=example.com
            List-Unsubscribe: <mailto:unsub@example.com>,
             <https://example.com/unsub?id=123>
            List-Unsubscribe-Post: List-Unsubscribe=One-Click
        """.trimIndent()

        val html = """
            <html><body>
              <p>重要なお知らせ</p>
              <a href="https://phish.evil.example/login">https://official.example.com/login</a>
              <img src="https://track.example.com/open.gif" width="1" height="1" />
            </body></html>
        """.trimIndent()

        val detail = MailDetailDto(
            uid = 42L,
            folder = "INBOX",
            subject = "アカウント確認のお願い",
            from = "Example <info@example.com>",
            to = "user@example.org",
            cc = null,
            bcc = null,
            replyTo = "reply@example.com",
            sentDate = "2026-11-29T00:00:00Z",
            internalDate = null,
            receivedDate = null,
            textBody = null,
            htmlBody = html,
            attachments = emptyList(),
            seen = true,
            flagged = false,
            bimiLogoUrl = null,
            authResult = DomainAuthDto(
                true,
                "PASS",
                AuthStatusDto("pass", "mailer.example.com", null, null),
                AuthStatusDto("pass", "example.com", null, null),
                AuthStatusDto("pass", "example.com", null, null),
                null,
                null,
                null
            ),
            rawAllHeaders = rawHeaders,
            fromHeader = null,
            isSpam = false,
            role = null
        )

        val input = service.buildAnalysisInput(detail)
        assertEquals("<bounce@mailer.example.com>", input.returnPath)
        assertEquals("<mailto:unsub@example.com>, <https://example.com/unsub?id=123>", input.listUnsubscribe)
        assertEquals("List-Unsubscribe=One-Click", input.listUnsubscribePost)
        assertFalse(input.hasTextPart)
        assertTrue(input.hasHtmlPart)
        assertTrue(input.hasTrackingPixel)
        assertEquals(1, input.linkCount)
        assertEquals("https://official.example.com/login", input.links[0].text)
        assertEquals("https://phish.evil.example/login", input.links[0].href)
        assertTrue(input.bodyExcerpt.contains("重要なお知らせ"))
    }

    @Test
    fun `analyzeMessage uses cache on second call and skips provider`() {
        val props = AiProperties().apply {
            provider = "gemini"
            apiKey = "dummy-key"
            model = "gemini-2.5-flash"
        }
        val cache = InMemoryAiAnalysisCacheService(Duration.ofDays(1))
        val mailClient = Mockito.mock(MailMessageDetailClient::class.java)
        val auth = AuthenticatedAccount(
            UserAccountSession("default:user@example.org", "default", "user@example.org", "enc", 0L),
            "pass"
        )

        val detail = MailDetailDto(
            uid = 100L,
            folder = "INBOX",
            subject = "テストメール",
            from = "sender@example.com",
            to = "user@example.org",
            cc = null,
            bcc = null,
            replyTo = null,
            sentDate = null,
            internalDate = null,
            receivedDate = null,
            textBody = "これは正規の通知です。",
            htmlBody = null,
            attachments = emptyList(),
            seen = true,
            flagged = false,
            bimiLogoUrl = null,
            authResult = null,
            rawAllHeaders = "",
            fromHeader = null,
            isSpam = false,
            role = null
        )
        Mockito.`when`(
            mailClient.fetchMailDetailByUid(
                MailCredentials.defaultServer("user@example.org", "pass"),
                "INBOX",
                100L
            )
        ).thenReturn(detail)

        val callCount = AtomicInteger(0)
        val fakeProvider = object : AiMailAnalysisProvider {
            override val providerId: String = "gemini"
            override val modelName: String = "gemini-2.5-flash"
            override fun isConfigured(): Boolean = true
            override fun analyze(input: AiMailAnalysisInput): AiMailAnalysisResult {
                callCount.incrementAndGet()
                return AiMailAnalysisResult(
                    phishingScore = 10,
                    phishingRank = "安全",
                    qualityScore = 88,
                    qualityRank = "優良",
                    appliedMode = "モード2：List-Unsubscribeなし",
                    advice = "正規の通知と考えられます。",
                    securityReasons = listOf("不審なリンクなし"),
                    qualityReasons = listOf("簡潔な事務連絡")
                )
            }
        }

        val service = MailAiAnalysisService(props, listOf(fakeProvider), mailClient, cache)
        assertTrue(service.isEnabled())

        val first = service.analyzeMessage(auth, "INBOX", 100L)
        assertFalse(first.cached)
        assertEquals(10, first.phishingScore)
        assertEquals(1, callCount.get())

        val second = service.analyzeMessage(auth, "INBOX", 100L)
        assertTrue(second.cached)
        assertEquals(88, second.qualityScore)
        assertEquals(1, callCount.get())

        val refreshed = service.analyzeMessage(auth, "INBOX", 100L, refresh = true)
        assertFalse(refreshed.cached)
        assertEquals(2, callCount.get())

        val preview = service.previewPrompt(auth, "INBOX", 100L)
        assertEquals(AiPromptConstants.PROMPT_VERSION, preview.promptVersion)
        assertTrue(preview.systemPrompt.contains("フィッシング危険度"))
        assertTrue(preview.userPrompt.contains("テストメール"))
        assertEquals(2, callCount.get())
    }

    @Test
    fun `disabled provider returns false and throws 503`() {
        val props = AiProperties().apply { provider = "none" }
        val cache = InMemoryAiAnalysisCacheService(Duration.ofDays(1))
        val mailClient = Mockito.mock(MailMessageDetailClient::class.java)
        val service = MailAiAnalysisService(props, emptyList(), mailClient, cache)

        assertFalse(service.isEnabled())
        val auth = AuthenticatedAccount(
            UserAccountSession("default:user@example.org", "default", "user@example.org", "enc", 0L),
            "pass"
        )
        val ex = assertThrows(AiAnalysisException::class.java) {
            service.analyzeMessage(auth, "INBOX", 1L)
        }
        assertEquals(503, ex.httpStatus)
    }

    @Test
    fun `gemini response parser clamps scores and parses structured fields`() {
        val props = AiProperties().apply {
            provider = "gemini"
            apiKey = "dummy"
        }
        val provider = GeminiAiMailAnalysisProvider(props, objectMapper)
        val raw = """
            {
              "candidates": [{
                "content": {
                  "parts": [{
                    "text": "{\"phishingScore\":120,\"phishingRank\":\"危険\",\"qualityScore\":-5,\"qualityRank\":\"要改善\",\"appliedMode\":\"モード2：List-Unsubscribeなし\",\"advice\":\"リンクを開かないでください。\",\"securityReasons\":[\"認証失敗\"],\"qualityReasons\":[\"宣伝混入\"]}"
                  }]
                }
              }]
            }
        """.trimIndent()

        val result = provider.parseGeminiResponse(raw)
        assertEquals(100, result.phishingScore)
        assertEquals("危険", result.phishingRank)
        assertEquals(0, result.qualityScore)
        assertEquals("要改善", result.qualityRank)
        assertEquals("モード2：List-Unsubscribeなし", result.appliedMode)
        assertEquals(listOf("認証失敗"), result.securityReasons)
        assertEquals(listOf("宣伝混入"), result.qualityReasons)
    }

    @Test
    fun `cache transferBatch moves entry to new folder and uid without leaving zombie`() {
        val cache = InMemoryAiAnalysisCacheService(Duration.ofDays(1))
        val entry = com.example.mailapp.dto.AiMailAnalysisResponse(
            phishingScore = 5,
            phishingRank = "安全",
            qualityScore = 90,
            qualityRank = "優良",
            appliedMode = "モード1：List-Unsubscribeあり",
            advice = "安全なメルマガです。",
            securityReasons = listOf("認証正常"),
            qualityReasons = listOf("ワンクリック解除対応"),
            provider = "gemini",
            model = "gemini-2.5-flash",
            cached = false,
            analyzedAt = "2026-11-29T00:00:00Z"
        )
        cache.put("default:user", "INBOX", 10L, entry)

        cache.transferBatch("default:user", "INBOX", "Archive", listOf(10L), listOf(55L))

        assertNull(cache.get("default:user", "INBOX", 10L))
        val moved = cache.get("default:user", "Archive", 55L)
        assertEquals(90, moved?.qualityScore)

        val batch = cache.getBatch("default:user", "Archive", listOf(55L, 999L))
        assertEquals(1, batch.size)
        assertEquals(90, batch[55L]?.qualityScore)

        cache.evictFolder("default:user", "Archive")
        assertNull(cache.get("default:user", "Archive", 55L))
    }

    @Test
    fun `vertex ai provider checks projectId configuration`() {
        val emptyProps = AiProperties().apply { provider = "vertex-ai" }
        val emptyProvider = VertexAiMailAnalysisProvider(emptyProps, objectMapper)
        assertFalse(emptyProvider.isConfigured())

        val configuredProps = AiProperties().apply {
            provider = "vertex-ai"
            vertex.projectId = "test-gcp-project"
            vertex.location = "global"
        }
        val configuredProvider = VertexAiMailAnalysisProvider(configuredProps, objectMapper)
        assertTrue(configuredProvider.isConfigured())
        assertEquals("vertex-ai", configuredProvider.providerId)
    }
}

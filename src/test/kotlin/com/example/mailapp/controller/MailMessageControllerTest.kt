package com.example.mailapp.controller

import com.example.mailapp.client.MailBusyException
import com.example.mailapp.client.MailCredentials
import com.example.mailapp.client.MailFolderClient
import com.example.mailapp.client.MailMessageCommandClient
import com.example.mailapp.client.MailMessageDetailClient
import com.example.mailapp.client.MailMessageQueryClient
import com.example.mailapp.client.MailPageQuery
import com.example.mailapp.config.ImapProperties
import com.example.mailapp.config.SecurityConfig
import com.example.mailapp.config.WebConfig
import com.example.mailapp.dto.AttachmentStream
import com.example.mailapp.dto.AuthStatusDto
import com.example.mailapp.dto.DispatchOptions
import com.example.mailapp.dto.DispatchResultDto
import com.example.mailapp.dto.DomainAuthDto
import com.example.mailapp.dto.FromHeaderDto
import com.example.mailapp.dto.MailDetailDto
import com.example.mailapp.dto.MailPageDto
import com.example.mailapp.dto.MailSummaryDto
import com.example.mailapp.dto.MoveResultDto
import com.example.mailapp.security.CurrentMailAccountArgumentResolver
import com.example.mailapp.security.SessionAccountResolver
import org.hamcrest.Matchers
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.request
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

@WebMvcTest(MailMessageController::class)
@Import(SecurityConfig::class, WebConfig::class, SessionAccountResolver::class, CurrentMailAccountArgumentResolver::class)
internal class MailMessageControllerTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockitoBean
    private lateinit var imapProperties: ImapProperties

    @MockitoBean
    private lateinit var mailQueryClient: MailMessageQueryClient

    @MockitoBean
    private lateinit var mailDetailClient: MailMessageDetailClient

    @MockitoBean
    private lateinit var mailCommandClient: MailMessageCommandClient

    @MockitoBean
    private lateinit var mailFolderClient: MailFolderClient

    private lateinit var loggedInSession: MockHttpSession
    private val defaultCreds = MailCredentials.defaultServer("testuser@example.com", "testpass123")

    @BeforeEach
    fun setUp() {
        loggedInSession = MockHttpSession()
        loggedInSession.setAttribute(SessionAccountResolver.SESSION_USER, "testuser@example.com")
        loggedInSession.setAttribute(SessionAccountResolver.SESSION_PASS, "testpass123")

        `when`(imapProperties.fetchSize).thenReturn(50)
    }

    @Test
    @DisplayName("GET /api/messages - メール一覧ページネーションを正しく返却する")
    fun testGetEmailsSuccess() {
        val summary = MailSummaryDto(
            1001L,
            "Test Subject",
            "Sender <sender@example.com>",
            "2026/11/04 12:00",
            false,
            true,
            null,
            "PASS",
            "example.com",
            "recipient@example.com",
            FromHeaderDto("Sender", "sender@example.com", "example.com", "Sender <sender@example.com>"),
            null
        )
        val pageDto = MailPageDto(listOf(summary), 1, 50, 100, 2, false, true, 100, 10)
        val expectedQuery = MailPageQuery(folderName = "INBOX", page = 1, size = 50)

        `when`(mailQueryClient.fetchMailPage(defaultCreds, expectedQuery)).thenReturn(pageDto)

        mockMvc.perform(
            get("/api/messages")
                .session(loggedInSession)
                .param("folder", "INBOX")
                .param("page", "1")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.page").value(1))
            .andExpect(jsonPath("$.totalMessages").value(100))
            .andExpect(jsonPath("$.emails[0].uid").value(1001))
            .andExpect(jsonPath("$.emails[0].subject").value("Test Subject"))
    }

    @Test
    @DisplayName("GET /api/messages - folder未指定時は 400 Bad Request を返却する")
    fun testGetEmailsMissingFolder() {
        mockMvc.perform(get("/api/messages").session(loggedInSession))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value("フォルダー名(folder)の指定が必要です"))
    }

    @Test
    @DisplayName("GET /api/messages/{uid} - メール詳細を正しく返却する")
    fun testGetEmailDetailSuccess() {
        val fromHeader = FromHeaderDto("Sender", "sender@example.com", "example.com", "Sender <sender@example.com>")
        val authDto = DomainAuthDto(
            true,
            "PASS",
            AuthStatusDto("pass", "example.com", "pass"),
            AuthStatusDto("pass", "example.com", "pass"),
            AuthStatusDto("pass", "example.com", "pass"),
            null,
            "example.com",
            "Authentication-Results: example.com; dmarc=pass"
        )
        val detail = MailDetailDto(
            1001L,
            "INBOX",
            "Test Subject",
            "Sender <sender@example.com>",
            "recipient@example.com",
            "cc@example.com",
            "bcc@example.com",
            null,
            "2026/11/04 12:00",
            "2026/11/04 12:00",
            "2026/11/04 12:00",
            "Hello World",
            "<p>Hello World</p>",
            emptyList(),
            true,
            false,
            null,
            authDto,
            "From: Sender...\nSubject: Test Subject\n",
            fromHeader
        )

        var sentBeforeClosing = false
        `when`(mailDetailClient.fetchMailDetailByUid(eq(defaultCreds), eq("INBOX"), eq(1001L), any())).thenAnswer {
            it.getArgument<(MailDetailDto) -> Unit>(3)(detail)
            // ここはフォルダーを閉じる前にあたる。この時点で送信済みであること
            sentBeforeClosing = (RequestContextHolder.currentRequestAttributes() as ServletRequestAttributes).response!!.isCommitted
        }

        mockMvc.perform(
            get("/api/messages/1001")
                .session(loggedInSession)
                .param("folder", "INBOX")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.uid").value(1001))
            .andExpect(jsonPath("$.subject").value("Test Subject"))
            .andExpect(jsonPath("$.cc").value("cc@example.com"))
            .andExpect(jsonPath("$.bcc").value("bcc@example.com"))
            .andExpect(jsonPath("$.htmlBody").value("<p>Hello World</p>"))
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            // 画面は最初の改行までを JSON として読むため、改行は末尾の 1 つだけであること
            .andExpect(content().string(Matchers.matchesRegex("[^\\r\\n]+\\n")))
        assertTrue(sentBeforeClosing)
    }

    @Test
    @DisplayName("GET /api/messages/{uid} - 取得に失敗した場合は従来どおり HTTP ステータスと JSON でエラーを返却する")
    fun testGetEmailDetailError() {
        `when`(mailDetailClient.fetchMailDetailByUid(eq(defaultCreds), eq("INBOX"), eq(1001L), any()))
            .thenThrow(MailBusyException("接続が混雑しています"))

        mockMvc.perform(get("/api/messages/1001").session(loggedInSession).param("folder", "INBOX"))
            .andExpect(status().isServiceUnavailable)
            .andExpect(jsonPath("$.error").value("接続が混雑しています"))
    }

    @Test
    @DisplayName("GET /api/messages/{uid} - folder未指定時は 400 Bad Request を返却する")
    fun testGetEmailDetailMissingFolder() {
        mockMvc.perform(get("/api/messages/1001").session(loggedInSession))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value("フォルダー名(folder)の指定が必要です"))
    }

    @Test
    @DisplayName("GET /api/messages/{uid}/attachments/{index} - 添付ファイルをダウンロードできる")
    fun testDownloadAttachmentSuccess() {
        val pdfBytes = "%PDF-1.4 dummy content".toByteArray(StandardCharsets.UTF_8)
        val attachmentStream = AttachmentStream("見積書.pdf", "application/pdf", ByteArrayInputStream(pdfBytes))

        `when`(mailDetailClient.openAttachmentStream(defaultCreds, "INBOX", 1001L, 0)).thenReturn(attachmentStream)

        mockMvc.perform(
            get("/api/messages/1001/attachments/0")
                .session(loggedInSession)
                .param("folder", "INBOX")
        )
            .andExpect(status().isOk)
            .andExpect(content().contentType(MediaType.APPLICATION_PDF))
            .andExpect(header().string("Content-Disposition", Matchers.containsString("filename")))
            .andExpect(content().bytes(pdfBytes))
    }

    @Test
    @DisplayName("GET /api/messages/{uid}/attachments/{index} - 未認証時は401")
    fun testDownloadAttachmentUnauthorized() {
        mockMvc.perform(get("/api/messages/1001/attachments/0").param("folder", "INBOX"))
            .andExpect(status().isUnauthorized)
    }

    @Test
    @DisplayName("GET /api/messages/{uid}/attachments/{index} - 添付ファイルが存在しない場合は404")
    fun testDownloadAttachmentNotFound() {
        `when`(mailDetailClient.openAttachmentStream(defaultCreds, "INBOX", 1001L, 99)).thenReturn(null)

        mockMvc.perform(
            get("/api/messages/1001/attachments/99")
                .session(loggedInSession)
                .param("folder", "INBOX")
        )
            .andExpect(status().isNotFound)
    }

    @Test
    @DisplayName("GET /api/messages/stream - 未ログイン時は 401 Unauthorized JSON を返却する")
    fun testStreamEmailsUnauthorized() {
        mockMvc.perform(get("/api/messages/stream"))
            .andExpect(status().isUnauthorized)
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
            .andExpect(jsonPath("$.error").value("ログインが必要です"))
    }

    @Test
    @DisplayName("GET /api/messages/stream - ログイン時は非同期 SSE ストリームが開始される")
    fun testStreamEmailsSuccess() {
        mockMvc.perform(
            get("/api/messages/stream")
                .session(loggedInSession)
                .param("folder", "INBOX")
        )
            .andExpect(request().asyncStarted())
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-cache, no-transform"))
            .andExpect(header().string("X-Accel-Buffering", "no"))
    }

    @Test
    @DisplayName("POST /api/messages/stream - ログイン時は POST でも非同期 SSE ストリームが開始される")
    fun testStreamEmailsPostSuccess() {
        mockMvc.perform(
            post("/api/messages/stream")
                .session(loggedInSession)
                .param("folder", "INBOX")
        )
            .andExpect(request().asyncStarted())
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-cache, no-transform"))
            .andExpect(header().string("X-Accel-Buffering", "no"))
    }

    @Test
    @DisplayName("POST /api/messages/batch-flagged - 未ログイン時は 401 Unauthorized を返却する")
    fun testBatchFlagMessagesUnauthorized() {
        mockMvc.perform(
            post("/api/messages/batch-flagged")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"folder": "INBOX", "uids": [123], "flagged": true}""")
        )
            .andExpect(status().isUnauthorized)
    }

    @Test
    @DisplayName("POST /api/messages/batch-flagged - ログイン時はフラグを一括更新して 200 OK を返却する")
    fun testBatchFlagMessagesSuccess() {
        `when`(mailCommandClient.setMessagesFlagged(defaultCreds, "INBOX", listOf(123L, 456L), true))
            .thenReturn(true)

        mockMvc.perform(
            post("/api/messages/batch-flagged")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"folder": "INBOX", "uids": [123, 456], "flagged": true}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.count").value(2))
            .andExpect(jsonPath("$.flagged").value(true))
    }

    @Test
    @DisplayName("POST /api/messages/batch-flagged - folder未指定時は 400 Bad Request を返却する")
    fun testBatchFlagMessagesMissingFolder() {
        mockMvc.perform(
            post("/api/messages/batch-flagged")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"uids": [123], "flagged": true}""")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value("フォルダー名(folder)の指定が必要です"))
    }

    @Test
    @DisplayName("POST /api/messages/batch-seen - 未ログイン時は 401 Unauthorized を返却する")
    fun testBatchSeenMessagesUnauthorized() {
        mockMvc.perform(
            post("/api/messages/batch-seen")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"folder": "INBOX", "uids": [123], "seen": true}""")
        )
            .andExpect(status().isUnauthorized)
            .andExpect(jsonPath("$.error").value("ログインが必要です"))
    }

    @Test
    @DisplayName("POST /api/messages/batch-seen - ログイン時は既読フラグを一括更新して 200 OK を返却する")
    fun testBatchSeenMessagesSuccess() {
        `when`(mailCommandClient.setMessagesSeen(defaultCreds, "INBOX", listOf(123L, 456L), true))
            .thenReturn(true)

        mockMvc.perform(
            post("/api/messages/batch-seen")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"folder": "INBOX", "uids": [123, 456], "seen": true}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.count").value(2))
            .andExpect(jsonPath("$.seen").value(true))
    }

    @Test
    @DisplayName("POST /api/messages/batch-seen - 未読への一括更新（seen=false）も正常に処理する")
    fun testBatchUnseenMessagesSuccess() {
        `when`(mailCommandClient.setMessagesSeen(defaultCreds, "INBOX", listOf(123L), false))
            .thenReturn(false)

        mockMvc.perform(
            post("/api/messages/batch-seen")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"folder": "INBOX", "uids": [123], "seen": false}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.count").value(1))
            .andExpect(jsonPath("$.seen").value(false))
    }

    @Test
    @DisplayName("POST /api/messages/batch-seen - フォルダー全件の既読一括更新（all=true）も正常に処理する")
    fun testBatchSeenAllMessagesSuccess() {
        `when`(mailCommandClient.setFolderMessagesSeen(defaultCreds, "INBOX", true))
            .thenReturn(true)

        mockMvc.perform(
            post("/api/messages/batch-seen")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"folder": "INBOX", "all": true, "seen": true}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.all").value(true))
            .andExpect(jsonPath("$.seen").value(true))
    }

    @Test
    @DisplayName("POST /api/messages/batch-seen - folder未指定時は 400 Bad Request を返却する")
    fun testBatchSeenMessagesMissingFolder() {
        mockMvc.perform(
            post("/api/messages/batch-seen")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"uids": [123], "seen": true}""")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value("フォルダー名(folder)の指定が必要です"))
    }

    @Test
    @DisplayName("POST /api/messages/batch-seen - uids未指定時は 400 Bad Request を返却する")
    fun testBatchSeenMessagesMissingUids() {
        mockMvc.perform(
            post("/api/messages/batch-seen")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"folder": "INBOX"}""")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value("更新対象のメールUID(uids)を指定してください"))
    }

    @Test
    @DisplayName("POST /api/messages/batch-delete - 未ログイン時は 401 Unauthorized を返却する")
    fun testBatchDeleteMessagesUnauthorized() {
        mockMvc.perform(
            post("/api/messages/batch-delete")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"folder": "INBOX", "uids": [123]}""")
        )
            .andExpect(status().isUnauthorized)
            .andExpect(jsonPath("$.error").value("ログインが必要です"))
    }

    @Test
    @DisplayName("POST /api/messages/batch-delete - folder未指定時は 400 Bad Request を返却する")
    fun testBatchDeleteMessagesMissingFolder() {
        mockMvc.perform(
            post("/api/messages/batch-delete")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"uids": [123]}""")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value("フォルダー名(folder)の指定が必要です"))
    }

    @Test
    @DisplayName("POST /api/messages/batch-delete - uids未指定時は 400 Bad Request を返却する")
    fun testBatchDeleteMessagesMissingUids() {
        mockMvc.perform(
            post("/api/messages/batch-delete")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"folder": "INBOX", "uids": []}""")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value("削除対象のメールUID(uids)を指定してください"))
    }

    @Test
    @DisplayName("POST /api/messages/batch-delete - 単一メールの削除（uids: [123]）も正常に処理して 200 OK を返却する")
    fun testBatchDeleteSingleMessageSuccess() {
        `when`(mailCommandClient.deleteMessages(defaultCreds, "INBOX", listOf(123L))).thenReturn(true)

        mockMvc.perform(
            post("/api/messages/batch-delete")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"folder": "INBOX", "uids": [123]}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.count").value(1))
    }

    @Test
    @DisplayName("POST /api/messages/batch-delete - 複数メールの一括削除も正常に処理して 200 OK を返却する")
    fun testBatchDeleteMessagesSuccess() {
        `when`(mailCommandClient.deleteMessages(defaultCreds, "INBOX", listOf(123L, 456L))).thenReturn(true)

        mockMvc.perform(
            post("/api/messages/batch-delete")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"folder": "INBOX", "uids": [123, 456]}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.count").value(2))
    }

    @Test
    @DisplayName("POST /api/messages/batch-move - ログイン時は複数メールを一括移動して 200 OK を返却する")
    fun testBatchMoveMessagesSuccess() {
        `when`(mailCommandClient.moveMessagesWithResult(defaultCreds, "INBOX", "Archive", listOf(123L, 456L)))
            .thenReturn(MoveResultDto(true, 2, "Archive", emptyList()))

        mockMvc.perform(
            post("/api/messages/batch-move")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"folder": "INBOX", "targetFolder": "Archive", "uids": [123, 456]}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.count").value(2))
            .andExpect(jsonPath("$.targetFolder").value("Archive"))
    }

    @Test
    @DisplayName("POST /api/messages/batch-dispatch - ログイン時はメールを振り分けして結果を返却する")
    fun testBatchDispatchMessagesSuccess() {
        val result = DispatchResultDto(
            true,
            2,
            1,
            1,
            mapOf("Archive" to 1),
            listOf(
                DispatchResultDto.DispatchItemResult(101L, "Archive", "MOVED"),
                DispatchResultDto.DispatchItemResult(102L, "INBOX", "SKIPPED")
            )
        )
        `when`(mailCommandClient.dispatchMessages(defaultCreds, "INBOX", listOf(101L, 102L), DispatchOptions(includeFlagged = true)))
            .thenReturn(result)

        mockMvc.perform(
            post("/api/messages/batch-dispatch")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"folder": "INBOX", "uids": [101, 102], "includeFlagged": true}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.totalProcessed").value(2))
            .andExpect(jsonPath("$.movedCount").value(1))
            .andExpect(jsonPath("$.skippedCount").value(1))
            .andExpect(jsonPath("$.destinations.Archive").value(1))
            .andExpect(jsonPath("$.results[0].uid").value(101))
            .andExpect(jsonPath("$.results[0].status").value("MOVED"))
            .andExpect(jsonPath("$.results[1].uid").value(102))
            .andExpect(jsonPath("$.results[1].status").value("SKIPPED"))
    }

    @Test
    @DisplayName("GET /api/messages/uids - ログイン時はフォルダー内の全UID一覧を返却する")
    fun getFolderUids_loggedIn_returnsUids() {
        `when`(mailFolderClient.fetchFolderUids(defaultCreds, "INBOX")).thenReturn(listOf(101L, 102L, 103L))

        mockMvc.perform(
            get("/api/messages/uids")
                .param("folder", "INBOX")
                .session(loggedInSession)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.uids[0]").value(101))
            .andExpect(jsonPath("$.uids[1]").value(102))
            .andExpect(jsonPath("$.uids[2]").value(103))
    }

    @Test
    @DisplayName("削除・移動・振り分け API - UID が 101 件の場合は 400 Bad Request を返却しサービスを呼び出さない")
    fun testBatchEndpointsRejectMoreThanMaxUids() {
        val overLimitUids = (1L..101L).toList()
        val uidsJson = overLimitUids.joinToString(",")

        val requests = listOf(
            post("/api/messages/batch-delete")
                .content("""{"folder": "INBOX", "uids": [$uidsJson]}"""),
            post("/api/messages/batch-move")
                .content("""{"folder": "INBOX", "targetFolder": "Archive", "uids": [$uidsJson]}"""),
            post("/api/messages/batch-dispatch")
                .content("""{"folder": "INBOX", "uids": [$uidsJson]}""")
        )

        for (req in requests) {
            mockMvc.perform(
                req.session(loggedInSession)
                    .contentType(MediaType.APPLICATION_JSON)
            )
                .andExpect(status().isBadRequest)
                .andExpect(jsonPath("$.error").value(Matchers.containsString("最大100件")))
        }
        verifyNoInteractions(mailCommandClient)
    }

    @Test
    @DisplayName("POST /api/messages/batch-delete - UID が上限ちょうど 100 件の場合は 200 OK を返却する")
    fun testBatchDeleteMaxBoundaryAllowed() {
        val exactLimitUids = (1L..100L).toList()
        `when`(mailCommandClient.deleteMessages(defaultCreds, "INBOX", exactLimitUids)).thenReturn(true)

        mockMvc.perform(
            post("/api/messages/batch-delete")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"folder": "INBOX", "uids": [${exactLimitUids.joinToString(",")}]}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.count").value(100))
    }

    @Test
    @DisplayName("既読・フラグ API - 既定 fetchSize(50) では 500 件まで許可する")
    fun testFlagBatchEndpointsAllowMax500WithDefaultFetchSize() {
        val exactLimitUids = (1L..500L).toList()
        val uidsJson = exactLimitUids.joinToString(",")
        `when`(mailCommandClient.setMessagesFlagged(defaultCreds, "INBOX", exactLimitUids, true)).thenReturn(true)
        `when`(mailCommandClient.setMessagesSeen(defaultCreds, "INBOX", exactLimitUids, true)).thenReturn(true)

        mockMvc.perform(
            post("/api/messages/batch-flagged")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"folder": "INBOX", "uids": [$uidsJson], "flagged": true}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.count").value(500))

        mockMvc.perform(
            post("/api/messages/batch-seen")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"folder": "INBOX", "uids": [$uidsJson], "seen": true}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.count").value(500))
    }

    @Test
    @DisplayName("既読・フラグ API - 既定 fetchSize(50) で 501 件の場合は 400 Bad Request を返却しサービスを呼び出さない")
    fun testFlagBatchEndpointsReject501WithDefaultFetchSize() {
        val overLimitUids = (1L..501L).toList()
        val uidsJson = overLimitUids.joinToString(",")

        val requests = listOf(
            post("/api/messages/batch-flagged")
                .content("""{"folder": "INBOX", "uids": [$uidsJson], "flagged": true}"""),
            post("/api/messages/batch-seen")
                .content("""{"folder": "INBOX", "uids": [$uidsJson], "seen": true}""")
        )

        for (req in requests) {
            mockMvc.perform(
                req.session(loggedInSession)
                    .contentType(MediaType.APPLICATION_JSON)
            )
                .andExpect(status().isBadRequest)
                .andExpect(jsonPath("$.error").value(Matchers.containsString("最大500件")))
        }
        verifyNoInteractions(mailCommandClient)
    }

    @Test
    @DisplayName("既読・フラグ API - fetchSize=600 の場合は 600 件まで許可し 601 件を 400 で拒否する")
    fun testFlagBatchEndpointsRespectLargerFetchSize() {
        `when`(imapProperties.fetchSize).thenReturn(600)
        val exactLimitUids = (1L..600L).toList()
        val exactUidsJson = exactLimitUids.joinToString(",")
        `when`(mailCommandClient.setMessagesFlagged(defaultCreds, "INBOX", exactLimitUids, true)).thenReturn(true)
        `when`(mailCommandClient.setMessagesSeen(defaultCreds, "INBOX", exactLimitUids, true)).thenReturn(true)

        mockMvc.perform(
            post("/api/messages/batch-flagged")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"folder": "INBOX", "uids": [$exactUidsJson], "flagged": true}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.count").value(600))

        mockMvc.perform(
            post("/api/messages/batch-seen")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"folder": "INBOX", "uids": [$exactUidsJson], "seen": true}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.count").value(600))
    }

    @Test
    @DisplayName("既読・フラグ API - fetchSize=600 で 601 件の場合は 400 で拒否しサービスを呼び出さない")
    fun testFlagBatchEndpointsReject601WithLargerFetchSize() {
        `when`(imapProperties.fetchSize).thenReturn(600)
        val overUidsJson = (1L..601L).joinToString(",")
        mockMvc.perform(
            post("/api/messages/batch-flagged")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"folder": "INBOX", "uids": [$overUidsJson], "flagged": true}""")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value(Matchers.containsString("最大600件")))

        mockMvc.perform(
            post("/api/messages/batch-seen")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"folder": "INBOX", "uids": [$overUidsJson], "seen": true}""")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value(Matchers.containsString("最大600件")))

        verifyNoInteractions(mailCommandClient)
    }

    private fun <T> any(): T = Mockito.any()

    private fun <T> eq(value: T): T = Mockito.eq(value) ?: value
}

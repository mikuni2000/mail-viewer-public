package com.example.mailapp.controller

import com.example.mailapp.client.MailAuthenticationException
import com.example.mailapp.client.MailClient
import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.AttachmentStream
import com.example.mailapp.dto.AuthStatusDto
import com.example.mailapp.dto.DispatchResultDto
import com.example.mailapp.dto.DomainAuthDto
import com.example.mailapp.dto.DomainInfoDto
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.FolderRole
import com.example.mailapp.dto.FromHeaderDto
import com.example.mailapp.dto.MailDetailDto
import com.example.mailapp.dto.MailPageDto
import com.example.mailapp.dto.MailSummaryDto
import com.example.mailapp.dto.MoveResultDto
import com.example.mailapp.dto.UserAccountSession
import com.example.mailapp.service.RdapService
import com.example.mailapp.service.cache.HeaderCacheService
import org.hamcrest.Matchers
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.doNothing
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.request
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

@WebMvcTest(MailController::class)
internal class MailControllerTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockitoBean
    private lateinit var imapProperties: ImapProperties

    @MockitoBean
    private lateinit var mailService: MailClient

    @MockitoBean
    private lateinit var rdapService: RdapService

    @MockitoBean
    private lateinit var headerCacheService: HeaderCacheService

    private lateinit var loggedInSession: MockHttpSession

    private fun <T> eqNonNull(value: T): T {
        eq(value)
        return value
    }

    @BeforeEach
    fun setUp() {
        loggedInSession = MockHttpSession()
        loggedInSession.setAttribute(MailController.SESSION_USER, "testuser@example.com")
        loggedInSession.setAttribute("AUTH_PASS", "testpass123")

        `when`(imapProperties.host).thenReturn("imap.example.com")
        `when`(imapProperties.port).thenReturn(993)
        `when`(imapProperties.isSslEnable).thenReturn(true)
        `when`(imapProperties.defaultFolder).thenReturn("INBOX")
    }

    @Test
    @DisplayName("GET /api/status - 未ログイン時は loggedIn: false を返却する")
    fun testGetStatusNotLoggedIn() {
        mockMvc.perform(get("/api/status"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.loggedIn").value(false))
    }

    @Test
    @DisplayName("GET /api/status - ログイン時は loggedIn: true とユーザー名を返却する")
    fun testGetStatusLoggedIn() {
        mockMvc.perform(get("/api/status").session(loggedInSession))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.loggedIn").value(true))
            .andExpect(jsonPath("$.username").value("testuser@example.com"))
    }

    @Test
    @DisplayName("POST /api/login - ユーザー名またはパスワードが空の場合は 400 Bad Request を返却する")
    fun testLoginValidationEmpty() {
        mockMvc.perform(
            post("/api/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"\", \"password\":\"\"}")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value("ユーザー名とパスワードを入力してください"))
    }

    @Test
    @DisplayName("POST /api/login - 認証成功時は 200 OK とユーザー名を返却する")
    fun testLoginSuccess() {
        `when`(mailService.testConnection("user@example.com", "validPass")).thenReturn(true)

        mockMvc.perform(
            post("/api/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"user@example.com\", \"password\":\"validPass\"}")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.username").value("user@example.com"))
    }

    @Test
    @DisplayName("POST /api/login - 認証失敗時は 401 Unauthorized を返却する")
    fun testLoginAuthFailed() {
        `when`(mailService.testConnection("user@example.com", "wrongPass"))
            .thenThrow(MailAuthenticationException("[AUTHENTICATIONFAILED] Invalid credentials"))

        mockMvc.perform(
            post("/api/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"user@example.com\", \"password\":\"wrongPass\"}")
        )
            .andExpect(status().isUnauthorized)
            .andExpect(jsonPath("$.error").exists())
    }

    @Test
    @DisplayName("POST /api/login - 認証失敗が上限回数に達したら 429 Too Many Requests と Retry-After を返却する")
    fun testLoginRateLimited() {
        `when`(mailService.testConnection("victim@example.com", "wrongPass"))
            .thenThrow(MailAuthenticationException("[AUTHENTICATIONFAILED] Invalid credentials"))

        for (i in 0 until 5) {
            mockMvc.perform(
                post("/api/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"username\":\"victim@example.com\", \"password\":\"wrongPass\"}")
            )
                .andExpect(status().isUnauthorized)
        }
        mockMvc.perform(
            post("/api/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"victim@example.com\", \"password\":\"wrongPass\"}")
        )
            .andExpect(status().isTooManyRequests)
            .andExpect(header().exists("Retry-After"))
            .andExpect(jsonPath("$.error").exists())
    }

    @Test
    @DisplayName("POST /api/logout - セッション破棄を行う（完全ステートレス設計のため接続プール解放は不要、ヘッダーキャッシュは維持）")
    fun testLogout() {
        mockMvc.perform(post("/api/logout").session(loggedInSession))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))

        verify(headerCacheService, never()).evictUser(anyString())
    }

    @Test
    @DisplayName("GET /api/folders - 未ログイン時は 401 を返却する")
    fun testGetFoldersUnauthorized() {
        mockMvc.perform(get("/api/folders"))
            .andExpect(status().isUnauthorized)
    }

    @Test
    @DisplayName("GET /api/folders - ログイン時はフォルダー一覧を各role付きで返却する")
    fun testGetFoldersSuccess() {
        val folderList = listOf(
            FolderDto("INBOX", "INBOX", true, FolderRole.INBOX),
            FolderDto("Sent", "Sent", true, FolderRole.SENT),
            FolderDto("Trash", "Trash", true, FolderRole.TRASH),
            FolderDto("Drafts", "Drafts", true, FolderRole.DRAFTS),
            FolderDto("Junk", "Junk", true, FolderRole.JUNK),
            FolderDto("Archive", "Archive", true, FolderRole.ARCHIVE),
            FolderDto("CustomWork", "CustomWork", true, FolderRole.OTHER)
        )
        `when`(mailService.fetchFolders("testuser@example.com", "testpass123")).thenReturn(folderList)

        mockMvc.perform(get("/api/folders").session(loggedInSession))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].fullName").value("INBOX"))
            .andExpect(jsonPath("$[0].role").value("INBOX"))
            .andExpect(jsonPath("$[1].fullName").value("Sent"))
            .andExpect(jsonPath("$[1].role").value("SENT"))
            .andExpect(jsonPath("$[2].role").value("TRASH"))
            .andExpect(jsonPath("$[3].role").value("DRAFTS"))
            .andExpect(jsonPath("$[4].role").value("JUNK"))
            .andExpect(jsonPath("$[5].role").value("ARCHIVE"))
            .andExpect(jsonPath("$[6].role").value("OTHER"))
    }

    @Test
    @DisplayName("GET /api/folders/counts - ログイン時は通数情報およびrole付きフォルダー一覧を返却する")
    fun testGetFolderCountsSuccess() {
        val folderList = listOf(
            FolderDto("INBOX", "INBOX", true, 125, 3, null, FolderRole.INBOX),
            FolderDto("Sent", "Sent", true, 42, 0, null, FolderRole.SENT)
        )
        `when`(mailService.fetchFolderCounts("testuser@example.com", "testpass123")).thenReturn(folderList)

        mockMvc.perform(get("/api/folders/counts").session(loggedInSession))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].fullName").value("INBOX"))
            .andExpect(jsonPath("$[0].role").value("INBOX"))
            .andExpect(jsonPath("$[0].messageCount").value(125))
            .andExpect(jsonPath("$[0].unreadCount").value(3))
            .andExpect(jsonPath("$[1].fullName").value("Sent"))
            .andExpect(jsonPath("$[1].role").value("SENT"))
    }

    @Test
    @DisplayName("POST /api/folders - 新規フォルダー作成成功")
    fun testCreateFolderSuccess() {
        doNothing().`when`(mailService).createFolder("testuser@example.com", "testpass123", "Work")

        mockMvc.perform(
            post("/api/folders")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Work\"}")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.name").value("Work"))
    }

    @Test
    @DisplayName("POST /api/folders - 不正なフォルダー名指定時は400")
    fun testCreateFolderBadRequest() {
        doThrow(IllegalArgumentException("システム予約フォルダー名 [INBOX] は指定できません"))
            .`when`(mailService).createFolder("testuser@example.com", "testpass123", "INBOX")

        mockMvc.perform(
            post("/api/folders")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"INBOX\"}")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value(Matchers.containsString("システム予約フォルダー名")))
    }

    @Test
    @DisplayName("POST /api/folders/rename - フォルダー名前変更成功")
    fun testRenameFolderSuccess() {
        doNothing().`when`(mailService).renameFolder("testuser@example.com", "testpass123", "OldWork", "NewWork")

        mockMvc.perform(
            post("/api/folders/rename")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"oldName\": \"OldWork\", \"newName\": \"NewWork\"}")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.oldName").value("OldWork"))
            .andExpect(jsonPath("$.newName").value("NewWork"))
    }

    @Test
    @DisplayName("DELETE /api/folders - フォルダー削除成功")
    fun testDeleteFolderSuccess() {
        doNothing().`when`(mailService).deleteFolder("testuser@example.com", "testpass123", "OldWork")

        mockMvc.perform(
            delete("/api/folders")
                .session(loggedInSession)
                .param("folder", "OldWork")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.folder").value("OldWork"))
    }

    @Test
    @DisplayName("DELETE /api/folders - 中にメールが残っている場合は409 Conflict")
    fun testDeleteFolderConflictWhenNotEmpty() {
        doThrow(IllegalStateException("フォルダー内にメールが存在するため削除できません（5件）。先にメールを移動または削除してください。"))
            .`when`(mailService).deleteFolder("testuser@example.com", "testpass123", "NotEmptyFolder")

        mockMvc.perform(
            delete("/api/folders")
                .session(loggedInSession)
                .param("folder", "NotEmptyFolder")
        )
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.error").value(Matchers.containsString("メールが存在するため削除できません")))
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
        val pageDto = MailPageDto(
            listOf(summary),
            1,
            50,
            100,
            2,
            false,
            true,
            100,
            10
        )

        `when`(
            mailService.fetchMailPage(
                eqNonNull("testuser@example.com"),
                eqNonNull("testpass123"),
                anyString(),
                eqNonNull(1),
                org.mockito.ArgumentMatchers.anyInt(),
                eqNonNull(false),
                any(),
                any(),
                any(),
                eqNonNull(0),
                any(),
                any()
            )
        ).thenReturn(pageDto)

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
        mockMvc.perform(
            get("/api/messages")
                .session(loggedInSession)
        )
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

        `when`(mailService.fetchMailDetailByUid(eqNonNull("testuser@example.com"), eqNonNull("testpass123"), anyString(), eqNonNull(1001L)))
            .thenReturn(detail)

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
    }

    @Test
    @DisplayName("GET /api/messages/{uid}/attachments/{index} - 添付ファイルをダウンロードできる")
    fun testDownloadAttachmentSuccess() {
        val pdfBytes = "%PDF-1.4 dummy content".toByteArray(StandardCharsets.UTF_8)
        val attachmentStream = AttachmentStream(
            "見積書.pdf",
            "application/pdf",
            ByteArrayInputStream(pdfBytes)
        )

        `when`(mailService.openAttachmentStream(eqNonNull("testuser@example.com"), eqNonNull("testpass123"), eqNonNull("INBOX"), eqNonNull(1001L), eqNonNull(0)))
            .thenReturn(attachmentStream)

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
        mockMvc.perform(
            get("/api/messages/1001/attachments/0")
                .param("folder", "INBOX")
        )
            .andExpect(status().isUnauthorized)
    }

    @Test
    @DisplayName("GET /api/messages/{uid}/attachments/{index} - 添付ファイルが存在しない場合は404")
    fun testDownloadAttachmentNotFound() {
        `when`(mailService.fetchAttachment(eqNonNull("testuser@example.com"), eqNonNull("testpass123"), eqNonNull("INBOX"), eqNonNull(1001L), eqNonNull(99)))
            .thenReturn(null)

        mockMvc.perform(
            get("/api/messages/1001/attachments/99")
                .session(loggedInSession)
                .param("folder", "INBOX")
        )
            .andExpect(status().isNotFound)
    }

    @Test
    @DisplayName("GET /api/domain-info - ドメイン登録日情報を返却する")
    fun testGetDomainInfoSuccess() {
        val domainInfo = DomainInfoDto(
            "example.com",
            "example.com",
            "1995-08-14",
            11400L,
            false,
            "ICANN",
            null
        )

        `when`(rdapService.lookupDomain("example.com")).thenReturn(domainInfo)

        mockMvc.perform(
            get("/api/domain-info")
                .session(loggedInSession)
                .param("domain", "example.com")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.domain").value("example.com"))
            .andExpect(jsonPath("$.registrationDate").value("1995-08-14"))
            .andExpect(jsonPath("$.isNewlyRegistered").value(false))
    }

    @Test
    @DisplayName("GET /api/messages/stream - 未ログイン時は asyncStarted または error イベントを返却する")
    fun testStreamEmailsUnauthorized() {
        mockMvc.perform(get("/api/messages/stream"))
            .andExpect(request().asyncStarted())
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-cache, no-transform"))
            .andExpect(header().string("X-Accel-Buffering", "no"))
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
                .content("{\"folder\": \"INBOX\", \"uids\": [123], \"flagged\": true}")
        )
            .andExpect(status().isUnauthorized)
    }

    @Test
    @DisplayName("POST /api/messages/batch-flagged - ログイン時はフラグを一括更新して 200 OK を返却する")
    fun testBatchFlagMessagesSuccess() {
        `when`(mailService.setMessagesFlagged("testuser@example.com", "testpass123", "INBOX", listOf(123L, 456L), true))
            .thenReturn(true)

        mockMvc.perform(
            post("/api/messages/batch-flagged")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"folder\": \"INBOX\", \"uids\": [123, 456], \"flagged\": true}")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.count").value(2))
            .andExpect(jsonPath("$.flagged").value(true))
    }

    @Test
    @DisplayName("POST /api/messages/batch-seen - 未ログイン時は 401 Unauthorized を返却する")
    fun testBatchSeenMessagesUnauthorized() {
        mockMvc.perform(
            post("/api/messages/batch-seen")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"folder\": \"INBOX\", \"uids\": [123], \"seen\": true}")
        )
            .andExpect(status().isUnauthorized)
            .andExpect(jsonPath("$.error").value("ログインが必要です"))
    }

    @Test
    @DisplayName("POST /api/messages/batch-seen - ログイン時は既読フラグを一括更新して 200 OK を返却する")
    fun testBatchSeenMessagesSuccess() {
        `when`(mailService.setMessagesSeen("testuser@example.com", "testpass123", "INBOX", listOf(123L, 456L), true))
            .thenReturn(true)

        mockMvc.perform(
            post("/api/messages/batch-seen")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"folder\": \"INBOX\", \"uids\": [123, 456], \"seen\": true}")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.count").value(2))
            .andExpect(jsonPath("$.seen").value(true))
    }

    @Test
    @DisplayName("POST /api/messages/batch-seen - 未読への一括更新（seen=false）も正常に処理する")
    fun testBatchUnseenMessagesSuccess() {
        `when`(mailService.setMessagesSeen("testuser@example.com", "testpass123", "INBOX", listOf(123L), false))
            .thenReturn(false)

        mockMvc.perform(
            post("/api/messages/batch-seen")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"folder\": \"INBOX\", \"uids\": [123], \"seen\": false}")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.count").value(1))
            .andExpect(jsonPath("$.seen").value(false))
    }

    @Test
    @DisplayName("POST /api/messages/batch-seen - フォルダー全件の既読一括更新（all=true）も正常に処理する")
    fun testBatchSeenAllMessagesSuccess() {
        `when`(mailService.setFolderMessagesSeen("testuser@example.com", "testpass123", "INBOX", true))
            .thenReturn(true)

        mockMvc.perform(
            post("/api/messages/batch-seen")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"folder\": \"INBOX\", \"all\": true, \"seen\": true}")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.all").value(true))
            .andExpect(jsonPath("$.seen").value(true))
    }

    @Test
    @DisplayName("GET /api/messages/{uid} - folder未指定時は 400 Bad Request を返却する")
    fun testGetEmailDetailMissingFolder() {
        mockMvc.perform(
            get("/api/messages/1001")
                .session(loggedInSession)
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value("フォルダー名(folder)の指定が必要です"))
    }

    @Test
    @DisplayName("POST /api/messages/batch-flagged - folder未指定時は 400 Bad Request を返却する")
    fun testBatchFlagMessagesMissingFolder() {
        mockMvc.perform(
            post("/api/messages/batch-flagged")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"uids\": [123], \"flagged\": true}")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value("フォルダー名(folder)の指定が必要です"))
    }

    @Test
    @DisplayName("POST /api/messages/batch-seen - folder未指定時は 400 Bad Request を返却する")
    fun testBatchSeenMessagesMissingFolder() {
        mockMvc.perform(
            post("/api/messages/batch-seen")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"uids\": [123], \"seen\": true}")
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
                .content("{\"folder\": \"INBOX\"}")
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
                .content("{\"folder\": \"INBOX\", \"uids\": [123]}")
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
                .content("{\"uids\": [123]}")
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
                .content("{\"folder\": \"INBOX\", \"uids\": []}")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value("削除対象のメールUID(uids)を指定してください"))
    }

    @Test
    @DisplayName("POST /api/messages/batch-delete - 単一メールの削除（uids: [123]）も正常に処理して 200 OK を返却する")
    fun testBatchDeleteSingleMessageSuccess() {
        `when`(mailService.deleteMessages("testuser@example.com", "testpass123", "INBOX", listOf(123L)))
            .thenReturn(true)

        mockMvc.perform(
            post("/api/messages/batch-delete")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"folder\": \"INBOX\", \"uids\": [123]}")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.count").value(1))
    }

    @Test
    @DisplayName("POST /api/messages/batch-delete - 複数メールの一括削除も正常に処理して 200 OK を返却する")
    fun testBatchDeleteMessagesSuccess() {
        `when`(mailService.deleteMessages("testuser@example.com", "testpass123", "INBOX", listOf(123L, 456L)))
            .thenReturn(true)

        mockMvc.perform(
            post("/api/messages/batch-delete")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"folder\": \"INBOX\", \"uids\": [123, 456]}")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.count").value(2))
    }

    @Test
    @DisplayName("POST /api/messages/batch-move - ログイン時は複数メールを一括移動して 200 OK を返却する")
    fun testBatchMoveMessagesSuccess() {
        `when`(mailService.moveMessagesWithResult("testuser@example.com", "testpass123", "INBOX", "Archive", listOf(123L, 456L)))
            .thenReturn(MoveResultDto(true, 2, "Archive", emptyList()))

        mockMvc.perform(
            post("/api/messages/batch-move")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"folder\": \"INBOX\", \"targetFolder\": \"Archive\", \"uids\": [123, 456]}")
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
        `when`(mailService.dispatchMessages("testuser@example.com", "testpass123", "INBOX", listOf(101L, 102L)))
            .thenReturn(result)

        mockMvc.perform(
            post("/api/messages/batch-dispatch")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"folder\": \"INBOX\", \"uids\": [101, 102]}")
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
        `when`(mailService.fetchFolderUids("testuser@example.com", "testpass123", "INBOX"))
            .thenReturn(listOf(101L, 102L, 103L))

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
    @DisplayName("セッション絶対有効期限（7日）未満であれば正常にアクセスできること")
    fun testSessionMaxLifetimeValid() {
        `when`(mailService.fetchFolders(anyString(), anyString())).thenReturn(emptyList())
        loggedInSession.setAttribute(MailController.SESSION_LOGIN_TIME, System.currentTimeMillis() - 1000L * 60 * 60 * 24 * 6) // 6日前

        mockMvc.perform(get("/api/folders").session(loggedInSession))
            .andExpect(status().isOk)
    }

    @Test
    @DisplayName("セッション絶対有効期限（7日）を超過した場合はセッションが無効化され 401 UNAUTHORIZED を返却すること")
    fun testSessionMaxLifetimeExpired() {
        loggedInSession.setAttribute(MailController.SESSION_LOGIN_TIME, System.currentTimeMillis() - 1000L * 60 * 60 * (24 * 7 + 1)) // 7日+1時間前

        mockMvc.perform(get("/api/folders").session(loggedInSession))
            .andExpect(status().isUnauthorized)
            .andExpect(jsonPath("$.error").value("ログインが必要です"))

        assertTrue(loggedInSession.isInvalid)
    }

    @Test
    @DisplayName("セッション絶対有効期限（7日）を超過した場合は GET /api/status で loggedIn: false が返ること")
    fun testSessionMaxLifetimeExpiredStatus() {
        loggedInSession.setAttribute(MailController.SESSION_LOGIN_TIME, System.currentTimeMillis() - 1000L * 60 * 60 * (24 * 7 + 1)) // 7日+1時間前

        mockMvc.perform(get("/api/status").session(loggedInSession))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.loggedIn").value(false))

        assertTrue(loggedInSession.isInvalid)
    }

    @Test
    @DisplayName("複数アカウントの追加ログイン、切り替え、個別ログアウトの検証")
    fun testMultipleAccountsManagement() {
        `when`(mailService.testConnection("server1", "user1@example.com", "pass1")).thenReturn(true)
        `when`(mailService.testConnection("server2", "user2@example.com", "pass2")).thenReturn(true)

        val session = MockHttpSession()

        // 1. アカウント1でログイン
        mockMvc.perform(
            post("/api/login")
                .session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"serverId\":\"server1\",\"username\":\"user1@example.com\",\"password\":\"pass1\"}")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.accountId").value("server1:user1@example.com"))
            .andExpect(jsonPath("$.accounts.length()").value(1))

        // 2. アカウント2で追加ログイン
        mockMvc.perform(
            post("/api/login")
                .session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"serverId\":\"server2\",\"username\":\"user2@example.com\",\"password\":\"pass2\"}")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.accountId").value("server2:user2@example.com"))
            .andExpect(jsonPath("$.accounts.length()").value(2))

        // 3. ステータス確認
        mockMvc.perform(get("/api/status").session(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.loggedIn").value(true))
            .andExpect(jsonPath("$.activeAccountId").value("server2:user2@example.com"))
            .andExpect(jsonPath("$.accounts.length()").value(2))

        // 4. アカウント1へ切り替え
        mockMvc.perform(
            post("/api/accounts/switch")
                .session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"accountId\":\"server1:user1@example.com\"}")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.activeAccountId").value("server1:user1@example.com"))

        // 5. アカウント1を個別ログアウト
        mockMvc.perform(delete("/api/accounts/server1:user1@example.com").session(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.remainingCount").value(1))
            .andExpect(jsonPath("$.activeAccountId").value("server2:user2@example.com"))

        // 6. 最後に残ったアカウント2の個別削除は拒否され、ログアウトAPIでセッション破棄される
        mockMvc.perform(delete("/api/accounts/server2:user2@example.com").session(session))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value("最後のアカウントは削除できません。ログアウトをご利用ください"))

        mockMvc.perform(post("/api/logout").session(session))
            .andExpect(status().isOk)

        assertTrue(session.isInvalid)
    }

    @Test
    @DisplayName("X-Account-Id ヘッダーによる対象サーバー・アカウントの個別ルーティング")
    fun testHeaderAccountIdRouting() {
        `when`(mailService.fetchFolders("server2", "user2@example.com", "pass2"))
            .thenReturn(listOf(FolderDto("INBOX", "INBOX", true)))

        val session = MockHttpSession()
        val accounts = LinkedHashMap<String, UserAccountSession>()
        accounts["server1:user1@example.com"] = UserAccountSession("server1:user1@example.com", "server1", "user1@example.com", "pass1", System.currentTimeMillis())
        accounts["server2:user2@example.com"] = UserAccountSession("server2:user2@example.com", "server2", "user2@example.com", "pass2", System.currentTimeMillis())
        session.setAttribute(MailController.SESSION_ACCOUNTS, accounts)
        session.setAttribute(MailController.SESSION_ACTIVE_ACCOUNT_ID, "server1:user1@example.com")

        // X-Account-Id ヘッダーで server2 を指定
        mockMvc.perform(
            get("/api/folders")
                .session(session)
                .header("X-Account-Id", "server2:user2@example.com")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].fullName").value("INBOX"))

        verify(mailService).fetchFolders("server2", "user2@example.com", "pass2")
    }

    @Test
    @DisplayName("Redis / Jackson デシリアライズ時の LinkedHashMap 型 AUTH_ACCOUNTS が安全に UserAccountSession に復元される")
    fun testDeserializedLinkedHashMapAccountSessionSafeConversion() {
        val session = MockHttpSession()
        val rawAccounts = LinkedHashMap<String, Any>()

        val serializedAcc = LinkedHashMap<String, Any>()
        serializedAcc["id"] = "server1:user1@example.com"
        serializedAcc["serverId"] = "server1"
        serializedAcc["username"] = "user1@example.com"
        serializedAcc["encryptedPassword"] = "pass1"
        serializedAcc["loginTime"] = System.currentTimeMillis()

        rawAccounts["server1:user1@example.com"] = serializedAcc
        session.setAttribute(MailController.SESSION_ACCOUNTS, rawAccounts)
        session.setAttribute(MailController.SESSION_ACTIVE_ACCOUNT_ID, "server1:user1@example.com")

        // ClassCastException が発生せず正常に 200 OK とアカウント情報が返ることを検証
        mockMvc.perform(get("/api/status").session(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.loggedIn").value(true))
            .andExpect(jsonPath("$.username").value("user1@example.com"))
            .andExpect(jsonPath("$.activeAccountId").value("server1:user1@example.com"))
            .andExpect(jsonPath("$.accounts[0].username").value("user1@example.com"))
    }
}

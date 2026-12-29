package com.example.mailapp.controller

import com.example.mailapp.client.MailCredentials
import com.example.mailapp.client.MailFolderClient
import com.example.mailapp.client.MailMessageCommandClient
import com.example.mailapp.config.SecurityConfig
import com.example.mailapp.config.WebConfig
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.FolderRole
import com.example.mailapp.dto.QuotaDto
import com.example.mailapp.dto.UserAccountSession
import com.example.mailapp.security.CurrentMailAccountArgumentResolver
import com.example.mailapp.security.SessionAccountResolver
import com.example.mailapp.service.ImapPoolMetricsContext
import com.example.mailapp.service.SortRuleManagementService
import org.hamcrest.Matchers
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.Mockito.doNothing
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@WebMvcTest(FolderController::class)
@Import(SecurityConfig::class, WebConfig::class, SessionAccountResolver::class, CurrentMailAccountArgumentResolver::class)
internal class FolderControllerTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockitoBean
    private lateinit var mailFolderClient: MailFolderClient

    @MockitoBean
    private lateinit var mailMessageCommandClient: MailMessageCommandClient

    @MockitoBean
    private lateinit var sortRuleManagementService: SortRuleManagementService

    private lateinit var loggedInSession: MockHttpSession
    private val defaultCreds = MailCredentials.defaultServer("testuser@example.com", "testpass123")

    @BeforeEach
    fun setUp() {
        loggedInSession = MockHttpSession()
        loggedInSession.setAttribute(SessionAccountResolver.SESSION_USER, "testuser@example.com")
        loggedInSession.setAttribute(SessionAccountResolver.SESSION_PASS, "testpass123")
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
        `when`(mailFolderClient.fetchFolders(defaultCreds)).thenReturn(folderList)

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
        `when`(mailFolderClient.fetchFolderCounts(defaultCreds)).thenReturn(folderList)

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
        doNothing().`when`(mailFolderClient).createFolder(defaultCreds, "Work")

        mockMvc.perform(
            post("/api/folders")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name": "Work"}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.name").value("Work"))
    }

    @Test
    @DisplayName("POST /api/folders - 不正なフォルダー名指定時は400")
    fun testCreateFolderBadRequest() {
        doThrow(IllegalArgumentException("システム予約フォルダー名 [INBOX] は指定できません"))
            .`when`(mailFolderClient).createFolder(defaultCreds, "INBOX")

        mockMvc.perform(
            post("/api/folders")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name": "INBOX"}""")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value(Matchers.containsString("システム予約フォルダー名")))
    }

    @Test
    @DisplayName("POST /api/folders/rename - 振り分けルールを読めないときは名前を変更せず 409 を返却する")
    fun testRenameFolderAbortsWhenSortRulesUnavailable() {
        doThrow(IllegalStateException("ルール読み込み失敗"))
            .`when`(sortRuleManagementService).getRules("testuser@example.com")

        mockMvc.perform(
            post("/api/folders/rename")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"oldName":"OldWork","newName":"NewWork"}""")
        )
            .andExpect(status().isConflict)

        verifyNoInteractions(mailFolderClient)
    }

    @Test
    @DisplayName("POST /api/folders/rename - フォルダー名前変更成功")
    fun testRenameFolderSuccess() {
        doNothing().`when`(mailFolderClient).renameFolder(defaultCreds, "OldWork", "NewWork")

        mockMvc.perform(
            post("/api/folders/rename")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"oldName": "OldWork", "newName": "NewWork"}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.oldName").value("OldWork"))
            .andExpect(jsonPath("$.newName").value("NewWork"))
    }

    @Test
    @DisplayName("DELETE /api/folders - フォルダー削除成功")
    fun testDeleteFolderSuccess() {
        doNothing().`when`(mailFolderClient).deleteFolder(defaultCreds, "OldWork")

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
            .`when`(mailFolderClient).deleteFolder(defaultCreds, "NotEmptyFolder")

        mockMvc.perform(
            delete("/api/folders")
                .session(loggedInSession)
                .param("folder", "NotEmptyFolder")
        )
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.error").value(Matchers.containsString("メールが存在するため削除できません")))
    }

    @Test
    @DisplayName("GET /api/quota - メールボックス容量情報を返却する")
    fun testGetQuotaSuccess() {
        `when`(mailFolderClient.fetchQuota(defaultCreds)).thenReturn(QuotaDto(true, 1024L, 10240L, 10.0))

        mockMvc.perform(get("/api/quota").session(loggedInSession))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.supported").value(true))
            .andExpect(jsonPath("$.usageKb").value(1024))
            .andExpect(jsonPath("$.limitKb").value(10240))
    }

    @Test
    @DisplayName("セッション絶対有効期限（7日）未満であれば正常にアクセスできること")
    fun testSessionMaxLifetimeValid() {
        `when`(mailFolderClient.fetchFolders(defaultCreds)).thenReturn(emptyList())
        loggedInSession.setAttribute(
            SessionAccountResolver.SESSION_LOGIN_TIME,
            System.currentTimeMillis() - 1000L * 60 * 60 * 24 * 6
        )

        mockMvc.perform(get("/api/folders").session(loggedInSession))
            .andExpect(status().isOk)
    }

    @Test
    @DisplayName("セッション絶対有効期限（7日）を超過した場合はセッションが無効化され 401 UNAUTHORIZED を返却すること")
    fun testSessionMaxLifetimeExpired() {
        loggedInSession.setAttribute(
            SessionAccountResolver.SESSION_LOGIN_TIME,
            System.currentTimeMillis() - 1000L * 60 * 60 * (24 * 7 + 1)
        )

        mockMvc.perform(get("/api/folders").session(loggedInSession))
            .andExpect(status().isUnauthorized)
            .andExpect(jsonPath("$.error").value("ログインが必要です"))

        assertTrue(loggedInSession.isInvalid)
    }

    @Test
    @DisplayName("X-Account-Id ヘッダーによる対象サーバー・アカウントの個別ルーティング")
    fun testHeaderAccountIdRouting() {
        val server2Creds = MailCredentials("server2", "user2@example.com", "pass2")
        `when`(mailFolderClient.fetchFolders(server2Creds))
            .thenReturn(listOf(FolderDto("INBOX", "INBOX", true)))

        val session = MockHttpSession()
        val accounts = LinkedHashMap<String, UserAccountSession>()
        accounts["server1:user1@example.com"] =
            UserAccountSession("server1:user1@example.com", "server1", "user1@example.com", "pass1", System.currentTimeMillis())
        accounts["server2:user2@example.com"] =
            UserAccountSession("server2:user2@example.com", "server2", "user2@example.com", "pass2", System.currentTimeMillis())
        session.setAttribute(SessionAccountResolver.SESSION_ACCOUNTS, accounts)
        session.setAttribute(SessionAccountResolver.SESSION_ACTIVE_ACCOUNT_ID, "server1:user1@example.com")

        mockMvc.perform(
            get("/api/folders")
                .session(session)
                .header(SessionAccountResolver.HEADER_ACCOUNT_ID, "server2:user2@example.com")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].fullName").value("INBOX"))

        verify(mailFolderClient).fetchFolders(server2Creds)
    }

    @Test
    @DisplayName("GET /api/folders/counts - background=true のときのみ新規接続のプール返却をスキップする")
    fun testGetFolderCountsBackgroundParam() {
        val observedFlags = mutableListOf<Boolean>()
        `when`(mailFolderClient.fetchFolderCounts(defaultCreds)).thenAnswer {
            observedFlags.add(ImapPoolMetricsContext.shouldSkipPoolReturnOnMiss())
            listOf(FolderDto("INBOX", "INBOX", true, FolderRole.INBOX))
        }

        mockMvc.perform(get("/api/folders/counts?background=true").session(loggedInSession))
            .andExpect(status().isOk)
        mockMvc.perform(get("/api/folders/counts").session(loggedInSession))
            .andExpect(status().isOk)

        assertEquals(listOf(true, false), observedFlags)
    }
}

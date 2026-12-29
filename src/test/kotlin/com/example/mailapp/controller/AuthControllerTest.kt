package com.example.mailapp.controller

import com.example.mailapp.client.MailAuthenticationException
import com.example.mailapp.client.MailConnectionClient
import com.example.mailapp.client.MailCredentials
import com.example.mailapp.config.ImapProperties
import com.example.mailapp.config.SecurityConfig
import com.example.mailapp.security.SessionAccountResolver
import com.example.mailapp.service.AccountAuthService
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyString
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
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@WebMvcTest(AuthController::class)
@Import(SecurityConfig::class, AccountAuthService::class, SessionAccountResolver::class)
internal class AuthControllerTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockitoBean
    private lateinit var imapProperties: ImapProperties

    @MockitoBean
    private lateinit var mailConnectionClient: MailConnectionClient

    private lateinit var loggedInSession: MockHttpSession

    @BeforeEach
    fun setUp() {
        loggedInSession = MockHttpSession()
        loggedInSession.setAttribute(SessionAccountResolver.SESSION_USER, "testuser@example.com")
        loggedInSession.setAttribute(SessionAccountResolver.SESSION_PASS, "testpass123")

        `when`(imapProperties.host).thenReturn("imap.example.com")
        `when`(imapProperties.port).thenReturn(993)
        `when`(imapProperties.isSslEnable).thenReturn(true)
        `when`(imapProperties.defaultFolder).thenReturn("INBOX")
        `when`(imapProperties.getServer(anyString())).thenAnswer { ImapProperties.ServerConfig(id = it.getArgument(0)) }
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
                .content("""{"username":"", "password":""}""")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value("ユーザー名とパスワードを入力してください"))
    }

    @Test
    @DisplayName("POST /api/login - 認証成功時は 200 OK とユーザー名を返却する")
    fun testLoginSuccess() {
        `when`(mailConnectionClient.testConnection(MailCredentials.defaultServer("user@example.com", "validPass")))
            .thenReturn(true)

        mockMvc.perform(
            post("/api/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"username":"user@example.com", "password":"validPass"}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.username").value("user@example.com"))
    }

    @Test
    @DisplayName("POST /api/login - 認証失敗時は 401 Unauthorized を返却する")
    fun testLoginAuthFailed() {
        `when`(mailConnectionClient.testConnection(MailCredentials.defaultServer("user@example.com", "wrongPass")))
            .thenThrow(MailAuthenticationException("[AUTHENTICATIONFAILED] Invalid credentials"))

        mockMvc.perform(
            post("/api/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"username":"user@example.com", "password":"wrongPass"}""")
        )
            .andExpect(status().isUnauthorized)
            .andExpect(jsonPath("$.error").exists())
    }

    @Test
    @DisplayName("POST /api/login - 認証失敗が上限回数に達したら 429 Too Many Requests と Retry-After を返却する")
    fun testLoginRateLimited() {
        `when`(mailConnectionClient.testConnection(MailCredentials.defaultServer("victim@example.com", "wrongPass")))
            .thenThrow(MailAuthenticationException("[AUTHENTICATIONFAILED] Invalid credentials"))

        for (i in 0 until 5) {
            mockMvc.perform(
                post("/api/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"username":"victim@example.com", "password":"wrongPass"}""")
            )
                .andExpect(status().isUnauthorized)
        }
        mockMvc.perform(
            post("/api/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"username":"victim@example.com", "password":"wrongPass"}""")
        )
            .andExpect(status().isTooManyRequests)
            .andExpect(header().exists("Retry-After"))
            .andExpect(jsonPath("$.error").exists())
    }

    @Test
    @DisplayName("POST /api/logout - セッション破棄を行う")
    fun testLogout() {
        mockMvc.perform(post("/api/logout").session(loggedInSession))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))

        assertTrue(loggedInSession.isInvalid)
    }

    @Test
    @DisplayName("セッション絶対有効期限（7日）を超過した場合は GET /api/status で loggedIn: false が返ること")
    fun testSessionMaxLifetimeExpiredStatus() {
        loggedInSession.setAttribute(
            SessionAccountResolver.SESSION_LOGIN_TIME,
            System.currentTimeMillis() - 1000L * 60 * 60 * (24 * 7 + 1)
        )

        mockMvc.perform(get("/api/status").session(loggedInSession))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.loggedIn").value(false))

        assertTrue(loggedInSession.isInvalid)
    }

    @Test
    @DisplayName("複数アカウントの追加ログイン、切り替え、個別ログアウトの検証")
    fun testMultipleAccountsManagement() {
        `when`(mailConnectionClient.testConnection(MailCredentials("server1", "user1@example.com", "pass1")))
            .thenReturn(true)
        `when`(mailConnectionClient.testConnection(MailCredentials("server2", "user2@example.com", "pass2")))
            .thenReturn(true)

        val session = MockHttpSession()

        mockMvc.perform(
            post("/api/login")
                .session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"serverId":"server1","username":"user1@example.com","password":"pass1"}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.accountId").value("server1:user1@example.com"))
            .andExpect(jsonPath("$.accounts.length()").value(1))

        mockMvc.perform(
            post("/api/login")
                .session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"serverId":"server2","username":"user2@example.com","password":"pass2"}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.accountId").value("server2:user2@example.com"))
            .andExpect(jsonPath("$.accounts.length()").value(2))

        mockMvc.perform(get("/api/status").session(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.loggedIn").value(true))
            .andExpect(jsonPath("$.activeAccountId").value("server2:user2@example.com"))
            .andExpect(jsonPath("$.accounts.length()").value(2))

        mockMvc.perform(
            post("/api/accounts/switch")
                .session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"accountId":"server1:user1@example.com"}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.activeAccountId").value("server1:user1@example.com"))

        mockMvc.perform(delete("/api/accounts/server1:user1@example.com").session(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.remainingCount").value(1))
            .andExpect(jsonPath("$.activeAccountId").value("server2:user2@example.com"))

        mockMvc.perform(delete("/api/accounts/server2:user2@example.com").session(session))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value("最後のアカウントは削除できません。ログアウトをご利用ください"))

        mockMvc.perform(post("/api/logout").session(session))
            .andExpect(status().isOk)

        assertTrue(session.isInvalid)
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
        session.setAttribute(SessionAccountResolver.SESSION_ACCOUNTS, rawAccounts)
        session.setAttribute(SessionAccountResolver.SESSION_ACTIVE_ACCOUNT_ID, "server1:user1@example.com")

        mockMvc.perform(get("/api/status").session(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.loggedIn").value(true))
            .andExpect(jsonPath("$.username").value("user1@example.com"))
            .andExpect(jsonPath("$.activeAccountId").value("server1:user1@example.com"))
            .andExpect(jsonPath("$.accounts[0].username").value("user1@example.com"))
    }

    @Test
    @DisplayName("POST /api/accounts/switch および DELETE /api/accounts/{id} - 未ログイン時は 401 Unauthorized を返却する")
    fun testAccountManagementUnauthorized() {
        mockMvc.perform(
            post("/api/accounts/switch")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"accountId":"server1:user1@example.com"}""")
        )
            .andExpect(status().isUnauthorized)
            .andExpect(jsonPath("$.error").value("ログインが必要です"))

        mockMvc.perform(delete("/api/accounts/server1:user1@example.com"))
            .andExpect(status().isUnauthorized)
            .andExpect(jsonPath("$.error").value("ログインが必要です"))
    }

    @Test
    @DisplayName("POST /api/login - 未知の serverId は接続せず 400 を返却する")
    fun testLoginRejectsUnknownServerId() {
        `when`(imapProperties.getServer("unknown")).thenThrow(IllegalArgumentException("未設定"))

        mockMvc.perform(
            post("/api/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"serverId":"unknown","username":"user@example.com","password":"pass"}""")
        )
            .andExpect(status().isBadRequest)

        verifyNoInteractions(mailConnectionClient)
    }

    @Test
    @DisplayName("POST /api/login - serverId の別名を使ってもアカウント単位の試行制限を共有する")
    fun testLoginRateLimitSharedAcrossServerIdAliases() {
        `when`(imapProperties.getServer(anyString())).thenReturn(ImapProperties.ServerConfig(id = "primary"))
        val username = "alias-limit@example.com"
        fun login(serverId: String) = mockMvc.perform(
            post("/api/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"serverId":"$serverId","username":"$username","password":"wrong"}""")
        )
        listOf("primary", "PRIMARY", "default").forEach {
            `when`(mailConnectionClient.testConnection(MailCredentials.of(it, username, "wrong")))
                .thenThrow(MailAuthenticationException("認証失敗"))
        }

        listOf("primary", "PRIMARY", "default", "primary", "PRIMARY").forEach {
            login(it).andExpect(status().isUnauthorized)
        }
        login("default").andExpect(status().isTooManyRequests)
    }
}

package com.example.mailapp.security

import com.example.mailapp.client.MailConnectionClient
import com.example.mailapp.client.MailFolderClient
import com.example.mailapp.client.MailMessageCommandClient
import com.example.mailapp.client.MailMessageDetailClient
import com.example.mailapp.client.MailMessageQueryClient
import com.example.mailapp.config.ImapProperties
import com.example.mailapp.config.SecurityConfig
import com.example.mailapp.controller.AuthController
import com.example.mailapp.controller.LoginHistoryController
import com.example.mailapp.controller.MailMessageController
import com.example.mailapp.controller.ServiceUnavailableException
import com.example.mailapp.dto.UserAccountSession
import com.example.mailapp.service.AccountAuthService
import com.example.mailapp.service.LoginHistoryService
import com.example.mailapp.service.cache.InMemoryLoginHistoryRepository
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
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

/** 使用中アカウントのトークンを、認証サーバーの一時的な障害で更新できないときの API の挙動を保証する。 */
@WebMvcTest(AuthController::class, LoginHistoryController::class, MailMessageController::class)
@Import(SecurityConfig::class, AccountAuthService::class, SessionAccountResolver::class)
internal class SessionAuthenticationFilterTest {

    @TestConfiguration
    class UnavailableProviderConfig {
        @Bean
        fun oauthTokenRefresher() = OAuthTokenRefresher { _, _ -> throw ServiceUnavailableException("一時的な障害", 30) }

        @Bean
        fun loginHistoryService() = LoginHistoryService(InMemoryLoginHistoryRepository())
    }

    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockitoBean
    private lateinit var imapProperties: ImapProperties

    @MockitoBean
    private lateinit var mailConnectionClient: MailConnectionClient

    @MockitoBean
    private lateinit var mailQueryClient: MailMessageQueryClient

    @MockitoBean
    private lateinit var mailDetailClient: MailMessageDetailClient

    @MockitoBean
    private lateinit var mailCommandClient: MailMessageCommandClient

    @MockitoBean
    private lateinit var mailFolderClient: MailFolderClient

    private lateinit var session: MockHttpSession

    @BeforeEach
    fun setUp() {
        val now = System.currentTimeMillis()
        val gmail = UserAccountSession(GMAIL_ID, "oauth:google", "u@gmail.com", "token", now, authType = "OAUTH2")
        val other = UserAccountSession(OTHER_ID, "default", "o@example.com", "pass", now)
        session = MockHttpSession().apply {
            setAttribute(SessionAccountResolver.SESSION_ACCOUNTS, linkedMapOf(GMAIL_ID to gmail, OTHER_ID to other))
            setAttribute(SessionAccountResolver.SESSION_ACTIVE_ACCOUNT_ID, GMAIL_ID)
        }
    }

    @Test
    fun `メールを使うAPIは401ではなく503をJSONで返す`() {
        for (path in listOf("/api/messages/uids?folder=INBOX", "/api/messages/stream?folder=INBOX")) {
            mockMvc.perform(get(path).session(session).accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_JSON))
                .andExpect(status().isServiceUnavailable)
                .andExpect(header().string("Retry-After", "30"))
                .andExpect(jsonPath("$.error").value("一時的な障害"))
        }
        mockMvc.perform(get("/api/messages/stream?folder=INBOX").session(session).accept(MediaType.TEXT_EVENT_STREAM))
            .andExpect(status().isServiceUnavailable)
    }

    @Test
    fun `別アカウントへの切り替えはできる`() {
        mockMvc.perform(
            post("/api/accounts/switch").session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"accountId":"$OTHER_ID"}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.activeAccountId").value(OTHER_ID))
    }

    @Test
    fun `該当アカウントの削除はできる`() {
        mockMvc.perform(delete("/api/accounts/{id}", GMAIL_ID).session(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.accounts.length()").value(1))
    }

    @Test
    fun `ログイン履歴は表示できる`() {
        mockMvc.perform(get("/api/login-history").session(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.activeAccount.label").value("u@gmail.com"))
    }

    companion object {
        private const val GMAIL_ID = "oauth:google:u@gmail.com"
        private const val OTHER_ID = "default:o@example.com"
    }
}

package com.example.mailapp.controller

import com.example.mailapp.client.MailCredentials
import com.example.mailapp.client.MailFolderClient
import com.example.mailapp.config.SecurityConfig
import com.example.mailapp.config.WebConfig
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.FolderRole
import com.example.mailapp.dto.SortRuleDto
import com.example.mailapp.dto.SortRuleSenderDto
import com.example.mailapp.dto.SortRuleSendersResponse
import com.example.mailapp.security.CurrentMailAccountArgumentResolver
import com.example.mailapp.security.SessionAccountResolver
import com.example.mailapp.service.SortRuleManagementService
import org.hamcrest.Matchers
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpSession
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@WebMvcTest(SortRuleController::class)
@Import(SecurityConfig::class, WebConfig::class, SessionAccountResolver::class, CurrentMailAccountArgumentResolver::class)
internal class SortRuleControllerTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockitoBean
    private lateinit var sortRuleManagementService: SortRuleManagementService

    @MockitoBean
    private lateinit var mailFolderClient: MailFolderClient

    private lateinit var loggedInSession: MockHttpSession
    private val defaultCreds = MailCredentials.defaultServer("testuser@example.com", "testpass123")

    @BeforeEach
    fun setUp() {
        loggedInSession = MockHttpSession()
        loggedInSession.setAttribute(SessionAccountResolver.SESSION_USER, "testuser@example.com")
        loggedInSession.setAttribute("AUTH_PASS", "testpass123")
    }

    @Test
    @DisplayName("GET /api/sort-rules - 未ログイン時は 401 を返す")
    fun testUnauthorized() {
        mockMvc.perform(get("/api/sort-rules"))
            .andExpect(status().isUnauthorized)
    }

    @Test
    @DisplayName("GET /api/sort-rules - ルール一覧を取得する")
    fun testGetSortRules() {
        val rules = listOf(
            SortRuleDto("amazon.co.jp", "Shopping")
        )
        `when`(sortRuleManagementService.getRules("testuser@example.com")).thenReturn(rules)

        mockMvc.perform(get("/api/sort-rules").session(loggedInSession))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.maxRules").value(300))
            .andExpect(jsonPath("$.rules[0].targetFolder").value("Shopping"))
    }

    @Test
    @DisplayName("PUT /api/sort-rules - バリデーションエラー時は 400 を返す")
    fun testSaveValidationError() {
        val folders = listOf(FolderDto("Sent", "Sent", true, FolderRole.SENT))
        `when`(mailFolderClient.fetchFolders(defaultCreds)).thenReturn(folders)
        val rules = listOf(
            SortRuleDto("a.example", "Sent")
        )
        `when`(sortRuleManagementService.saveRules("testuser@example.com", rules, folders))
            .thenThrow(IllegalArgumentException("送信箱および下書きフォルダーは指定できません"))

        mockMvc.perform(
            put("/api/sort-rules")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"rules":[{"value":"a.example","targetFolder":"Sent"}]}""")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value("送信箱および下書きフォルダーは指定できません"))
    }

    @Test
    @DisplayName("POST /api/sort-rules/import-xml - 空ファイルは 400 を返す")
    fun testImportEmptyFile() {
        val emptyFile = MockMultipartFile("file", "empty.xml", "text/xml", ByteArray(0))
        mockMvc.perform(
            multipart("/api/sort-rules/import-xml")
                .file(emptyFile)
                .session(loggedInSession)
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value("XMLファイルを選択してください"))
    }

    @Test
    @DisplayName("GET /api/sort-rules/export-xml - XMLファイルをダウンロード形式で返す")
    fun testExportXml() {
        val rules = listOf(
            SortRuleDto("amazon.co.jp", "Shopping")
        )
        `when`(sortRuleManagementService.getRules("testuser@example.com")).thenReturn(rules)

        mockMvc.perform(get("/api/sort-rules/export-xml").session(loggedInSession))
            .andExpect(status().isOk)
            .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("sort-rules.xml")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("<sort-rules>")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("amazon.co.jp")))
    }

    @Test
    @DisplayName("POST /api/sort-rules/senders - 差出人ごとの件数を返す")
    fun testCountSenders() {
        val maxUids = (1L..100L).toList()
        `when`(mailFolderClient.countSenders(defaultCreds, "INBOX", maxUids)).thenReturn(
            SortRuleSendersResponse(listOf(SortRuleSenderDto("a@mail.shop.example", 3)), 1)
        )

        postSenders("""{"folder":"INBOX","uids":[${maxUids.joinToString(",")}]}""")
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.senders[0].address").value("a@mail.shop.example"))
            .andExpect(jsonPath("$.senders[0].count").value(3))
            .andExpect(jsonPath("$.unknownCount").value(1))
    }

    @Test
    @DisplayName("POST /api/sort-rules/senders - フォルダーなし・上限超えは 400 を返しサービスを呼び出さない")
    fun testCountSendersValidation() {
        postSenders("""{"folder":"","uids":[1]}""")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value("フォルダー名(folder)の指定が必要です"))
        postSenders("""{"folder":"INBOX","uids":[${(1..101).joinToString(",")}]}""")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value(Matchers.containsString("最大100件")))
        verifyNoInteractions(mailFolderClient)
    }

    private fun postSenders(json: String) = mockMvc.perform(
        post("/api/sort-rules/senders")
            .session(loggedInSession)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json)
    )
}

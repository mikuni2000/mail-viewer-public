package com.example.mailapp.controller

import com.example.mailapp.client.MailCredentials
import com.example.mailapp.client.MailFolderClient
import com.example.mailapp.config.SecurityConfig
import com.example.mailapp.config.WebConfig
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.FolderRole
import com.example.mailapp.dto.SortRuleConditionDto
import com.example.mailapp.dto.SortRuleDto
import com.example.mailapp.dto.SortRuleField
import com.example.mailapp.dto.SortRuleTestChunkResponse
import com.example.mailapp.dto.SortRuleTestSampleDto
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
            SortRuleDto(
                id = "r1",
                conditions = listOf(SortRuleConditionDto(SortRuleField.FROM, "amazon.co.jp", false)),
                targetFolder = "Shopping"
            )
        )
        `when`(sortRuleManagementService.getRules("testuser@example.com")).thenReturn(rules)

        mockMvc.perform(get("/api/sort-rules").session(loggedInSession))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.maxRules").value(50))
            .andExpect(jsonPath("$.rules[0].targetFolder").value("Shopping"))
    }

    @Test
    @DisplayName("PUT /api/sort-rules - バリデーションエラー時は 400 を返す")
    fun testSaveValidationError() {
        val folders = listOf(FolderDto("Sent", "Sent", true, FolderRole.SENT))
        `when`(mailFolderClient.fetchFolders(defaultCreds)).thenReturn(folders)
        val rules = listOf(
            SortRuleDto("r1", listOf(SortRuleConditionDto(SortRuleField.FROM, "a", false)), "Sent")
        )
        `when`(sortRuleManagementService.saveRules("testuser@example.com", rules, folders))
            .thenThrow(IllegalArgumentException("送信箱および下書きフォルダーは指定できません"))

        mockMvc.perform(
            put("/api/sort-rules")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"rules":[{"id":"r1","conditions":[{"field":"FROM","value":"a","caseSensitive":false}],"targetFolder":"Sent"}]}""")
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
            SortRuleDto(
                id = "r1",
                conditions = listOf(SortRuleConditionDto(SortRuleField.FROM, "amazon.co.jp", false)),
                targetFolder = "Shopping"
            )
        )
        `when`(sortRuleManagementService.getRules("testuser@example.com")).thenReturn(rules)

        mockMvc.perform(get("/api/sort-rules/export-xml").session(loggedInSession))
            .andExpect(status().isOk)
            .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("sort-rules.xml")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("<wmsieve>")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("amazon.co.jp")))
    }

    @Test
    @DisplayName("POST /api/sort-rules/test-chunk - バリデーションとドライラン結果を返す")
    fun testSortRulesChunk() {
        mockMvc.perform(
            post("/api/sort-rules/test-chunk")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"folder":"","uids":[1,2],"rules":[]}""")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value("フォルダー名(folder)の指定が必要です"))

        val rules = listOf(
            SortRuleDto(
                id = "r1",
                conditions = listOf(SortRuleConditionDto(SortRuleField.FROM, "amazon.co.jp", false)),
                targetFolder = "Shopping"
            )
        )
        `when`(
            mailFolderClient.testSortRulesChunk(
                defaultCreds,
                "INBOX",
                listOf(101L, 102L),
                rules
            )
        ).thenReturn(
            SortRuleTestChunkResponse(
                processedCount = 2,
                cachedCount = 1,
                fetchedCount = 1,
                ruleHitCounts = mapOf("r1" to 1),
                unmatchedCount = 1,
                ruleSamples = mapOf("r1" to listOf(SortRuleTestSampleDto(101L, "注文確認", "auto@amazon.co.jp"))),
                unmatchedSamples = listOf(SortRuleTestSampleDto(102L, "雑談", "friend@example.com")),
                unmatchedDomainCounts = mapOf("example.com" to 1)
            )
        )

        mockMvc.perform(
            post("/api/sort-rules/test-chunk")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """{"folder":"INBOX","uids":[101,102],"rules":[{"id":"r1","conditions":[{"field":"FROM","value":"amazon.co.jp","caseSensitive":false}],"targetFolder":"Shopping"}]}"""
                )
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.processedCount").value(2))
            .andExpect(jsonPath("$.ruleHitCounts.r1").value(1))
            .andExpect(jsonPath("$.unmatchedCount").value(1))
            .andExpect(jsonPath("$.ruleSamples.r1[0].subject").value("注文確認"))
            .andExpect(jsonPath("$.unmatchedDomainCounts['example.com']").value(1))
    }

    @Test
    @DisplayName("POST /api/sort-rules/test-chunk - プリミティブ項目に null を送っても 500 にならず 200 を返す")
    fun testChunkAllowsNullForPrimitives() {
        val rules = listOf(
            SortRuleDto(
                id = "r1",
                conditions = listOf(SortRuleConditionDto(SortRuleField.FROM, "amazon.co.jp", false)),
                targetFolder = "Shopping",
                enabled = false
            )
        )
        `when`(
            mailFolderClient.testSortRulesChunk(
                defaultCreds,
                "INBOX",
                listOf(101L),
                rules
            )
        ).thenReturn(SortRuleTestChunkResponse(processedCount = 1))

        mockMvc.perform(
            post("/api/sort-rules/test-chunk")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """{"folder":"INBOX","uids":[101],"rules":[{"id":"r1","enabled":null,"conditions":[{"field":"FROM","value":"amazon.co.jp","caseSensitive":null}],"targetFolder":"Shopping"}]}"""
                )
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.processedCount").value(1))
    }

    @Test
    @DisplayName("POST /api/sort-rules/test-chunk - uids が上限ちょうど 250 件の場合は 200 を返す")
    fun testSortRulesChunkAllowsMaxUids() {
        val exactUids = (1L..250L).toList()
        `when`(
            mailFolderClient.testSortRulesChunk(
                defaultCreds,
                "INBOX",
                exactUids,
                emptyList()
            )
        ).thenReturn(SortRuleTestChunkResponse(processedCount = 250))

        mockMvc.perform(
            post("/api/sort-rules/test-chunk")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"folder":"INBOX","uids":[${exactUids.joinToString(",")}],"rules":[]}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.processedCount").value(250))
    }

    @Test
    @DisplayName("POST /api/sort-rules/test-chunk - uids が 251 件の場合は 400 を返しサービスを呼び出さない")
    fun testSortRulesChunkRejectsOverMaxUids() {
        val overUids = (1L..251L).toList()

        mockMvc.perform(
            post("/api/sort-rules/test-chunk")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"folder":"INBOX","uids":[${overUids.joinToString(",")}],"rules":[]}""")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value(Matchers.containsString("最大250件")))
        verifyNoInteractions(mailFolderClient)
    }

    @Test
    @DisplayName("POST /api/sort-rules/test-chunk - rules が 51 件の場合は 400 を返しサービスを呼び出さない")
    fun testSortRulesChunkRejectsOverMaxRules() {
        val overRulesJson = (1..51).joinToString(",") { i ->
            """{"id":"r$i","conditions":[{"field":"FROM","value":"example$i.com","caseSensitive":false}],"targetFolder":"Archive"}"""
        }

        mockMvc.perform(
            post("/api/sort-rules/test-chunk")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"folder":"INBOX","uids":[1],"rules":[$overRulesJson]}""")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.error").value(Matchers.containsString("最大50件")))
        verifyNoInteractions(mailFolderClient)
    }
}

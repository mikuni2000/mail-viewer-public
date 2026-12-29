package com.example.mailapp.openapi

import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.SerializationFeature
import tools.jackson.databind.json.JsonMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

@SpringBootTest(
    properties = [
        "spring.session.store-type=none",
        "cache.type=in-memory",
        "springdoc.api-docs.enabled=true",
        "springdoc.swagger-ui.enabled=false"
    ]
)
@AutoConfigureMockMvc
internal class OpenApiSpecGenerationTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    @Test
    @Tag("openapi-export")
    @DisplayName("GET /v3/api-docs - 有効な OpenAPI 3 仕様 JSON を生成でき、指定時はファイルへ出力する")
    fun generatesValidOpenApiSpecAndExportsWhenRequested() {
        val rawJson = mockMvc.perform(get("/v3/api-docs"))
            .andExpect(status().isOk)
            .andReturn()
            .response
            .getContentAsString(StandardCharsets.UTF_8)

        val root: JsonNode = objectMapper.readTree(rawJson)
        val openApiVersion = root.path("openapi").asString()
        assertTrue(openApiVersion.startsWith("3."), "Expected OpenAPI 3.x but was: $openApiVersion")
        assertEquals("Mail Viewer API", root.path("info").path("title").asString())

        val paths = root.path("paths")
        val expectedPaths = listOf(
            "/api/status",
            "/api/login",
            "/api/logout",
            "/api/accounts/switch",
            "/api/accounts/{accountId}",
            "/api/folders",
            "/api/folders/counts",
            "/api/folders/rename",
            "/api/folders/append-eml",
            "/api/quota",
            "/api/messages",
            "/api/messages/stream",
            "/api/messages/uids",
            "/api/messages/{uid}",
            "/api/messages/{uid}/attachments/{index}",
            "/api/messages/{uid}/eml",
            "/api/messages/batch-flagged",
            "/api/messages/batch-seen",
            "/api/messages/batch-delete",
            "/api/messages/batch-move",
            "/api/messages/batch-dispatch",
            "/api/messages/send",
            "/api/messages/drafts",
            "/api/messages/{uid}/ai-analysis",
            "/api/messages/{uid}/ai-analysis/prompt",
            "/api/sort-rules",
            "/api/sort-rules/test-chunk",
            "/api/sort-rules/import-xml",
            "/api/sort-rules/export-xml",
            "/api/domain-info",
            "/api/login-history",
            "/api/debug/info",
            "/api/oauth2/authorize/{providerId}",
            "/api/oauth2/callback/{providerId}",
            "/api/oauth2/backchannel-logout/{providerId}"
        )
        for (path in expectedPaths) {
            assertTrue(paths.has(path), "Missing expected OpenAPI path: $path")
        }

        // /api/folders/counts の 200 レスポンスが FolderDto 配列スキーマであること
        val countsSchema = paths.path("/api/folders/counts")
            .path("get")
            .path("responses")
            .path("200")
            .path("content")
            .path("application/json")
            .path("schema")
        assertEquals("array", countsSchema.path("type").asString())
        assertTrue(
            countsSchema.path("items").path("\$ref").asString().endsWith("/FolderDto"),
            "Expected FolderDto item ref in /api/folders/counts, got: $countsSchema"
        )

        // /api/status が application/json で SessionStatusResponseDto を返すこと
        val statusSchema = paths.path("/api/status")
            .path("get")
            .path("responses")
            .path("200")
            .path("content")
            .path("application/json")
            .path("schema")
        assertTrue(
            statusSchema.path("\$ref").asString().endsWith("/SessionStatusResponseDto"),
            "Expected SessionStatusResponseDto ref in /api/status, got: $statusSchema"
        )

        // 主要 DTO スキーマが components.schemas に出力されていること
        val schemas = root.path("components").path("schemas")
        val expectedSchemas = listOf(
            "SessionStatusResponseDto",
            "LoginRequest",
            "LoginResponseDto",
            "SwitchAccountRequest",
            "SwitchAccountResponseDto",
            "LogoutAccountResponseDto",
            "LogoutResponseDto",
            "FolderDto",
            "CreateFolderRequest",
            "CreateFolderResponseDto",
            "RenameFolderRequest",
            "RenameFolderResponseDto",
            "DeleteFolderResponseDto",
            "AppendEmlResponseDto",
            "QuotaDto",
            "MailPageDto",
            "MailPageMetaDto",
            "MailSummaryDto",
            "MailDetailDto",
            "FolderUidsResponseDto",
            "BatchMessageRequest",
            "BatchFlaggedResponseDto",
            "BatchSeenResponseDto",
            "BatchDeleteResponseDto",
            "MoveResultDto",
            "DispatchResultDto",
            "SendMailRequest",
            "SendMailResultDto",
            "DraftSaveResultDto",
            "AiMailAnalysisResponse",
            "AiPromptPreviewDto",
            "SortRuleListRequest",
            "SortRuleListResponse",
            "SortRuleImportResponse",
            "SortRuleTestChunkRequest",
            "SortRuleTestChunkResponse",
            "DomainInfoDto",
            "LoginHistoryResponseDto",
            "DebugInfoResponseDto",
            "ApiErrorResponse"
        )
        for (schema in expectedSchemas) {
            assertTrue(schemas.has(schema), "Missing expected OpenAPI schema: $schema")
        }

        // @CurrentMailAccount / AuthenticatedAccount や Spring 内部型が漏れていないこと
        assertFalse(schemas.has("AuthenticatedAccount"), "AuthenticatedAccount must not leak into OpenAPI schemas")
        assertFalse(schemas.has("SseEmitter"), "SseEmitter must not leak into OpenAPI schemas")
        assertFalse(rawJson.contains("\"name\":\"auth\""), "@CurrentMailAccount parameter must not leak into OpenAPI parameters")

        val outputPath = System.getProperty("openapi.output")?.trim()
        if (!outputPath.isNullOrEmpty()) {
            val prettyMapper = JsonMapper.builder()
                .findAndAddModules()
                .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true)
                .enable(SerializationFeature.INDENT_OUTPUT)
                .build()
            val normalizedTree = prettyMapper.treeToValue(root, Any::class.java)
            val formatted = prettyMapper.writeValueAsString(normalizedTree).replace("\r\n", "\n") + "\n"
            val target = Path.of(outputPath)
            target.parent?.let { Files.createDirectories(it) }
            Files.writeString(target, formatted, StandardCharsets.UTF_8)
            assertNotNull(Files.readString(target, StandardCharsets.UTF_8))
        }
    }
}

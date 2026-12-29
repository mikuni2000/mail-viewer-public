package com.example.mailapp.controller

import com.example.mailapp.client.MailFolderClient
import com.example.mailapp.client.toCredentials
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.MAX_SORT_RULES
import com.example.mailapp.dto.SortRuleDto
import com.example.mailapp.dto.SortRuleImportResponse
import com.example.mailapp.dto.SortRuleListRequest
import com.example.mailapp.dto.SortRuleListResponse
import com.example.mailapp.dto.SortRuleTestChunkRequest
import com.example.mailapp.dto.SortRuleTestChunkResponse
import com.example.mailapp.security.CurrentMailAccount
import com.example.mailapp.security.SessionAccountResolver.AuthenticatedAccount
import com.example.mailapp.service.ImapConnectionFactory
import com.example.mailapp.service.SortRuleManagementService
import com.example.mailapp.service.SortRuleXmlExporter
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import java.nio.charset.StandardCharsets

@RestController
@RequestMapping("/api/sort-rules")
@Tag(name = "SortRules", description = "自動振り分けルール管理・テスト・XML 入出力")
class SortRuleController @Autowired constructor(
    private val sortRuleManagementService: SortRuleManagementService,
    @Autowired(required = false) private val mailFolderClient: MailFolderClient? = null
) {

    @GetMapping
    fun getSortRules(@CurrentMailAccount auth: AuthenticatedAccount): ResponseEntity<SortRuleListResponse> {
        val userKey = resolveUserKey(auth)
        val rules = sortRuleManagementService.getRules(userKey)
        return ResponseEntity.ok(SortRuleListResponse(rules = rules, maxRules = MAX_SORT_RULES))
    }

    @PutMapping
    fun saveSortRules(
        @RequestBody(required = false) body: SortRuleListRequest?,
        @CurrentMailAccount auth: AuthenticatedAccount
    ): ResponseEntity<SortRuleListResponse> {
        val request = body ?: throw IllegalArgumentException("リクエストボディが必要です")
        val userKey = resolveUserKey(auth)
        val folders = fetchFoldersSafe(auth)
        val saved = sortRuleManagementService.saveRules(userKey, request.rules, folders)
        return ResponseEntity.ok(SortRuleListResponse(rules = saved, maxRules = MAX_SORT_RULES))
    }

    @PostMapping("/test-chunk")
    fun testSortRulesChunk(
        @RequestBody(required = false) body: SortRuleTestChunkRequest?,
        @CurrentMailAccount auth: AuthenticatedAccount
    ): ResponseEntity<SortRuleTestChunkResponse> {
        val targetFolder = requireFolder(body?.folder?.trim())
        val uids = requireUids(body?.uids, "テスト対象のメールUID(uids)を指定してください", MAX_SORT_RULE_TEST_UIDS)
        val rules = body?.rules ?: emptyList()
        if (rules.size > MAX_SORT_RULES) {
            throw IllegalArgumentException("振り分けルールは最大${MAX_SORT_RULES}件までです（現在 ${rules.size} 件）")
        }
        val client = mailFolderClient
            ?: throw ServiceUnavailableException("メールサービスが利用できません")
        val result = client.testSortRulesChunk(
            auth.toCredentials(),
            targetFolder,
            uids,
            rules
        )
        return ResponseEntity.ok(result)
    }

    @PostMapping("/import-xml", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun importXmlSortRules(
        @RequestParam("file", required = false) file: MultipartFile?,
        @CurrentMailAccount auth: AuthenticatedAccount
    ): ResponseEntity<SortRuleImportResponse> {
        if (file == null || file.isEmpty) {
            throw IllegalArgumentException("XMLファイルを選択してください")
        }
        val folders = fetchFoldersSafe(auth)
        val imported = file.inputStream.use { stream ->
            sortRuleManagementService.parseXml(stream, folders)
        }
        return ResponseEntity.ok(
            SortRuleImportResponse(
                rules = imported,
                importedCount = imported.size,
                maxRules = MAX_SORT_RULES
            )
        )
    }

    @Operation(
        summary = "振り分けルールの XML エクスポート",
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "振り分けルール XML ファイル",
                content = [Content(mediaType = MediaType.APPLICATION_XML_VALUE, schema = Schema(type = "string", format = "binary"))]
            )
        ]
    )
    @GetMapping("/export-xml")
    fun exportXmlSortRules(@CurrentMailAccount auth: AuthenticatedAccount): ResponseEntity<ByteArray> {
        val userKey = resolveUserKey(auth)
        val rules = sortRuleManagementService.getRules(userKey)
        return buildXmlExportResponse(rules)
    }

    @Operation(
        summary = "編集中の振り分けルールの XML エクスポート",
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "振り分けルール XML ファイル",
                content = [Content(mediaType = MediaType.APPLICATION_XML_VALUE, schema = Schema(type = "string", format = "binary"))]
            )
        ]
    )
    @PostMapping("/export-xml")
    fun exportXmlSortRulesFromBody(
        @RequestBody(required = false) body: SortRuleListRequest?,
        @CurrentMailAccount auth: AuthenticatedAccount
    ): ResponseEntity<ByteArray> {
        val rules = body?.rules ?: sortRuleManagementService.getRules(resolveUserKey(auth))
        val folders = fetchFoldersSafe(auth)
        val validated = sortRuleManagementService.validateAndNormalize(rules, folders)
        return buildXmlExportResponse(validated)
    }

    private fun buildXmlExportResponse(rules: List<SortRuleDto>): ResponseEntity<ByteArray> {
        val xmlBytes = SortRuleXmlExporter.export(rules)
        val headers = HttpHeaders().apply {
            contentType = MediaType("application", "xml", StandardCharsets.UTF_8)
            contentDisposition = ContentDisposition.attachment()
                .filename("sort-rules.xml", StandardCharsets.UTF_8)
                .build()
        }
        return ResponseEntity.ok().headers(headers).body(xmlBytes)
    }

    private fun resolveUserKey(auth: AuthenticatedAccount): String =
        ImapConnectionFactory.buildUserKey(auth.serverId(), auth.username())

    private fun fetchFoldersSafe(auth: AuthenticatedAccount): List<FolderDto> {
        val client = mailFolderClient ?: return emptyList()
        if (auth.username() == null) return emptyList()
        return try {
            client.fetchFolders(auth.toCredentials())
        } catch (e: Exception) {
            log.debug("Failed to fetch folders for sort rule validation (falling back to pattern check): {}", e.message)
            emptyList()
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(SortRuleController::class.java)
    }
}

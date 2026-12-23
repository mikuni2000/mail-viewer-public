package com.example.mailapp.controller

import com.example.mailapp.client.MailClient
import com.example.mailapp.client.fetchFolders
import com.example.mailapp.client.testSortRulesChunk
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.MAX_SORT_RULES
import com.example.mailapp.dto.SortRuleImportResponse
import com.example.mailapp.dto.SortRuleListRequest
import com.example.mailapp.dto.SortRuleListResponse
import com.example.mailapp.dto.SortRuleTestChunkRequest
import com.example.mailapp.security.SessionAccountResolver
import com.example.mailapp.security.SessionAccountResolver.AuthenticatedAccount
import com.example.mailapp.security.SessionPasswordCrypto
import com.example.mailapp.service.ImapConnectionFactory
import com.example.mailapp.service.SortRuleManagementService
import com.example.mailapp.service.SortRuleXmlExporter
import jakarta.servlet.http.HttpSession
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import org.springframework.web.multipart.MultipartFile
import java.nio.charset.StandardCharsets
import java.time.Duration

@RestController
@RequestMapping("/api/sort-rules")
class SortRuleController @Autowired constructor(
    private val sortRuleManagementService: SortRuleManagementService,
    @Autowired(required = false) private val mailService: MailClient? = null,
    @Autowired(required = false) accountResolver: SessionAccountResolver? = null,
    @Autowired(required = false) sessionPasswordCrypto: SessionPasswordCrypto? = null,
    @Value("\${app.session.max-lifetime:24h}") maxSessionLifetime: Duration? = null
) {
    private val accountResolver: SessionAccountResolver =
        accountResolver ?: SessionAccountResolver(sessionPasswordCrypto, maxSessionLifetime)

    @GetMapping
    fun getSortRules(session: HttpSession): ResponseEntity<*> =
        withAuthenticatedAccount(session) { auth ->
            val userKey = resolveUserKey(auth)
            val rules = sortRuleManagementService.getRules(userKey)
            ResponseEntity.ok(SortRuleListResponse(rules = rules, maxRules = MAX_SORT_RULES))
        }

    @PutMapping
    fun saveSortRules(
        @RequestBody(required = false) body: SortRuleListRequest?,
        session: HttpSession
    ): ResponseEntity<*> =
        withAuthenticatedAccount(session) { auth ->
            if (body == null) {
                return@withAuthenticatedAccount ResponseEntity.badRequest()
                    .body(mapOf("error" to "リクエストボディが必要です"))
            }
            val userKey = resolveUserKey(auth)
            val folders = fetchFoldersSafe(auth)
            val saved = sortRuleManagementService.saveRules(userKey, body.rules, folders)
            ResponseEntity.ok(SortRuleListResponse(rules = saved, maxRules = MAX_SORT_RULES))
        }

    @PostMapping("/test-chunk")
    fun testSortRulesChunk(
        @RequestBody(required = false) body: SortRuleTestChunkRequest?,
        session: HttpSession
    ): ResponseEntity<*> =
        withAuthenticatedAccount(session) { auth ->
            val targetFolder = body?.folder?.trim().orEmpty()
            if (targetFolder.isEmpty()) {
                return@withAuthenticatedAccount ResponseEntity.badRequest()
                    .body(mapOf("error" to "フォルダー名(folder)の指定が必要です"))
            }
            val uids = body?.uids ?: emptyList()
            if (uids.isEmpty()) {
                return@withAuthenticatedAccount ResponseEntity.badRequest()
                    .body(mapOf("error" to "テスト対象のメールUID(uids)を指定してください"))
            }
            val client = mailService
                ?: return@withAuthenticatedAccount ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(mapOf("error" to "メールサービスが利用できません"))
            val result = client.testSortRulesChunk(
                auth,
                targetFolder,
                uids,
                body?.rules ?: emptyList()
            )
            ResponseEntity.ok(result)
        }

    @PostMapping("/import-xml", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun importXmlSortRules(
        @RequestParam("file", required = false) file: MultipartFile?,
        session: HttpSession
    ): ResponseEntity<*> =
        withAuthenticatedAccount(session) { auth ->
            if (file == null || file.isEmpty) {
                return@withAuthenticatedAccount ResponseEntity.badRequest()
                    .body(mapOf("error" to "XMLファイルを選択してください"))
            }
            val userKey = resolveUserKey(auth)
            val folders = fetchFoldersSafe(auth)
            val imported = file.inputStream.use { stream ->
                sortRuleManagementService.importXml(userKey, stream, folders)
            }
            ResponseEntity.ok(
                SortRuleImportResponse(
                    rules = imported,
                    importedCount = imported.size,
                    maxRules = MAX_SORT_RULES
                )
            )
        }

    @GetMapping("/export-xml")
    fun exportXmlSortRules(session: HttpSession): ResponseEntity<*> =
        withAuthenticatedAccount(session) { auth ->
            val userKey = resolveUserKey(auth)
            val rules = sortRuleManagementService.getRules(userKey)
            buildXmlExportResponse(rules)
        }

    @PostMapping("/export-xml")
    fun exportXmlSortRulesFromBody(
        @RequestBody(required = false) body: SortRuleListRequest?,
        session: HttpSession
    ): ResponseEntity<*> =
        withAuthenticatedAccount(session) { auth ->
            val rules = body?.rules ?: sortRuleManagementService.getRules(resolveUserKey(auth))
            val folders = fetchFoldersSafe(auth)
            val validated = sortRuleManagementService.validateAndNormalize(rules, folders)
            buildXmlExportResponse(validated)
        }

    private fun buildXmlExportResponse(rules: List<com.example.mailapp.dto.SortRuleDto>): ResponseEntity<ByteArray> {
        val xmlBytes = SortRuleXmlExporter.export(rules)
        val headers = HttpHeaders().apply {
            contentType = MediaType("application", "xml", StandardCharsets.UTF_8)
            contentDisposition = ContentDisposition.attachment()
                .filename("sort-rules.xml", StandardCharsets.UTF_8)
                .build()
        }
        return ResponseEntity.ok().headers(headers).body(xmlBytes)
    }

    private inline fun withAuthenticatedAccount(
        session: HttpSession,
        action: (AuthenticatedAccount) -> ResponseEntity<*>
    ): ResponseEntity<*> {
        val auth = accountResolver.resolveAuthenticatedAccount(session)
            ?: return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(mapOf("error" to "ログインが必要です"))
        return try {
            action(auth)
        } catch (e: IllegalArgumentException) {
            ResponseEntity.badRequest().body(mapOf("error" to (e.message ?: "入力内容が不正です")))
        }
    }

    private fun resolveUserKey(auth: AuthenticatedAccount): String {
        return ImapConnectionFactory.buildUserKey(auth.serverId(), auth.username())
    }

    private fun fetchFoldersSafe(auth: AuthenticatedAccount): List<FolderDto> {
        val client = mailService ?: return emptyList()
        if (auth.username() == null) return emptyList()
        return try {
            client.fetchFolders(auth)
        } catch (e: Exception) {
            log.debug("Failed to fetch folders for sort rule validation (falling back to pattern check): {}", e.message)
            emptyList()
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(SortRuleController::class.java)
    }
}

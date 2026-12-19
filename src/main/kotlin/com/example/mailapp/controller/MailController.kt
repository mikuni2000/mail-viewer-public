package com.example.mailapp.controller

import com.example.mailapp.client.*
import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.*
import com.example.mailapp.security.LoginRateLimiter
import com.example.mailapp.security.SessionAccountResolver
import com.example.mailapp.security.SessionAccountResolver.AuthenticatedAccount
import com.example.mailapp.security.SessionPasswordCrypto
import com.example.mailapp.service.AccountAuthService
import com.example.mailapp.service.DebugInfoService
import com.example.mailapp.service.ImapConnectionFactory
import com.example.mailapp.service.MailStreamConsumer
import com.example.mailapp.service.RdapService
import com.example.mailapp.service.SortRuleManagementService
import com.example.mailapp.service.cache.HeaderCacheService
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import jakarta.servlet.http.HttpSession
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.info.BuildProperties
import org.springframework.core.env.Environment
import org.springframework.core.io.InputStreamResource
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import org.springframework.web.multipart.MultipartFile
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean

@RestController
@RequestMapping("/api")
class MailController @Autowired constructor(
    private val imapProperties: ImapProperties,
    private val mailService: MailClient,
    private val rdapService: RdapService,
    private val headerCacheService: HeaderCacheService,
    @Autowired(required = false) accountResolver: SessionAccountResolver?,
    @Autowired(required = false) sessionPasswordCrypto: SessionPasswordCrypto?,
    @Value("\${app.session.max-lifetime:24h}") maxSessionLifetime: Duration?
) {
    private val accountResolver: SessionAccountResolver =
        accountResolver ?: SessionAccountResolver(sessionPasswordCrypto, maxSessionLifetime)

    @Value("\${server.servlet.session.timeout:6h}")
    private var sessionIdleTimeout: Duration = Duration.ofHours(6)

    private var loginRateLimiter: LoginRateLimiter = LoginRateLimiter()

    private val accountAuthService = AccountAuthService(
        imapProperties,
        mailService,
        this.accountResolver,
        this.loginRateLimiter
    )

    @Autowired(required = false)
    private var environment: Environment? = null

    @Autowired(required = false)
    private var stringRedisTemplate: StringRedisTemplate? = null

    @Autowired(required = false)
    private var sortRuleManagementService: SortRuleManagementService? = null

    @Autowired(required = false)
    private var buildProperties: BuildProperties? = null

    @Autowired(required = false)
    private var newMailStateService: com.example.mailapp.service.NewMailStateService? = null

    @Autowired(required = false)
    private var mailAiAnalysisService: com.example.mailapp.service.ai.MailAiAnalysisService? = null

    @Autowired(required = false)
    private var objectMapper: ObjectMapper? = null

    @Autowired(required = false)
    private var injectedAccountAuthService: AccountAuthService? = null

    private fun authService(): AccountAuthService = injectedAccountAuthService ?: accountAuthService

    constructor(
        imapProperties: ImapProperties,
        mailService: MailClient,
        rdapService: RdapService,
        headerCacheService: HeaderCacheService,
        sessionPasswordCrypto: SessionPasswordCrypto?,
        maxSessionLifetime: Duration?
    ) : this(
        imapProperties,
        mailService,
        rdapService,
        headerCacheService,
        SessionAccountResolver(sessionPasswordCrypto, maxSessionLifetime),
        sessionPasswordCrypto,
        maxSessionLifetime
    )

    constructor(
        imapProperties: ImapProperties,
        mailService: MailClient,
        rdapService: RdapService,
        headerCacheService: HeaderCacheService,
        sessionPasswordCrypto: SessionPasswordCrypto?
    ) : this(imapProperties, mailService, rdapService, headerCacheService, sessionPasswordCrypto, Duration.ofHours(24))

    constructor(
        imapProperties: ImapProperties,
        mailService: MailClient,
        rdapService: RdapService,
        headerCacheService: HeaderCacheService
    ) : this(imapProperties, mailService, rdapService, headerCacheService, SessionPasswordCrypto(""), Duration.ofHours(24))

    @Autowired(required = false)
    fun setLoginRateLimiter(loginRateLimiter: LoginRateLimiter?) {
        if (loginRateLimiter != null) {
            this.loginRateLimiter = loginRateLimiter
            this.accountAuthService.loginRateLimiter = loginRateLimiter
            this.injectedAccountAuthService?.loginRateLimiter = loginRateLimiter
        }
    }

    val maxSessionLifetime: Duration
        get() = accountResolver.maxSessionLifetime

    private inline fun withAuthenticatedAccount(
        session: HttpSession,
        action: (AuthenticatedAccount) -> ResponseEntity<*>
    ): ResponseEntity<*> {
        val auth = accountResolver.resolveAuthenticatedAccount(session)
            ?: return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(mapOf("error" to "ログインが必要です"))
        return action(auth)
    }

    /**
     * ドメイン登録情報（RDAP）問い合わせAPI（要ログイン）
     */
    @GetMapping("/domain-info")
    fun getDomainInfo(@RequestParam domain: String, session: HttpSession): ResponseEntity<*> =
        withAuthenticatedAccount(session) { ResponseEntity.ok(rdapService.lookupDomain(domain)) }

    /**
     * 現在のログイン状態、アカウント一覧、利用可能サーバー設定情報を返す
     */
    @GetMapping("/status")
    fun getStatus(session: HttpSession): ResponseEntity<*> =
        authService().getStatus(session, mailAiAnalysisService?.isEnabled() == true)

    /**
     * デバッグ情報表示用（Redis 永続化・キー内訳および application.properties の非機密環境変数を汎用セクション形式で返す）
     */
    @GetMapping("/debug/info")
    fun getDebugInfo(request: HttpServletRequest): ResponseEntity<*> =
        ResponseEntity.ok(
            DebugInfoService(
                accountResolver,
                sessionIdleTimeout,
                environment,
                stringRedisTemplate,
                buildProperties,
                newMailStateService
            ).buildDebugInfo(request)
        )

    /**
     * ログイン（ユーザー名・パスワード・サーバーIDでテストし、成功すればセッションに追加・更新）
     */
    @PostMapping("/login")
    fun login(@RequestBody req: LoginRequest, request: HttpServletRequest, session: HttpSession): ResponseEntity<*> =
        authService().login(req, request, session)

    /**
     * アカウント/タブの切り替え
     */
    @PostMapping("/accounts/switch")
    fun switchAccount(@RequestBody(required = false) body: FolderActionRequest?, session: HttpSession): ResponseEntity<*> =
        authService().switchAccount(body, session)

    /**
     * アカウント個別のログアウト / タブ閉じ
     */
    @DeleteMapping("/accounts/{accountId}")
    fun logoutAccount(@PathVariable accountId: String, session: HttpSession): ResponseEntity<*> =
        authService().logoutAccount(accountId, session)

    /**
     * 全アカウントのログアウト (セッション破棄)
     */
    @PostMapping("/logout")
    fun logout(request: HttpServletRequest, session: HttpSession): ResponseEntity<*> =
        authService().logout(session, request)

    /**
     * フォルダー一覧取得
     */
    @GetMapping("/folders")
    fun getFolders(session: HttpSession): ResponseEntity<*> =
        withAuthenticatedAccount(session) { auth ->
            ResponseEntity.ok(mailService.fetchFolders(auth))
        }

    /**
     * フォルダー別の総通数・未読通数を1つの接続で直列取得（非同期呼び出し用）
     */
    @GetMapping("/folders/counts")
    fun getFolderCounts(session: HttpSession, response: HttpServletResponse): ResponseEntity<*>? {
        val auth = accountResolver.resolveAuthenticatedAccount(session)
            ?: return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(mapOf("error" to "ログインが必要です"))
        val foldersWithCounts = mailService.fetchFolderCounts(auth)
        val evaluation = newMailStateService?.let { svc ->
            val accountKey = svc.buildAccountKey(auth.serverId(), auth.username() ?: "")
            svc.evaluateUidNext(accountKey, foldersWithCounts)
        }
        val payload = evaluation?.evaluatedFolders ?: foldersWithCounts
        val mapper = objectMapper ?: ObjectMapper()
        val jsonBytes = mapper.writeValueAsBytes(payload)
        response.status = HttpServletResponse.SC_OK
        response.contentType = MediaType.APPLICATION_JSON_VALUE
        response.characterEncoding = StandardCharsets.UTF_8.name()
        response.outputStream.write(jsonBytes)
        response.flushBuffer()
        evaluation?.commit?.invoke()
        return null
    }

    /**
     * 新規フォルダー作成
     */
    @PostMapping("/folders")
    fun createFolder(@RequestBody(required = false) body: FolderActionRequest?, session: HttpSession): ResponseEntity<*> =
        withAuthenticatedAccount(session) { auth ->
            val name = body?.name
            mailService.createFolder(auth, name ?: "")
            ResponseEntity.ok(mapOf("success" to true, "name" to (name?.trim() ?: "")))
        }

    /**
     * フォルダー名前変更
     */
    @PostMapping("/folders/rename")
    fun renameFolder(@RequestBody(required = false) body: FolderActionRequest?, session: HttpSession): ResponseEntity<*> =
        withAuthenticatedAccount(session) { auth ->
            val oldName = body?.oldName
            val newName = body?.newName
            mailService.renameFolder(auth, oldName ?: "", newName ?: "")
            val trimmedOld = oldName?.trim() ?: ""
            val trimmedNew = newName?.trim() ?: ""
            val userKey = ImapConnectionFactory.buildUserKey(auth.serverId(), auth.username())
            val updatedSortRulesCount = sortRuleManagementService?.renameTargetFolder(userKey, trimmedOld, trimmedNew) ?: 0
            ResponseEntity.ok(
                mapOf(
                    "success" to true,
                    "oldName" to trimmedOld,
                    "newName" to trimmedNew,
                    "updatedSortRulesCount" to updatedSortRulesCount
                )
            )
        }

    /**
     * フォルダー削除（メールが残っている場合は 409 Conflict）
     */
    @DeleteMapping("/folders")
    fun deleteFolder(@RequestParam folder: String, session: HttpSession): ResponseEntity<*> =
        withAuthenticatedAccount(session) { auth ->
            mailService.deleteFolder(auth, folder)
            ResponseEntity.ok(mapOf("success" to true, "folder" to folder))
        }

    /**
     * .eml ファイルを指定フォルダーへアップロード（IMAP APPEND）
     */
    @PostMapping("/folders/append-eml", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun appendEml(
        @RequestParam("folder") folder: String?,
        @RequestParam("file") file: MultipartFile,
        session: HttpSession
    ): ResponseEntity<*> =
        withAuthenticatedAccount(session) { auth ->
            val targetFolder = requireFolder(folder, "フォルダー名(folder)の指定が必要です")
            if (file.isEmpty) {
                throw IllegalArgumentException("空のファイルはアップロードできません")
            }
            val originalName = file.originalFilename ?: ""
            if (!originalName.lowercase().endsWith(".eml")) {
                throw IllegalArgumentException(".eml 形式のファイルを選択してください")
            }
            file.inputStream.use { stream ->
                mailService.appendEml(auth, targetFolder, stream)
            }
            ResponseEntity.ok(mapOf("success" to true, "folder" to targetFolder))
        }

    /**
     * フォルダー内の全メールUID一覧の取得
     */
    @GetMapping("/messages/uids")
    fun getFolderUids(
        @RequestParam(required = false) folder: String?,
        session: HttpSession
    ): ResponseEntity<*> =
        withAuthenticatedAccount(session) { auth ->
            val targetFolder = requireFolder(folder, "フォルダー名(folder)の指定が必要です")
            val uids = mailService.fetchFolderUids(auth, targetFolder)
            ResponseEntity.ok(mapOf("uids" to uids))
        }

    /**
     * メール一覧または検索結果の取得
     */
    @GetMapping("/messages")
    fun getEmails(
        @RequestParam(required = false) folder: String?,
        @RequestParam(defaultValue = "1") page: Int,
        @RequestParam(defaultValue = "false") refresh: Boolean,
        @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "3m") since: String,
        @RequestParam(defaultValue = "header") target: String,
        @RequestParam(defaultValue = "0") offset: Int,
        @RequestParam(defaultValue = "arrival") sort: String,
        @RequestParam(defaultValue = "all") condition: String,
        @RequestParam(defaultValue = "true") prefetch: Boolean,
        @RequestParam(defaultValue = "false") cacheOnly: Boolean,
        session: HttpSession
    ): ResponseEntity<*> =
        withAuthenticatedAccount(session) { auth ->
            val targetFolder = requireFolder(folder, "フォルダー名(folder)の指定が必要です")
            val effectivePrefetch = prefetch && !cacheOnly
            val size = imapProperties.fetchSize

            val pageResult = mailService.fetchMailPage(
                auth, targetFolder, page, size, refresh, q, since, target, offset, sort, condition, effectivePrefetch, cacheOnly
            )
            ResponseEntity.ok(pageResult)
        }

    /**
     * メール一覧または検索結果のストリーミング逐次取得 (SSE)
     * Cloudflare Quick Tunnel 等の GET レスポンスバッファリングを回避するため POST もサポート
     */
    @RequestMapping(
        value = ["/messages/stream"],
        method = [RequestMethod.GET, RequestMethod.POST],
        produces = [MediaType.TEXT_EVENT_STREAM_VALUE]
    )
    fun streamEmails(
        @RequestParam(required = false) folder: String?,
        @RequestParam(defaultValue = "1") page: Int,
        @RequestParam(defaultValue = "10") chunkSize: Int,
        @RequestParam(defaultValue = "false") refresh: Boolean,
        @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "3m") since: String,
        @RequestParam(defaultValue = "header") target: String,
        @RequestParam(defaultValue = "0") offset: Int,
        @RequestParam(defaultValue = "arrival") sort: String,
        @RequestParam(defaultValue = "all") condition: String,
        @RequestParam(defaultValue = "true") prefetch: Boolean,
        @RequestParam(defaultValue = "false") cacheOnly: Boolean,
        session: HttpSession,
        response: HttpServletResponse
    ): SseEmitter {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-cache, no-transform")
        response.setHeader("X-Accel-Buffering", "no")

        val auth = accountResolver.resolveAuthenticatedAccount(session)
        val emitter = SseEmitter(180_000L)

        if (auth == null) {
            sendSseErrorAndComplete(emitter, "ログインが必要です")
            return emitter
        }
        if (folder.isNullOrBlank()) {
            sendSseErrorAndComplete(emitter, "フォルダー名(folder)の指定が必要です")
            return emitter
        }

        val effectivePrefetch = prefetch && !cacheOnly
        val cancelled = AtomicBoolean(false)
        emitter.onCompletion { cancelled.set(true) }
        emitter.onTimeout { cancelled.set(true) }
        emitter.onError { cancelled.set(true) }

        Thread.startVirtualThread {
            try {
                val consumer = object : MailStreamConsumer {
                    override fun onMeta(meta: MailPageMetaDto) {
                        emitter.send(SseEmitter.event().name("meta").data(meta).comment(SSE_FLUSH_PADDING))
                    }

                    override fun onChunk(chunkIndex: Int, emails: List<MailSummaryDto>) {
                        emitter.send(
                            SseEmitter.event()
                                .name("chunk")
                                .data(mapOf("chunkIndex" to chunkIndex, "emails" to emails))
                                .comment(SSE_FLUSH_PADDING)
                        )
                    }

                    override fun onComplete(totalLoaded: Int) {
                        emitter.send(
                            SseEmitter.event()
                                .name("done")
                                .data(mapOf("status" to "done", "totalLoaded" to totalLoaded))
                                .comment(SSE_FLUSH_PADDING)
                        )
                    }

                    override fun onPrefetch(emails: List<MailSummaryDto>?) {
                        if (!emails.isNullOrEmpty() && !cancelled.get()) {
                            emitter.send(SseEmitter.event().name("prefetch").data(mapOf("emails" to emails)))
                        }
                    }

                    override fun isCancelled(): Boolean = cancelled.get()
                }

                val size = imapProperties.fetchSize
                mailService.streamMailPage(
                    auth, folder, page, size, chunkSize, refresh, q, since, target, offset, sort, condition, effectivePrefetch, cacheOnly, consumer
                )
                emitter.complete()
            } catch (e: Exception) {
                log.error("Error streaming messages for [{}]: {}", auth.username(), e.message, e)
                sendSseErrorAndComplete(emitter, "メール一覧取得エラー: ${e.message}")
            }
        }

        return emitter
    }

    private fun sendSseErrorAndComplete(emitter: SseEmitter, errorMessage: String) {
        try {
            emitter.send(SseEmitter.event().name("error").data(mapOf("error" to errorMessage)).comment(SSE_FLUSH_PADDING))
            emitter.complete()
        } catch (suppressed: Exception) {
            log.debug("Ignored non-fatal exception in sendSseErrorAndComplete: {}", suppressed.toString())
        }
    }

    /**
     * メール詳細取得 (UID & folder指定)
     */
    @GetMapping("/messages/{uid}")
    fun getEmailDetail(
        @PathVariable uid: Long,
        @RequestParam(required = false) folder: String?,
        session: HttpSession
    ): ResponseEntity<*> =
        withAuthenticatedAccount(session) { auth ->
            val targetFolder = requireFolder(folder, "フォルダー名(folder)の指定が必要です")
            val detail = mailService.fetchMailDetailByUid(auth, targetFolder, uid)
            ResponseEntity.ok(detail)
        }

    /**
     * メール AI 診断実行 (UID & folder 指定、キャッシュ優先、refresh=true で強制再診断)
     */
    @PostMapping("/messages/{uid}/ai-analysis")
    fun analyzeEmailWithAi(
        @PathVariable uid: Long,
        @RequestParam(required = false) folder: String?,
        @RequestParam(defaultValue = "false") refresh: Boolean,
        session: HttpSession
    ): ResponseEntity<*> =
        withAuthenticatedAccount(session) { auth ->
            val targetFolder = requireFolder(folder, "フォルダー名(folder)の指定が必要です")
            val service = mailAiAnalysisService
                ?: return@withAuthenticatedAccount ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(mapOf("error" to "AI 診断サービスが利用できません"))
            ResponseEntity.ok(service.analyzeMessage(auth, targetFolder, uid, refresh))
        }

    /**
     * メール AI 診断プロンプトプレビュー取得 (課金なし)
     */
    @GetMapping("/messages/{uid}/ai-analysis/prompt")
    fun getAiAnalysisPromptPreview(
        @PathVariable uid: Long,
        @RequestParam(required = false) folder: String?,
        session: HttpSession
    ): ResponseEntity<*> =
        withAuthenticatedAccount(session) { auth ->
            val targetFolder = requireFolder(folder, "フォルダー名(folder)の指定が必要です")
            val service = mailAiAnalysisService
                ?: return@withAuthenticatedAccount ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(mapOf("error" to "AI 診断サービスが利用できません"))
            ResponseEntity.ok(service.previewPrompt(auth, targetFolder, uid))
        }

    /**
     * 添付ファイルダウンロード (UID, folder, attachmentIndex 指定)
     */
    @GetMapping("/messages/{uid}/attachments/{index}")
    fun downloadAttachment(
        @PathVariable uid: Long,
        @PathVariable index: Int,
        @RequestParam(required = false) folder: String?,
        session: HttpSession
    ): ResponseEntity<*> =
        withAuthenticatedAccount(session) { auth ->
            val targetFolder = requireFolder(folder, "フォルダー名(folder)の指定が必要です")
            val attachmentStream = mailService.openAttachmentStream(auth, targetFolder, uid, index)
                ?: return@withAuthenticatedAccount ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(mapOf("error" to "添付ファイルが見つかりません"))

            val mediaType = try {
                MediaType.parseMediaType(attachmentStream.contentType ?: MediaType.APPLICATION_OCTET_STREAM_VALUE)
            } catch (e: Exception) {
                MediaType.APPLICATION_OCTET_STREAM
            }

            val disposition = ContentDisposition.attachment()
                .filename(attachmentStream.fileName ?: "attachment", StandardCharsets.UTF_8)
                .build()

            val inputStream = attachmentStream.inputStream ?: return ResponseEntity.notFound().build<InputStreamResource>()
            ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .body(InputStreamResource(inputStream))
        }

    /**
     * メール生データ (.eml) ダウンロード (UID, folder 指定)
     */
    @GetMapping("/messages/{uid}/eml")
    fun downloadEml(
        @PathVariable uid: Long,
        @RequestParam(required = false) folder: String?,
        session: HttpSession
    ): ResponseEntity<*> =
        withAuthenticatedAccount(session) { auth ->
            val targetFolder = requireFolder(folder, "フォルダー名(folder)の指定が必要です")
            val emlStream = mailService.openEmlStream(auth, targetFolder, uid)
                ?: return@withAuthenticatedAccount ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(mapOf("error" to "メールが見つかりません"))

            val mediaType = MediaType.parseMediaType(emlStream.contentType ?: "message/rfc822")
            val disposition = ContentDisposition.attachment()
                .filename(emlStream.fileName ?: "mail.eml", StandardCharsets.UTF_8)
                .build()

            val inputStream = emlStream.inputStream ?: return ResponseEntity.notFound().build<InputStreamResource>()
            ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .body(InputStreamResource(inputStream))
        }

    /**
     * メールの Flagged（スター）状態を一括更新（単数・複数共通）
     */
    @RequestMapping(value = ["/messages/batch-flagged"], method = [RequestMethod.POST, RequestMethod.PATCH])
    fun batchFlagMessages(
        @RequestBody(required = false) body: BatchMessageRequest?,
        @RequestParam(required = false) folder: String?,
        @RequestParam(required = false) flagged: Boolean?,
        session: HttpSession
    ): ResponseEntity<*> =
        withAuthenticatedAccount(session) { auth ->
            val targetFolder = requireFolder(
                body?.resolveFolder(folder) ?: folder,
                "フォルダー名(folder)の指定が必要です"
            )
            val uids = requireUids(
                body?.resolveUids() ?: emptyList(),
                "更新対象のメールUID(uids)を指定してください"
            )
            val targetFlagged = body?.resolveFlagged(flagged) ?: (flagged == true)

            val updatedFlag = mailService.setMessagesFlagged(auth, targetFolder, uids, targetFlagged)
            ResponseEntity.ok(
                mapOf(
                    "success" to true,
                    "count" to uids.size,
                    "uids" to uids,
                    "flagged" to updatedFlag,
                    "folder" to targetFolder
                )
            )
        }

    /**
     * メールの Seen（未読/既読）状態を一括更新（単数・複数・フォルダー全件共通）
     */
    @RequestMapping(value = ["/messages/batch-seen"], method = [RequestMethod.POST, RequestMethod.PATCH])
    fun batchSeenMessages(
        @RequestBody(required = false) body: BatchMessageRequest?,
        @RequestParam(required = false) folder: String?,
        @RequestParam(required = false) seen: Boolean?,
        session: HttpSession
    ): ResponseEntity<*> =
        withAuthenticatedAccount(session) { auth ->
            val targetFolder = requireFolder(
                body?.resolveFolder(folder) ?: folder,
                "フォルダー名(folder)の指定が必要です"
            )
            val targetSeen = body?.resolveSeen(seen) ?: (seen == true)

            if (body != null && body.isAllMessages()) {
                val updatedSeen = mailService.setFolderMessagesSeen(auth, targetFolder, targetSeen)
                return@withAuthenticatedAccount ResponseEntity.ok(
                    mapOf(
                        "success" to true,
                        "all" to true,
                        "seen" to updatedSeen,
                        "folder" to targetFolder
                    )
                )
            }

            val uids = requireUids(
                body?.resolveUids() ?: emptyList(),
                "更新対象のメールUID(uids)を指定してください"
            )
            val updatedSeen = mailService.setMessagesSeen(auth, targetFolder, uids, targetSeen)
            ResponseEntity.ok(
                mapOf(
                    "success" to true,
                    "count" to uids.size,
                    "uids" to uids,
                    "seen" to updatedSeen,
                    "folder" to targetFolder
                )
            )
        }

    /**
     * メールの一括削除（ごみ箱へ移動 / 単数・複数共通）
     */
    @PostMapping("/messages/batch-delete")
    fun batchDeleteMessages(
        @RequestBody(required = false) body: BatchMessageRequest?,
        @RequestParam(required = false) folder: String?,
        session: HttpSession
    ): ResponseEntity<*> =
        withAuthenticatedAccount(session) { auth ->
            val targetFolder = requireFolder(
                body?.resolveFolder(folder) ?: folder,
                "フォルダー名(folder)の指定が必要です"
            )
            val uids = requireUids(
                body?.resolveUids() ?: emptyList(),
                "削除対象のメールUID(uids)を指定してください"
            )

            mailService.deleteMessages(auth, targetFolder, uids)
            ResponseEntity.ok(mapOf("success" to true, "count" to uids.size, "uids" to uids))
        }

    /**
     * 複数メールの一括フォルダー移動
     */
    @PostMapping("/messages/batch-move")
    fun batchMoveMessages(
        @RequestBody(required = false) body: BatchMessageRequest?,
        @RequestParam(required = false) folder: String?,
        @RequestParam(required = false) targetFolder: String?,
        session: HttpSession
    ): ResponseEntity<*> =
        withAuthenticatedAccount(session) { auth ->
            val sourceFolder = requireFolder(
                body?.resolveFolder(folder) ?: folder,
                "移動元フォルダー名(folder)の指定が必要です"
            )
            val destFolder = requireFolder(
                body?.resolveTargetFolder(targetFolder) ?: targetFolder,
                "移動先フォルダー名(targetFolder)の指定が必要です"
            )
            val uids = requireUids(
                body?.resolveUids() ?: emptyList(),
                "移動対象のメールUID(uids)を指定してください"
            )

            val moveResult = mailService.moveMessagesWithResult(auth, sourceFolder, destFolder, uids)
            if (moveResult.destUids.isNotEmpty()) {
                newMailStateService?.let { svc ->
                    val accountKey = svc.buildAccountKey(auth.serverId(), auth.username() ?: "")
                    svc.recordMovedDestUids(accountKey, destFolder, moveResult.destUids)
                }
            }
            ResponseEntity.ok(moveResult)
        }

    /**
     * メール振り分け処理（単数・複数共通）
     */
    @PostMapping("/messages/batch-dispatch")
    fun batchDispatchMessages(
        @RequestBody(required = false) body: BatchMessageRequest?,
        @RequestParam(required = false) folder: String?,
        session: HttpSession
    ): ResponseEntity<*> =
        withAuthenticatedAccount(session) { auth ->
            val sourceFolder = requireFolder(
                body?.resolveFolder(folder) ?: folder,
                "対象フォルダー名(folder)の指定が必要です"
            )
            val uids = requireUids(
                body?.resolveUids() ?: emptyList(),
                "振り分け対象のメールUID(uids)を指定してください"
            )

            val result = mailService.dispatchMessages(auth, sourceFolder, uids)
            newMailStateService?.let { svc ->
                val accountKey = svc.buildAccountKey(auth.serverId(), auth.username() ?: "")
                result.results?.groupBy { it.targetFolder }?.forEach { (target, items) ->
                    svc.recordMovedDestUids(accountKey, target, items.mapNotNull { it.destUid })
                }
            }
            ResponseEntity.ok(result)
        }

    /**
     * メールボックス容量（IMAP QUOTA）取得
     */
    @GetMapping("/quota")
    fun getQuota(session: HttpSession): ResponseEntity<*> =
        withAuthenticatedAccount(session) { auth ->
            ResponseEntity.ok(mailService.fetchQuota(auth))
        }

    companion object {
        private val log = LoggerFactory.getLogger(MailController::class.java)

        const val SESSION_USER = SessionAccountResolver.SESSION_USER
        const val SESSION_LOGIN_TIME = SessionAccountResolver.SESSION_LOGIN_TIME
        const val SESSION_ACCOUNTS = SessionAccountResolver.SESSION_ACCOUNTS
        const val SESSION_ACTIVE_ACCOUNT_ID = SessionAccountResolver.SESSION_ACTIVE_ACCOUNT_ID
        const val HEADER_ACCOUNT_ID = SessionAccountResolver.HEADER_ACCOUNT_ID
        private val SSE_FLUSH_PADDING = " ".repeat(2048)

        private fun requireFolder(folder: String?, errorMessage: String): String {
            if (folder.isNullOrBlank()) {
                throw IllegalArgumentException(errorMessage)
            }
            return folder
        }

        private fun requireUids(uids: List<Long>?, errorMessage: String): List<Long> {
            if (uids.isNullOrEmpty()) {
                throw IllegalArgumentException(errorMessage)
            }
            return uids
        }
    }
}

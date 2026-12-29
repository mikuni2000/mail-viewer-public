package com.example.mailapp.controller

import com.example.mailapp.client.MailFolderClient
import com.example.mailapp.client.MailMessageCommandClient
import com.example.mailapp.client.MailMessageDetailClient
import com.example.mailapp.client.MailMessageQueryClient
import com.example.mailapp.client.MailPageQuery
import com.example.mailapp.client.toCredentials
import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.BatchDeleteResponseDto
import com.example.mailapp.dto.BatchFlaggedResponseDto
import com.example.mailapp.dto.BatchMessageRequest
import com.example.mailapp.dto.BatchSeenResponseDto
import com.example.mailapp.dto.DispatchResultDto
import com.example.mailapp.dto.FolderUidsResponseDto
import com.example.mailapp.dto.MailDetailDto
import com.example.mailapp.dto.MailPageDto
import com.example.mailapp.dto.MailPageMetaDto
import com.example.mailapp.dto.MailSummaryDto
import com.example.mailapp.dto.MoveResultDto
import com.example.mailapp.security.CurrentMailAccount
import com.example.mailapp.security.SessionAccountResolver.AuthenticatedAccount
import com.example.mailapp.service.MailStreamConsumer
import com.example.mailapp.service.NewMailStateService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.core.io.InputStreamResource
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestMethod
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter
import tools.jackson.databind.ObjectMapper
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean

/**
 * メール一覧・SSEストリーミング・詳細・添付/EML ダウンロード・一括操作用 REST コントローラー。
 */
@RestController
@RequestMapping("/api/messages")
@Tag(name = "Messages", description = "メール一覧・検索・詳細・添付・一括操作")
class MailMessageController @Autowired constructor(
    private val imapProperties: ImapProperties,
    private val mailQueryClient: MailMessageQueryClient,
    private val mailDetailClient: MailMessageDetailClient,
    private val mailCommandClient: MailMessageCommandClient,
    private val mailFolderClient: MailFolderClient,
    private val objectMapper: ObjectMapper,
    @Autowired(required = false) private val newMailStateService: NewMailStateService? = null
) {

    /**
     * フォルダー内の全メールUID一覧の取得
     */
    @GetMapping("/uids")
    fun getFolderUids(
        @RequestParam(required = false) folder: String?,
        @CurrentMailAccount auth: AuthenticatedAccount
    ): ResponseEntity<FolderUidsResponseDto> {
        val targetFolder = requireFolder(folder)
        val uids = mailFolderClient.fetchFolderUids(auth.toCredentials(), targetFolder)
        return ResponseEntity.ok(FolderUidsResponseDto(uids = uids))
    }

    /**
     * メール一覧または検索結果の取得
     */
    @GetMapping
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
        @CurrentMailAccount auth: AuthenticatedAccount
    ): ResponseEntity<MailPageDto> {
        val targetFolder = requireFolder(folder)
        val query = MailPageQuery(
            folderName = targetFolder,
            page = page,
            size = imapProperties.fetchSize,
            refresh = refresh,
            query = q,
            since = since,
            target = target,
            periodOffset = offset,
            sort = sort,
            condition = condition,
            prefetch = prefetch && !cacheOnly,
            cacheOnly = cacheOnly
        )
        return ResponseEntity.ok(mailQueryClient.fetchMailPage(auth.toCredentials(), query))
    }

    /**
     * メール一覧または検索結果のストリーミング逐次取得 (SSE)
     * Cloudflare Quick Tunnel 等の GET レスポンスバッファリングを回避するため POST もサポート
     */
    @Operation(
        summary = "メール一覧・検索結果の SSE ストリーミング取得",
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "SSE ストリーム（meta / chunk / prefetch / done / error イベント）",
                content = [Content(mediaType = MediaType.TEXT_EVENT_STREAM_VALUE, schema = Schema(type = "string"))]
            )
        ]
    )
    @RequestMapping(
        value = ["/stream"],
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
        @CurrentMailAccount auth: AuthenticatedAccount,
        response: HttpServletResponse
    ): SseEmitter {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-cache, no-transform")
        response.setHeader("X-Accel-Buffering", "no")

        val emitter = SseEmitter(180_000L)

        if (folder.isNullOrBlank()) {
            sendSseErrorAndComplete(emitter, "フォルダー名(folder)の指定が必要です")
            return emitter
        }

        val mailQuery = MailPageQuery(
            folderName = folder,
            page = page,
            size = imapProperties.fetchSize,
            refresh = refresh,
            query = q,
            since = since,
            target = target,
            periodOffset = offset,
            sort = sort,
            condition = condition,
            prefetch = prefetch && !cacheOnly,
            cacheOnly = cacheOnly
        )
        val cancelled = AtomicBoolean(false)
        emitter.onCompletion { cancelled.set(true) }
        emitter.onTimeout { cancelled.set(true) }
        emitter.onError { cancelled.set(true) }

        Thread.startVirtualThread {
            com.example.mailapp.service.ImapPoolMetricsContext.start(null)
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
                        val payload = linkedMapOf<String, Any>("status" to "done", "totalLoaded" to totalLoaded)
                        com.example.mailapp.service.ImapPoolMetricsContext.currentStatus()?.let {
                            payload["imapPool"] = it
                        }
                        emitter.send(
                            SseEmitter.event()
                                .name("done")
                                .data(payload)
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

                mailQueryClient.streamMailPage(auth.toCredentials(), mailQuery, chunkSize, consumer)
                emitter.complete()
            } catch (e: Exception) {
                log.error("Error streaming messages for [{}]: {}", auth.username(), e.message, e)
                sendSseErrorAndComplete(emitter, "メール一覧取得エラー: ${e.message}")
            } finally {
                com.example.mailapp.service.ImapPoolMetricsContext.clear()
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
     *
     * フォルダーを閉じる前に JSON を送り切り、末尾の改行で終わりを知らせる（画面はそこで表示に進む）。
     * Cloud Run は応答を終えると CPU をほとんど割り当てないため、閉じ終わるまで応答は終えない。
     */
    @Operation(
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "OK",
                content = [
                    Content(
                        mediaType = MediaType.APPLICATION_JSON_VALUE,
                        schema = Schema(implementation = MailDetailDto::class)
                    )
                ]
            )
        ]
    )
    @GetMapping("/{uid}")
    fun getEmailDetail(
        @PathVariable uid: Long,
        @RequestParam(required = false) folder: String?,
        @CurrentMailAccount auth: AuthenticatedAccount,
        response: HttpServletResponse
    ) {
        val targetFolder = requireFolder(folder)
        mailDetailClient.fetchMailDetailByUid(auth.toCredentials(), targetFolder, uid) { detail ->
            val body = objectMapper.writeValueAsBytes(detail)
            response.contentType = MediaType.APPLICATION_JSON_VALUE
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store, no-transform")
            response.setHeader("X-Accel-Buffering", "no")
            try {
                response.outputStream.write(body)
                response.outputStream.write('\n'.code)
                response.flushBuffer()
            } catch (e: IOException) {
                log.debug("Client disconnected while sending detail of UID #{}: {}", uid, e.message)
            }
        }
    }

    /**
     * 添付ファイルダウンロード (UID, folder, attachmentIndex 指定)
     */
    @Operation(
        summary = "添付ファイルダウンロード",
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "添付ファイルバイナリ",
                content = [Content(mediaType = MediaType.APPLICATION_OCTET_STREAM_VALUE, schema = Schema(type = "string", format = "binary"))]
            )
        ]
    )
    @GetMapping("/{uid}/attachments/{index}")
    fun downloadAttachment(
        @PathVariable uid: Long,
        @PathVariable index: Int,
        @RequestParam(required = false) folder: String?,
        @CurrentMailAccount auth: AuthenticatedAccount
    ): ResponseEntity<InputStreamResource> {
        val targetFolder = requireFolder(folder)
        val attachmentStream = mailDetailClient.openAttachmentStream(auth.toCredentials(), targetFolder, uid, index)
            ?: throw NoSuchElementException("添付ファイルが見つかりません")

        val mediaType = try {
            MediaType.parseMediaType(attachmentStream.contentType ?: MediaType.APPLICATION_OCTET_STREAM_VALUE)
        } catch (e: Exception) {
            MediaType.APPLICATION_OCTET_STREAM
        }

        val disposition = ContentDisposition.attachment()
            .filename(attachmentStream.fileName ?: "attachment", StandardCharsets.UTF_8)
            .build()

        val inputStream = attachmentStream.inputStream
            ?: throw NoSuchElementException("添付ファイルが見つかりません")
        return ResponseEntity.ok()
            .contentType(mediaType)
            .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
            .body(InputStreamResource(inputStream))
    }

    /**
     * メール生データ (.eml) ダウンロード (UID, folder 指定)
     */
    @Operation(
        summary = "メール生データ (.eml) ダウンロード",
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "RFC 822 形式の EML ファイル",
                content = [Content(mediaType = "message/rfc822", schema = Schema(type = "string", format = "binary"))]
            )
        ]
    )
    @GetMapping("/{uid}/eml")
    fun downloadEml(
        @PathVariable uid: Long,
        @RequestParam(required = false) folder: String?,
        @CurrentMailAccount auth: AuthenticatedAccount
    ): ResponseEntity<InputStreamResource> {
        val targetFolder = requireFolder(folder)
        val emlStream = mailDetailClient.openEmlStream(auth.toCredentials(), targetFolder, uid)
            ?: throw NoSuchElementException("メールが見つかりません")

        val mediaType = MediaType.parseMediaType(emlStream.contentType ?: "message/rfc822")
        val disposition = ContentDisposition.attachment()
            .filename(emlStream.fileName ?: "mail.eml", StandardCharsets.UTF_8)
            .build()

        val inputStream = emlStream.inputStream
            ?: throw NoSuchElementException("メールが見つかりません")
        return ResponseEntity.ok()
            .contentType(mediaType)
            .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
            .body(InputStreamResource(inputStream))
    }

    /**
     * メールの Flagged（スター）状態を一括更新（単数・複数共通）
     */
    @RequestMapping(value = ["/batch-flagged"], method = [RequestMethod.POST, RequestMethod.PATCH])
    fun batchFlagMessages(
        @RequestBody(required = false) body: BatchMessageRequest?,
        @RequestParam(required = false) folder: String?,
        @RequestParam(required = false) flagged: Boolean?,
        @CurrentMailAccount auth: AuthenticatedAccount
    ): ResponseEntity<BatchFlaggedResponseDto> {
        val targetFolder = requireFolder(body?.resolveFolder(folder) ?: folder)
        val uids = requireUids(body?.resolveUids() ?: emptyList(), "更新対象のメールUID(uids)を指定してください", maxFlagBatchUids())
        val targetFlagged = body?.resolveFlagged(flagged) ?: (flagged == true)

        val updatedFlag = mailCommandClient.setMessagesFlagged(auth.toCredentials(), targetFolder, uids, targetFlagged)
        return ResponseEntity.ok(
            BatchFlaggedResponseDto(
                success = true,
                count = uids.size,
                uids = uids,
                flagged = updatedFlag,
                folder = targetFolder
            )
        )
    }

    /**
     * メールの Seen（未読/既読）状態を一括更新（単数・複数・フォルダー全件共通）
     */
    @RequestMapping(value = ["/batch-seen"], method = [RequestMethod.POST, RequestMethod.PATCH])
    fun batchSeenMessages(
        @RequestBody(required = false) body: BatchMessageRequest?,
        @RequestParam(required = false) folder: String?,
        @RequestParam(required = false) seen: Boolean?,
        @CurrentMailAccount auth: AuthenticatedAccount
    ): ResponseEntity<BatchSeenResponseDto> {
        val targetFolder = requireFolder(body?.resolveFolder(folder) ?: folder)
        val targetSeen = body?.resolveSeen(seen) ?: (seen == true)

        if (body != null && body.isAllMessages()) {
            val updatedSeen = mailCommandClient.setFolderMessagesSeen(auth.toCredentials(), targetFolder, targetSeen)
            return ResponseEntity.ok(
                BatchSeenResponseDto(
                    success = true,
                    folder = targetFolder,
                    seen = updatedSeen,
                    all = true
                )
            )
        }

        val uids = requireUids(body?.resolveUids() ?: emptyList(), "更新対象のメールUID(uids)を指定してください", maxFlagBatchUids())
        val updatedSeen = mailCommandClient.setMessagesSeen(auth.toCredentials(), targetFolder, uids, targetSeen)
        return ResponseEntity.ok(
            BatchSeenResponseDto(
                success = true,
                folder = targetFolder,
                seen = updatedSeen,
                count = uids.size,
                uids = uids
            )
        )
    }

    private fun maxFlagBatchUids(): Int = maxOf(MAX_FLAG_BATCH_UIDS, imapProperties.fetchSize)

    /**
     * メールの一括削除（ごみ箱へ移動 / 単数・複数共通）
     */
    @PostMapping("/batch-delete")
    fun batchDeleteMessages(
        @RequestBody(required = false) body: BatchMessageRequest?,
        @RequestParam(required = false) folder: String?,
        @CurrentMailAccount auth: AuthenticatedAccount
    ): ResponseEntity<BatchDeleteResponseDto> {
        val targetFolder = requireFolder(body?.resolveFolder(folder) ?: folder)
        val uids = requireUids(body?.resolveUids() ?: emptyList(), "削除対象のメールUID(uids)を指定してください")

        mailCommandClient.deleteMessages(auth.toCredentials(), targetFolder, uids)
        return ResponseEntity.ok(BatchDeleteResponseDto(success = true, count = uids.size, uids = uids))
    }

    /**
     * 複数メールの一括フォルダー移動
     */
    @PostMapping("/batch-move")
    fun batchMoveMessages(
        @RequestBody(required = false) body: BatchMessageRequest?,
        @RequestParam(required = false) folder: String?,
        @RequestParam(required = false) targetFolder: String?,
        @CurrentMailAccount auth: AuthenticatedAccount
    ): ResponseEntity<MoveResultDto> {
        val sourceFolder = requireFolder(body?.resolveFolder(folder) ?: folder, "移動元フォルダー名(folder)の指定が必要です")
        val destFolder = requireFolder(
            body?.resolveTargetFolder(targetFolder) ?: targetFolder,
            "移動先フォルダー名(targetFolder)の指定が必要です"
        )
        val uids = requireUids(body?.resolveUids() ?: emptyList(), "移動対象のメールUID(uids)を指定してください")

        val moveResult = mailCommandClient.moveMessagesWithResult(auth.toCredentials(), sourceFolder, destFolder, uids)
        if (moveResult.destUids.isNotEmpty()) {
            newMailStateService?.let { svc ->
                val accountKey = svc.buildAccountKey(auth.serverId(), auth.username() ?: "")
                svc.recordMovedDestUids(accountKey, destFolder, moveResult.destUids)
            }
        }
        return ResponseEntity.ok(moveResult)
    }

    /**
     * メール振り分け処理（単数・複数共通）
     */
    @PostMapping("/batch-dispatch")
    fun batchDispatchMessages(
        @RequestBody(required = false) body: BatchMessageRequest?,
        @RequestParam(required = false) folder: String?,
        @CurrentMailAccount auth: AuthenticatedAccount
    ): ResponseEntity<DispatchResultDto> {
        val sourceFolder = requireFolder(body?.resolveFolder(folder) ?: folder, "対象フォルダー名(folder)の指定が必要です")
        val uids = requireUids(body?.resolveUids() ?: emptyList(), "振り分け対象のメールUID(uids)を指定してください")

        val result = mailCommandClient.dispatchMessages(auth.toCredentials(), sourceFolder, uids)
        newMailStateService?.let { svc ->
            val accountKey = svc.buildAccountKey(auth.serverId(), auth.username() ?: "")
            result.results?.groupBy { it.targetFolder }?.forEach { (target, items) ->
                svc.recordMovedDestUids(accountKey, target, items.mapNotNull { it.destUid })
            }
        }
        return ResponseEntity.ok(result)
    }

    companion object {
        private val log = LoggerFactory.getLogger(MailMessageController::class.java)
        private val SSE_FLUSH_PADDING = " ".repeat(2048)
    }
}

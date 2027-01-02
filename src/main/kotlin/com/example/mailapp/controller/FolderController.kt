package com.example.mailapp.controller

import com.example.mailapp.client.MailFolderClient
import com.example.mailapp.client.MailMessageCommandClient
import com.example.mailapp.client.toCredentials
import com.example.mailapp.dto.AppendEmlResponseDto
import com.example.mailapp.dto.CreateFolderRequest
import com.example.mailapp.dto.CreateFolderResponseDto
import com.example.mailapp.dto.DeleteFolderResponseDto
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.QuotaDto
import com.example.mailapp.dto.RenameFolderRequest
import com.example.mailapp.dto.RenameFolderResponseDto
import com.example.mailapp.security.CurrentMailAccount
import com.example.mailapp.security.SessionAccountResolver.AuthenticatedAccount
import com.example.mailapp.service.ImapConnectionFactory
import com.example.mailapp.service.ImapPoolMetricsContext
import com.example.mailapp.service.NewMailStateService
import com.example.mailapp.service.SortRuleManagementService
import tools.jackson.databind.ObjectMapper
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.ArraySchema
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.servlet.http.HttpServletResponse
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import java.nio.charset.StandardCharsets

/**
 * フォルダー管理・通数取得・EML APPEND・メールボックス容量（QUOTA）取得用 REST コントローラー。
 */
@RestController
@RequestMapping("/api")
@Tag(name = "Folders", description = "フォルダー管理・通数・容量取得")
class FolderController @Autowired constructor(
    private val mailFolderClient: MailFolderClient,
    private val mailMessageCommandClient: MailMessageCommandClient,
    private val objectMapper: ObjectMapper,
    @Autowired(required = false) private val sortRuleManagementService: SortRuleManagementService? = null,
    @Autowired(required = false) private val newMailStateService: NewMailStateService? = null
) {

    /**
     * フォルダー一覧取得
     */
    @GetMapping("/folders")
    fun getFolders(@CurrentMailAccount auth: AuthenticatedAccount): ResponseEntity<List<FolderDto>> =
        ResponseEntity.ok(mailFolderClient.fetchFolders(auth.toCredentials()))

    /**
     * フォルダー別の総通数・未読通数を1つの接続で直列取得（非同期呼び出し用）
     * レスポンス送信完了（flush）後に、新着の確認済み位置を進める。
     */
    @Operation(
        summary = "フォルダー別通数・未読通数一覧の取得",
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "OK",
                content = [
                    Content(
                        mediaType = MediaType.APPLICATION_JSON_VALUE,
                        array = ArraySchema(schema = Schema(implementation = FolderDto::class))
                    )
                ]
            )
        ]
    )
    @GetMapping("/folders/counts", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun getFolderCounts(
        @RequestParam(defaultValue = "false") background: Boolean = false,
        @CurrentMailAccount auth: AuthenticatedAccount,
        response: HttpServletResponse
    ) {
        val credentials = auth.toCredentials()
        val evaluation = ImapPoolMetricsContext.withSkipPoolReturnOnMiss(background) {
            val folders = mailFolderClient.fetchFolderCounts(credentials)
            newMailStateService?.let { svc ->
                val accountKey = svc.buildAccountKey(auth.serverId(), auth.username() ?: "")
                svc.evaluate(accountKey, folders) { from, to ->
                    mailFolderClient.countUnseenInbox(credentials, from, to)
                }
            } ?: NewMailStateService.Evaluation(folders) {}
        }
        val jsonBytes = objectMapper.writeValueAsBytes(evaluation.folders)
        response.status = HttpServletResponse.SC_OK
        response.contentType = MediaType.APPLICATION_JSON_VALUE
        response.characterEncoding = StandardCharsets.UTF_8.name()
        response.outputStream.write(jsonBytes)
        response.flushBuffer()
        evaluation.commit()
    }

    /**
     * 新規フォルダー作成
     */
    @PostMapping("/folders")
    fun createFolder(
        @RequestBody(required = false) body: CreateFolderRequest?,
        @CurrentMailAccount auth: AuthenticatedAccount
    ): ResponseEntity<CreateFolderResponseDto> {
        val name = body?.name
        mailFolderClient.createFolder(auth.toCredentials(), name ?: "")
        return ResponseEntity.ok(CreateFolderResponseDto(success = true, name = name?.trim() ?: ""))
    }

    /**
     * フォルダー名前変更
     */
    @PostMapping("/folders/rename")
    fun renameFolder(
        @RequestBody(required = false) body: RenameFolderRequest?,
        @CurrentMailAccount auth: AuthenticatedAccount
    ): ResponseEntity<RenameFolderResponseDto> {
        val oldName = body?.oldName
        val newName = body?.newName
        val userKey = ImapConnectionFactory.buildUserKey(auth.serverId(), auth.username())
        // ルールを読めないまま名前を変えると振り分け先が旧名で残るため、変更前に読み込めることを確認する
        sortRuleManagementService?.getRules(userKey)
        mailFolderClient.renameFolder(auth.toCredentials(), oldName ?: "", newName ?: "")
        val trimmedOld = oldName?.trim() ?: ""
        val trimmedNew = newName?.trim() ?: ""
        val updatedSortRulesCount = sortRuleManagementService?.renameTargetFolder(userKey, trimmedOld, trimmedNew) ?: 0
        return ResponseEntity.ok(
            RenameFolderResponseDto(
                success = true,
                oldName = trimmedOld,
                newName = trimmedNew,
                updatedSortRulesCount = updatedSortRulesCount
            )
        )
    }

    /**
     * フォルダー削除（メールが残っている場合は 409 Conflict）
     */
    @DeleteMapping("/folders")
    fun deleteFolder(
        @RequestParam folder: String,
        @CurrentMailAccount auth: AuthenticatedAccount
    ): ResponseEntity<DeleteFolderResponseDto> {
        mailFolderClient.deleteFolder(auth.toCredentials(), folder)
        return ResponseEntity.ok(DeleteFolderResponseDto(success = true, folder = folder))
    }

    /**
     * .eml ファイルを指定フォルダーへアップロード（IMAP APPEND）
     */
    @PostMapping("/folders/append-eml", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun appendEml(
        @RequestParam("folder") folder: String?,
        @RequestParam("file") file: MultipartFile,
        @CurrentMailAccount auth: AuthenticatedAccount
    ): ResponseEntity<AppendEmlResponseDto> {
        val targetFolder = requireFolder(folder)
        if (file.isEmpty) {
            throw IllegalArgumentException("空のファイルはアップロードできません")
        }
        val originalName = file.originalFilename ?: ""
        if (!originalName.lowercase().endsWith(".eml")) {
            throw IllegalArgumentException(".eml 形式のファイルを選択してください")
        }
        file.inputStream.use { stream ->
            mailMessageCommandClient.appendEml(auth.toCredentials(), targetFolder, stream)
        }
        return ResponseEntity.ok(AppendEmlResponseDto(success = true, folder = targetFolder))
    }

    /**
     * メールボックス容量（IMAP QUOTA）取得
     */
    @GetMapping("/quota")
    fun getQuota(@CurrentMailAccount auth: AuthenticatedAccount): ResponseEntity<QuotaDto> =
        ResponseEntity.ok(mailFolderClient.fetchQuota(auth.toCredentials()))
}

package com.example.mailapp.controller

import com.example.mailapp.dto.DraftSaveResultDto
import com.example.mailapp.dto.SendMailRequest
import com.example.mailapp.dto.SendMailResultDto
import com.example.mailapp.security.CurrentMailAccount
import com.example.mailapp.security.SessionAccountResolver.AuthenticatedAccount
import com.example.mailapp.service.SmtpMailService
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile

/**
 * メール送信および下書き保存用 REST API コントローラー。
 */
@RestController
@RequestMapping("/api/messages")
@Tag(name = "MailSend", description = "メール送信・下書き保存")
class MailSendController(
    private val smtpMailService: SmtpMailService
) {

    /**
     * メール送信（JSONリクエスト / 添付なし）
     */
    @PostMapping("/send", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun sendMailJson(
        @RequestBody request: SendMailRequest,
        @CurrentMailAccount auth: AuthenticatedAccount
    ): ResponseEntity<SendMailResultDto> =
        ResponseEntity.ok(
            smtpMailService.sendMail(
                serverId = auth.serverId(),
                username = auth.username() ?: "",
                password = auth.password,
                request = request,
                attachments = emptyList()
            )
        )

    /**
     * メール送信（Multipartリクエスト / 添付ファイル対応）
     */
    @PostMapping("/send", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun sendMailMultipart(
        @RequestPart("payload") request: SendMailRequest,
        @RequestPart("files", required = false) files: List<MultipartFile>?,
        @CurrentMailAccount auth: AuthenticatedAccount
    ): ResponseEntity<SendMailResultDto> =
        ResponseEntity.ok(
            smtpMailService.sendMail(
                serverId = auth.serverId(),
                username = auth.username() ?: "",
                password = auth.password,
                request = request,
                attachments = files ?: emptyList()
            )
        )

    /**
     * 下書き保存（JSONリクエスト / 添付なし）
     */
    @PostMapping("/drafts", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun saveDraftJson(
        @RequestBody request: SendMailRequest,
        @CurrentMailAccount auth: AuthenticatedAccount
    ): ResponseEntity<DraftSaveResultDto> =
        ResponseEntity.ok(
            smtpMailService.saveDraft(
                serverId = auth.serverId(),
                username = auth.username() ?: "",
                password = auth.password,
                request = request,
                attachments = emptyList()
            )
        )

    /**
     * 下書き保存（Multipartリクエスト / 添付ファイル対応）
     */
    @PostMapping("/drafts", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun saveDraftMultipart(
        @RequestPart("payload") request: SendMailRequest,
        @RequestPart("files", required = false) files: List<MultipartFile>?,
        @CurrentMailAccount auth: AuthenticatedAccount
    ): ResponseEntity<DraftSaveResultDto> =
        ResponseEntity.ok(
            smtpMailService.saveDraft(
                serverId = auth.serverId(),
                username = auth.username() ?: "",
                password = auth.password,
                request = request,
                attachments = files ?: emptyList()
            )
        )
}

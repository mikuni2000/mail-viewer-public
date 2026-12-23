package com.example.mailapp.controller

import com.example.mailapp.dto.DraftSaveResultDto
import com.example.mailapp.dto.SendMailRequest
import com.example.mailapp.dto.SendMailResultDto
import com.example.mailapp.security.SessionAccountResolver
import com.example.mailapp.security.SessionAccountResolver.AuthenticatedAccount
import com.example.mailapp.security.SessionPasswordCrypto
import com.example.mailapp.service.SmtpMailService
import jakarta.servlet.http.HttpSession
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import java.time.Duration

/**
 * メール送信および下書き保存用 REST API コントローラー。
 */
@RestController
@RequestMapping("/api/messages")
class MailSendController @Autowired constructor(
    private val smtpMailService: SmtpMailService,
    @Autowired(required = false) accountResolver: SessionAccountResolver?,
    @Autowired(required = false) sessionPasswordCrypto: SessionPasswordCrypto?,
    @Value("\${app.session.max-lifetime:24h}") maxSessionLifetime: Duration?
) {
    private val accountResolver: SessionAccountResolver =
        accountResolver ?: SessionAccountResolver(sessionPasswordCrypto, maxSessionLifetime)

    private inline fun withAuthenticatedAccount(
        session: HttpSession,
        action: (AuthenticatedAccount) -> ResponseEntity<*>
    ): ResponseEntity<*> {
        val auth = accountResolver.resolveAuthenticatedAccount(session)
            ?: return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(mapOf("error" to "ログインが必要です"))
        return action(auth)
    }

    /**
     * メール送信（JSONリクエスト / 添付なし）
     */
    @PostMapping("/send", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun sendMailJson(
        @RequestBody request: SendMailRequest,
        session: HttpSession
    ): ResponseEntity<*> = withAuthenticatedAccount(session) { auth ->
        val result: SendMailResultDto = smtpMailService.sendMail(
            serverId = auth.serverId(),
            username = auth.username() ?: "",
            password = auth.password,
            request = request,
            attachments = emptyList()
        )
        ResponseEntity.ok(result)
    }

    /**
     * メール送信（Multipartリクエスト / 添付ファイル対応）
     */
    @PostMapping("/send", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun sendMailMultipart(
        @RequestPart("payload") request: SendMailRequest,
        @RequestPart("files", required = false) files: List<MultipartFile>?,
        session: HttpSession
    ): ResponseEntity<*> = withAuthenticatedAccount(session) { auth ->
        val result: SendMailResultDto = smtpMailService.sendMail(
            serverId = auth.serverId(),
            username = auth.username() ?: "",
            password = auth.password,
            request = request,
            attachments = files ?: emptyList()
        )
        ResponseEntity.ok(result)
    }

    /**
     * 下書き保存（JSONリクエスト / 添付なし）
     */
    @PostMapping("/drafts", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun saveDraftJson(
        @RequestBody request: SendMailRequest,
        session: HttpSession
    ): ResponseEntity<*> = withAuthenticatedAccount(session) { auth ->
        val result: DraftSaveResultDto = smtpMailService.saveDraft(
            serverId = auth.serverId(),
            username = auth.username() ?: "",
            password = auth.password,
            request = request,
            attachments = emptyList()
        )
        ResponseEntity.ok(result)
    }

    /**
     * 下書き保存（Multipartリクエスト / 添付ファイル対応）
     */
    @PostMapping("/drafts", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun saveDraftMultipart(
        @RequestPart("payload") request: SendMailRequest,
        @RequestPart("files", required = false) files: List<MultipartFile>?,
        session: HttpSession
    ): ResponseEntity<*> = withAuthenticatedAccount(session) { auth ->
        val result: DraftSaveResultDto = smtpMailService.saveDraft(
            serverId = auth.serverId(),
            username = auth.username() ?: "",
            password = auth.password,
            request = request,
            attachments = files ?: emptyList()
        )
        ResponseEntity.ok(result)
    }
}

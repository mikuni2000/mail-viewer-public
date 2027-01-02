package com.example.mailapp.service

import com.example.mailapp.client.MailAuthenticationException
import com.example.mailapp.client.MailClientException
import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.DraftSaveResultDto
import com.example.mailapp.dto.FolderRole
import com.example.mailapp.dto.SendMailRequest
import com.example.mailapp.dto.SendMailResultDto
import jakarta.activation.DataHandler
import jakarta.mail.AuthenticationFailedException
import jakarta.mail.Flags
import jakarta.mail.Folder
import jakarta.mail.Message
import jakarta.mail.MessagingException
import jakarta.mail.Part
import jakarta.mail.Session
import jakarta.mail.Store
import jakarta.mail.UIDFolder
import jakarta.mail.internet.AddressException
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeBodyPart
import jakarta.mail.internet.MimeMessage
import jakarta.mail.internet.MimeMultipart
import jakarta.mail.internet.MimeUtility
import jakarta.mail.util.ByteArrayDataSource
import org.eclipse.angus.mail.imap.IMAPFolder
import org.jsoup.Jsoup
import org.jsoup.safety.Safelist
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.web.multipart.MultipartFile
import java.nio.charset.StandardCharsets
import java.util.Date
import java.util.Properties

/**
 * SMTPS (465 SSL) によるメール送信、送信済みフォルダーへの IMAP APPEND 保存、
 * および下書きフォルダー（Drafts）への保存・更新を担うサービス。
 *
 * 非SSL・STARTTLS はサポートせず、SMTPS (465 SSL) および IMAPS (SSL) のみを使用する。
 */
@Service
open class SmtpMailService(
    private val imapProperties: ImapProperties,
    private val folderSupport: ImapFolderSupport,
    private val connections: ImapConnectionFactory
) {
    /**
     * メールを SMTPS (465 SSL) で送信し、送信済みフォルダーへ保存（および元下書きの削除）を行う。
     */
    fun sendMail(
        serverId: String?,
        username: String,
        password: String,
        request: SendMailRequest,
        attachments: List<MultipartFile> = emptyList()
    ): SendMailResultDto {
        val server = imapProperties.getServer(serverId)
        val smtpHost = imapProperties.resolveSmtpHost(server)
        val smtpPort = imapProperties.resolveSmtpPort(server)
        validateSmtpSettings(smtpHost, smtpPort)

        val session = createSmtpsSession(smtpHost, smtpPort, server.authType)
        val mimeMessage = buildMimeMessage(session, server, username, request, attachments, isDraft = false)
        val messageId = mimeMessage.messageID

        try {
            dispatchTransport(session, smtpHost, smtpPort, username, password, mimeMessage)
            log.info(
                "Sent mail via SMTPS {}:{} [server:{}] user={} messageId={}",
                smtpHost, smtpPort, server.id, username, messageId
            )
        } catch (e: AuthenticationFailedException) {
            throw MailAuthenticationException("SMTP 認証に失敗しました", e)
        } catch (e: MessagingException) {
            if (e.cause is AuthenticationFailedException) {
                throw MailAuthenticationException("SMTP 認証に失敗しました", e)
            }
            throw MailClientException("メール送信に失敗しました: ${e.message}", e)
        }

        // 送信自体は完了しているため、IMAP Sent 保存や下書き削除の失敗で 500 を返さず warning で通知する
        var savedToSent = false
        var sentFolder: String? = null
        var sentUid: Long? = null
        val warnings = mutableListOf<String>()

        try {
            val imapResult = appendToSentAndCleanupDraft(serverId, username, password, mimeMessage, request)
            savedToSent = imapResult.savedToSent
            sentFolder = imapResult.sentFolder
            sentUid = imapResult.sentUid
            if (!savedToSent) {
                warnings.add("送信済みフォルダーが見つからなかったため、送信済み控えを保存できませんでした")
                if (request.draftUid != null) {
                    warnings.add("元の下書きは残しています")
                }
            }
            if (imapResult.draftCleanupWarning != null) {
                warnings.add(imapResult.draftCleanupWarning)
            }
        } catch (e: Exception) {
            log.warn("Mail was sent (messageId={}), but failed to update IMAP Sent/Drafts: {}", messageId, e.message)
            warnings.add("メールは送信されましたが、送信済みフォルダーへの保存に失敗しました: ${e.message}")
        }

        return SendMailResultDto(
            success = true,
            messageId = messageId,
            savedToSent = savedToSent,
            sentFolder = sentFolder,
            sentUid = sentUid,
            warning = warnings.takeIf { it.isNotEmpty() }?.joinToString(" / ")
        )
    }

    /**
     * 下書きフォルダー（Drafts）へメールを保存する。
     * request.draftUid が指定されている場合は新規保存が成功した後に旧下書きを削除する。
     */
    fun saveDraft(
        serverId: String?,
        username: String,
        password: String,
        request: SendMailRequest,
        attachments: List<MultipartFile> = emptyList()
    ): DraftSaveResultDto {
        val server = imapProperties.getServer(serverId)
        val session = Session.getInstance(Properties())
        val mimeMessage = buildMimeMessage(session, server, username, request, attachments, isDraft = true)

        return connections.withStore(serverId, username, password) { store ->
            val draftsFolderName = resolveRoleFolderName(store, FolderRole.DRAFTS)
                ?: throw IllegalStateException("下書きフォルダー（Drafts）が見つかりません")

            mimeMessage.setFlag(Flags.Flag.DRAFT, true)
            mimeMessage.setFlag(Flags.Flag.SEEN, true)

            val appendedUid = appendMessageToFolder(store, draftsFolderName, mimeMessage)
            log.info(
                "Saved draft to [{}] uid={} [server:{}] user={}",
                draftsFolderName, appendedUid, server.id, username
            )

            if (request.draftUid != null) {
                val oldFolderName = request.draftFolder?.takeIf { it.isNotBlank() } ?: draftsFolderName
                try {
                    deleteDraftByUid(store, oldFolderName, request.draftUid)
                } catch (e: MessagingException) {
                    // 新しい下書きは保存済みのため、旧下書きが残るだけの失敗では保存自体を失敗にしない
                    log.warn("Draft saved, but failed to delete old draft uid={}: {}", request.draftUid, e.message)
                }
            }
            DraftSaveResultDto(
                success = true,
                folder = draftsFolderName,
                uid = appendedUid
            )
        }
    }

    internal fun validateSmtpSettings(smtpHost: String, smtpPort: Int) {
        if (smtpHost.isBlank()) {
            throw IllegalStateException("SMTP サーバーホストが設定されていません")
        }
        if (smtpPort != REQUIRED_SMTPS_PORT) {
            throw IllegalArgumentException("SMTP は 465 (SSL/SMTPS) のみサポートしています (指定値: $smtpPort)")
        }
    }

    internal fun createSmtpsSession(smtpHost: String, smtpPort: Int, authType: String = "PASSWORD"): Session {
        val props = Properties()
        props["mail.transport.protocol"] = "smtps"
        props["mail.smtps.host"] = smtpHost
        props["mail.smtps.port"] = smtpPort.toString()
        props["mail.smtps.ssl.enable"] = "true"
        props["mail.smtps.starttls.enable"] = "false"
        props["mail.smtps.auth"] = "true"
        if (authType.equals("XOAUTH2", ignoreCase = true)) {
            props["mail.smtps.sasl.enable"] = "true"
            props["mail.smtps.sasl.mechanisms"] = "XOAUTH2"
            props["mail.smtps.auth.mechanisms"] = "XOAUTH2"
            props["mail.smtps.auth.login.disable"] = "true"
            props["mail.smtps.auth.plain.disable"] = "true"
            props["mail.smtps.auth.cram-md5.disable"] = "true"
        } else {
            props["mail.smtps.auth.cram-md5.disable"] = "true"
            props["mail.smtps.auth.mechanisms"] = "PLAIN LOGIN"
            props["mail.smtps.sasl.enable"] = "false"
        }
        props["mail.smtps.timeout"] = imapProperties.timeout.toString()
        props["mail.smtps.connectiontimeout"] = imapProperties.timeout.toString()
        props["mail.smtps.writetimeout"] = imapProperties.timeout.toString()

        val session = Session.getInstance(props)
        if (imapProperties.isDebug) {
            session.debug = true
            session.debugOut = SanitizedMailDebugPrintStream(
                System.out,
                imapProperties.isDebugLogHeader,
                imapProperties.isDebugLogBody
            )
        } else {
            session.debug = false
        }
        return session
    }

    internal fun buildMimeMessage(
        session: Session,
        server: ImapProperties.ServerConfig,
        username: String,
        request: SendMailRequest,
        attachments: List<MultipartFile>,
        isDraft: Boolean
    ): MimeMessage {
        val toAddrs = parseAddresses(request.to, "宛先(To)")
        val ccAddrs = parseAddresses(request.cc, "Cc")
        val bccAddrs = parseAddresses(request.bcc, "Bcc")

        if (!isDraft && toAddrs.isEmpty() && ccAddrs.isEmpty() && bccAddrs.isEmpty()) {
            throw IllegalArgumentException("宛先（To / Cc / Bcc）を1件以上指定してください")
        }

        val subject = request.subject.also { requireNoControlChars(it, "件名(subject)") }
        val fromAddress = resolveFromAddress(server, username, request.fromName)

        val msg = MimeMessage(session)
        msg.setFrom(fromAddress)
        if (toAddrs.isNotEmpty()) {
            msg.setRecipients(Message.RecipientType.TO, toAddrs.toTypedArray())
        }
        if (ccAddrs.isNotEmpty()) {
            msg.setRecipients(Message.RecipientType.CC, ccAddrs.toTypedArray())
        }
        if (bccAddrs.isNotEmpty()) {
            msg.setRecipients(Message.RecipientType.BCC, bccAddrs.toTypedArray())
        }
        msg.setSubject(subject, StandardCharsets.UTF_8.name())
        msg.sentDate = Date()

        request.inReplyTo?.trim()?.takeIf { it.isNotEmpty() }?.let {
            requireNoControlChars(it, "In-Reply-To")
            msg.setHeader("In-Reply-To", it)
        }
        request.references?.trim()?.takeIf { it.isNotEmpty() }?.let {
            requireNoControlChars(it, "References")
            msg.setHeader("References", MimeUtility.fold("References: ".length, it))
        }

        val validAttachments = attachments.filter { !it.isEmpty }
        val hasHtml = !request.htmlBody.isNullOrBlank()
        val bodyContentPart = buildBodyPart(request.textBody, request.htmlBody, hasHtml)

        if (validAttachments.isEmpty()) {
            when (val content = bodyContentPart.content) {
                is MimeMultipart -> msg.setContent(content)
                else -> msg.setText(request.textBody ?: "", StandardCharsets.UTF_8.name())
            }
        } else {
            val mixed = MimeMultipart("mixed")
            mixed.addBodyPart(bodyContentPart)
            for (file in validAttachments) {
                mixed.addBodyPart(buildAttachmentPart(file))
            }
            msg.setContent(mixed)
        }

        msg.saveChanges()
        return msg
    }

    private fun buildBodyPart(textBody: String?, htmlBody: String?, hasHtml: Boolean): MimeBodyPart {
        val part = MimeBodyPart()
        if (!hasHtml) {
            part.setText(textBody ?: "", StandardCharsets.UTF_8.name())
            return part
        }

        val sanitizedHtml = sanitizeOutgoingHtml(htmlBody ?: "")
        val plainFallback = if (!textBody.isNullOrBlank()) textBody else Jsoup.parse(sanitizedHtml).text()

        val alternative = MimeMultipart("alternative")
        val textPart = MimeBodyPart().apply {
            setText(plainFallback, StandardCharsets.UTF_8.name())
        }
        val htmlPart = MimeBodyPart().apply {
            setContent(sanitizedHtml, "text/html; charset=UTF-8")
        }
        alternative.addBodyPart(textPart)
        alternative.addBodyPart(htmlPart)
        part.setContent(alternative)
        return part
    }

    private fun buildAttachmentPart(file: MultipartFile): MimeBodyPart {
        val rawName = file.originalFilename?.takeIf { it.isNotBlank() } ?: "attachment"
        val safeName = sanitizeFilename(rawName)
        val contentType = file.contentType?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
        val bytes = file.bytes

        return MimeBodyPart().apply {
            disposition = Part.ATTACHMENT
            fileName = MimeUtility.encodeText(safeName, StandardCharsets.UTF_8.name(), null)
            dataHandler = DataHandler(ByteArrayDataSource(bytes, contentType))
        }
    }

    private fun sanitizeOutgoingHtml(rawHtml: String): String {
        val safelist = Safelist.relaxed()
            .addAttributes(":all", "style")
            .preserveRelativeLinks(false)
        return Jsoup.clean(rawHtml, safelist)
    }

    private fun resolveFromAddress(
        server: ImapProperties.ServerConfig,
        username: String,
        fromName: String?
    ): InternetAddress {
        val trimmedUser = username.trim()
        requireNoControlChars(trimmedUser, "送信元ユーザー名")
        val addressStr = if (trimmedUser.contains("@")) {
            trimmedUser
        } else {
            throw IllegalArgumentException("送信元メールアドレスを特定できません（ユーザー名にドメイン部が含まれていません）")
        }

        val cleanName = fromName?.trim()?.takeIf { it.isNotEmpty() }?.also {
            requireNoControlChars(it, "送信者表示名")
        }
        return try {
            val addr = if (cleanName != null) {
                InternetAddress(addressStr, cleanName, StandardCharsets.UTF_8.name())
            } else {
                InternetAddress(addressStr, true)
            }
            addr.validate()
            addr
        } catch (e: Exception) {
            throw IllegalArgumentException("送信元メールアドレスが不正です: $addressStr", e)
        }
    }

    private fun parseAddresses(rawList: List<String>, fieldName: String): List<InternetAddress> {
        val result = mutableListOf<InternetAddress>()
        for (raw in rawList) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            requireNoControlChars(trimmed, fieldName)
            try {
                val parsed = InternetAddress.parse(trimmed, true)
                for (addr in parsed) {
                    addr.validate()
                    result.add(addr)
                }
            } catch (e: AddressException) {
                throw IllegalArgumentException("${fieldName}のメールアドレス形式が不正です: $trimmed", e)
            }
        }
        return result
    }

    private fun requireNoControlChars(value: String, fieldName: String) {
        if (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0 || value.indexOf('\u0000') >= 0) {
            throw IllegalArgumentException("${fieldName}に不正な制御文字（改行等）が含まれています")
        }
    }

    private fun sanitizeFilename(name: String): String {
        val base = name.substringAfterLast('/').substringAfterLast('\\')
        return base.replace(Regex("[\\r\\n\\u0000]"), "_").ifBlank { "attachment" }
    }

    protected open fun dispatchTransport(
        session: Session,
        smtpHost: String,
        smtpPort: Int,
        username: String,
        password: String,
        mimeMessage: MimeMessage
    ) {
        val transport = session.getTransport("smtps")
        try {
            transport.connect(smtpHost, smtpPort, username, password)
            transport.sendMessage(mimeMessage, mimeMessage.allRecipients)
        } finally {
            try {
                if (transport.isConnected) {
                    transport.close()
                }
            } catch (e: MessagingException) {
                log.debug("Failed to close SMTPS transport: {}", e.message)
            }
        }
    }

    private data class ImapPostSendResult(
        val savedToSent: Boolean,
        val sentFolder: String?,
        val sentUid: Long?,
        val draftCleanupWarning: String?
    )

    private fun appendToSentAndCleanupDraft(
        serverId: String?,
        username: String,
        password: String,
        mimeMessage: MimeMessage,
        request: SendMailRequest
    ): ImapPostSendResult {
        return connections.withStore(serverId, username, password) { store ->
            val sentFolderName = resolveRoleFolderName(store, FolderRole.SENT)
            var saved = false
            var sentUid: Long? = null
            if (sentFolderName != null) {
                mimeMessage.setFlag(Flags.Flag.SEEN, true)
                sentUid = appendMessageToFolder(store, sentFolderName, mimeMessage)
                saved = true
            }

            var draftWarning: String? = null
            // 控えを保存できていないときは、送信内容が手元に残るよう元の下書きを消さない
            if (saved && request.draftUid != null) {
                try {
                    val draftFolderName = request.draftFolder?.takeIf { it.isNotBlank() }
                        ?: resolveRoleFolderName(store, FolderRole.DRAFTS)
                    if (draftFolderName != null) {
                        deleteDraftByUid(store, draftFolderName, request.draftUid)
                    }
                } catch (e: Exception) {
                    log.warn("Sent mail succeeded, but failed to delete draft uid={}: {}", request.draftUid, e.message)
                    draftWarning = "送信後の元下書き削除に失敗しました"
                }
            }

            ImapPostSendResult(saved, sentFolderName, sentUid, draftWarning)
        }
    }

    private fun resolveRoleFolderName(store: Store, targetRole: FolderRole): String? {
        val folders = folderSupport.listSortedFolders(store)
        return folders.firstOrNull { it.role == targetRole && it.holdsMessages }?.fullName
    }

    private fun appendMessageToFolder(store: Store, folderName: String, mimeMessage: MimeMessage): Long? {
        val folder = store.getFolder(folderName)
        if (!folder.exists()) {
            throw MessagingException("フォルダーが存在しません: $folderName")
        }
        folder.open(Folder.READ_WRITE)
        return try {
            if (folder is IMAPFolder) {
                val appendUids = folder.appendUIDMessages(arrayOf(mimeMessage))
                appendUids?.firstOrNull()?.uid
            } else {
                folder.appendMessages(arrayOf(mimeMessage))
                null
            }
        } finally {
            if (folder.isOpen) {
                folder.close(false)
            }
        }
    }

    private fun deleteDraftByUid(store: Store, folderName: String, uid: Long) {
        val isDraftsFolder = folderSupport.listSortedFolders(store)
            .any { it.fullName == folderName && it.role == FolderRole.DRAFTS }
        if (!isDraftsFolder) {
            throw MessagingException("下書きフォルダーではないため、元のメールを削除しませんでした: $folderName")
        }
        val folder = store.getFolder(folderName)
        if (!folder.exists() || folder !is UIDFolder) {
            return
        }
        folder.open(Folder.READ_WRITE)
        try {
            folder.getMessageByUID(uid)?.let { ImapFolderSupport.deletePermanently(store, folder, arrayOf(it)) }
        } finally {
            if (folder.isOpen) {
                folder.close(false)
            }
        }
    }

    companion object {
        const val REQUIRED_SMTPS_PORT = 465
        private val log = LoggerFactory.getLogger(SmtpMailService::class.java)
    }
}

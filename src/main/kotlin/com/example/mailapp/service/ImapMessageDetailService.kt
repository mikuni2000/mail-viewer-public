package com.example.mailapp.service

import com.example.mailapp.client.MailClientException
import com.example.mailapp.config.AiProperties
import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.AttachmentData
import com.example.mailapp.dto.AttachmentStream
import com.example.mailapp.dto.MailDetailDto
import com.example.mailapp.service.ai.AiPromptConstants
import com.example.mailapp.service.cache.AiAnalysisCacheService
import com.example.mailapp.service.cache.HeaderCacheService
import jakarta.mail.Flags
import jakarta.mail.Folder
import jakarta.mail.FolderClosedException
import jakarta.mail.Message
import jakarta.mail.MessageRemovedException
import jakarta.mail.MessagingException
import jakarta.mail.Store
import jakarta.mail.UIDFolder
import org.slf4j.LoggerFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.time.Duration

/**
 * UID 指定でのメール詳細取得、添付ファイル取得・ストリーミング、および .eml ストリーミング取得を担当するサービス。
 */
class ImapMessageDetailService(
    private val connections: ImapConnectionFactory,
    private val imapProperties: ImapProperties?,
    private val htmlSanitizerService: HtmlSanitizerService?,
    private val domainAuthService: DomainAuthService?,
    private val headerCacheService: HeaderCacheService?,
    private val headerCacheTtl: Duration,
    private val folderSupport: ImapFolderSupport,
    var aiAnalysisCacheService: AiAnalysisCacheService? = null,
    var aiProperties: AiProperties? = null
) {

    private fun defaultFolder(): String = imapProperties?.defaultFolder ?: "INBOX"

    @Throws(MailClientException::class)
    fun fetchMailDetailByUid(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        uid: Long
    ): MailDetailDto? {
        val targetFolder = if (!folderName.isNullOrBlank()) folderName else defaultFolder()
        val userKey = ImapConnectionFactory.buildUserKey(serverId, username)
        return ImapConnectionFactory.withFolderReadLock(userKey, targetFolder) {
            val maxAttempts = 3
            for (attempt in 1..maxAttempts) {
                var store: Store? = null
                try {
                    store = connections.connect(serverId, username, password)
                    val folder = store.getFolder(targetFolder)
                    if (!folder.exists()) {
                        headerCacheService?.evictFolder(userKey, targetFolder)
                        throw MessagingException("フォルダーが見つかりません: $targetFolder")
                    }
                    try {
                        folder.open(Folder.READ_WRITE)
                    } catch (me: MessagingException) {
                        log.debug("Could not open folder [{}] in READ_WRITE mode, fallback to READ_ONLY: {}", targetFolder, me.message)
                        folder.open(Folder.READ_ONLY)
                    }
                    try {
                        val message: Message? = if (folder is UIDFolder) {
                            folder.getMessageByUID(uid)
                        } else {
                            folder.getMessage(uid.toInt())
                        }
                        if (message == null) {
                            throw NoSuchElementException("フォルダー [$targetFolder] 内に UID $uid のメールが見つかりません")
                        }
                        return@withFolderReadLock toDetailDto(message, targetFolder, uid, userKey)
                    } finally {
                        if (folder.isOpen) {
                            folder.close(false)
                        }
                    }
                } catch (e: NoSuchElementException) {
                    throw ImapConnectionFactory.wrapException(MessagingException(e.message))
                } catch (e: IllegalArgumentException) {
                    throw e
                } catch (e: IllegalStateException) {
                    throw e
                } catch (e: Exception) {
                    if (attempt < maxAttempts && isTransientImapFetchException(e)) {
                        log.warn(
                            "Transient IMAP fetch error for UID #{} in [{}] (attempt {}/{}), retrying: {}",
                            uid, targetFolder, attempt, maxAttempts, e.message
                        )
                        try {
                            Thread.sleep(100L * attempt)
                        } catch (_: InterruptedException) {
                            Thread.currentThread().interrupt()
                            throw ImapConnectionFactory.wrapException(e)
                        }
                        continue
                    }
                    throw ImapConnectionFactory.wrapException(e)
                } finally {
                    ImapConnectionFactory.safeClose(store)
                }
            }
            null
        }
    }

    private fun isTransientImapFetchException(throwable: Throwable?): Boolean {
        var current: Throwable? = throwable
        while (current != null) {
            if (current is MessageRemovedException || current is FolderClosedException) {
                return true
            }
            val msg = current.message?.lowercase() ?: ""
            if (msg.contains("failed to fetch") || msg.contains("expunged")) {
                return true
            }
            current = current.cause
        }
        return false
    }

    @Throws(MailClientException::class)
    fun fetchAttachment(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        uid: Long,
        targetIndex: Int
    ): AttachmentData? {
        return try {
            openAttachmentStream(serverId, username, password, folderName, uid, targetIndex)?.use { stream ->
                val data = stream.inputStream?.readAllBytes() ?: ByteArray(0)
                AttachmentData(stream.fileName, stream.contentType, data)
            }
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            throw ImapConnectionFactory.wrapException(e)
        }
    }

    @Throws(MailClientException::class)
    fun openAttachmentStream(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        uid: Long,
        targetIndex: Int
    ): AttachmentStream? {
        val targetFolder = if (!folderName.isNullOrBlank()) folderName else defaultFolder()
        var store: Store? = null
        var folder: Folder? = null
        var transferred = false
        return try {
            store = connections.connect(serverId, username, password)
            folder = store.getFolder(targetFolder)
            try {
                folder.open(Folder.READ_ONLY)
            } catch (me: MessagingException) {
                log.debug("Could not open folder [{}] in READ_ONLY mode: {}", targetFolder, me.message)
                throw me
            }
            val message: Message? = if (folder is UIDFolder) {
                folder.getMessageByUID(uid)
            } else {
                folder.getMessage(uid.toInt())
            }
            if (message == null) {
                throw MessagingException("フォルダー [$targetFolder] 内に UID $uid のメールが見つかりません")
            }
            val part = ImapMessageParser.findAttachmentPart(message, targetIndex, intArrayOf(0)) ?: return null
            val fileName = ImapMessageParser.decodeAttachmentFileName(part.fileName, targetIndex)
            val contentType = ImapMessageParser.cleanContentType(part)
            val rawStream = part.inputStream

            val openedFolder = folder
            val openedStore = store
            val managedStream = object : FilterInputStream(rawStream) {
                private var closed = false

                @Throws(IOException::class)
                override fun close() {
                    if (closed) {
                        return
                    }
                    closed = true
                    try {
                        super.close()
                    } finally {
                        try {
                            if (openedFolder.isOpen) {
                                openedFolder.close(false)
                            }
                        } catch (e: Exception) {
                            log.debug("Failed to close attachment folder: {}", e.message)
                        } finally {
                            ImapConnectionFactory.safeClose(openedStore)
                        }
                    }
                }
            }
            transferred = true
            AttachmentStream(fileName, contentType, managedStream)
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            throw ImapConnectionFactory.wrapException(e)
        } finally {
            if (!transferred) {
                try {
                    if (folder != null && folder.isOpen) {
                        folder.close(false)
                    }
                } catch (ignored: Exception) {
                }
                ImapConnectionFactory.safeClose(store)
            }
        }
    }

    @Throws(MailClientException::class)
    fun openEmlStream(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        uid: Long
    ): AttachmentStream? {
        val targetFolder = if (!folderName.isNullOrBlank()) folderName else defaultFolder()
        var store: Store? = null
        var folder: Folder? = null
        return try {
            store = connections.connect(serverId, username, password)
            folder = store.getFolder(targetFolder)
            try {
                folder.open(Folder.READ_ONLY)
            } catch (me: MessagingException) {
                log.debug("Could not open folder [{}] in READ_ONLY mode: {}", targetFolder, me.message)
                throw me
            }
            val message: Message? = if (folder is UIDFolder) {
                folder.getMessageByUID(uid)
            } else {
                folder.getMessage(uid.toInt())
            }
            if (message == null) {
                throw MessagingException("フォルダー [$targetFolder] 内に UID $uid のメールが見つかりません")
            }

            val subject = try {
                message.subject
            } catch (e: Exception) {
                log.debug("Failed to decode subject for eml filename (uid={}): {}", uid, e.message)
                null
            }
            val fileName = sanitizeEmlFileName(subject)

            val baos = ByteArrayOutputStream()
            message.writeTo(baos)
            AttachmentStream(fileName, "message/rfc822", ByteArrayInputStream(baos.toByteArray()))
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            throw ImapConnectionFactory.wrapException(e)
        } finally {
            try {
                if (folder != null && folder.isOpen) {
                    folder.close(false)
                }
            } catch (ignored: Exception) {
            }
            ImapConnectionFactory.safeClose(store)
        }
    }

    private fun sanitizeEmlFileName(subject: String?): String {
        val cleaned = (subject ?: "")
            .replace(Regex("[\\u0000-\\u001F\\u007F\\\\/:*?\"<>|]"), "_")
            .trim()
            .trimEnd('.', ' ')
        val truncated = if (cleaned.length > 120) cleaned.substring(0, 120).trimEnd('.', ' ') else cleaned
        val base = truncated.ifBlank { "mail" }
        return "$base.eml"
    }

    @Throws(MessagingException::class, IOException::class)
    private fun toDetailDto(msg: Message, folder: String, uid: Long, username: String?): MailDetailDto {
        var uidValidity = 0L
        val parentFolder = msg.folder
        if (parentFolder is UIDFolder) {
            try {
                uidValidity = parentFolder.uidValidity
            } catch (suppressed: Exception) {
                log.debug("Ignored non-fatal exception in toDetailDto: {}", suppressed.toString())
            }
        }

        // RFC 6154 SPECIAL-USE 属性を第一優先としてフォルダーロールを判定
        val folderRole = folderSupport.determineFolderRole(parentFolder)
        val cacheable = username != null && !folderRole.isCacheExcluded()
        // キャッシュにヘッダー全体があるか確認。存在すればIMAPからのヘッダー解析を丸ごとスキップ（スライディング有効期限で延長）
        var header = if (cacheable && headerCacheService != null) {
            headerCacheService.get(username, folder, uidValidity, uid, headerCacheTtl)
        } else {
            null
        }
        if (header == null) {
            header = ImapMessageParser.toCachedHeaderDto(msg, uid, domainAuthService)
            if (cacheable && headerCacheService != null) {
                headerCacheService.put(username, folder, uidValidity, uid, header, headerCacheTtl)
            }
        }

        var seen = isSeen(msg)
        val flagged = isFlagged(msg)
        if (!seen) {
            try {
                if (parentFolder != null && parentFolder.isOpen && parentFolder.mode == Folder.READ_WRITE) {
                    msg.setFlag(Flags.Flag.SEEN, true)
                    seen = true
                    log.info("Marked UID #{} in [{}] as SEEN", uid, folder)
                }
            } catch (e: Exception) {
                log.warn("Failed to set SEEN flag for UID {} in [{}]: {}", uid, folder, e.message)
            }
        }

        val extracted = ImapMessageParser.extractBody(msg)
        val rawHtml = extracted.htmlBody

        val isSentOrDraft = folderRole.isSentOrDrafts()
        val isSpam = folderRole.isSpam()
        val authResult = if (isSentOrDraft) null else header.authResult
        val bimiLogoUrl = if (isSentOrDraft || isSpam || authResult == null || !authResult.isBimiEligible) {
            null
        } else {
            header.bimiLogoUrl?.takeIf { it.startsWith("data:image/") }
        }

        val sanitizedHtml = htmlSanitizerService?.sanitizeAndRewriteLinks(rawHtml, extracted.inlineImages) ?: rawHtml

        log.info(
            "Detail UID #{} in [{}] (role={}) parsed: textLength={}, rawHtmlLength={}, sanitizedHtmlLength={}, attachments={}, inlineImages={}, bimi={}, auth={}",
            uid, folder, folderRole, extracted.textBody.length, rawHtml.length, sanitizedHtml.length,
            extracted.attachments.size, extracted.inlineImages.size, bimiLogoUrl != null,
            authResult?.overallStatus ?: "NONE"
        )

        val internalDate = header.internalDate ?: ImapMessageParser.formatDate(ImapMessageParser.getInternalDateSafe(msg))
        val receivedDate = header.receivedDate ?: internalDate

        val rawAllHeaders = ImapMessageParser.extractRawAllHeaders(msg, uid)
        val messageId = msg.getHeader("Message-ID")?.firstOrNull()?.trim()
        val references = msg.getHeader("References")?.firstOrNull()?.trim()

        val aiSummary = if (!username.isNullOrBlank() && !isSentOrDraft) {
            val cache = aiAnalysisCacheService
            val props = aiProperties
            val provider = props?.normalizedProvider()
            if (cache != null && props != null && provider != null && provider != "none") {
                cache.get(
                    userKey = username,
                    folder = folder,
                    uid = uid
                )?.toSummary()
            } else {
                null
            }
        } else {
            null
        }

        val hasOneClickUnsubscribe = header.hasOneClickUnsubscribe || ImapMessageParser.hasOneClickUnsubscribe(msg)

        return MailDetailDto(
            uid,
            folder,
            header.subject,
            header.from(),
            header.to,
            header.cc,
            header.bcc,
            header.replyTo,
            header.sentDate,
            internalDate,
            receivedDate,
            extracted.textBody,
            sanitizedHtml,
            extracted.attachments,
            seen,
            flagged,
            bimiLogoUrl,
            authResult,
            rawAllHeaders,
            header.fromHeader,
            isSpam,
            folderRole,
            messageId,
            references,
            aiSummary,
            hasOneClickUnsubscribe
        )
    }

    private fun isSeen(msg: Message): Boolean {
        return try {
            msg.isSet(Flags.Flag.SEEN)
        } catch (suppressed: Exception) {
            log.debug("Ignored non-fatal exception in isSeen: {}", suppressed.toString())
            false
        }
    }

    private fun isFlagged(msg: Message): Boolean {
        return try {
            msg.isSet(Flags.Flag.FLAGGED)
        } catch (suppressed: Exception) {
            log.debug("Ignored non-fatal exception in isFlagged: {}", suppressed.toString())
            false
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(ImapMessageDetailService::class.java)
    }
}

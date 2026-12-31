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
import jakarta.mail.FetchProfile
import jakarta.mail.Flags
import jakarta.mail.Folder
import jakarta.mail.FolderClosedException
import jakarta.mail.FolderNotFoundException
import jakarta.mail.Message
import jakarta.mail.MessageRemovedException
import jakarta.mail.MessagingException
import jakarta.mail.Store
import jakarta.mail.UIDFolder
import jakarta.mail.internet.InternetHeaders
import jakarta.mail.internet.MimeMessage
import jakarta.mail.internet.MimeUtility
import org.eclipse.angus.mail.imap.IMAPFolder
import org.eclipse.angus.mail.imap.IMAPMessage
import org.eclipse.angus.mail.imap.protocol.BODY
import org.eclipse.angus.mail.imap.protocol.FLAGS
import org.eclipse.angus.mail.imap.protocol.FetchResponse
import org.eclipse.angus.mail.imap.protocol.UID
import org.slf4j.LoggerFactory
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
    private val aiAnalysisCacheService: AiAnalysisCacheService? = null,
    private val aiProperties: AiProperties? = null
) {

    private fun defaultFolder(): String = imapProperties?.defaultFolder ?: "INBOX"

    @Throws(MailClientException::class)
    fun fetchMailDetailByUid(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        uid: Long,
        onFetched: (MailDetailDto) -> Unit = {}
    ): MailDetailDto? {
        val targetFolder = if (!folderName.isNullOrBlank()) folderName else defaultFolder()
        val userKey = ImapConnectionFactory.buildUserKey(serverId, username)
        return ImapConnectionFactory.withFolderReadLock(userKey, targetFolder) {
            withFetchRetry(targetFolder, uid) {
                var store: Store? = null
                var healthy = false
                try {
                    store = connections.connect(serverId, username, password)
                    val folder = store.getFolder(targetFolder)
                    try {
                        folder.open(Folder.READ_WRITE)
                    } catch (e: FolderNotFoundException) {
                        headerCacheService?.evictFolder(userKey, targetFolder)
                        throw MessagingException("フォルダーが見つかりません: $targetFolder", e)
                    } catch (me: MessagingException) {
                        log.debug("Could not open folder [{}] in READ_WRITE mode, fallback to READ_ONLY: {}", targetFolder, me.message)
                        folder.open(Folder.READ_ONLY)
                    }
                    try {
                        val dto = readDetail(folder, targetFolder, uid, userKey)
                        onFetched(dto)
                        healthy = true
                        dto
                    } finally {
                        // 結果は渡し終えているため、閉じる際の失敗では取り直さず、接続だけを破棄する
                        try {
                            if (folder.isOpen) {
                                folder.close(false)
                            }
                        } catch (e: Exception) {
                            log.debug("Failed to close folder [{}] after reading UID #{}: {}", targetFolder, uid, e.message)
                            healthy = false
                        }
                    }
                } catch (e: NoSuchElementException) {
                    throw ImapConnectionFactory.wrapException(MessagingException(e.message))
                } catch (e: IllegalArgumentException) {
                    throw e
                } catch (e: IllegalStateException) {
                    throw e
                } catch (e: Exception) {
                    throw ImapConnectionFactory.wrapException(e)
                } finally {
                    ImapConnectionFactory.safeClose(store, healthy)
                }
            }
        }
    }

    /** 取得中の移動・削除による一時的な失敗なら、接続からやり直す。 */
    private inline fun <T> withFetchRetry(folderName: String, uid: Long, action: () -> T): T {
        var attempt = 1
        while (true) {
            try {
                return action()
            } catch (e: Exception) {
                if (attempt >= MAX_FETCH_ATTEMPTS || !isTransientImapFetchException(e)) {
                    throw e
                }
                log.warn(
                    "Transient IMAP fetch error for UID #{} in [{}] (attempt {}/{}), retrying: {}",
                    uid, folderName, attempt, MAX_FETCH_ATTEMPTS, e.message
                )
                try {
                    Thread.sleep(100L * attempt)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw e
                }
                attempt++
            }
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
        return withFetchRetry(targetFolder, uid) {
            var store: Store? = null
            var folder: Folder? = null
            var transferred = false
            try {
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
                val attachment = ImapMessageParser.findAttachmentPart(message, targetIndex, intArrayOf(0))?.let { part ->
                    AttachmentStream(
                        ImapMessageParser.decodeAttachmentFileName(part.fileName, targetIndex),
                        ImapMessageParser.cleanContentType(part),
                        part.inputStream
                    )
                }
                // partialfetch=false のため、この時点で中身は全て読み込まれている
                verifyUid(message, uid)
                if (attachment == null) {
                    return null
                }

                val openedFolder = folder
                val openedStore = store
                val managedStream = object : FilterInputStream(attachment.inputStream) {
                    private var closed = false

                    @Throws(IOException::class)
                    override fun close() {
                        if (closed) {
                            return
                        }
                        closed = true
                        var streamHealthy = false
                        try {
                            super.close()
                            if (openedFolder.isOpen) {
                                openedFolder.close(false)
                            }
                            streamHealthy = true
                        } catch (e: Exception) {
                            log.debug("Failed to close attachment folder: {}", e.message)
                        } finally {
                            ImapConnectionFactory.safeClose(openedStore, streamHealthy)
                        }
                    }
                }
                transferred = true
                attachment.copy(inputStream = managedStream)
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
                    ImapConnectionFactory.safeClose(store, false)
                }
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
        var healthy = false
        return try {
            store = connections.connect(serverId, username, password)
            folder = store.getFolder(targetFolder)
            try {
                folder.open(Folder.READ_ONLY)
            } catch (me: MessagingException) {
                log.debug("Could not open folder [{}] in READ_ONLY mode: {}", targetFolder, me.message)
                throw me
            }
            val body = fetchByUid(folder as IMAPFolder, uid, "UID BODY.PEEK[]")?.getItem(BODY::class.java)
                ?: throw MessagingException("フォルダー [$targetFolder] 内に UID $uid のメールが見つかりません")
            val subject = InternetHeaders(body.byteArrayInputStream).getHeader("Subject", null)
                ?.takeIf { it.isNotBlank() }
                ?.let { MimeHeaderDecoder.decodeHeader(MimeUtility.unfold(it)) }
            val result = AttachmentStream(sanitizeEmlFileName(subject), "message/rfc822", body.byteArrayInputStream)
            healthy = true
            result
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
            ImapConnectionFactory.safeClose(store, healthy)
        }
    }

    /** 原文を含む応答を取得する。通し番号ではなく UID を指定するため、番号がずれても別のメールにはならない。 */
    private fun fetchByUid(folder: IMAPFolder, uid: Long, items: String): FetchResponse? =
        folder.doCommand { protocol ->
            val responses = protocol.command("UID FETCH $uid ($items)", null)
            protocol.notifyResponseHandlers(responses)
            protocol.handleResult(responses.last())
            // 同じメールのフラグ変更通知（本文なし）が先に届くことがあるため、本文を含む応答を探す
            responses.filterIsInstance<FetchResponse>().firstOrNull {
                it.getItem(UID::class.java)?.uid == uid && it.getItem(BODY::class.java)?.byteArray != null
            }
        } as FetchResponse?

    /** UID を指定して原文ごと取得したメール。 */
    private class WholeMessage(body: BODY, initialFlags: Flags) : MimeMessage(null, body.byteArrayInputStream) {
        init {
            flags.add(initialFlags)
        }
    }

    /**
     * 小さなメールを 1 往復で取得する。[WHOLE_FETCH_LIMIT] に達して全文が揃わない場合や、
     * 原文を解析できない場合は null を返し、パートごとの取得に任せる。
     * UID を指定するため別のメールを既読にする心配がなく、PEEK を付けずに既読化も同じ往復で済ませる。
     */
    private fun readWhole(folder: IMAPFolder, uid: Long): Pair<Message, ImapMessageParser.ExtractedBody>? {
        val response = fetchByUid(folder, uid, "UID FLAGS BODY[]<0.$WHOLE_FETCH_LIMIT>") ?: return null
        val body = response.getItem(BODY::class.java)
        val flags = response.getItem(FLAGS::class.java)
        if (flags == null || body.byteArray.count >= WHOLE_FETCH_LIMIT) {
            return null
        }
        return try {
            // 応答のフラグが既読化の前と後のどちらかはサーバーによるため、読み書きで開いていれば既読とみなす
            if (folder.mode == Folder.READ_WRITE) {
                flags.add(Flags.Flag.SEEN)
            }
            val message = WholeMessage(body, flags)
            message to ImapMessageParser.extractBody(message)
        } catch (e: Exception) {
            log.debug("Could not parse the whole message UID #{} in [{}]: {}", uid, folder.fullName, e.message)
            null
        }
    }

    private fun readByParts(folder: Folder, folderName: String, uid: Long): Pair<Message, ImapMessageParser.ExtractedBody> {
        val message = (if (folder is UIDFolder) folder.getMessageByUID(uid) else folder.getMessage(uid.toInt()))
            ?: throw NoSuchElementException("フォルダー [$folderName] 内に UID $uid のメールが見つかりません")
        // 本文の取得だけでサーバー側が既読にするのを防ぐ（既読化は UID の確認後に行う）
        (message as? IMAPMessage)?.peek = true
        folder.fetch(arrayOf(message), DETAIL_FETCH_PROFILE)
        return message to ImapMessageParser.extractBody(message)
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
    private fun readDetail(parentFolder: Folder, folder: String, uid: Long, username: String?): MailDetailDto {
        var uidValidity = 0L
        if (parentFolder is UIDFolder) {
            try {
                uidValidity = parentFolder.uidValidity
            } catch (suppressed: Exception) {
                log.debug("Ignored non-fatal exception in readDetail: {}", suppressed.toString())
            }
        }

        // RFC 6154 SPECIAL-USE 属性を第一優先としてフォルダーロールを判定
        val folderRole = folderSupport.determineFolderRoleForDisplay(username, parentFolder)
        val cacheable = username != null && !folderRole.isCacheExcluded()
        // キャッシュにヘッダー全体があるか確認。存在すればIMAPからのヘッダー解析を丸ごとスキップ（スライディング有効期限で延長）
        val cachedHeader = if (cacheable && headerCacheService != null) {
            headerCacheService.get(username, folder, uidValidity, uid, headerCacheTtl)
        } else {
            null
        }
        // 添付がないと分かっているメールだけ原文ごと取得する（受信日時は原文に含まれないため、キャッシュにあることも条件）
        val whole = if (parentFolder is IMAPFolder && cachedHeader?.hasAttachment == false && cachedHeader.internalDate != null) {
            readWhole(parentFolder, uid)
        } else {
            null
        }
        val (msg, extracted) = whole ?: readByParts(parentFolder, folder, uid)
        val header = cachedHeader ?: ImapMessageParser.toCachedHeaderDto(msg, uid, domainAuthService)

        var seen = isSeen(msg)
        val flagged = isFlagged(msg)
        val internalDate = header.internalDate ?: ImapMessageParser.formatDate(ImapMessageParser.getInternalDateSafe(msg))
        val rawAllHeaders = ImapMessageParser.extractRawAllHeaders(msg, uid)
        val messageId = msg.getHeader("Message-ID")?.firstOrNull()?.trim()
        // 長いヘッダーは改行で折り返されているため、1 行に戻す（下書きの再保存時に制御文字として拒否されるのを防ぐ）
        val references = msg.getHeader("References")?.firstOrNull()?.let { MimeUtility.unfold(it).trim() }
        val inReplyTo = msg.getHeader("In-Reply-To")?.firstOrNull()?.let { MimeUtility.unfold(it).trim() }
        val hasOneClickUnsubscribe = header.hasOneClickUnsubscribe || ImapMessageParser.hasOneClickUnsubscribe(msg)

        // 取り違えた内容をキャッシュしたり、別のメールを既読にしたりしないよう、読み取り後・書き込み前に確認する
        verifyUid(msg, uid)

        if (cachedHeader == null && cacheable && headerCacheService != null) {
            headerCacheService.put(username, folder, uidValidity, uid, header, headerCacheTtl)
        }
        if (!seen) {
            try {
                if (parentFolder.isOpen && parentFolder.mode == Folder.READ_WRITE) {
                    msg.setFlag(Flags.Flag.SEEN, true)
                    seen = true
                    log.info("Marked UID #{} in [{}] as SEEN", uid, folder)
                }
            } catch (e: Exception) {
                log.warn("Failed to set SEEN flag for UID {} in [{}]: {}", uid, folder, e.message)
            }
        }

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
            "Detail UID #{} in [{}] (role={}, whole={}) parsed: textLength={}, rawHtmlLength={}, sanitizedHtmlLength={}, attachments={}, inlineImages={}, bimi={}, auth={}",
            uid, folder, folderRole, whole != null, extracted.textBody.length, rawHtml.length, sanitizedHtml.length,
            extracted.attachments.size, extracted.inlineImages.size, bimiLogoUrl != null,
            authResult?.overallStatus ?: "NONE"
        )

        val receivedDate = header.receivedDate ?: internalDate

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
            hasOneClickUnsubscribe,
            inReplyTo
        )
    }

    /**
     * 本文などは通し番号で取得されるため、途中で番号がずれると別のメールの内容になりうる。
     * 番号が今も [uid] を指しているかをサーバーに確認し、違えば例外を投げて取り直させる。
     * [IMAPFolder.getUID] は保持済みの値を返すだけなので、FETCH を直接発行する。
     */
    private fun verifyUid(msg: Message, uid: Long) {
        if (msg is WholeMessage) return // UID を指定して取得済み
        val folder = msg.folder as? IMAPFolder ?: return
        val actualUid = folder.doCommand { protocol -> protocol.fetchUID(msg.messageNumber)?.uid }
        if (actualUid != uid) {
            log.warn("UID mismatch after fetch in [{}]: expected={}, actual={}", folder.fullName, uid, actualUid)
            throw MessageRemovedException("メールの取得中に移動や削除が行われました。もう一度開いてください")
        }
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
        private const val MAX_FETCH_ATTEMPTS = 3

        /** 原文ごと取得する上限バイト数。超えるメールではこの分の転送が無駄になるため、大きくしすぎない */
        private const val WHOLE_FETCH_LIMIT = 256 * 1024

        /** 詳細表示に必要な本文以外の項目。先にまとめて取得し、項目ごとの問い合わせを避ける */
        private val DETAIL_FETCH_PROFILE = FetchProfile().apply {
            add(FetchProfile.Item.ENVELOPE)
            add(FetchProfile.Item.FLAGS)
            add(FetchProfile.Item.CONTENT_INFO)
            add(IMAPFolder.FetchProfileItem.HEADERS)
        }
    }
}

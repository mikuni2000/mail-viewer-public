package com.example.mailapp.service

import com.example.mailapp.client.MailClientException
import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.CachedHeaderDto
import com.example.mailapp.dto.DispatchResultDto
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.MoveResultDto
import com.example.mailapp.service.cache.AiAnalysisCacheService
import com.example.mailapp.service.cache.HeaderCacheService
import com.example.mailapp.service.cache.SortIndexCacheService
import jakarta.mail.FetchProfile
import jakarta.mail.Flags
import jakarta.mail.Folder
import jakarta.mail.Message
import jakarta.mail.MessagingException
import jakarta.mail.Session
import jakarta.mail.Store
import jakarta.mail.UIDFolder
import jakarta.mail.internet.MimeMessage
import org.eclipse.angus.mail.imap.AppendUID
import org.eclipse.angus.mail.imap.IMAPFolder
import org.slf4j.LoggerFactory
import java.io.InputStream
import java.time.Duration
import java.util.Properties
import kotlin.math.min

/**
 * メールに対する更新系操作（フラグ更新・移動・削除・振り分け）を担うサービス。
 * ImapMailService（MailClient 実装ファサード）から委譲される。
 */
class ImapMessageCommandService(
    private val connections: ImapConnectionFactory,
    private val imapProperties: ImapProperties?,
    private val domainAuthService: DomainAuthService?,
    private val headerCacheService: HeaderCacheService?,
    private val sortIndexCacheService: SortIndexCacheService?,
    private val headerCacheTtl: Duration?,
    private val mailSortRuleService: MailSortRuleService?,
    private val folderSupport: ImapFolderSupport,
    var aiAnalysisCacheService: AiAnalysisCacheService? = null
) {
    /**
     * メールの FLAGGED（スター）フラグを一括更新（単数・複数共通）
     */
    @Throws(MailClientException::class)
    fun setMessagesFlagged(
        serverId: String?,
        username: String?,
        password: String?,
        folderName: String?,
        uids: List<Long>?,
        flagged: Boolean
    ): Boolean {
        return updateMessagesFlag(serverId, username, password, folderName, uids, Flags.Flag.FLAGGED, flagged, "FLAGGED")
    }

    /**
     * メールの SEEN（未読/既読）フラグを一括更新（単数・複数共通）
     */
    @Throws(MailClientException::class)
    fun setMessagesSeen(
        serverId: String?,
        username: String?,
        password: String?,
        folderName: String?,
        uids: List<Long>?,
        seen: Boolean
    ): Boolean {
        return updateMessagesFlag(serverId, username, password, folderName, uids, Flags.Flag.SEEN, seen, "SEEN")
    }

    @Throws(MailClientException::class)
    private fun updateMessagesFlag(
        serverId: String?,
        username: String?,
        password: String?,
        folderName: String?,
        uids: List<Long>?,
        flag: Flags.Flag,
        value: Boolean,
        flagLabel: String
    ): Boolean {
        if (uids.isNullOrEmpty()) {
            return value
        }
        val targetFolder = resolveFolderName(folderName)
        return connections.withOpenFolder(serverId, username, password, targetFolder, Folder.READ_WRITE, false) { _, folder ->
            val targetMessages = mutableListOf<Message>()
            resolveMessagesByUids(folder, uids, targetMessages, null)
            if (targetMessages.isNotEmpty()) {
                val msgArray = targetMessages.toTypedArray()
                folder.setFlags(msgArray, Flags(flag), value)
            }
            log.info("Updated {} flag for {} messages in [{}] to {} on server [{}]", flagLabel, targetMessages.size, targetFolder, value, serverId)
            value
        }
    }

    private fun resolveFolderName(folderName: String?): String {
        return if (!folderName.isNullOrBlank()) folderName else (imapProperties?.defaultFolder ?: "INBOX")
    }

    /**
     * フォルダー内の全メールの既読（Seen）状態を一括更新（超高速 IMAP STORE 1:* コマンド）
     */
    @Throws(MailClientException::class)
    fun setFolderMessagesSeen(
        serverId: String?,
        username: String?,
        password: String?,
        folderName: String?,
        seen: Boolean
    ): Boolean {
        val targetFolder = resolveFolderName(folderName)
        return connections.withOpenFolder(serverId, username, password, targetFolder, Folder.READ_WRITE, false) { _, folder ->
            val count = folder.messageCount
            if (count > 0) {
                if (folder is IMAPFolder) {
                    // 高速・省メモリ最適化:
                    // standard folder.setFlags() は内部で全件分の Message[] 配列を確保・生成するため
                    // 100万通規模で OOM やレスポンス肥大化を引き起こす。
                    // doCommand 経由で STORE 1:* +FLAGS.SILENT を直接発行することで、
                    // Message オブジェクト生成ゼロ、かつサーバーからのレスポンスも 1 行 (OK) のみとなり瞬時に完了する。
                    folder.doCommand { protocol ->
                        val flagCmd = if (seen) "+FLAGS.SILENT (\\Seen)" else "-FLAGS.SILENT (\\Seen)"
                        val responses = protocol.command("STORE 1:* $flagCmd", null)
                        if (responses != null && responses.isNotEmpty()) {
                            protocol.notifyResponseHandlers(responses)
                            protocol.handleResult(responses[responses.size - 1])
                        }
                        null
                    }
                } else {
                    // 非 IMAPFolder（フォールバック）
                    folder.setFlags(1, count, Flags(Flags.Flag.SEEN), seen)
                }
            }
            log.info("Updated SEEN flag for all {} messages in [{}] to {} on server [{}]", count, targetFolder, seen, serverId)
            seen
        }
    }

    /**
     * 複数のメールを一括で別フォルダーへ移動
     */
    @Throws(MailClientException::class)
    fun moveMessages(
        serverId: String?,
        username: String?,
        password: String?,
        sourceFolderName: String?,
        targetFolderName: String?,
        uids: List<Long>?
    ): Boolean {
        return moveMessagesWithResult(serverId, username, password, sourceFolderName, targetFolderName, uids).success
    }

    @Throws(MailClientException::class)
    fun moveMessagesWithResult(
        serverId: String?,
        username: String?,
        password: String?,
        sourceFolderName: String?,
        targetFolderName: String?,
        uids: List<Long>?
    ): MoveResultDto {
        if (targetFolderName.isNullOrBlank()) {
            throw IllegalArgumentException("移動先フォルダーが指定されていません")
        }
        val sourceFolderStr = if (!sourceFolderName.isNullOrBlank()) sourceFolderName else (imapProperties?.defaultFolder ?: "INBOX")
        if (uids.isNullOrEmpty()) {
            return MoveResultDto(true, 0, targetFolderName, emptyList())
        }
        if (sourceFolderStr == targetFolderName) {
            // 移動元と移動先が同一の場合は何もしない
            return MoveResultDto(true, uids.size, targetFolderName, emptyList())
        }

        val userKey = ImapConnectionFactory.buildUserKey(serverId, username)
        return ImapConnectionFactory.withFolderWriteLock(userKey, sourceFolderStr) {
            var store: Store? = null
            try {
            store = connections.connect(serverId, username, password)
            val sourceFolder = store.getFolder(sourceFolderStr)
            if (!sourceFolder.exists()) {
                throw MessagingException("移動元フォルダーが存在しません: $sourceFolderStr")
            }
            val destFolder = store.getFolder(targetFolderName)
            if (!destFolder.exists()) {
                throw MessagingException("移動先フォルダーが存在しません: $targetFolderName")
            }

            // 安全性: RFC 6154 SPECIAL-USE 属性により送信済み・下書きの移動を禁止
            val srcRole = folderSupport.determineFolderRole(sourceFolder)
            if (srcRole.isMoveRestricted()) {
                throw IllegalArgumentException("送信済みおよび下書きフォルダーのメールは移動できません")
            }
            val dstRole = folderSupport.determineFolderRole(destFolder)
            if (dstRole.isMoveRestricted()) {
                throw IllegalArgumentException("送信済みおよび下書きフォルダーへは移動できません")
            }

            sourceFolder.open(Folder.READ_WRITE)
            try {
                val uidFolder = sourceFolder as? UIDFolder
                val targetMessages = mutableListOf<Message>()
                val actualSourceUids = mutableListOf<Long>()
                resolveMessagesByUids(sourceFolder, uids, targetMessages, actualSourceUids)

                if (targetMessages.isEmpty()) {
                    return@withFolderWriteLock MoveResultDto(true, uids.size, targetFolderName, emptyList())
                }

                val msgArray = targetMessages.toTypedArray()
                val uidValidity = uidFolder?.uidValidity ?: 0L

                // 移動元キャッシュに存在するヘッダーを事前取得し、COPYUIDで移動先キャッシュへそのまま引き継ぐ
                val canTransferCache = !srcRole.isCacheExcluded() && !dstRole.isCacheExcluded()
                val srcCachedHeaders = if (canTransferCache && headerCacheService != null) {
                    headerCacheService.getBatch(userKey, sourceFolderStr, uidValidity, actualSourceUids)
                } else {
                    emptyMap()
                }

                // RFC 6851 IMAP MOVE + RFC 4315 COPYUID による高速アトミック移動＆新UID取得・キャッシュ引き継ぎ
                val appendUids = executeImapMove(sourceFolder, destFolder, msgArray, true)
                val movedDestUids = transferCacheOnCopyUid(
                    userKey, sourceFolderStr, targetFolderName, canTransferCache,
                    actualSourceUids, srcCachedHeaders, appendUids, null
                )

                log.info(
                    "Moved {} messages from [{}] to [{}] on server [{}] using IMAP MOVE (copyUids={})",
                    msgArray.size, sourceFolderStr, targetFolderName, serverId, movedDestUids.size
                )
                evictSortCache(userKey, sourceFolderStr)
                evictSortCache(userKey, targetFolderName)
                headerCacheService?.evictBatch(userKey, sourceFolderStr, uidValidity, uids)
                if (movedDestUids.isNotEmpty() && actualSourceUids.isNotEmpty()) {
                    aiAnalysisCacheService?.transferBatch(userKey, sourceFolderStr, targetFolderName, actualSourceUids, movedDestUids)
                }
                aiAnalysisCacheService?.evictBatch(userKey, sourceFolderStr, uids)
                MoveResultDto(true, uids.size, targetFolderName, movedDestUids)
            } finally {
                if (sourceFolder.isOpen) {
                    sourceFolder.close(false)
                }
            }
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            throw ImapConnectionFactory.wrapException(e)
        } finally {
            ImapConnectionFactory.safeClose(store)
        }
        }
    }

    /**
     * 複数のメールを一括削除（ごみ箱へ移動）
     */
    @Throws(MailClientException::class)
    fun deleteMessages(
        serverId: String?,
        username: String?,
        password: String?,
        folderName: String?,
        uids: List<Long>?
    ): Boolean {
        if (uids.isNullOrEmpty()) {
            return true
        }
        val targetFolder = if (!folderName.isNullOrBlank()) folderName else (imapProperties?.defaultFolder ?: "INBOX")
        val userKey = ImapConnectionFactory.buildUserKey(serverId, username)
        return ImapConnectionFactory.withFolderWriteLock(userKey, targetFolder) {
            var store: Store? = null
            var isPermanentDelete = false
            try {
            store = connections.connect(serverId, username, password)
            val sourceFolder = store.getFolder(targetFolder)
            if (!sourceFolder.exists()) {
                throw MessagingException("フォルダーが存在しません: $targetFolder")
            }
            val isSourceTrash = folderSupport.determineFolderRole(sourceFolder).isPermanentDelete()
            val trashFolder = if (!isSourceTrash) {
                folderSupport.findTrashFolder(store).also {
                    if (!it.exists()) {
                        it.create(Folder.HOLDS_MESSAGES)
                    }
                }
            } else {
                null
            }
            sourceFolder.open(Folder.READ_WRITE)
            try {
                val targetMessages = mutableListOf<Message>()
                resolveMessagesByUids(sourceFolder, uids, targetMessages, null)

                if (targetMessages.isEmpty()) {
                    return@withFolderWriteLock true
                }

                val msgArray = targetMessages.toTypedArray()

                if (isSourceTrash) {
                    // 移動元フォルダー自体が既にごみ箱（RFC 6154 \Trash 属性）の場合は、完全消去（永久削除）
                    isPermanentDelete = true
                    for (m in msgArray) {
                        m.setFlag(Flags.Flag.DELETED, true)
                    }
                    log.info("Permanently deleted {} messages from trash folder [{}] on server [{}]", msgArray.size, targetFolder, serverId)
                    evictSortCache(userKey, targetFolder)
                } else {
                    // ごみ箱フォルダーの特定（OPEN前に解決済み）
                    val destTrash = trashFolder!!

                    // RFC 6851 IMAP MOVE コマンドによるごみ箱移動（Trashはキャッシュ・新着対象外のためCOPYUID不要）
                    executeImapMove(sourceFolder, destTrash, msgArray, false)
                    log.info("Moved {} messages from [{}] to [{}] on server [{}] using IMAP MOVE", msgArray.size, targetFolder, destTrash.fullName, serverId)
                    evictSortCache(userKey, targetFolder)
                    evictSortCache(userKey, destTrash.fullName)
                }
                val uidFolder = sourceFolder as? UIDFolder
                val uidValidity = uidFolder?.uidValidity ?: 0L
                headerCacheService?.evictBatch(userKey, targetFolder, uidValidity, uids)
                aiAnalysisCacheService?.evictBatch(userKey, targetFolder, uids)
                true
            } finally {
                if (sourceFolder.isOpen) {
                    // 永久削除時のみ expunge: true、MOVE 時はサーバー側で自動 expunge されるため false
                    sourceFolder.close(isPermanentDelete)
                }
            }
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            throw ImapConnectionFactory.wrapException(e)
        } finally {
            ImapConnectionFactory.safeClose(store)
        }
        }
    }

    @Throws(MailClientException::class)
    fun dispatchMessages(
        serverId: String?,
        username: String?,
        password: String?,
        sourceFolder: String?,
        uids: List<Long>?
    ): DispatchResultDto {
        val sourceFolderStr = if (!sourceFolder.isNullOrBlank()) sourceFolder else (imapProperties?.defaultFolder ?: "INBOX")
        if (uids.isNullOrEmpty()) {
            return DispatchResultDto(true, 0, 0, 0, emptyMap(), emptyList())
        }

        val userKey = ImapConnectionFactory.buildUserKey(serverId, username)
        return ImapConnectionFactory.withFolderWriteLock(userKey, sourceFolderStr) {
            var store: Store? = null
            try {
            store = connections.connect(serverId, username, password)
            val srcFolder = store.getFolder(sourceFolderStr)

            // 安全性: RFC 6154 SPECIAL-USE 属性により送信済み、下書き、ごみ箱のメールは振り分け禁止
            val sourceRole = folderSupport.determineFolderRole(srcFolder)
            if (sourceRole.isDispatchRestricted()) {
                throw IllegalArgumentException("送信済み、下書き、ごみ箱フォルダーのメールは振り分けできません")
            }

            // フォルダー一覧を取得し、フォールバック先（アーカイブ等）を決定
            val folderDtos = folderSupport.listSortedFolders(store)
            val folderDtoByName = folderDtos.associateBy { it.name }
            val fallbackFolder = mailSortRuleService?.resolveFallbackFolder(username ?: "", sourceFolderStr, folderDtos)

            srcFolder.open(Folder.READ_WRITE)
            try {
                val uidFolder = srcFolder as? UIDFolder
                val uidValidity = uidFolder?.uidValidity ?: 0L
                val cacheable = username != null && !sourceRole.isCacheExcluded()

                val pendingItemResults = mutableListOf<DispatchResultDto.DispatchItemResult>()
                val messagesToMoveByTarget = LinkedHashMap<String, MutableList<Message>>()
                val srcUidsByTarget = LinkedHashMap<String, MutableList<Long>>()
                val resolvedHeadersBySrcUid = HashMap<Long, CachedHeaderDto>()
                val destinationCounts = LinkedHashMap<String, Int>()
                var movedCount = 0
                var skippedCount = 0

                val uidToMsgMap = HashMap<Long, Message>()
                if (srcFolder is IMAPFolder) {
                    val uidArray = uids.map { it }.toLongArray()
                    val msgs = srcFolder.getMessagesByUID(uidArray)
                    if (msgs != null) {
                        for (m in msgs) {
                            if (m != null && !m.isExpunged && uidFolder != null) {
                                try {
                                    val u = uidFolder.getUID(m)
                                    uidToMsgMap[u] = m
                                } catch (suppressed: Exception) {
                                    log.debug("Ignored non-fatal exception in dispatchMessages: {}", suppressed.toString())
                                }
                            }
                        }
                    }
                }

                val msgByUid = LinkedHashMap<Long, Message>()
                for (uid in uids) {
                    val msg = if (uidToMsgMap.containsKey(uid)) {
                        uidToMsgMap[uid]
                    } else {
                        uidFolder?.getMessageByUID(uid) ?: srcFolder.getMessage(uid.toInt())
                    }
                    if (msg != null && !msg.isExpunged) {
                        msgByUid[uid] = msg
                    }
                }

                // 1. ヘッダーキャッシュを一括取得
                val cachedHeadersMap = if (cacheable && headerCacheService != null && headerCacheTtl != null && msgByUid.isNotEmpty()) {
                    headerCacheService.getBatch(userKey, sourceFolderStr, uidValidity, msgByUid.keys.toList())
                } else {
                    emptyMap()
                }

                // 2. キャッシュミスしたメッセージだけを1回の IMAP FETCH で一括取得
                val cacheMissMsgs = msgByUid.entries
                    .filter { (uid, _) -> cachedHeadersMap[uid] == null }
                    .map { it.value }
                    .toTypedArray()
                if (cacheMissMsgs.isNotEmpty()) {
                    val fp = FetchProfile().apply {
                        add(UIDFolder.FetchProfileItem.UID)
                        add(FetchProfile.Item.ENVELOPE)
                        add(FetchProfile.Item.CONTENT_INFO)
                        add(FetchProfile.Item.FLAGS)
                        add(IMAPFolder.FetchProfileItem.HEADERS)
                        add(IMAPFolder.FetchProfileItem.INTERNALDATE)
                    }
                    srcFolder.fetch(cacheMissMsgs, fp)
                }

                val skippedHeadersToCache = HashMap<Long, CachedHeaderDto>()
                for ((uid, msg) in msgByUid) {
                    // キャッシュからヘッダーメタデータを取得、なければ一括FETCH済みメッセージから生成
                    val cachedHeader = cachedHeadersMap[uid]
                    var header = cachedHeader
                    if (header == null) {
                        header = ImapMessageParser.toCachedHeaderDto(msg, uid, domainAuthService)
                    }

                    // ルール照合による移動先判定（非合致時はフォールバック先へ）
                    val matched = mailSortRuleService?.matchTargetFolder(userKey, sourceFolderStr, header)
                    val targetFolder = matched?.orElse(fallbackFolder) ?: fallbackFolder

                    if (targetFolder != null && targetFolder.equals(sourceFolderStr, ignoreCase = true)) {
                        // 移動元と移動先が同一の場合はスキップ（No-op）
                        skippedCount++
                        if (cachedHeader == null) {
                            skippedHeadersToCache[uid] = header
                        }
                        pendingItemResults.add(DispatchResultDto.DispatchItemResult(uid, targetFolder, "SKIPPED", null))
                    } else if (!targetFolder.isNullOrBlank()) {
                        messagesToMoveByTarget.getOrPut(targetFolder) { mutableListOf() }.add(msg)
                        srcUidsByTarget.getOrPut(targetFolder) { mutableListOf() }.add(uid)
                        resolvedHeadersBySrcUid[uid] = header
                        movedCount++
                        destinationCounts[targetFolder] = (destinationCounts[targetFolder] ?: 0) + 1
                        pendingItemResults.add(DispatchResultDto.DispatchItemResult(uid, targetFolder, "MOVED", null))
                    } else {
                        skippedCount++
                        if (cachedHeader == null) {
                            skippedHeadersToCache[uid] = header
                        }
                        pendingItemResults.add(DispatchResultDto.DispatchItemResult(uid, "", "SKIPPED", null))
                    }
                }

                if (cacheable && skippedHeadersToCache.isNotEmpty() && uidValidity > 0 && headerCacheService != null && headerCacheTtl != null) {
                    headerCacheService.putBatch(userKey, sourceFolderStr, uidValidity, skippedHeadersToCache, headerCacheTtl)
                }

                val srcToDestUidMap = HashMap<Long, Long>()

                // 移動対象が存在する場合、宛先フォルダーごとにバッチ移動を実行
                if (messagesToMoveByTarget.isNotEmpty()) {
                    val actuallyMovedUids = mutableListOf<Long>()
                    for ((targetFolderName, msgs) in messagesToMoveByTarget) {
                        val targetSrcUids = srcUidsByTarget[targetFolderName] ?: emptyList()
                        val destFolder = store.getFolder(targetFolderName)
                        val knownDestDto = folderDtoByName[targetFolderName]
                        if (knownDestDto == null && !destFolder.exists()) {
                            destFolder.create(Folder.HOLDS_MESSAGES)
                        }
                        val dstRole = knownDestDto?.role ?: folderSupport.determineFolderRole(destFolder)
                        val destCacheable = username != null && !dstRole.isCacheExcluded()

                        val msgArray = msgs.toTypedArray()
                        // RFC 6851 IMAP MOVE + RFC 4315 COPYUID による高速アトミック移動＆移動先キャッシュ生成
                        val appendUids = executeImapMove(srcFolder, destFolder, msgArray, true)
                        val destUids = transferCacheOnCopyUid(
                            userKey, sourceFolderStr, targetFolderName, destCacheable,
                            targetSrcUids, resolvedHeadersBySrcUid, appendUids, srcToDestUidMap
                        )
                        if (destUids.isNotEmpty() && targetSrcUids.isNotEmpty()) {
                            aiAnalysisCacheService?.transferBatch(userKey, sourceFolderStr, targetFolderName, targetSrcUids, destUids)
                        }

                        log.info("Dispatched {} messages to [{}] on server [{}] using IMAP MOVE", msgArray.size, targetFolderName, serverId)
                        evictSortCache(userKey, targetFolderName)
                        actuallyMovedUids.addAll(targetSrcUids)
                    }
                    evictSortCache(userKey, sourceFolderStr)
                    if (actuallyMovedUids.isNotEmpty()) {
                        headerCacheService?.evictBatch(userKey, sourceFolderStr, uidValidity, actuallyMovedUids)
                        aiAnalysisCacheService?.evictBatch(userKey, sourceFolderStr, actuallyMovedUids)
                    }
                }

                val itemResults = ArrayList<DispatchResultDto.DispatchItemResult>(pendingItemResults.size)
                for (item in pendingItemResults) {
                    val destUid = srcToDestUidMap[item.uid]
                    itemResults.add(
                        DispatchResultDto.DispatchItemResult(
                            item.uid,
                            item.targetFolder,
                            item.status,
                            destUid
                        )
                    )
                }

                DispatchResultDto(
                    true,
                    uids.size,
                    movedCount,
                    skippedCount,
                    destinationCounts,
                    itemResults
                )
            } finally {
                if (srcFolder.isOpen) {
                    srcFolder.close(false)
                }
            }
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            throw ImapConnectionFactory.wrapException(e)
        } finally {
            ImapConnectionFactory.safeClose(store)
        }
        }
    }

    /**
     * 指定されたUIDリストに対応する未削除 Message オブジェクト群（および対応する実UIDリスト）を解決する共通内部メソッド
     */
    @Throws(MessagingException::class)
    private fun resolveMessagesByUids(
        folder: Folder,
        uids: List<Long>,
        outMessages: MutableList<Message>,
        outSourceUids: MutableList<Long>?
    ) {
        val uidFolder = folder as? UIDFolder
        if (folder is IMAPFolder) {
            val uidArray = uids.toLongArray()
            val msgs = folder.getMessagesByUID(uidArray)
            if (msgs != null) {
                for (i in msgs.indices) {
                    val m = msgs[i]
                    if (m != null && !m.isExpunged) {
                        outMessages.add(m)
                        if (outSourceUids != null) {
                            val srcUid = if (i < uidArray.size) uidArray[i] else uidFolder?.getUID(m) ?: continue
                            outSourceUids.add(srcUid)
                        }
                    }
                }
            }
        } else {
            for (uid in uids) {
                val msg = uidFolder?.getMessageByUID(uid) ?: folder.getMessage(uid.toInt())
                if (msg != null && !msg.isExpunged) {
                    outMessages.add(msg)
                    outSourceUids?.add(uid)
                }
            }
        }
    }

    /**
     * COPYUID (AppendUID[]) の結果を解析し、移動先UIDリストの抽出および移動先フォルダーのヘッダーキャッシュ生成を行う共通内部メソッド
     */
    private fun transferCacheOnCopyUid(
        userKey: String,
        sourceFolderName: String,
        targetFolderName: String,
        canTransferCache: Boolean,
        sourceUids: List<Long>?,
        sourceHeaders: Map<Long, CachedHeaderDto>?,
        appendUids: Array<AppendUID>?,
        outSrcToDestUidMap: MutableMap<Long, Long>?
    ): List<Long> {
        val movedDestUids = mutableListOf<Long>()
        if (appendUids.isNullOrEmpty()) {
            return movedDestUids
        }
        var destUidValidity = 0L
        val destHeadersToCache = LinkedHashMap<Long, CachedHeaderDto>()
        val limit = if (sourceUids != null) min(sourceUids.size, appendUids.size) else 0
        for (i in appendUids.indices) {
            val au = appendUids[i]
            if (au.uid > 0) {
                movedDestUids.add(au.uid)
                if (au.uidvalidity > 0) {
                    destUidValidity = au.uidvalidity
                }
                if (i < limit && sourceUids != null) {
                    val srcUid = sourceUids[i]
                    if (outSrcToDestUidMap != null) {
                        outSrcToDestUidMap[srcUid] = au.uid
                    }
                    if (canTransferCache && !sourceHeaders.isNullOrEmpty()) {
                        val srcHeader = sourceHeaders[srcUid]
                        if (srcHeader != null) {
                            destHeadersToCache[au.uid] = srcHeader.withUid(au.uid)
                        }
                    }
                }
            }
        }
        if (canTransferCache && destHeadersToCache.isNotEmpty() && destUidValidity > 0 && headerCacheService != null && headerCacheTtl != null) {
            headerCacheService.putBatch(userKey, targetFolderName, destUidValidity, destHeadersToCache, headerCacheTtl)
            log.info(
                "Transferred {} cached headers from [{}] to [{}] (destUidValidity={}) via COPYUID for [{}]",
                destHeadersToCache.size, sourceFolderName, targetFolderName, destUidValidity, userKey
            )
        }
        return movedDestUids
    }

    /**
     * RFC 6851 IMAP MOVE コマンドを実行し、必要に応じて RFC 4315 UIDPLUS の COPYUID（移動先でのUIDVALIDITYと新UID）を返却する共通内部メソッド
     */
    @Throws(MessagingException::class)
    private fun executeImapMove(
        srcFolder: Folder,
        destFolder: Folder,
        messages: Array<Message>,
        needCopyUids: Boolean
    ): Array<AppendUID>? {
        if (srcFolder is IMAPFolder) {
            if (!needCopyUids) {
                srcFolder.moveMessages(messages, destFolder)
                return null
            }
            return try {
                srcFolder.moveUIDMessages(messages, destFolder)
            } catch (e: MessagingException) {
                if (e.message?.contains("UIDPLUS") == true) {
                    srcFolder.moveMessages(messages, destFolder)
                    null
                } else {
                    throw e
                }
            } catch (e: NullPointerException) {
                // サーバー応答に [COPYUID ...] が含まれなかった場合でも MOVE 自体は完了しているため null を返す
                null
            }
        } else {
            throw MessagingException("IMAP MOVE コマンド (RFC 6851) に対応していません")
        }
    }

    /**
     * .eml ストリームを MimeMessage としてパースし、指定フォルダーへ IMAP APPEND する
     */
    @Throws(MailClientException::class)
    fun appendEml(
        serverId: String?,
        username: String?,
        password: String?,
        folderName: String?,
        emlStream: InputStream
    ): Boolean {
        val targetFolder = resolveFolderName(folderName)
        val mimeMessage = try {
            val session = Session.getInstance(Properties())
            MimeMessage(session, emlStream).also { msg ->
                if (!msg.allHeaders.hasMoreElements()) {
                    throw IllegalArgumentException("有効な .eml ファイルではありません（メールヘッダーが見つかりません）")
                }
            }
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: Exception) {
            throw IllegalArgumentException("有効な .eml ファイルとして読み込めませんでした: ${e.message}")
        }

        val userKey = ImapConnectionFactory.buildUserKey(serverId, username)
        return connections.withOpenFolder(serverId, username, password, targetFolder, Folder.READ_WRITE, false) { _, folder ->
            folder.appendMessages(arrayOf(mimeMessage))
            evictSortCache(userKey, targetFolder)
            log.info("Appended EML message to [{}] on server [{}]", targetFolder, serverId)
            true
        }
    }

    fun evictSortCache(username: String, folderName: String) {
        sortIndexCacheService?.evictFolder(username, folderName)
    }

    companion object {
        private val log = LoggerFactory.getLogger(ImapMessageCommandService::class.java)
    }
}

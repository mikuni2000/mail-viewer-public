package com.example.mailapp.service

import com.example.mailapp.client.MailClientException
import com.example.mailapp.dto.CachedHeaderDto
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.QuotaDto
import com.example.mailapp.dto.SortRuleDto
import com.example.mailapp.dto.SortRuleTestChunkResponse
import com.example.mailapp.dto.SortRuleTestSampleDto
import com.example.mailapp.service.cache.AiAnalysisCacheService
import com.example.mailapp.service.cache.HeaderCacheService
import com.example.mailapp.service.cache.SortIndexCacheService
import jakarta.mail.FetchProfile
import jakarta.mail.Folder
import jakarta.mail.Store
import jakarta.mail.UIDFolder
import org.eclipse.angus.mail.imap.IMAPFolder
import org.eclipse.angus.mail.imap.IMAPStore
import org.slf4j.LoggerFactory
import java.time.Duration
import java.util.IdentityHashMap
import kotlin.math.max
import kotlin.math.round

/**
 * IMAP 接続テスト・フォルダー操作・UID 一覧・フォルダー分析・QUOTA 取得を担当するサービス。
 */
class ImapFolderOperationService(
    private val connections: ImapConnectionFactory,
    private val folderSupport: ImapFolderSupport,
    private val headerCacheService: HeaderCacheService?,
    private val sortIndexCacheService: SortIndexCacheService,
    private val headerCacheTtl: Duration,
    private val mailSortRuleService: MailSortRuleService,
    private val domainAuthService: DomainAuthService?,
    private val aiAnalysisCacheService: AiAnalysisCacheService? = null
) {

    @Throws(MailClientException::class)
    fun testConnection(serverId: String?, username: String, password: String): Boolean {
        var store: Store? = null
        return try {
            store = connections.connect(serverId, username, password, bypassPool = true)
            store.isConnected
        } catch (e: Exception) {
            throw ImapConnectionFactory.wrapException(e)
        } finally {
            ImapConnectionFactory.safeClose(store, false)
        }
    }

    @Throws(MailClientException::class)
    fun fetchFolders(serverId: String?, username: String, password: String): List<FolderDto> {
        var store: Store? = null
        var healthy = false
        return try {
            store = connections.connect(serverId, username, password)
            val result = folderSupport.listSortedFolders(store)
            folderSupport.rememberListedRoles(ImapConnectionFactory.buildUserKey(serverId, username), result)
            healthy = true
            result
        } catch (e: Exception) {
            throw ImapConnectionFactory.wrapException(e)
        } finally {
            ImapConnectionFactory.safeClose(store, healthy)
        }
    }

    @Throws(MailClientException::class)
    fun fetchFolderCounts(serverId: String?, username: String, password: String): List<FolderDto> {
        var store: Store? = null
        var healthy = false
        return try {
            store = connections.connect(serverId, username, password)
            val result = folderSupport.listSortedFolderCounts(store)
            folderSupport.rememberListedRoles(ImapConnectionFactory.buildUserKey(serverId, username), result)
            healthy = true
            result
        } catch (e: Exception) {
            throw ImapConnectionFactory.wrapException(e)
        } finally {
            ImapConnectionFactory.safeClose(store, healthy)
        }
    }

    @Throws(MailClientException::class)
    fun createFolder(serverId: String?, username: String, password: String, folderName: String) {
        folderSupport.validateFolderName(folderName)
        val trimmed = folderName.trim()
        var store: Store? = null
        var healthy = false
        try {
            store = connections.connect(serverId, username, password)
            val folder = store.getFolder(trimmed)
            if (folder.exists()) {
                throw IllegalArgumentException("フォルダー [$trimmed] は既に存在します")
            }
            val created = folder.create(Folder.HOLDS_MESSAGES)
            if (!created) {
                throw MailClientException("フォルダー [$trimmed] の作成に失敗しました")
            }
            log.info("User [{}] created folder [{}] on server [{}]", username, trimmed, serverId)
            healthy = true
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

    @Throws(MailClientException::class)
    fun renameFolder(
        serverId: String?,
        username: String,
        password: String,
        oldName: String,
        newName: String
    ) {
        if (oldName.isBlank()) {
            throw IllegalArgumentException("変更前のフォルダー名を指定してください")
        }
        folderSupport.validateFolderName(newName)
        val trimmedOld = oldName.trim()
        val trimmedNew = newName.trim()
        if (trimmedOld.equals(trimmedNew, ignoreCase = true)) {
            return
        }
        if (folderSupport.checkSystemFolder(trimmedOld)) {
            throw IllegalArgumentException("システムフォルダー [$trimmedOld] の名前は変更できません")
        }
        var store: Store? = null
        var healthy = false
        try {
            store = connections.connect(serverId, username, password)
            val oldFolder = store.getFolder(trimmedOld)
            if (!oldFolder.exists()) {
                throw IllegalArgumentException("変更元のフォルダー [$trimmedOld] が存在しません")
            }
            if (folderSupport.determineFolderRole(oldFolder).isSystem()) {
                throw IllegalArgumentException("システムフォルダー [$trimmedOld] の名前は変更できません")
            }
            val newFolder = store.getFolder(trimmedNew)
            if (newFolder.exists()) {
                throw IllegalArgumentException("変更先のフォルダー名 [$trimmedNew] は既に存在します")
            }
            val renamed = oldFolder.renameTo(newFolder)
            if (!renamed) {
                throw MailClientException("フォルダー [$trimmedOld] から [$trimmedNew] への名前変更に失敗しました")
            }
            val userKey = ImapConnectionFactory.buildUserKey(serverId, username)
            headerCacheService?.evictFolder(userKey, trimmedOld)
            headerCacheService?.evictFolder(userKey, trimmedNew)
            sortIndexCacheService.evictFolder(userKey, trimmedOld)
            sortIndexCacheService.evictFolder(userKey, trimmedNew)
            aiAnalysisCacheService?.evictFolder(userKey, trimmedOld)
            aiAnalysisCacheService?.evictFolder(userKey, trimmedNew)
            log.info("User [{}] renamed folder [{}] to [{}] on server [{}]", username, trimmedOld, trimmedNew, serverId)
            healthy = true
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

    @Throws(MailClientException::class)
    fun deleteFolder(serverId: String?, username: String, password: String, folderName: String) {
        if (folderName.isBlank()) {
            throw IllegalArgumentException("フォルダー名を指定してください")
        }
        val trimmed = folderName.trim()
        if (folderSupport.checkSystemFolder(trimmed)) {
            throw IllegalArgumentException("システムフォルダー [$trimmed] は削除できません")
        }
        var store: Store? = null
        var healthy = false
        try {
            store = connections.connect(serverId, username, password)
            val folder = store.getFolder(trimmed)
            if (!folder.exists()) {
                throw IllegalArgumentException("フォルダー [$trimmed] が存在しません")
            }
            if (folderSupport.determineFolderRole(folder).isSystem()) {
                throw IllegalArgumentException("システムフォルダー [$trimmed] は削除できません")
            }

            // 中にまだメールがあるうちは削除できないようにする
            var count: Int
            try {
                count = folder.messageCount
            } catch (e: Exception) {
                try {
                    folder.open(Folder.READ_ONLY)
                    count = folder.messageCount
                } finally {
                    if (folder.isOpen) {
                        folder.close(false)
                    }
                }
            }
            if (count > 0) {
                throw IllegalStateException("フォルダー内にメールが存在するため削除できません（${count}件）。先にメールを移動または削除してください。")
            }

            // サブフォルダーの有無確認
            var subFolders: Array<Folder>? = null
            try {
                subFolders = folder.list()
            } catch (suppressed: Exception) {
                log.debug("Ignored non-fatal exception in deleteFolder: {}", suppressed.toString())
            }
            if (!subFolders.isNullOrEmpty()) {
                throw IllegalStateException("サブフォルダーが存在するため削除できません。")
            }

            val deleted = folder.delete(false)
            if (!deleted) {
                throw MailClientException("フォルダー [$trimmed] の削除に失敗しました")
            }
            val userKey = ImapConnectionFactory.buildUserKey(serverId, username)
            headerCacheService?.evictFolder(userKey, trimmed)
            sortIndexCacheService.evictFolder(userKey, trimmed)
            aiAnalysisCacheService?.evictFolder(userKey, trimmed)
            log.info("User [{}] deleted folder [{}] on server [{}]", username, trimmed, serverId)
            healthy = true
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

    @Throws(MailClientException::class)
    fun fetchFolderUids(
        serverId: String?,
        username: String,
        password: String,
        folderName: String
    ): List<Long> {
        var store: Store? = null
        var folder: Folder? = null
        var healthy = false
        try {
            store = connections.connect(serverId, username, password)
            folder = store.getFolder(folderName)
            if (!folder.exists()) {
                throw IllegalArgumentException("フォルダー [$folderName] が存在しません")
            }
            folder.open(Folder.READ_ONLY)
            val uidFolder = folder as? UIDFolder
                ?: throw MailClientException("フォルダー [$folderName] はUID取得に対応していません")
            val messageCount = folder.messageCount
            if (messageCount <= 0) {
                healthy = true
                return emptyList()
            }
            val messages = folder.messages
            val fp = FetchProfile().apply {
                add(UIDFolder.FetchProfileItem.UID)
            }
            folder.fetch(messages, fp)
            val result = messages.mapNotNull { msg ->
                val uid = uidFolder.getUID(msg)
                if (uid > 0L) uid else null
            }
            healthy = true
            return result
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: Exception) {
            throw ImapConnectionFactory.wrapException(e)
        } finally {
            try {
                if (folder?.isOpen == true) folder.close(false)
            } catch (_: Exception) {
            }
            ImapConnectionFactory.safeClose(store, healthy)
        }
    }

    private data class ChunkHeadersResult(
        val headers: List<CachedHeaderDto>,
        val cachedCount: Int,
        val fetchedCount: Int
    )

    @Throws(MailClientException::class)
    private fun loadHeadersForChunk(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        uids: List<Long>
    ): ChunkHeadersResult {
        if (uids.isEmpty()) {
            return ChunkHeadersResult(emptyList(), 0, 0)
        }
        val userKey = ImapConnectionFactory.buildUserKey(serverId, username)
        return connections.withStore(serverId, username, password) { store ->
            val folder = store.getFolder(folderName)
            if (!folder.exists()) {
                throw MailClientException("フォルダーが見つかりません: $folderName")
            }
            folder.open(Folder.READ_ONLY)
            try {
                val uidFolder = folder as? UIDFolder
                var uidValidity = 0L
                if (uidFolder != null) {
                    try {
                        uidValidity = uidFolder.uidValidity
                    } catch (e: Exception) {
                        log.debug("Could not get UIDVALIDITY for [{}]: {}", folderName, e.message)
                    }
                }

                val targetRole = folderSupport.determineFolderRole(folder)
                val cacheExcluded = targetRole.isCacheExcluded()

                // 1. キャッシュ一括参照
                val cachedMap = if (!cacheExcluded && headerCacheService != null) {
                    headerCacheService.getBatch(userKey, folderName, uidValidity, uids, headerCacheTtl)
                } else {
                    emptyMap()
                }

                // 2. キャッシュ未登録の UID のみメッセージ解決 ＆ 一括 IMAP FETCH
                val missingUids = uids.filter { !cachedMap.containsKey(it) }
                val newlyFetchedMap = HashMap<Long, CachedHeaderDto>()
                if (missingUids.isNotEmpty()) {
                    val rawMsgs = if (uidFolder != null) {
                        uidFolder.getMessagesByUID(missingUids.toLongArray())
                    } else {
                        missingUids.mapNotNull { uid ->
                            try {
                                folder.getMessage(uid.toInt())
                            } catch (e: Exception) {
                                null
                            }
                        }.toTypedArray()
                    }
                    val validMsgs = rawMsgs.filterNotNull().filter { !it.isExpunged }.toTypedArray()
                    if (validMsgs.isNotEmpty()) {
                        val fpHeaders = FetchProfile().apply {
                            add(UIDFolder.FetchProfileItem.UID)
                            add(FetchProfile.Item.ENVELOPE)
                            add(FetchProfile.Item.CONTENT_INFO)
                            add(IMAPFolder.FetchProfileItem.HEADERS)
                            add(IMAPFolder.FetchProfileItem.INTERNALDATE)
                        }
                        folder.fetch(validMsgs, fpHeaders)
                        for (msg in validMsgs) {
                            val uid = uidFolder?.getUID(msg) ?: msg.messageNumber.toLong()
                            newlyFetchedMap[uid] = ImapMessageParser.toCachedHeaderDto(msg, uid, domainAuthService)
                        }
                        if (!cacheExcluded && uidValidity > 0 && newlyFetchedMap.isNotEmpty()) {
                            headerCacheService?.putBatch(userKey, folderName, uidValidity, newlyFetchedMap, headerCacheTtl)
                        }
                    }
                }

                val headers = ArrayList<CachedHeaderDto>(uids.size)
                var cachedCount = 0
                var fetchedCount = 0
                for (uid in uids) {
                    val cached = cachedMap[uid]
                    val header = cached ?: newlyFetchedMap[uid] ?: continue
                    if (cached != null) cachedCount++ else fetchedCount++
                    headers.add(header)
                }
                ChunkHeadersResult(headers, cachedCount, fetchedCount)
            } finally {
                if (folder.isOpen) {
                    try {
                        folder.close(false)
                    } catch (ignored: Exception) {
                    }
                }
            }
        }
    }

    @Throws(MailClientException::class)
    fun testSortRulesChunk(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        uids: List<Long>,
        rules: List<SortRuleDto>
    ): SortRuleTestChunkResponse {
        if (uids.isEmpty()) {
            return SortRuleTestChunkResponse()
        }
        val loaded = loadHeadersForChunk(serverId, username, password, folderName, uids)
        val ruleKeyByIdentity = IdentityHashMap<SortRuleDto, String>()
        rules.forEachIndexed { idx, rule ->
            ruleKeyByIdentity[rule] = rule.id.ifBlank { "index:$idx" }
        }

        val ruleHitCounts = HashMap<String, Int>()
        val ruleSamples = HashMap<String, MutableList<SortRuleTestSampleDto>>()
        var unmatchedCount = 0
        val unmatchedSamples = ArrayList<SortRuleTestSampleDto>()
        val unmatchedDomainCounts = HashMap<String, Int>()

        for (header in loaded.headers) {
            val sample = SortRuleTestSampleDto(
                uid = header.uid,
                subject = header.subject?.takeIf { it.isNotBlank() } ?: "(題名なし)",
                from = header.fromHeader?.raw?.takeIf { it.isNotBlank() }
                    ?: header.fromHeader?.address
                    ?: "(不明)"
            )
            val matched = mailSortRuleService.matchRule(rules, header)
            if (matched != null) {
                val ruleKey = ruleKeyByIdentity[matched] ?: matched.id
                ruleHitCounts[ruleKey] = (ruleHitCounts[ruleKey] ?: 0) + 1
                val list = ruleSamples.getOrPut(ruleKey) { ArrayList() }
                if (list.size < MAX_TEST_SAMPLES) {
                    list.add(sample)
                }
            } else {
                unmatchedCount++
                val rawAddr = header.fromHeader?.address?.trim()
                val atIdx = rawAddr?.lastIndexOf('@') ?: -1
                val domain = when {
                    rawAddr != null && atIdx >= 0 && atIdx < rawAddr.length - 1 ->
                        rawAddr.substring(atIdx + 1).trim().lowercase()
                    !header.fromHeader?.domain.isNullOrBlank() ->
                        header.fromHeader.domain.trim().lowercase()
                    else -> "(不明)"
                }
                unmatchedDomainCounts[domain] = (unmatchedDomainCounts[domain] ?: 0) + 1
                if (unmatchedSamples.size < MAX_TEST_SAMPLES) {
                    unmatchedSamples.add(sample)
                }
            }
        }

        return SortRuleTestChunkResponse(
            processedCount = loaded.cachedCount + loaded.fetchedCount,
            cachedCount = loaded.cachedCount,
            fetchedCount = loaded.fetchedCount,
            ruleHitCounts = ruleHitCounts,
            unmatchedCount = unmatchedCount,
            ruleSamples = ruleSamples,
            unmatchedSamples = unmatchedSamples,
            unmatchedDomainCounts = unmatchedDomainCounts
        )
    }

    @Throws(MailClientException::class)
    fun fetchQuota(serverId: String?, username: String, password: String): QuotaDto {
        return connections.withStore(serverId, username, password) { store ->
            if (store !is IMAPStore) {
                return@withStore QuotaDto.unsupported()
            }
            try {
                if (!store.hasCapability("QUOTA")) {
                    return@withStore QuotaDto.unsupported()
                }
                var quotas = store.getQuota("INBOX")
                if (quotas.isNullOrEmpty()) {
                    quotas = store.getQuota("")
                }
                if (quotas != null) {
                    for (q in quotas) {
                        if (q.resources == null) continue
                        for (r in q.resources) {
                            if ("STORAGE".equals(r.name, ignoreCase = true) && r.limit > 0) {
                                val usageKb = max(0L, r.usage)
                                val limitKb = r.limit
                                val percent = round((usageKb * 1000.0) / limitKb) / 10.0
                                return@withStore QuotaDto(true, usageKb, limitKb, percent)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                log.debug("Failed to fetch IMAP QUOTA for [{}]: {}", username, e.message)
            }
            QuotaDto.unsupported()
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(ImapFolderOperationService::class.java)
        private const val MAX_TEST_SAMPLES = 5
    }
}

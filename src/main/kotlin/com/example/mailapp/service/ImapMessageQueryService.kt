package com.example.mailapp.service

import com.example.mailapp.client.MailClientException
import com.example.mailapp.config.AiProperties
import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.MailPageDto
import com.example.mailapp.dto.MailPageMetaDto
import com.example.mailapp.dto.MailSummaryDto
import com.example.mailapp.service.cache.AiAnalysisCacheService
import com.example.mailapp.service.cache.HeaderCacheService
import com.example.mailapp.service.cache.SortIndexCacheService
import jakarta.mail.Folder
import jakarta.mail.FolderNotFoundException
import jakarta.mail.Message
import jakarta.mail.MessagingException
import jakarta.mail.Store
import org.eclipse.angus.mail.imap.IMAPFolder
import org.eclipse.angus.mail.imap.SortTerm
import org.slf4j.LoggerFactory
import java.time.Duration
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * メール一覧取得・検索・ソート・SSE ストリーミング・次ページ先回りプリフェッチを担当するサービス。
 */
class ImapMessageQueryService(
    private val connections: ImapConnectionFactory,
    private val imapProperties: ImapProperties?,
    private val domainAuthService: DomainAuthService?,
    private val headerCacheService: HeaderCacheService?,
    private val sortIndexCacheService: SortIndexCacheService,
    private val headerCacheTtl: Duration,
    private val sortCacheTtl: Duration,
    private val folderSupport: ImapFolderSupport,
    private val aiAnalysisCacheService: AiAnalysisCacheService? = null,
    private val aiProperties: AiProperties? = null,
    private val mailSortRuleService: MailSortRuleService? = null
) {

    private val sortSupport = ImapSortSupport(imapProperties, sortIndexCacheService, sortCacheTtl)
    private val searchSupport = ImapSearchSupport(imapProperties, sortSupport)
    private val summaryFetcher = ImapSummaryFetcher(
        domainAuthService = domainAuthService,
        headerCacheService = headerCacheService,
        headerCacheTtl = headerCacheTtl,
        folderSupport = folderSupport,
        aiAnalysisCacheServiceProvider = { aiAnalysisCacheService },
        aiPropertiesProvider = { aiProperties },
        mailSortRuleServiceProvider = { mailSortRuleService }
    )

    private fun defaultFolder(): String = imapProperties?.defaultFolder ?: "INBOX"

    private fun fetchSizeOrDefault(): Int = imapProperties?.fetchSize ?: 50

    private fun evictSortCache(username: String?, folderName: String?) =
        sortSupport.evictSortCache(username, folderName)

    private fun isSortSupported(store: Store?): Boolean = sortSupport.isSortSupported(store)

    private fun getSortTerms(sort: String?): Array<SortTerm> = sortSupport.getSortTerms(sort)

    @Throws(MessagingException::class)
    private fun getOrBuildSortedSeqNumbers(
        folder: Folder,
        username: String,
        targetFolder: String,
        sort: String,
        totalMessages: Int,
        refresh: Boolean,
        windowIndex: Int = 0
    ): IntArray = sortSupport.getOrBuildSortedSeqNumbers(
        folder, username, targetFolder, sort, totalMessages, refresh, windowIndex
    )

    private inline fun <T> withOpenedFolder(
        serverId: String?,
        username: String,
        password: String,
        targetFolder: String,
        refresh: Boolean,
        preferReadWrite: Boolean,
        block: (store: Store, folder: Folder, userKey: String) -> T
    ): T {
        val userKey = ImapConnectionFactory.buildUserKey(serverId, username)
        var store: Store? = null
        var healthy = false
        return try {
            store = connections.connect(serverId, username, password)
            val folder = store.getFolder(targetFolder)
            try {
                folder.open(if (preferReadWrite) Folder.READ_WRITE else Folder.READ_ONLY)
            } catch (e: FolderNotFoundException) {
                headerCacheService?.evictFolder(userKey, targetFolder)
                throw MessagingException("フォルダーが見つかりません: $targetFolder", e)
            } catch (me: MessagingException) {
                if (!preferReadWrite) {
                    throw me
                }
                log.debug("Could not open folder [{}] in READ_WRITE mode, fallback to READ_ONLY: {}", targetFolder, me.message)
                folder.open(Folder.READ_ONLY)
            }
            val result = try {
                if (refresh) {
                    headerCacheService?.evictFolder(userKey, targetFolder)
                    evictSortCache(userKey, targetFolder)
                }
                block(store, folder, userKey)
            } finally {
                if (folder.isOpen) {
                    folder.close(false)
                }
            }
            healthy = true
            result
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
    fun streamMailPage(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        page: Int,
        size: Int,
        chunkSize: Int,
        refresh: Boolean,
        query: String?,
        since: String?,
        target: String?,
        periodOffset: Int,
        sort: String?,
        condition: String?,
        prefetch: Boolean,
        cacheOnly: Boolean,
        consumer: MailStreamConsumer
    ) {
        val effectiveSort = if (!sort.isNullOrBlank()) sort.trim().lowercase() else "arrival"
        val targetFolder = if (!folderName.isNullOrBlank()) folderName else defaultFolder()
        val pageSize = if (size > 0) size else fetchSizeOrDefault()
        val stepSize = normalizeStreamChunkSize(chunkSize, pageSize)
        val currentPage = max(1, page)
        val cleanQuery = query?.trim()
        val hasQuery = !cleanQuery.isNullOrBlank()
        val hasCondition = !condition.isNullOrBlank() &&
            !"all".equals(condition.trim(), ignoreCase = true) &&
            !"none".equals(condition.trim(), ignoreCase = true)
        val isSearch = hasQuery || hasCondition
        val effectivePrefetch = prefetch && !cacheOnly

        withOpenedFolder(serverId, username, password, targetFolder, refresh, preferReadWrite = !cacheOnly) { store, folder, userKey ->
            if (isSearch) {
                streamSearch(
                    folder, userKey, targetFolder, currentPage, pageSize, stepSize, refresh,
                    cleanQuery, since, target, periodOffset, effectiveSort, condition, effectivePrefetch, cacheOnly, consumer
                )
            } else {
                streamNormalFetch(
                    folder, store, userKey, targetFolder, currentPage, pageSize, stepSize, refresh,
                    effectiveSort, effectivePrefetch, cacheOnly, consumer
                )
            }
        }
    }

    @Throws(Exception::class)
    private fun streamNormalFetch(
        folder: Folder,
        store: Store,
        username: String,
        targetFolder: String,
        currentPage: Int,
        pageSize: Int,
        stepSize: Int,
        refresh: Boolean,
        sort: String,
        prefetch: Boolean,
        cacheOnly: Boolean,
        consumer: MailStreamConsumer
    ) {
        val totalMessages = folder.messageCount
        var unreadMessages: Int? = null
        try {
            val u = folder.unreadMessageCount
            if (u >= 0) {
                unreadMessages = u
            }
        } catch (e: Exception) {
            log.warn("Failed to get unread count for open folder [{}]: {}", targetFolder, e.message)
        }
        var recentMessages: Int? = null
        try {
            val r = folder.newMessageCount
            if (r >= 0) {
                recentMessages = r
            }
        } catch (e: Exception) {
            log.warn("Failed to get recent count for open folder [{}]: {}", targetFolder, e.message)
        }
        val totalPages = if (totalMessages == 0) 1 else ceil(totalMessages.toDouble() / pageSize).toInt()

        val hasPrevious = currentPage > 1
        val hasNext = currentPage < totalPages

        val windowSize = if (imapProperties != null && imapProperties.sortWindowSize > 0) {
            imapProperties.sortWindowSize
        } else {
            500
        }
        val offset = (currentPage - 1) * pageSize
        val windowIndex = offset / windowSize
        val localOffset = offset % windowSize

        // 直近ウィンドウ内かつ totalMessages <= windowSize の場合のみ IMAP サーバー側 SORT を許可（全件ソートの破綻を防止）
        var useSort = !"seq".equals(sort, ignoreCase = true) && totalMessages <= windowSize && isSortSupported(store)
        var sortedMessages: Array<Message>? = null

        if (useSort && folder is IMAPFolder) {
            try {
                val terms = getSortTerms(sort)
                val sortStart = System.currentTimeMillis()
                sortedMessages = folder.getSortedMessages(terms)
                val sortDuration = System.currentTimeMillis() - sortStart
                log.info(
                    "IMAP stream SORT for [{}] folder:{} sort:{} returned {} messages (took {}ms)",
                    username, targetFolder, sort, sortedMessages?.size ?: 0, sortDuration
                )
            } catch (e: Exception) {
                log.warn(
                    "IMAP stream SORT failed for [{}] folder:{} sort:{}: {}. Falling back to sequence numbers.",
                    username, targetFolder, sort, e.message
                )
                useSort = false
                sortedMessages = null
            }
        }

        consumer.onMeta(
            MailPageMetaDto(
                currentPage, pageSize, totalMessages, totalPages, hasPrevious, hasNext, totalMessages, unreadMessages,
                sort, true, recentMessages
            )
        )

        if (totalMessages == 0) {
            consumer.onComplete(0)
            return
        }

        if (useSort && sortedMessages != null) {
            if (offset >= sortedMessages.size) {
                consumer.onComplete(0)
                return
            }
            val pageEnd = min(sortedMessages.size, offset + pageSize)
            var chunkIndex = 0
            var totalLoaded = 0
            var current = offset

            while (current < pageEnd) {
                if (consumer.isCancelled()) {
                    log.debug("Stream cancelled by consumer for [{}] folder:{}", username, targetFolder)
                    break
                }
                val count = min(stepSize, pageEnd - current)
                val chunk = sortedMessages.copyOfRange(current, current + count)
                val summaries = fetchSummariesWithCache(folder, chunk, false, username, targetFolder, refresh, cacheOnly)
                consumer.onChunk(chunkIndex++, summaries)
                totalLoaded += summaries.size
                current += count
            }
            consumer.onComplete(totalLoaded)

            // 1接続維持のまま次ページ（最大pageSize件）を先回りフェッチ＆キャッシュ
            if (prefetch && !consumer.isCancelled() && pageEnd < sortedMessages.size) {
                val nextCount = min(pageSize, sortedMessages.size - pageEnd)
                val nextChunk = sortedMessages.copyOfRange(pageEnd, pageEnd + nextCount)
                val prefetched = prefetchNextPageHeaders(folder, nextChunk, false, username, targetFolder)
                if (prefetched.isNotEmpty() && !consumer.isCancelled()) {
                    consumer.onPrefetch(prefetched)
                }
            }
        } else {
            // 軽量メタデータインデックスによるソート（未対応サーバーでも100%動作、ブロック単位ソート）
            val sortedSeqNumbers = getOrBuildSortedSeqNumbers(
                folder, username, targetFolder, sort, totalMessages, refresh, windowIndex
            )
            if (localOffset >= sortedSeqNumbers.size) {
                consumer.onComplete(0)
                return
            }
            val pageEnd = min(sortedSeqNumbers.size, localOffset + pageSize)
            var chunkIndex = 0
            var totalLoaded = 0
            var current = localOffset

            while (current < pageEnd) {
                if (consumer.isCancelled()) {
                    log.debug("Stream cancelled by consumer for [{}] folder:{}", username, targetFolder)
                    break
                }
                val count = min(stepSize, pageEnd - current)
                val chunkSeq = sortedSeqNumbers.copyOfRange(current, current + count)
                val chunk = folder.getMessages(chunkSeq)
                val summaries = fetchSummariesWithCache(folder, chunk, false, username, targetFolder, refresh, cacheOnly)
                consumer.onChunk(chunkIndex++, summaries)
                totalLoaded += summaries.size
                current += count
            }
            consumer.onComplete(totalLoaded)

            // 1接続維持のまま次ページ（最大pageSize件）を先回りフェッチ＆キャッシュ
            if (prefetch && !consumer.isCancelled() && hasNext) {
                val nextPageOffset = offset + pageSize
                if (pageEnd < sortedSeqNumbers.size) {
                    val nextCount = min(pageSize, sortedSeqNumbers.size - pageEnd)
                    val nextSeq = sortedSeqNumbers.copyOfRange(pageEnd, pageEnd + nextCount)
                    val nextChunk = folder.getMessages(nextSeq)
                    val prefetched = prefetchNextPageHeaders(folder, nextChunk, false, username, targetFolder)
                    if (prefetched.isNotEmpty() && !consumer.isCancelled()) {
                        consumer.onPrefetch(prefetched)
                    }
                } else {
                    // ウィンドウ境界をまたいで次のウィンドウに入る場合
                    val nextWindowIndex = nextPageOffset / windowSize
                    val nextSortedSeqNumbers = getOrBuildSortedSeqNumbers(
                        folder, username, targetFolder, sort, totalMessages, refresh, nextWindowIndex
                    )
                    val nextLocalOffset = nextPageOffset % windowSize
                    if (nextLocalOffset < nextSortedSeqNumbers.size) {
                        val nextCount = min(pageSize, nextSortedSeqNumbers.size - nextLocalOffset)
                        val nextSeq = nextSortedSeqNumbers.copyOfRange(nextLocalOffset, nextLocalOffset + nextCount)
                        val nextChunk = folder.getMessages(nextSeq)
                        val prefetched = prefetchNextPageHeaders(folder, nextChunk, false, username, targetFolder)
                        if (prefetched.isNotEmpty() && !consumer.isCancelled()) {
                            consumer.onPrefetch(prefetched)
                        }
                    }
                }
            }
        }
    }

    @Throws(Exception::class)
    private fun streamSearch(
        folder: Folder,
        username: String,
        targetFolder: String,
        currentPage: Int,
        pageSize: Int,
        stepSize: Int,
        refresh: Boolean,
        cleanQuery: String?,
        since: String?,
        target: String?,
        periodOffset: Int,
        sort: String,
        condition: String?,
        prefetch: Boolean,
        cacheOnly: Boolean,
        consumer: MailStreamConsumer
    ) {
        val searchTerm = searchSupport.buildSearchTerm(cleanQuery, since, target, periodOffset, condition)
        val searchResult = searchSupport.executeSearchWithWindow(
            folder, username, targetFolder, searchTerm, cleanQuery, since, target, periodOffset,
            sort, condition, currentPage, pageSize, "IMAP SEARCH stream"
        )

        val folderTotalMessages = folder.messageCount
        val folderUnreadMessages = if (folderTotalMessages == 0) 0 else null
        val totalMatched = searchResult.totalMatched
        val totalPages = if (totalMatched == 0) 1 else ceil(totalMatched.toDouble() / pageSize).toInt()
        val hasPrevious = currentPage > 1
        val hasNext = currentPage < totalPages

        consumer.onMeta(
            MailPageMetaDto(
                currentPage, pageSize, totalMatched, totalPages, hasPrevious, hasNext, folderTotalMessages, folderUnreadMessages,
                sort, true
            )
        )

        if (totalMatched == 0) {
            consumer.onComplete(0)
            return
        }

        val offset = (currentPage - 1) * pageSize
        if (offset >= totalMatched) {
            consumer.onComplete(0)
            return
        }

        val pageEnd = min(totalMatched, offset + pageSize)
        var chunkIndex = 0
        var totalLoaded = 0
        var current = offset

        while (current < pageEnd) {
            if (consumer.isCancelled()) {
                log.debug("Stream search cancelled by consumer for [{}] folder:{}", username, targetFolder)
                break
            }
            val count = min(stepSize, pageEnd - current)
            val chunk = searchSupport.sliceSearchMessages(searchResult, current, count)
            val summaries = fetchSummariesWithCache(folder, chunk, false, username, targetFolder, refresh, cacheOnly)
            consumer.onChunk(chunkIndex++, summaries)
            totalLoaded += summaries.size
            current += count
        }

        consumer.onComplete(totalLoaded)

        // 1接続維持のまま次ページ（最大pageSize件）を先回りフェッチ＆キャッシュ
        if (prefetch && !consumer.isCancelled() && pageEnd < totalMatched) {
            val nextChunk = searchSupport.sliceSearchMessages(searchResult, pageEnd, pageSize)
            if (nextChunk.isNotEmpty()) {
                val prefetched = prefetchNextPageHeaders(folder, nextChunk, false, username, targetFolder)
                if (prefetched.isNotEmpty() && !consumer.isCancelled()) {
                    consumer.onPrefetch(prefetched)
                }
            }
        }
    }

    @Throws(MailClientException::class)
    fun fetchMailPage(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        page: Int,
        size: Int,
        refresh: Boolean,
        query: String?,
        since: String?,
        target: String?,
        periodOffset: Int,
        sort: String?,
        condition: String?,
        prefetch: Boolean,
        cacheOnly: Boolean
    ): MailPageDto {
        val effectiveSort = if (!sort.isNullOrBlank()) sort.trim().lowercase() else "arrival"
        val targetFolder = if (!folderName.isNullOrBlank()) folderName else defaultFolder()
        val pageSize = if (size > 0) size else fetchSizeOrDefault()
        val currentPage = max(1, page)
        val cleanQuery = query?.trim()
        val hasQuery = !cleanQuery.isNullOrBlank()
        val hasCondition = !condition.isNullOrBlank() &&
            !"all".equals(condition.trim(), ignoreCase = true) &&
            !"none".equals(condition.trim(), ignoreCase = true)
        val isSearch = hasQuery || hasCondition
        val effectivePrefetch = prefetch && !cacheOnly

        return withOpenedFolder(serverId, username, password, targetFolder, refresh, preferReadWrite = false) { store, folder, userKey ->
            if (isSearch) {
                executeSearch(
                    folder, userKey, targetFolder, currentPage, pageSize, refresh,
                    cleanQuery, since, target, periodOffset, effectiveSort, condition, effectivePrefetch, cacheOnly
                )
            } else {
                executeNormalFetch(
                    folder, store, userKey, targetFolder, currentPage, pageSize, refresh,
                    effectiveSort, effectivePrefetch, cacheOnly
                )
            }
        }
    }

    @Throws(MessagingException::class)
    private fun executeSearch(
        folder: Folder,
        username: String,
        targetFolder: String,
        currentPage: Int,
        pageSize: Int,
        refresh: Boolean,
        cleanQuery: String?,
        since: String?,
        target: String?,
        periodOffset: Int,
        sort: String,
        condition: String?,
        prefetch: Boolean,
        cacheOnly: Boolean
    ): MailPageDto {
        val searchTerm = searchSupport.buildSearchTerm(cleanQuery, since, target, periodOffset, condition)
        val searchResult = searchSupport.executeSearchWithWindow(
            folder, username, targetFolder, searchTerm, cleanQuery, since, target, periodOffset,
            sort, condition, currentPage, pageSize, "IMAP SEARCH"
        )

        val folderTotalMessages = folder.messageCount
        val folderUnreadMessages = if (folderTotalMessages == 0) 0 else null
        val totalMatched = searchResult.totalMatched
        if (totalMatched == 0) {
            return MailPageDto(emptyList(), currentPage, pageSize, 0, 1, false, false, folderTotalMessages, folderUnreadMessages, sort, true)
        }

        val totalPages = ceil(totalMatched.toDouble() / pageSize).toInt()
        val offset = (currentPage - 1) * pageSize

        if (offset >= totalMatched) {
            return MailPageDto(emptyList(), currentPage, pageSize, totalMatched, totalPages, currentPage > 1, false, folderTotalMessages, folderUnreadMessages, sort, true)
        }

        val pageEnd = min(totalMatched, offset + pageSize)
        val pageMessages = searchSupport.sliceSearchMessages(searchResult, offset, pageEnd - offset)
        val summaries = fetchSummariesWithCache(folder, pageMessages, false, username, targetFolder, refresh, cacheOnly)

        val hasPrevious = currentPage > 1
        val hasNext = currentPage < totalPages

        // 1接続維持のまま次ページ（最大pageSize件）を先回りフェッチ＆キャッシュ
        if (prefetch && hasNext) {
            val nextPageOffset = offset + pageSize
            if (nextPageOffset < totalMatched) {
                val nextChunk = searchSupport.sliceSearchMessages(searchResult, nextPageOffset, pageSize)
                if (nextChunk.isNotEmpty()) {
                    prefetchNextPageHeaders(folder, nextChunk, username, targetFolder)
                }
            }
        }

        return MailPageDto(summaries, currentPage, pageSize, totalMatched, totalPages, hasPrevious, hasNext, folderTotalMessages, folderUnreadMessages, sort, true)
    }

    @Throws(MessagingException::class)
    private fun executeNormalFetch(
        folder: Folder,
        store: Store,
        username: String,
        targetFolder: String,
        currentPage: Int,
        pageSize: Int,
        refresh: Boolean,
        sort: String,
        prefetch: Boolean,
        cacheOnly: Boolean
    ): MailPageDto {
        val totalMessages = folder.messageCount
        var unreadMessages: Int? = null
        try {
            val u = folder.unreadMessageCount
            if (u >= 0) {
                unreadMessages = u
            }
        } catch (e: Exception) {
            log.warn("Failed to get unread count for open folder [{}]: {}", targetFolder, e.message)
        }
        val totalPages = if (totalMessages == 0) 1 else ceil(totalMessages.toDouble() / pageSize).toInt()

        if (totalMessages == 0) {
            return MailPageDto(emptyList(), currentPage, pageSize, 0, 1, false, false, 0, 0, sort, false)
        }

        val windowSize = if (imapProperties != null && imapProperties.sortWindowSize > 0) {
            imapProperties.sortWindowSize
        } else {
            500
        }
        val offset = (currentPage - 1) * pageSize
        val windowIndex = offset / windowSize
        val localOffset = offset % windowSize

        // 直近ウィンドウ内かつ totalMessages <= windowSize の場合のみ IMAP サーバー側 SORT を許可（全件ソートの破綻を防止）
        var useSort = !"seq".equals(sort, ignoreCase = true) && totalMessages <= windowSize && isSortSupported(store)
        var pageMessages: Array<Message>? = null
        var sortedMessages: Array<Message>? = null
        var sortedSeqNumbers: IntArray? = null
        var reverseOrder = true

        if (useSort && folder is IMAPFolder) {
            try {
                val terms = getSortTerms(sort)
                val sortStart = System.currentTimeMillis()
                sortedMessages = folder.getSortedMessages(terms)
                val sortDuration = System.currentTimeMillis() - sortStart
                log.info(
                    "IMAP SORT for [{}] folder:{} sort:{} returned {} messages (took {}ms)",
                    username, targetFolder, sort, sortedMessages?.size ?: 0, sortDuration
                )

                if (!sortedMessages.isNullOrEmpty()) {
                    if (offset < sortedMessages.size) {
                        val pageEnd = min(sortedMessages.size, offset + pageSize)
                        pageMessages = sortedMessages.copyOfRange(offset, pageEnd)
                        reverseOrder = false
                    } else {
                        pageMessages = emptyArray()
                    }
                }
            } catch (e: Exception) {
                log.warn(
                    "IMAP SORT failed for [{}] folder:{} sort:{}: {}. Falling back to metadata index.",
                    username, targetFolder, sort, e.message
                )
                useSort = false
            }
        }

        if (pageMessages == null) {
            sortedSeqNumbers = getOrBuildSortedSeqNumbers(
                folder, username, targetFolder, sort, totalMessages, refresh, windowIndex
            )
            if (localOffset < sortedSeqNumbers.size) {
                val pageEnd = min(sortedSeqNumbers.size, localOffset + pageSize)
                val pageSeqNumbers = sortedSeqNumbers.copyOfRange(localOffset, pageEnd)
                pageMessages = folder.getMessages(pageSeqNumbers)
                reverseOrder = false
            } else {
                pageMessages = emptyArray()
                reverseOrder = false
            }
        }

        val summaries = fetchSummariesWithCache(folder, pageMessages, reverseOrder, username, targetFolder, refresh, cacheOnly)

        val hasPrevious = currentPage > 1
        val hasNext = currentPage < totalPages

        // 1接続維持のまま次ページ（最大pageSize件）を先回りフェッチ＆キャッシュ
        if (prefetch && hasNext) {
            val nextPageOffset = offset + pageSize
            val nextLocalOffset = localOffset + pageSize
            if (useSort && sortedMessages != null && nextPageOffset < sortedMessages.size) {
                val nextCount = min(pageSize, sortedMessages.size - nextPageOffset)
                val nextChunk = sortedMessages.copyOfRange(nextPageOffset, nextPageOffset + nextCount)
                prefetchNextPageHeaders(folder, nextChunk, username, targetFolder)
            } else if (!useSort && sortedSeqNumbers != null && nextLocalOffset < sortedSeqNumbers.size) {
                val nextCount = min(pageSize, sortedSeqNumbers.size - nextLocalOffset)
                val nextSeq = sortedSeqNumbers.copyOfRange(nextLocalOffset, nextLocalOffset + nextCount)
                val nextChunk = folder.getMessages(nextSeq)
                prefetchNextPageHeaders(folder, nextChunk, username, targetFolder)
            } else {
                // ウィンドウ境界をまたいで次のウィンドウに入る場合
                val nextWindowIndex = nextPageOffset / windowSize
                val nextSortedSeqNumbers = getOrBuildSortedSeqNumbers(
                    folder, username, targetFolder, sort, totalMessages, refresh, nextWindowIndex
                )
                val nextWinLocalOffset = nextPageOffset % windowSize
                if (nextWinLocalOffset < nextSortedSeqNumbers.size) {
                    val nextCount = min(pageSize, nextSortedSeqNumbers.size - nextWinLocalOffset)
                    val nextSeq = nextSortedSeqNumbers.copyOfRange(nextWinLocalOffset, nextWinLocalOffset + nextCount)
                    val nextChunk = folder.getMessages(nextSeq)
                    prefetchNextPageHeaders(folder, nextChunk, username, targetFolder)
                }
            }
        }

        return MailPageDto(summaries, currentPage, pageSize, totalMessages, totalPages, hasPrevious, hasNext, totalMessages, unreadMessages, sort, true)
    }

    @Throws(MessagingException::class)
    private fun fetchSummariesWithCache(
        folder: Folder,
        messages: Array<Message>?,
        reverseOrder: Boolean,
        username: String,
        targetFolder: String,
        refresh: Boolean,
        cacheOnly: Boolean = false
    ): List<MailSummaryDto> = summaryFetcher.fetchSummariesWithCache(
        folder, messages, reverseOrder, username, targetFolder, refresh, cacheOnly
    )

    private fun prefetchNextPageHeaders(
        folder: Folder,
        nextMessages: Array<Message>?,
        username: String,
        targetFolder: String
    ): List<MailSummaryDto> = summaryFetcher.prefetchNextPageHeaders(
        folder, nextMessages, username, targetFolder, false
    )

    private fun prefetchNextPageHeaders(
        folder: Folder,
        nextMessages: Array<Message>?,
        reverseOrder: Boolean,
        username: String,
        targetFolder: String
    ): List<MailSummaryDto> = summaryFetcher.prefetchNextPageHeaders(
        folder, nextMessages, username, targetFolder, reverseOrder
    )

    companion object {
        private val log = LoggerFactory.getLogger(ImapMessageQueryService::class.java)
        internal const val DEFAULT_STREAM_CHUNK_SIZE = 10
        internal const val MIN_STREAM_CHUNK_SIZE = 5

        internal fun normalizeStreamChunkSize(chunkSize: Int, pageSize: Int): Int {
            val safePageSize = max(1, pageSize)
            val minChunk = min(MIN_STREAM_CHUNK_SIZE, safePageSize)
            val requested = if (chunkSize <= 0) DEFAULT_STREAM_CHUNK_SIZE else chunkSize
            return requested.coerceIn(minChunk, safePageSize)
        }
    }
}

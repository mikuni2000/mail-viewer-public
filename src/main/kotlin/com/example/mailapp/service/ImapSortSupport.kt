package com.example.mailapp.service

import com.example.mailapp.config.ImapProperties
import com.example.mailapp.service.cache.SortIndexCacheService
import jakarta.mail.FetchProfile
import jakarta.mail.Folder
import jakarta.mail.Message
import jakarta.mail.MessagingException
import jakarta.mail.Store
import jakarta.mail.UIDFolder
import org.eclipse.angus.mail.imap.IMAPFolder
import org.eclipse.angus.mail.imap.IMAPStore
import org.eclipse.angus.mail.imap.SortTerm
import org.slf4j.LoggerFactory
import java.time.Duration
import java.util.Arrays
import kotlin.math.max

/**
 * IMAP メッセージのソートおよびソートインデックスキャッシュを担当するサポートクラス。
 */
internal class ImapSortSupport(
    private val imapProperties: ImapProperties?,
    private val sortIndexCacheService: SortIndexCacheService,
    private val sortCacheTtl: Duration
) {

    fun evictSortCache(username: String?, folderName: String?) {
        if (username != null && folderName != null) {
            sortIndexCacheService.evictFolder(username, folderName)
        }
    }

    fun isSortSupported(store: Store?): Boolean {
        if (store is IMAPStore) {
            try {
                return store.hasCapability("SORT*")
            } catch (e: Exception) {
                log.debug("Failed to check SORT capability: {}", e.message)
            }
        }
        return false
    }

    fun getSortTerms(sort: String?): Array<SortTerm> {
        return if (sort != null && sort.equals("date", ignoreCase = true)) {
            arrayOf(SortTerm.REVERSE, SortTerm.DATE)
        } else {
            arrayOf(SortTerm.REVERSE, SortTerm.ARRIVAL)
        }
    }

    /**
     * 指定されたメッセージ配列に対してソートに必要なヘッダーを一括フェッチし、降順（新しい順）に並び替える。
     */
    @Throws(MessagingException::class)
    fun fetchAndSortWindow(folder: Folder, messages: Array<Message>, sort: String) {
        if (messages.isEmpty()) return
        val isDateSort = "date".equals(sort, ignoreCase = true)
        val fp = FetchProfile()
        fp.add(UIDFolder.FetchProfileItem.UID)
        fp.add(IMAPFolder.FetchProfileItem.INTERNALDATE)
        if (isDateSort) {
            fp.add(FetchProfile.Item.ENVELOPE)
        }
        folder.fetch(messages, fp)
        Arrays.sort(messages) { m1, m2 ->
            val d1 = if (isDateSort) ImapMessageParser.getDateSafe(m1) else ImapMessageParser.getInternalDateSafe(m1)
            val d2 = if (isDateSort) ImapMessageParser.getDateSafe(m2) else ImapMessageParser.getInternalDateSafe(m2)
            if (d1 == null && d2 == null) {
                return@sort m2.messageNumber.compareTo(m1.messageNumber)
            }
            if (d1 == null) return@sort 1
            if (d2 == null) return@sort -1
            val cmp = d2.compareTo(d1) // 降順（新しい順）
            if (cmp != 0) cmp else m2.messageNumber.compareTo(m1.messageNumber)
        }
    }

    @Throws(MessagingException::class)
    fun getOrBuildSortedSeqNumbers(
        folder: Folder,
        username: String,
        targetFolder: String,
        sort: String,
        totalMessages: Int,
        refresh: Boolean,
        windowIndex: Int = 0
    ): IntArray {
        if (totalMessages <= 0) {
            return IntArray(0)
        }

        val windowSize = if (imapProperties != null && imapProperties.sortWindowSize > 0) {
            imapProperties.sortWindowSize
        } else {
            500
        }
        val windowEnd = totalMessages - windowIndex * windowSize
        if (windowEnd <= 0) {
            return IntArray(0)
        }
        val windowStart = max(1, windowEnd - windowSize + 1)
        val targetCount = windowEnd - windowStart + 1

        if ("seq".equals(sort, ignoreCase = true)) {
            val seqs = IntArray(targetCount)
            for (i in 0 until targetCount) {
                seqs[i] = windowEnd - i
            }
            return seqs
        }

        var uidValidity = -1L
        var uidNext = -1L
        if (folder is UIDFolder) {
            try {
                uidValidity = folder.uidValidity
            } catch (suppressed: Exception) {
                log.debug("Ignored non-fatal exception getting uidValidity in getOrBuildSortedSeqNumbers: {}", suppressed.toString())
            }
        }
        if (folder is IMAPFolder) {
            try {
                uidNext = folder.uidNext
            } catch (suppressed: Exception) {
                log.debug("Ignored non-fatal exception getting uidNext in getOrBuildSortedSeqNumbers: {}", suppressed.toString())
            }
        }

        val cacheSortKey = if (windowIndex == 0) sort else "$sort:w$windowIndex"
        if (!refresh) {
            val cachedSeqs = sortIndexCacheService.get(username, targetFolder, cacheSortKey, totalMessages, uidValidity, uidNext)
            if (cachedSeqs != null) {
                return cachedSeqs
            }
        }

        val t0 = System.currentTimeMillis()
        // 対象ブロック（最大 windowSize 件、デフォルト500件）のみを取得（百万通規模でもメモリ爆発・タイムアウトを完全防止）
        val windowMessages = folder.getMessages(windowStart, windowEnd)
        val tFetchStart = System.currentTimeMillis()
        fetchAndSortWindow(folder, windowMessages, sort)
        val tSortEnd = System.currentTimeMillis()
        val tFetch = tFetchStart - t0
        val tSort = tSortEnd - tFetchStart

        val sortedSeqNumbers = IntArray(windowMessages.size)
        for (i in windowMessages.indices) {
            sortedSeqNumbers[i] = windowMessages[i].messageNumber
        }

        sortIndexCacheService.put(username, targetFolder, cacheSortKey, totalMessages, uidValidity, uidNext, sortedSeqNumbers, sortCacheTtl)

        log.info(
            "Built lightweight window sort index for [{}] folder:{} sort:{} (fetch: {}ms, sort: {}ms, windowCount: {}/{})",
            username, targetFolder, sort, tFetch, tSort, windowMessages.size, totalMessages
        )

        return sortedSeqNumbers
    }

    companion object {
        private val log = LoggerFactory.getLogger(ImapSortSupport::class.java)
    }
}

package com.example.mailapp.service

import com.example.mailapp.config.ImapProperties
import jakarta.mail.Flags
import jakarta.mail.Folder
import jakarta.mail.Message
import jakarta.mail.MessagingException
import jakarta.mail.search.AndTerm
import jakarta.mail.search.BodyTerm
import jakarta.mail.search.ComparisonTerm
import jakarta.mail.search.FlagTerm
import jakarta.mail.search.FromStringTerm
import jakarta.mail.search.OrTerm
import jakarta.mail.search.ReceivedDateTerm
import jakarta.mail.search.SearchTerm
import jakarta.mail.search.SubjectTerm
import org.slf4j.LoggerFactory
import java.util.Calendar
import kotlin.math.max
import kotlin.math.min

/**
 * IMAP 検索条件の構築および検索結果のウィンドウソート・スライスを担当するサポートクラス。
 */
internal class ImapSearchSupport(
    private val imapProperties: ImapProperties?,
    private val sortSupport: ImapSortSupport
) {

    @JvmRecord
    data class SearchWindowResult(
        val rawMessages: Array<Message>?,
        val sortedWindow: Array<Message>?,
        val totalMatched: Int,
        val windowStartOffset: Int = 0
    )

    @Throws(MessagingException::class)
    fun executeSearchWithWindow(
        folder: Folder,
        username: String,
        targetFolder: String,
        searchTerm: SearchTerm?,
        cleanQuery: String?,
        since: String?,
        target: String?,
        periodOffset: Int,
        sort: String,
        condition: String?,
        currentPage: Int,
        pageSize: Int,
        logLabel: String
    ): SearchWindowResult {
        val startTime = System.currentTimeMillis()
        val matchedMessages = if (searchTerm != null) folder.search(searchTerm) else folder.messages
        val searchDuration = System.currentTimeMillis() - startTime
        val totalMatched = matchedMessages?.size ?: 0
        log.info(
            "{} for [{}] folder:{} query:'{}' condition:'{}' since:{} target:{} offset:{} matched:{} (took {}ms)",
            logLabel, username, targetFolder, cleanQuery, condition, since, target, periodOffset, totalMatched, searchDuration
        )

        if (totalMatched == 0 || "seq".equals(sort, ignoreCase = true) || matchedMessages == null) {
            return SearchWindowResult(matchedMessages, null, totalMatched)
        }

        val searchWindow = max(1, imapProperties?.searchSortWindowSize ?: 500)
        val offset = (currentPage - 1) * pageSize
        val windowIndex = offset / searchWindow
        val windowStartOffset = windowIndex * searchWindow
        val endIdx = totalMatched - windowStartOffset
        if (endIdx <= 0) {
            return SearchWindowResult(matchedMessages, null, totalMatched, windowStartOffset)
        }
        val startIdx = max(0, endIdx - searchWindow)
        val targetToSort: Array<Message> = if (startIdx == 0 && endIdx == totalMatched) {
            matchedMessages
        } else {
            matchedMessages.copyOfRange(startIdx, endIdx)
        }

        sortSupport.fetchAndSortWindow(folder, targetToSort, sort)

        return SearchWindowResult(matchedMessages, targetToSort, totalMatched, windowStartOffset)
    }

    fun sliceSearchMessages(result: SearchWindowResult, startOffset: Int, count: Int): Array<Message> {
        val actualCount = min(count, max(0, result.totalMatched - startOffset))
        if (actualCount <= 0) {
            return emptyArray()
        }
        val sorted = result.sortedWindow
        val raw = result.rawMessages ?: return emptyArray()
        val totalMatched = result.totalMatched
        return Array(actualCount) { i ->
            val pos = startOffset + i
            val localPos = pos - result.windowStartOffset
            if (sorted != null && localPos >= 0 && localPos < sorted.size) {
                sorted[localPos]
            } else {
                raw[totalMatched - 1 - pos]
            }
        }
    }

    fun buildSearchTerm(
        cleanQuery: String?,
        since: String?,
        target: String?,
        periodOffset: Int,
        condition: String? = "all"
    ): SearchTerm? {
        val terms = mutableListOf<SearchTerm>()

        if (!cleanQuery.isNullOrBlank()) {
            val keywordTerm: SearchTerm = when (target?.lowercase() ?: "") {
                "subject" -> SubjectTerm(cleanQuery)
                "from" -> FromStringTerm(cleanQuery)
                "body", "all" -> OrTerm(
                    // 件名 または 差出人 または 本文 (BODY)
                    OrTerm(SubjectTerm(cleanQuery), FromStringTerm(cleanQuery)),
                    BodyTerm(cleanQuery)
                )
                else -> OrTerm(SubjectTerm(cleanQuery), FromStringTerm(cleanQuery))
            }
            terms.add(keywordTerm)
        }

        val dateTerm = buildDateTerm(since, periodOffset)
        if (dateTerm != null) {
            terms.add(dateTerm)
        }

        if (!condition.isNullOrBlank()) {
            when (condition.trim().lowercase()) {
                "starred", "flagged" -> terms.add(FlagTerm(Flags(Flags.Flag.FLAGGED), true))
                "unread" -> terms.add(FlagTerm(Flags(Flags.Flag.SEEN), false))
                "read" -> terms.add(FlagTerm(Flags(Flags.Flag.SEEN), true))
                else -> {} // "all", "none" または条件なし
            }
        }

        if (terms.isEmpty()) {
            return null
        }
        if (terms.size == 1) {
            return terms[0]
        }
        var combined = terms[0]
        for (i in 1 until terms.size) {
            combined = AndTerm(combined, terms[i])
        }
        return combined
    }

    private fun buildDateTerm(since: String?, periodOffset: Int): SearchTerm? {
        if (since == null || "all".equals(since, ignoreCase = true)) {
            return null
        }
        val validOffset = max(0, periodOffset)

        val calSince = Calendar.getInstance()
        calSince.set(Calendar.HOUR_OF_DAY, 0)
        calSince.set(Calendar.MINUTE, 0)
        calSince.set(Calendar.SECOND, 0)
        calSince.set(Calendar.MILLISECOND, 0)

        val calBefore = calSince.clone() as Calendar

        val months = when (since.lowercase()) {
            "1m" -> 1
            "6m" -> 6
            "1y" -> 12
            "3m" -> 3
            else -> 3
        }

        // sinceDate = 今日 - months * (offset + 1)
        calSince.add(Calendar.MONTH, -months * (validOffset + 1))
        val sinceDate = calSince.time

        return if (validOffset == 0) {
            ReceivedDateTerm(ComparisonTerm.GE, sinceDate)
        } else {
            // beforeDate = 今日 - months * offset
            calBefore.add(Calendar.MONTH, -months * validOffset)
            val beforeDate = calBefore.time
            AndTerm(
                ReceivedDateTerm(ComparisonTerm.GE, sinceDate),
                ReceivedDateTerm(ComparisonTerm.LT, beforeDate)
            )
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(ImapSearchSupport::class.java)
    }
}

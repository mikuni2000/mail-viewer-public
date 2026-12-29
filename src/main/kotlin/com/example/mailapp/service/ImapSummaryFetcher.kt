package com.example.mailapp.service

import com.example.mailapp.config.AiProperties
import com.example.mailapp.dto.CachedHeaderDto
import com.example.mailapp.dto.FolderRole
import com.example.mailapp.dto.MailSummaryDto
import com.example.mailapp.service.cache.AiAnalysisCacheService
import com.example.mailapp.service.cache.HeaderCacheService
import jakarta.mail.FetchProfile
import jakarta.mail.Flags
import jakarta.mail.Folder
import jakarta.mail.Message
import jakarta.mail.MessagingException
import jakarta.mail.UIDFolder
import org.eclipse.angus.mail.imap.IMAPFolder
import org.slf4j.LoggerFactory
import java.time.Duration

/**
 * ヘッダーキャッシュ連携・IMAPヘッダーフェッチ・AI要約付与・次ページプリフェッチを担当するサポートクラス。
 */
internal class ImapSummaryFetcher(
    private val domainAuthService: DomainAuthService?,
    private val headerCacheService: HeaderCacheService?,
    private val headerCacheTtl: Duration,
    private val folderSupport: ImapFolderSupport,
    private val aiAnalysisCacheServiceProvider: () -> AiAnalysisCacheService?,
    private val aiPropertiesProvider: () -> AiProperties?,
    private val mailSortRuleServiceProvider: () -> MailSortRuleService?
) {

    @Throws(MessagingException::class)
    fun fetchSummariesWithCache(
        folder: Folder,
        messages: Array<Message>?,
        reverseOrder: Boolean,
        username: String,
        targetFolder: String,
        refresh: Boolean,
        cacheOnly: Boolean = false
    ): List<MailSummaryDto> {
        if (messages.isNullOrEmpty()) {
            return emptyList()
        }

        // 1. IMAPサーバーから UID と FLAGS（既読・未読フラグ）を高速一括取得
        val fpUidAndFlags = FetchProfile()
        fpUidAndFlags.add(UIDFolder.FetchProfileItem.UID)
        fpUidAndFlags.add(FetchProfile.Item.FLAGS)
        folder.fetch(messages, fpUidAndFlags)

        val uidFolder = folder as? UIDFolder
        var uidValidity = 0L
        if (uidFolder != null) {
            try {
                uidValidity = uidFolder.uidValidity
            } catch (e: Exception) {
                log.debug("Could not get UIDVALIDITY for [{}]: {}", targetFolder, e.message)
            }
        }

        val uids = LongArray(messages.size)
        val seenFlags = BooleanArray(messages.size)
        val flaggedFlags = BooleanArray(messages.size)
        val uidList = ArrayList<Long>(messages.size)

        for (i in messages.indices) {
            val msg = messages[i]
            val uid = uidFolder?.getUID(msg) ?: msg.messageNumber.toLong()
            uids[i] = uid
            seenFlags[i] = msg.isSet(Flags.Flag.SEEN)
            flaggedFlags[i] = msg.isSet(Flags.Flag.FLAGGED)
            uidList.add(uid)
        }

        // 2. キャッシュから一括取得（スライディング有効期限で延長）
        // 下書き・迷惑メール・ごみ箱フォルダーはキャッシュ対象外
        val targetRole = folderSupport.determineFolderRoleForDisplay(username, folder)
        val cacheExcluded = targetRole.isCacheExcluded()
        val cachedMap = if (refresh || cacheExcluded || headerCacheService == null) {
            emptyMap()
        } else {
            headerCacheService.getBatch(username, targetFolder, uidValidity, uidList, headerCacheTtl)
        }

        val missingMessages = mutableListOf<Message>()
        for (i in messages.indices) {
            val uid = uids[i]
            if (!cachedMap.containsKey(uid)) {
                missingMessages.add(messages[i])
            }
        }

        // 3. キャッシュ未登録メッセージのみ IMAP からヘッダー全体を一括取得（cacheOnly=true の場合はキャッシュからのみ取得し IMAP フェッチを行わない）
        val newlyFetchedMap = HashMap<Long, CachedHeaderDto>()
        if (!cacheOnly && missingMessages.isNotEmpty()) {
            log.debug(
                "Fetching headers from IMAP for [{}] folder:{} missing: {}/{}",
                username, targetFolder, missingMessages.size, messages.size
            )

            val fpHeaders = FetchProfile()
            fpHeaders.add(FetchProfile.Item.ENVELOPE)
            fpHeaders.add(FetchProfile.Item.CONTENT_INFO)
            fpHeaders.add(IMAPFolder.FetchProfileItem.HEADERS)
            fpHeaders.add(IMAPFolder.FetchProfileItem.INTERNALDATE)
            folder.fetch(missingMessages.toTypedArray(), fpHeaders)

            for (msg in missingMessages) {
                val uid = uidFolder?.getUID(msg) ?: msg.messageNumber.toLong()
                val header = ImapMessageParser.toCachedHeaderDto(msg, uid, domainAuthService)
                newlyFetchedMap[uid] = header
            }

            if (!cacheExcluded) {
                headerCacheService?.putBatch(username, targetFolder, uidValidity, newlyFetchedMap, headerCacheTtl)
            }
        } else {
            log.debug("HeaderCache 100% HIT for [{}] folder:{} count:{}", username, targetFolder, messages.size)
        }

        // 4. サマリーリストを組み立て
        val isSentOrDraft = targetRole.isSentOrDrafts()
        val isTrash = targetRole == FolderRole.TRASH
        val sortRuleService = mailSortRuleServiceProvider()
        val sortRules = if (!isSentOrDraft && !isTrash) {
            try {
                sortRuleService?.getRules(username).orEmpty()
            } catch (e: IllegalStateException) {
                // 一覧では振り分け先の表示に使うだけなので、ルールを読めなくても一覧表示は継続する
                log.warn("Sort rules unavailable; listing without dispatch targets: {}", e.message)
                emptyList()
            }
        } else {
            emptyList()
        }
        val summaries = ArrayList<MailSummaryDto>(messages.size)
        val indices = if (reverseOrder) messages.indices.reversed() else messages.indices
        for (i in indices) {
            val uid = uids[i]
            val isSeen = seenFlags[i]
            val isFlagged = flaggedFlags[i]

            val newlyHeader = newlyFetchedMap[uid]
            val cachedHeader = if (newlyHeader == null) cachedMap[uid] else null
            val header = newlyHeader ?: cachedHeader
            if (header != null) {
                var summary = header.toSummary(isSeen, isFlagged)
                if (cachedHeader != null) {
                    summary = summary.copy(fromCache = true)
                }
                if (isSentOrDraft) {
                    summary = summary.withoutAuth()
                }
                if (sortRules.isNotEmpty()) {
                    val matchedTarget = sortRuleService?.matchRule(sortRules, header)
                        ?.targetFolder
                        ?.takeIf { it.isNotBlank() && !it.equals(targetFolder, ignoreCase = it.equals("INBOX", ignoreCase = true)) }
                    if (matchedTarget != null) {
                        summary = summary.copy(sortTargetFolder = matchedTarget)
                    }
                }
                summaries.add(summary)
            }
        }

        return attachAiAnalysisSummaries(username, targetFolder, isSentOrDraft, summaries)
    }

    fun prefetchNextPageHeaders(
        folder: Folder,
        nextMessages: Array<Message>?,
        username: String,
        targetFolder: String,
        reverseOrder: Boolean = false
    ): List<MailSummaryDto> {
        if (nextMessages.isNullOrEmpty()) {
            return emptyList()
        }
        return try {
            val start = System.currentTimeMillis()
            val summaries = fetchSummariesWithCache(folder, nextMessages, reverseOrder, username, targetFolder, false)
            val duration = System.currentTimeMillis() - start
            log.info(
                "Prefetched next {} message headers into cache within same IMAP connection for [{}] folder:{} (took {}ms)",
                nextMessages.size, username, targetFolder, duration
            )
            summaries
        } catch (e: Exception) {
            log.warn("Failed to prefetch next page headers for [{}] folder:{}: {}", username, targetFolder, e.message)
            emptyList()
        }
    }

    private fun attachAiAnalysisSummaries(
        userKey: String?,
        folder: String,
        isSentOrDraft: Boolean,
        summaries: List<MailSummaryDto>
    ): List<MailSummaryDto> {
        if (isSentOrDraft || userKey.isNullOrBlank() || summaries.isEmpty()) {
            return summaries
        }
        val cache = aiAnalysisCacheServiceProvider() ?: return summaries
        val props = aiPropertiesProvider() ?: return summaries
        val provider = props.normalizedProvider()
        if (provider == "none") {
            return summaries
        }
        val cachedMap = cache.getBatch(
            userKey = userKey,
            folder = folder,
            uids = summaries.map { it.uid }
        )
        if (cachedMap.isEmpty()) {
            return summaries
        }
        return summaries.map { summary ->
            val analysis = cachedMap[summary.uid]
            if (analysis != null) summary.copy(aiAnalysisSummary = analysis.toSummary()) else summary
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(ImapSummaryFetcher::class.java)
    }
}

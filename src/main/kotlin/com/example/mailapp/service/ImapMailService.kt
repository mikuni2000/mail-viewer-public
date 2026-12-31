package com.example.mailapp.service

import com.example.mailapp.client.MailClient
import com.example.mailapp.client.MailClientException
import com.example.mailapp.client.MailCredentials
import com.example.mailapp.client.MailPageQuery
import com.example.mailapp.config.AiProperties
import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.AttachmentData
import com.example.mailapp.dto.AttachmentStream
import com.example.mailapp.dto.DispatchOptions
import com.example.mailapp.dto.DispatchResultDto
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.MailDetailDto
import com.example.mailapp.dto.MailPageDto
import com.example.mailapp.dto.MoveResultDto
import com.example.mailapp.dto.QuotaDto
import com.example.mailapp.dto.SortRuleSendersResponse
import com.example.mailapp.service.cache.AiAnalysisCacheService
import com.example.mailapp.service.cache.HeaderCacheService
import com.example.mailapp.service.cache.SortIndexCacheService
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import java.io.InputStream
import java.io.Serializable
import java.time.Duration

/**
 * IMAP サーバー向け [MailClient] ファサード。
 * 接続・フォルダー操作・一覧検索・詳細取得・更新コマンドを各専門サービスへ委譲する。
 */
@Service
class ImapMailService(
    imapProperties: ImapProperties,
    connections: ImapConnectionFactory,
    private val folderSupport: ImapFolderSupport,
    htmlSanitizerService: HtmlSanitizerService,
    domainAuthService: DomainAuthService,
    mailSortRuleService: MailSortRuleService,
    headerCacheService: HeaderCacheService,
    sortIndexCacheService: SortIndexCacheService,
    aiAnalysisCacheService: AiAnalysisCacheService,
    aiProperties: AiProperties,
    @Value("\${cache.header.ttl:14d}") headerCacheTtl: Duration = Duration.ofDays(14),
    @Value("\${cache.sort.ttl:120s}") sortCacheTtl: Duration = Duration.ofSeconds(120)
) : MailClient {

    val sortCacheTtl: Duration = if (!sortCacheTtl.isZero && !sortCacheTtl.isNegative) {
        sortCacheTtl
    } else {
        Duration.ofSeconds(120)
    }

    private val folderOperationService = ImapFolderOperationService(
        connections = connections,
        folderSupport = folderSupport,
        headerCacheService = headerCacheService,
        sortIndexCacheService = sortIndexCacheService,
        headerCacheTtl = headerCacheTtl,
        domainAuthService = domainAuthService,
        aiAnalysisCacheService = aiAnalysisCacheService
    )

    private val detailService = ImapMessageDetailService(
        connections = connections,
        imapProperties = imapProperties,
        htmlSanitizerService = htmlSanitizerService,
        domainAuthService = domainAuthService,
        headerCacheService = headerCacheService,
        headerCacheTtl = headerCacheTtl,
        folderSupport = folderSupport,
        aiAnalysisCacheService = aiAnalysisCacheService,
        aiProperties = aiProperties
    )

    private val queryService = ImapMessageQueryService(
        connections = connections,
        imapProperties = imapProperties,
        domainAuthService = domainAuthService,
        headerCacheService = headerCacheService,
        sortIndexCacheService = sortIndexCacheService,
        headerCacheTtl = headerCacheTtl,
        sortCacheTtl = this.sortCacheTtl,
        folderSupport = folderSupport,
        aiAnalysisCacheService = aiAnalysisCacheService,
        aiProperties = aiProperties,
        mailSortRuleService = mailSortRuleService
    )

    private val commandService = ImapMessageCommandService(
        connections = connections,
        imapProperties = imapProperties,
        domainAuthService = domainAuthService,
        headerCacheService = headerCacheService,
        sortIndexCacheService = sortIndexCacheService,
        headerCacheTtl = headerCacheTtl,
        mailSortRuleService = mailSortRuleService,
        folderSupport = folderSupport,
        aiAnalysisCacheService = aiAnalysisCacheService
    )

    class FolderSortCache : Serializable {
        var timestamp: Long = 0
        var messageCount: Int = 0
        var uidValidity: Long = 0
        var uidNext: Long = 0
        var sortKey: String? = null
        var sortedSeqNumbers: IntArray? = null

        constructor()

        constructor(timestamp: Long, messageCount: Int, sortKey: String?, sortedSeqNumbers: IntArray?) : this(
            timestamp, messageCount, -1L, -1L, sortKey, sortedSeqNumbers
        )

        constructor(
            timestamp: Long,
            messageCount: Int,
            uidValidity: Long,
            uidNext: Long,
            sortKey: String?,
            sortedSeqNumbers: IntArray?
        ) {
            this.timestamp = timestamp
            this.messageCount = messageCount
            this.uidValidity = uidValidity
            this.uidNext = uidNext
            this.sortKey = sortKey
            this.sortedSeqNumbers = sortedSeqNumbers
        }

        companion object {
            private const val serialVersionUID = 1L
        }
    }

    // ===== 接続・フォルダー・分析・QUOTA 操作（ImapFolderOperationService へ委譲） =====

    @Throws(MailClientException::class)
    override fun testConnection(credentials: MailCredentials): Boolean =
        folderOperationService.testConnection(credentials.serverId, credentials.username, credentials.password)

    @Throws(MailClientException::class)
    override fun fetchFolders(credentials: MailCredentials): List<FolderDto> =
        folderOperationService.fetchFolders(credentials.serverId, credentials.username, credentials.password)

    @Throws(MailClientException::class)
    override fun fetchFolderCounts(credentials: MailCredentials): List<FolderDto> =
        folderOperationService.fetchFolderCounts(credentials.serverId, credentials.username, credentials.password)

    @Throws(MailClientException::class)
    override fun countUnseenInbox(credentials: MailCredentials, fromUid: Long, toUid: Long): Int =
        folderOperationService.countUnseenInbox(credentials.serverId, credentials.username, credentials.password, fromUid, toUid)

    @Throws(MailClientException::class)
    override fun createFolder(credentials: MailCredentials, folderName: String) =
        folderOperationService.createFolder(credentials.serverId, credentials.username, credentials.password, folderName)

    @Throws(MailClientException::class)
    override fun renameFolder(credentials: MailCredentials, oldName: String, newName: String) =
        folderOperationService.renameFolder(credentials.serverId, credentials.username, credentials.password, oldName, newName)

    @Throws(MailClientException::class)
    override fun deleteFolder(credentials: MailCredentials, folderName: String) =
        folderOperationService.deleteFolder(credentials.serverId, credentials.username, credentials.password, folderName)

    @Throws(MailClientException::class)
    override fun fetchFolderUids(credentials: MailCredentials, folderName: String): List<Long> =
        folderOperationService.fetchFolderUids(credentials.serverId, credentials.username, credentials.password, folderName)

    @Throws(MailClientException::class)
    override fun countSenders(
        credentials: MailCredentials,
        folderName: String,
        uids: List<Long>
    ): SortRuleSendersResponse =
        folderOperationService.countSenders(
            credentials.serverId, credentials.username, credentials.password, folderName, uids
        )

    @Throws(MailClientException::class)
    override fun fetchQuota(credentials: MailCredentials): QuotaDto =
        folderOperationService.fetchQuota(credentials.serverId, credentials.username, credentials.password)

    // ===== メール一覧・検索・ストリーミング取得（ImapMessageQueryService へ委譲） =====

    @Throws(MailClientException::class)
    override fun streamMailPage(
        credentials: MailCredentials,
        query: MailPageQuery,
        chunkSize: Int,
        consumer: MailStreamConsumer
    ) = queryService.streamMailPage(
        credentials.serverId,
        credentials.username,
        credentials.password,
        query.folderName,
        query.page,
        query.size,
        chunkSize,
        query.refresh,
        query.query,
        query.since,
        query.target,
        query.periodOffset,
        query.sort,
        query.condition,
        query.prefetch,
        query.cacheOnly,
        consumer
    )

    @Throws(MailClientException::class)
    override fun fetchMailPage(credentials: MailCredentials, query: MailPageQuery): MailPageDto =
        queryService.fetchMailPage(
            credentials.serverId,
            credentials.username,
            credentials.password,
            query.folderName,
            query.page,
            query.size,
            query.refresh,
            query.query,
            query.since,
            query.target,
            query.periodOffset,
            query.sort,
            query.condition,
            query.prefetch,
            query.cacheOnly
        )

    // ===== メール詳細・添付・EML 取得（ImapMessageDetailService へ委譲） =====

    @Throws(MailClientException::class)
    override fun fetchMailDetailByUid(
        credentials: MailCredentials,
        folderName: String,
        uid: Long
    ): MailDetailDto? =
        detailService.fetchMailDetailByUid(credentials.serverId, credentials.username, credentials.password, folderName, uid)

    @Throws(MailClientException::class)
    override fun fetchMailDetailByUid(
        credentials: MailCredentials,
        folderName: String,
        uid: Long,
        onFetched: (MailDetailDto) -> Unit
    ) {
        detailService.fetchMailDetailByUid(
            credentials.serverId, credentials.username, credentials.password, folderName, uid, onFetched
        )
    }

    @Throws(MailClientException::class)
    override fun fetchAttachment(
        credentials: MailCredentials,
        folderName: String,
        uid: Long,
        targetIndex: Int
    ): AttachmentData? =
        detailService.fetchAttachment(credentials.serverId, credentials.username, credentials.password, folderName, uid, targetIndex)

    @Throws(MailClientException::class)
    override fun openAttachmentStream(
        credentials: MailCredentials,
        folderName: String,
        uid: Long,
        targetIndex: Int
    ): AttachmentStream? =
        detailService.openAttachmentStream(credentials.serverId, credentials.username, credentials.password, folderName, uid, targetIndex)

    @Throws(MailClientException::class)
    override fun openEmlStream(
        credentials: MailCredentials,
        folderName: String,
        uid: Long
    ): AttachmentStream? =
        detailService.openEmlStream(credentials.serverId, credentials.username, credentials.password, folderName, uid)

    // ===== 更新系操作（ImapMessageCommandService へ委譲） =====

    @Throws(MailClientException::class)
    override fun setMessagesFlagged(
        credentials: MailCredentials,
        folderName: String,
        uids: List<Long>,
        flagged: Boolean
    ): Boolean =
        commandService.setMessagesFlagged(credentials.serverId, credentials.username, credentials.password, folderName, uids, flagged)

    @Throws(MailClientException::class)
    override fun setMessagesSeen(
        credentials: MailCredentials,
        folderName: String,
        uids: List<Long>,
        seen: Boolean
    ): Boolean =
        commandService.setMessagesSeen(credentials.serverId, credentials.username, credentials.password, folderName, uids, seen)

    @Throws(MailClientException::class)
    override fun setFolderMessagesSeen(
        credentials: MailCredentials,
        folderName: String,
        seen: Boolean
    ): Boolean =
        commandService.setFolderMessagesSeen(credentials.serverId, credentials.username, credentials.password, folderName, seen)

    @Throws(MailClientException::class)
    override fun moveMessages(
        credentials: MailCredentials,
        sourceFolderName: String,
        targetFolderName: String,
        uids: List<Long>
    ): Boolean =
        commandService.moveMessages(credentials.serverId, credentials.username, credentials.password, sourceFolderName, targetFolderName, uids)

    @Throws(MailClientException::class)
    override fun moveMessagesWithResult(
        credentials: MailCredentials,
        sourceFolderName: String,
        targetFolderName: String,
        uids: List<Long>
    ): MoveResultDto =
        commandService.moveMessagesWithResult(credentials.serverId, credentials.username, credentials.password, sourceFolderName, targetFolderName, uids)

    @Throws(MailClientException::class)
    override fun deleteMessages(
        credentials: MailCredentials,
        folderName: String,
        uids: List<Long>
    ): Boolean =
        commandService.deleteMessages(credentials.serverId, credentials.username, credentials.password, folderName, uids)

    @Throws(MailClientException::class)
    override fun dispatchMessages(
        credentials: MailCredentials,
        sourceFolder: String,
        uids: List<Long>,
        options: DispatchOptions
    ): DispatchResultDto =
        commandService.dispatchMessages(
            credentials.serverId, credentials.username, credentials.password, sourceFolder, uids, options
        )

    @Throws(MailClientException::class)
    override fun appendEml(
        credentials: MailCredentials,
        folderName: String,
        emlStream: InputStream
    ): Boolean =
        commandService.appendEml(credentials.serverId, credentials.username, credentials.password, folderName, emlStream)
}

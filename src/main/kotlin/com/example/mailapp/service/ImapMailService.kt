package com.example.mailapp.service

import com.example.mailapp.client.MailClient
import com.example.mailapp.client.MailClientException
import com.example.mailapp.config.AiProperties
import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.AttachmentData
import com.example.mailapp.dto.AttachmentStream
import com.example.mailapp.dto.DispatchResultDto
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.FolderRole
import com.example.mailapp.dto.MailDetailDto
import com.example.mailapp.dto.MailPageDto
import com.example.mailapp.dto.MoveResultDto
import com.example.mailapp.dto.QuotaDto
import com.example.mailapp.dto.SortRuleDto
import com.example.mailapp.dto.SortRuleTestChunkResponse
import com.example.mailapp.service.cache.AiAnalysisCacheService
import com.example.mailapp.service.cache.HeaderCacheService
import com.example.mailapp.service.cache.InMemorySortIndexCacheService
import com.example.mailapp.service.cache.RedisSortIndexCacheService
import com.example.mailapp.service.cache.SortIndexCacheService
import com.fasterxml.jackson.databind.ObjectMapper
import jakarta.mail.Folder
import jakarta.mail.Message
import jakarta.mail.Part
import org.eclipse.angus.mail.imap.protocol.BODYSTRUCTURE
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.data.redis.core.RedisTemplate
import org.springframework.stereotype.Service
import java.io.InputStream
import java.io.Serializable
import java.time.Duration
import java.util.Date

/**
 * IMAP サーバー向け {@link MailClient} ファサード。
 * 接続・フォルダー操作・一覧検索・詳細取得・更新コマンドを各専門サービスへ委譲する。
 */
@Service
class ImapMailService @Autowired constructor(
    private val imapProperties: ImapProperties?,
    private val htmlSanitizerService: HtmlSanitizerService?,
    private val domainAuthService: DomainAuthService?,
    private val headerCacheService: HeaderCacheService?,
    @Value("\${cache.header.ttl:14d}") headerCacheTtl: Duration?,
    @Value("\${cache.sort.ttl:120s}") sortCacheTtl: Duration?,
    @Autowired(required = false) sortIndexCacheService: SortIndexCacheService?,
    @Autowired(required = false) redisTemplate: RedisTemplate<String, Any>?,
    @Autowired(required = false) objectMapper: ObjectMapper?,
    @Autowired(required = false) mailSortRuleService: MailSortRuleService?,
    @Autowired(required = false) folderSupport: ImapFolderSupport?
) : MailClient {

    val headerCacheTtl: Duration = headerCacheTtl ?: Duration.ofDays(14)
    val sortCacheTtl: Duration = if (sortCacheTtl != null && !sortCacheTtl.isZero && !sortCacheTtl.isNegative) {
        sortCacheTtl
    } else {
        Duration.ofSeconds(120)
    }

    private val sortIndexCacheService: SortIndexCacheService = when {
        sortIndexCacheService != null -> sortIndexCacheService
        redisTemplate != null -> RedisSortIndexCacheService(redisTemplate, objectMapper, this.sortCacheTtl)
        else -> InMemorySortIndexCacheService(this.sortCacheTtl)
    }

    private val mailSortRuleService: MailSortRuleService = mailSortRuleService ?: DefaultMailSortRuleService(imapProperties)
    private val folderSupport: ImapFolderSupport = folderSupport ?: ImapFolderSupport(imapProperties)
    private val connections: ImapConnectionFactory = ImapConnectionFactory(imapProperties)

    private val folderOperationService: ImapFolderOperationService = ImapFolderOperationService(
        connections,
        this.folderSupport,
        headerCacheService,
        this.sortIndexCacheService,
        this.headerCacheTtl,
        this.mailSortRuleService,
        domainAuthService
    )
    private val detailService: ImapMessageDetailService = ImapMessageDetailService(
        connections,
        imapProperties,
        htmlSanitizerService,
        domainAuthService,
        headerCacheService,
        this.headerCacheTtl,
        this.folderSupport
    )
    private val queryService: ImapMessageQueryService = ImapMessageQueryService(
        connections,
        imapProperties,
        domainAuthService,
        headerCacheService,
        this.sortIndexCacheService,
        this.headerCacheTtl,
        this.sortCacheTtl,
        this.folderSupport,
        mailSortRuleService = this.mailSortRuleService
    )
    private val commandService: ImapMessageCommandService = ImapMessageCommandService(
        connections,
        imapProperties,
        domainAuthService,
        headerCacheService,
        this.sortIndexCacheService,
        this.headerCacheTtl,
        this.mailSortRuleService,
        this.folderSupport
    )

    @Autowired(required = false)
    fun setAiAnalysisCacheService(aiAnalysisCacheService: AiAnalysisCacheService?) {
        folderOperationService.aiAnalysisCacheService = aiAnalysisCacheService
        commandService.aiAnalysisCacheService = aiAnalysisCacheService
        queryService.aiAnalysisCacheService = aiAnalysisCacheService
        detailService.aiAnalysisCacheService = aiAnalysisCacheService
    }

    @Autowired(required = false)
    fun setAiProperties(aiProperties: AiProperties?) {
        queryService.aiProperties = aiProperties
        detailService.aiProperties = aiProperties
    }

    constructor(
        imapProperties: ImapProperties?,
        htmlSanitizerService: HtmlSanitizerService?,
        domainAuthService: DomainAuthService?,
        headerCacheService: HeaderCacheService?,
        headerCacheTtl: Duration?,
        sortCacheTtl: Duration?,
        sortIndexCacheService: SortIndexCacheService?,
        redisTemplate: RedisTemplate<String, Any>?,
        objectMapper: ObjectMapper?,
        mailSortRuleService: MailSortRuleService?
    ) : this(
        imapProperties, htmlSanitizerService, domainAuthService, headerCacheService, headerCacheTtl,
        sortCacheTtl, sortIndexCacheService, redisTemplate, objectMapper, mailSortRuleService, null
    )

    constructor(
        imapProperties: ImapProperties?,
        htmlSanitizerService: HtmlSanitizerService?,
        domainAuthService: DomainAuthService?,
        headerCacheService: HeaderCacheService?,
        headerCacheTtl: Duration?,
        sortCacheTtl: Duration?,
        redisTemplate: RedisTemplate<String, Any>?,
        objectMapper: ObjectMapper?,
        mailSortRuleService: MailSortRuleService?
    ) : this(
        imapProperties, htmlSanitizerService, domainAuthService, headerCacheService, headerCacheTtl,
        sortCacheTtl, null, redisTemplate, objectMapper, mailSortRuleService
    )

    constructor(
        imapProperties: ImapProperties?,
        htmlSanitizerService: HtmlSanitizerService?,
        domainAuthService: DomainAuthService?,
        headerCacheService: HeaderCacheService?,
        headerCacheTtl: Duration?,
        sortCacheTtl: Duration?,
        redisTemplate: RedisTemplate<String, Any>?,
        objectMapper: ObjectMapper?
    ) : this(
        imapProperties, htmlSanitizerService, domainAuthService, headerCacheService, headerCacheTtl,
        sortCacheTtl, null, redisTemplate, objectMapper, null
    )

    constructor(
        imapProperties: ImapProperties?,
        htmlSanitizerService: HtmlSanitizerService?,
        domainAuthService: DomainAuthService?,
        headerCacheService: HeaderCacheService?,
        headerCacheTtl: Duration?
    ) : this(
        imapProperties, htmlSanitizerService, domainAuthService, headerCacheService, headerCacheTtl,
        Duration.ofSeconds(120), null, null, null, null
    )

    constructor(
        imapProperties: ImapProperties?,
        htmlSanitizerService: HtmlSanitizerService?,
        domainAuthService: DomainAuthService?,
        headerCacheService: HeaderCacheService?
    ) : this(
        imapProperties, htmlSanitizerService, domainAuthService, headerCacheService, Duration.ofDays(14),
        Duration.ofSeconds(120), null, null, null, null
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

    // ===== フォルダー補助・ロール判定（テスト互換のため公開維持） =====

    fun validateFolderName(folderName: String?) = folderSupport.validateFolderName(folderName)

    fun determineFolderRole(folder: Folder?): FolderRole = folderSupport.determineFolderRole(folder)

    fun determineFolderRoleByName(folderName: String?): FolderRole = folderSupport.determineFolderRoleByName(folderName)

    fun getFolderOrderRank(role: FolderRole?): Int = folderSupport.getFolderOrderRank(role)

    fun getFolderOrderRank(folderName: String?): Int =
        folderSupport.getFolderOrderRank(folderSupport.determineFolderRoleByName(folderName))

    fun checkSpamFolder(folderName: String?): Boolean = false

    fun checkCacheExcludedFolder(folder: Folder?, folderName: String?): Boolean =
        folderSupport.checkCacheExcludedFolder(folder, folderName)

    fun checkCacheExcludedFolder(folderName: String?): Boolean =
        folderSupport.checkCacheExcludedFolder(null, folderName)

    fun isArchiveFolder(folderName: String?): Boolean = folderSupport.isArchiveFolder(folderName)

    fun checkSystemFolder(folderName: String?): Boolean = folderSupport.checkSystemFolder(folderName)

    fun evictSortCache(username: String?, folderName: String?) =
        queryService.evictSortCache(username, folderName)

    fun checkBodyStructureForAttachment(bs: BODYSTRUCTURE?): Boolean =
        ImapMessageParser.checkBodyStructureForAttachment(bs)

    // ===== フォルダー・接続・分析・QUOTA 操作（ImapFolderOperationService へ委譲） =====

    @Throws(MailClientException::class)
    override fun testConnection(serverId: String?, username: String, password: String): Boolean =
        folderOperationService.testConnection(serverId, username, password)

    @Throws(MailClientException::class)
    override fun fetchFolders(serverId: String?, username: String, password: String): List<FolderDto> =
        folderOperationService.fetchFolders(serverId, username, password)

    @Throws(MailClientException::class)
    override fun fetchFolderCounts(serverId: String?, username: String, password: String): List<FolderDto> =
        folderOperationService.fetchFolderCounts(serverId, username, password)

    @Throws(MailClientException::class)
    override fun createFolder(serverId: String?, username: String, password: String, folderName: String) =
        folderOperationService.createFolder(serverId, username, password, folderName)

    @Throws(MailClientException::class)
    override fun renameFolder(
        serverId: String?,
        username: String,
        password: String,
        oldName: String,
        newName: String
    ) = folderOperationService.renameFolder(serverId, username, password, oldName, newName)

    @Throws(MailClientException::class)
    override fun deleteFolder(serverId: String?, username: String, password: String, folderName: String) =
        folderOperationService.deleteFolder(serverId, username, password, folderName)

    @Throws(MailClientException::class)
    override fun fetchFolderUids(
        serverId: String?,
        username: String,
        password: String,
        folderName: String
    ): List<Long> = folderOperationService.fetchFolderUids(serverId, username, password, folderName)

    @Throws(MailClientException::class)
    override fun testSortRulesChunk(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        uids: List<Long>,
        rules: List<SortRuleDto>
    ): SortRuleTestChunkResponse =
        folderOperationService.testSortRulesChunk(serverId, username, password, folderName, uids, rules)

    @Throws(MailClientException::class)
    override fun fetchQuota(serverId: String?, username: String, password: String): QuotaDto =
        folderOperationService.fetchQuota(serverId, username, password)

    // ===== メール一覧・検索・ストリーミング取得（ImapMessageQueryService へ委譲） =====

    @Throws(MailClientException::class)
    override fun streamMailPage(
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
    ) = queryService.streamMailPage(
        serverId, username, password, folderName, page, size, chunkSize, refresh,
        query, since, target, periodOffset, sort, condition, prefetch, cacheOnly, consumer
    )

    @Throws(MailClientException::class)
    override fun fetchMailPage(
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
    ): MailPageDto = queryService.fetchMailPage(
        serverId, username, password, folderName, page, size, refresh,
        query, since, target, periodOffset, sort, condition, prefetch, cacheOnly
    )

    // ===== メール詳細・添付・EML 取得（ImapMessageDetailService へ委譲） =====

    @Throws(MailClientException::class)
    override fun fetchMailDetailByUid(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        uid: Long
    ): MailDetailDto? = detailService.fetchMailDetailByUid(serverId, username, password, folderName, uid)

    @Throws(MailClientException::class)
    override fun fetchAttachment(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        uid: Long,
        targetIndex: Int
    ): AttachmentData? = detailService.fetchAttachment(serverId, username, password, folderName, uid, targetIndex)

    @Throws(MailClientException::class)
    override fun openAttachmentStream(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        uid: Long,
        targetIndex: Int
    ): AttachmentStream? = detailService.openAttachmentStream(serverId, username, password, folderName, uid, targetIndex)

    @Throws(MailClientException::class)
    override fun openEmlStream(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        uid: Long
    ): AttachmentStream? = detailService.openEmlStream(serverId, username, password, folderName, uid)

    // ===== 更新系操作（ImapMessageCommandService へ委譲） =====

    @Throws(MailClientException::class)
    override fun setMessagesFlagged(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        uids: List<Long>,
        flagged: Boolean
    ): Boolean = commandService.setMessagesFlagged(serverId, username, password, folderName, uids, flagged)

    @Throws(MailClientException::class)
    override fun setMessagesSeen(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        uids: List<Long>,
        seen: Boolean
    ): Boolean = commandService.setMessagesSeen(serverId, username, password, folderName, uids, seen)

    @Throws(MailClientException::class)
    override fun setFolderMessagesSeen(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        seen: Boolean
    ): Boolean = commandService.setFolderMessagesSeen(serverId, username, password, folderName, seen)

    @Throws(MailClientException::class)
    override fun moveMessages(
        serverId: String?,
        username: String,
        password: String,
        sourceFolderName: String,
        targetFolderName: String,
        uids: List<Long>
    ): Boolean = commandService.moveMessages(serverId, username, password, sourceFolderName, targetFolderName, uids)

    @Throws(MailClientException::class)
    override fun moveMessagesWithResult(
        serverId: String?,
        username: String,
        password: String,
        sourceFolderName: String,
        targetFolderName: String,
        uids: List<Long>?
    ): MoveResultDto = commandService.moveMessagesWithResult(serverId, username, password, sourceFolderName, targetFolderName, uids)

    @Throws(MailClientException::class)
    override fun deleteMessages(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        uids: List<Long>
    ): Boolean = commandService.deleteMessages(serverId, username, password, folderName, uids)

    @Throws(MailClientException::class)
    override fun dispatchMessages(
        serverId: String?,
        username: String,
        password: String,
        sourceFolder: String,
        uids: List<Long>
    ): DispatchResultDto = commandService.dispatchMessages(serverId, username, password, sourceFolder, uids)

    @Throws(MailClientException::class)
    override fun appendEml(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        emlStream: InputStream
    ): Boolean = commandService.appendEml(serverId, username, password, folderName, emlStream)

    companion object {
        fun isSentOrDraftsFolder(folderName: String?): Boolean = false

        fun isSpamFolder(folderName: String?): Boolean = false

        fun matchesPatterns(folderName: String?, patterns: String?): Boolean =
            ImapFolderSupport.matchesPatterns(folderName, patterns)

        fun isSystemFolder(folderName: String?): Boolean =
            ImapFolderSupport.isSystemFolder(folderName)

        fun decodeAttachmentFileName(raw: String?, index: Int): String =
            ImapMessageParser.decodeAttachmentFileName(raw, index)

        fun cleanContentType(part: Part): String =
            ImapMessageParser.cleanContentType(part)

        fun estimateAttachmentSize(part: Part?): Long =
            ImapMessageParser.estimateAttachmentSize(part)

        fun decodeHeader(text: String?): String =
            ImapMessageParser.decodeHeader(text)

        private fun getInternalDateSafe(msg: Message): Date? =
            ImapMessageParser.getInternalDateSafe(msg)
    }
}

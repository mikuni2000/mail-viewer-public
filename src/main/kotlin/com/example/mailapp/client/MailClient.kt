package com.example.mailapp.client

import com.example.mailapp.dto.AttachmentData
import com.example.mailapp.dto.AttachmentStream
import com.example.mailapp.dto.DispatchResultDto
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.MailDetailDto
import com.example.mailapp.dto.MailPageDto
import com.example.mailapp.dto.MoveResultDto
import com.example.mailapp.dto.QuotaDto
import com.example.mailapp.dto.SortRuleDto
import com.example.mailapp.dto.SortRuleTestChunkResponse
import com.example.mailapp.security.SessionAccountResolver.AuthenticatedAccount
import com.example.mailapp.service.MailStreamConsumer
import java.io.ByteArrayInputStream
import java.io.InputStream

/**
 * プロトコル非依存（IMAP, Gmail API, Graph API等）のメール操作クライアントインターフェース
 */
interface MailClient {

    /**
     * メールサーバーへの接続・認証テスト
     */
    @Throws(MailClientException::class)
    fun testConnection(username: String, password: String): Boolean =
        testConnection(null, username, password)

    @Throws(MailClientException::class)
    fun testConnection(serverId: String?, username: String, password: String): Boolean

    /**
     * フォルダー一覧を取得
     */
    @Throws(MailClientException::class)
    fun fetchFolders(username: String, password: String): List<FolderDto> =
        fetchFolders(null, username, password)

    @Throws(MailClientException::class)
    fun fetchFolders(serverId: String?, username: String, password: String): List<FolderDto>

    /**
     * フォルダー別の通数情報（総通数・未読通数）を含むフォルダー一覧を取得
     */
    @Throws(MailClientException::class)
    fun fetchFolderCounts(username: String, password: String): List<FolderDto> =
        fetchFolderCounts(null, username, password)

    @Throws(MailClientException::class)
    fun fetchFolderCounts(serverId: String?, username: String, password: String): List<FolderDto>

    /**
     * 新規フォルダー作成
     */
    @Throws(MailClientException::class)
    fun createFolder(username: String, password: String, folderName: String) {
        createFolder(null, username, password, folderName)
    }

    @Throws(MailClientException::class)
    fun createFolder(serverId: String?, username: String, password: String, folderName: String)

    /**
     * フォルダー名変更
     */
    @Throws(MailClientException::class)
    fun renameFolder(username: String, password: String, oldName: String, newName: String) {
        renameFolder(null, username, password, oldName, newName)
    }

    @Throws(MailClientException::class)
    fun renameFolder(serverId: String?, username: String, password: String, oldName: String, newName: String)

    /**
     * フォルダー削除
     */
    @Throws(MailClientException::class)
    fun deleteFolder(username: String, password: String, folderName: String) {
        deleteFolder(null, username, password, folderName)
    }

    @Throws(MailClientException::class)
    fun deleteFolder(serverId: String?, username: String, password: String, folderName: String)

    /**
     * フォルダー内の全メールUID一覧を取得
     */
    @Throws(MailClientException::class)
    fun fetchFolderUids(username: String, password: String, folderName: String): List<Long> =
        fetchFolderUids(null, username, password, folderName)

    @Throws(MailClientException::class)
    fun fetchFolderUids(serverId: String?, username: String, password: String, folderName: String): List<Long>

    /**
     * 指定ルールリストに対する振り分けテスト（ドライラン）チャンク処理
     */
    @Throws(MailClientException::class)
    fun testSortRulesChunk(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        uids: List<Long>,
        rules: List<SortRuleDto>
    ): SortRuleTestChunkResponse = SortRuleTestChunkResponse()

    /**
     * メール一覧（ページネーション・検索・ソート対応）の取得
     */
    @Throws(MailClientException::class)
    fun fetchMailPage(
        username: String, password: String, folderName: String,
        page: Int, size: Int, refresh: Boolean,
        query: String?, since: String?, target: String?, periodOffset: Int,
        sort: String?, condition: String?
    ): MailPageDto = fetchMailPage(
        null, username, password, folderName, page, size, refresh,
        query, since, target, periodOffset, sort, condition, true, false
    )

    @Throws(MailClientException::class)
    fun fetchMailPage(
        username: String, password: String, folderName: String,
        page: Int, size: Int, refresh: Boolean,
        query: String?, since: String?, target: String?, periodOffset: Int,
        sort: String?, condition: String?, prefetch: Boolean, cacheOnly: Boolean
    ): MailPageDto = fetchMailPage(
        null, username, password, folderName, page, size, refresh,
        query, since, target, periodOffset, sort, condition, prefetch, cacheOnly
    )

    @Throws(MailClientException::class)
    fun fetchMailPage(
        serverId: String?, username: String, password: String, folderName: String,
        page: Int, size: Int, refresh: Boolean,
        query: String?, since: String?, target: String?, periodOffset: Int,
        sort: String?, condition: String?
    ): MailPageDto = fetchMailPage(
        serverId, username, password, folderName, page, size, refresh,
        query, since, target, periodOffset, sort, condition, true, false
    )

    @Throws(MailClientException::class)
    fun fetchMailPage(
        serverId: String?, username: String, password: String, folderName: String,
        page: Int, size: Int, refresh: Boolean,
        query: String?, since: String?, target: String?, periodOffset: Int,
        sort: String?, condition: String?, prefetch: Boolean, cacheOnly: Boolean
    ): MailPageDto

    /**
     * メール一覧（SSEストリーミング用）の取得
     */
    @Throws(MailClientException::class)
    fun streamMailPage(
        username: String, password: String, folderName: String,
        page: Int, size: Int, chunkSize: Int, refresh: Boolean,
        query: String?, since: String?, target: String?, periodOffset: Int,
        sort: String?, condition: String?, consumer: MailStreamConsumer
    ) {
        streamMailPage(
            null, username, password, folderName, page, size, chunkSize, refresh,
            query, since, target, periodOffset, sort, condition, true, false, consumer
        )
    }

    @Throws(MailClientException::class)
    fun streamMailPage(
        username: String, password: String, folderName: String,
        page: Int, size: Int, chunkSize: Int, refresh: Boolean,
        query: String?, since: String?, target: String?, periodOffset: Int,
        sort: String?, condition: String?, prefetch: Boolean, cacheOnly: Boolean,
        consumer: MailStreamConsumer
    ) {
        streamMailPage(
            null, username, password, folderName, page, size, chunkSize, refresh,
            query, since, target, periodOffset, sort, condition, prefetch, cacheOnly, consumer
        )
    }

    @Throws(MailClientException::class)
    fun streamMailPage(
        serverId: String?, username: String, password: String, folderName: String,
        page: Int, size: Int, chunkSize: Int, refresh: Boolean,
        query: String?, since: String?, target: String?, periodOffset: Int,
        sort: String?, condition: String?, consumer: MailStreamConsumer
    ) {
        streamMailPage(
            serverId, username, password, folderName, page, size, chunkSize, refresh,
            query, since, target, periodOffset, sort, condition, true, false, consumer
        )
    }

    @Throws(MailClientException::class)
    fun streamMailPage(
        serverId: String?, username: String, password: String, folderName: String,
        page: Int, size: Int, chunkSize: Int, refresh: Boolean,
        query: String?, since: String?, target: String?, periodOffset: Int,
        sort: String?, condition: String?, prefetch: Boolean, cacheOnly: Boolean,
        consumer: MailStreamConsumer
    )

    /**
     * メール詳細（本文・ヘッダー情報・添付ファイルメタデータ等）の取得
     */
    @Throws(MailClientException::class)
    fun fetchMailDetailByUid(username: String, password: String, folderName: String, uid: Long): MailDetailDto? =
        fetchMailDetailByUid(null, username, password, folderName, uid)

    @Throws(MailClientException::class)
    fun fetchMailDetailByUid(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        uid: Long
    ): MailDetailDto?

    /**
     * 添付ファイルデータの取得
     */
    @Throws(MailClientException::class)
    fun fetchAttachment(
        username: String,
        password: String,
        folderName: String,
        uid: Long,
        targetIndex: Int
    ): AttachmentData? = fetchAttachment(null, username, password, folderName, uid, targetIndex)

    @Throws(MailClientException::class)
    fun fetchAttachment(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        uid: Long,
        targetIndex: Int
    ): AttachmentData?

    /**
     * 添付ファイルデータのストリーミング取得（呼び出し側でクローズすること）
     */
    @Throws(MailClientException::class)
    fun openAttachmentStream(
        username: String,
        password: String,
        folderName: String,
        uid: Long,
        targetIndex: Int
    ): AttachmentStream? = openAttachmentStream(null, username, password, folderName, uid, targetIndex)

    @Throws(MailClientException::class)
    fun openAttachmentStream(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        uid: Long,
        targetIndex: Int
    ): AttachmentStream? {
        val data = if (serverId == null) {
            fetchAttachment(username, password, folderName, uid, targetIndex)
        } else {
            fetchAttachment(serverId, username, password, folderName, uid, targetIndex)
        } ?: return null
        return AttachmentStream(data.fileName, data.contentType, ByteArrayInputStream(data.data))
    }

    /**
     * メール生データ（.eml）のストリーミング取得（呼び出し側でクローズすること）
     */
    @Throws(MailClientException::class)
    fun openEmlStream(
        username: String,
        password: String,
        folderName: String,
        uid: Long
    ): AttachmentStream? = openEmlStream(null, username, password, folderName, uid)

    @Throws(MailClientException::class)
    fun openEmlStream(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        uid: Long
    ): AttachmentStream? = null

    /**
     * .eml データを指定フォルダーへ APPEND（アップロード）
     */
    @Throws(MailClientException::class)
    fun appendEml(
        username: String,
        password: String,
        folderName: String,
        emlStream: InputStream
    ): Boolean = appendEml(null, username, password, folderName, emlStream)

    @Throws(MailClientException::class)
    fun appendEml(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        emlStream: InputStream
    ): Boolean = false

    /**
     * メールのスター（Flagged）状態を一括更新（単数・複数共通）
     */
    @Throws(MailClientException::class)
    fun setMessagesFlagged(
        username: String,
        password: String,
        folderName: String,
        uids: List<Long>,
        flagged: Boolean
    ): Boolean = setMessagesFlagged(null, username, password, folderName, uids, flagged)

    @Throws(MailClientException::class)
    fun setMessagesFlagged(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        uids: List<Long>,
        flagged: Boolean
    ): Boolean

    /**
     * メールの既読（Seen）状態を一括更新（単数・複数共通）
     */
    @Throws(MailClientException::class)
    fun setMessagesSeen(
        username: String,
        password: String,
        folderName: String,
        uids: List<Long>,
        seen: Boolean
    ): Boolean = setMessagesSeen(null, username, password, folderName, uids, seen)

    @Throws(MailClientException::class)
    fun setMessagesSeen(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        uids: List<Long>,
        seen: Boolean
    ): Boolean

    /**
     * フォルダー内の全メールの既読（Seen）状態を一括更新
     */
    @Throws(MailClientException::class)
    fun setFolderMessagesSeen(
        username: String,
        password: String,
        folderName: String,
        seen: Boolean
    ): Boolean = setFolderMessagesSeen(null, username, password, folderName, seen)

    @Throws(MailClientException::class)
    fun setFolderMessagesSeen(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        seen: Boolean
    ): Boolean

    /**
     * 複数メールの一括削除（ごみ箱への移動）
     */
    @Throws(MailClientException::class)
    fun deleteMessages(username: String, password: String, folderName: String, uids: List<Long>): Boolean =
        deleteMessages(null, username, password, folderName, uids)

    @Throws(MailClientException::class)
    fun deleteMessages(
        serverId: String?,
        username: String,
        password: String,
        folderName: String,
        uids: List<Long>
    ): Boolean

    /**
     * メッセージのフォルダー間移動
     */
    @Throws(MailClientException::class)
    fun moveMessages(
        username: String,
        password: String,
        sourceFolderName: String,
        targetFolderName: String,
        uids: List<Long>
    ): Boolean = moveMessages(null, username, password, sourceFolderName, targetFolderName, uids)

    @Throws(MailClientException::class)
    fun moveMessages(
        serverId: String?,
        username: String,
        password: String,
        sourceFolderName: String,
        targetFolderName: String,
        uids: List<Long>
    ): Boolean

    /**
     * メッセージのフォルダー間移動を実行し、COPYUID により移動先フォルダーで採番された新UID一覧を含む結果DTOを返却する
     */
    @Throws(MailClientException::class)
    fun moveMessagesWithResult(
        username: String,
        password: String,
        sourceFolderName: String,
        targetFolderName: String,
        uids: List<Long>
    ): MoveResultDto = moveMessagesWithResult(null, username, password, sourceFolderName, targetFolderName, uids)

    @Throws(MailClientException::class)
    fun moveMessagesWithResult(
        serverId: String?,
        username: String,
        password: String,
        sourceFolderName: String,
        targetFolderName: String,
        uids: List<Long>?
    ): MoveResultDto {
        val ok = moveMessages(serverId, username, password, sourceFolderName, targetFolderName, uids ?: emptyList())
        return MoveResultDto(ok, uids?.size ?: 0, targetFolderName, emptyList())
    }

    /**
     * メールの振り分け処理（単数・複数共通）
     */
    @Throws(MailClientException::class)
    fun dispatchMessages(
        username: String,
        password: String,
        sourceFolder: String,
        uids: List<Long>
    ): DispatchResultDto = dispatchMessages(null, username, password, sourceFolder, uids)

    @Throws(MailClientException::class)
    fun dispatchMessages(
        serverId: String?,
        username: String,
        password: String,
        sourceFolder: String,
        uids: List<Long>
    ): DispatchResultDto

    /**
     * IMAP QUOTA (RFC 2087) によるメールボックス容量情報を取得
     */
    @Throws(MailClientException::class)
    fun fetchQuota(username: String, password: String): QuotaDto =
        fetchQuota(null, username, password)

    @Throws(MailClientException::class)
    fun fetchQuota(serverId: String?, username: String, password: String): QuotaDto
}

/**
 * [AuthenticatedAccount] のサーバー種別（デフォルトサーバーかマルチサーバーか）に応じて
 * 適切な `MailClient` メソッドへディスパッチする拡張ヘルパー（Mockito モック互換のためトップレベル拡張関数として定義）。
 */
inline fun <T> MailClient.withAccount(
    auth: AuthenticatedAccount,
    onDefault: MailClient.(user: String, password: String) -> T,
    onServer: MailClient.(serverId: String, user: String, password: String) -> T
): T {
    val user = auth.username() ?: ""
    val pass = auth.password
    return if (auth.isDefaultServer()) {
        this.onDefault(user, pass)
    } else {
        this.onServer(auth.serverId() ?: "", user, pass)
    }
}

fun MailClient.fetchFolders(auth: AuthenticatedAccount): List<FolderDto> =
    withAccount(auth, { u, p -> fetchFolders(u, p) }, { s, u, p -> fetchFolders(s, u, p) })

fun MailClient.fetchFolderCounts(auth: AuthenticatedAccount): List<FolderDto> =
    withAccount(auth, { u, p -> fetchFolderCounts(u, p) }, { s, u, p -> fetchFolderCounts(s, u, p) })

fun MailClient.createFolder(auth: AuthenticatedAccount, folderName: String) =
    withAccount(auth, { u, p -> createFolder(u, p, folderName) }, { s, u, p -> createFolder(s, u, p, folderName) })

fun MailClient.renameFolder(auth: AuthenticatedAccount, oldName: String, newName: String) =
    withAccount(auth, { u, p -> renameFolder(u, p, oldName, newName) }, { s, u, p -> renameFolder(s, u, p, oldName, newName) })

fun MailClient.deleteFolder(auth: AuthenticatedAccount, folderName: String) =
    withAccount(auth, { u, p -> deleteFolder(u, p, folderName) }, { s, u, p -> deleteFolder(s, u, p, folderName) })

fun MailClient.appendEml(auth: AuthenticatedAccount, folderName: String, emlStream: InputStream): Boolean =
    withAccount(auth, { u, p -> appendEml(u, p, folderName, emlStream) }, { s, u, p -> appendEml(s, u, p, folderName, emlStream) })

fun MailClient.fetchFolderUids(auth: AuthenticatedAccount, folderName: String): List<Long> =
    withAccount(auth, { u, p -> fetchFolderUids(u, p, folderName) }, { s, u, p -> fetchFolderUids(s, u, p, folderName) })

fun MailClient.fetchMailPage(
    auth: AuthenticatedAccount,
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
): MailPageDto = withAccount(
    auth,
    { u, p ->
        if (prefetch && !cacheOnly) {
            fetchMailPage(u, p, folderName, page, size, refresh, query, since, target, periodOffset, sort, condition)
        } else {
            fetchMailPage(u, p, folderName, page, size, refresh, query, since, target, periodOffset, sort, condition, prefetch, cacheOnly)
        }
    },
    { s, u, p ->
        if (prefetch && !cacheOnly) {
            fetchMailPage(s, u, p, folderName, page, size, refresh, query, since, target, periodOffset, sort, condition)
        } else {
            fetchMailPage(s, u, p, folderName, page, size, refresh, query, since, target, periodOffset, sort, condition, prefetch, cacheOnly)
        }
    }
)

fun MailClient.streamMailPage(
    auth: AuthenticatedAccount,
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
) = withAccount(
    auth,
    { u, p ->
        if (prefetch && !cacheOnly) {
            streamMailPage(u, p, folderName, page, size, chunkSize, refresh, query, since, target, periodOffset, sort, condition, consumer)
        } else {
            streamMailPage(u, p, folderName, page, size, chunkSize, refresh, query, since, target, periodOffset, sort, condition, prefetch, cacheOnly, consumer)
        }
    },
    { s, u, p ->
        if (prefetch && !cacheOnly) {
            streamMailPage(s, u, p, folderName, page, size, chunkSize, refresh, query, since, target, periodOffset, sort, condition, consumer)
        } else {
            streamMailPage(s, u, p, folderName, page, size, chunkSize, refresh, query, since, target, periodOffset, sort, condition, prefetch, cacheOnly, consumer)
        }
    }
)

fun MailClient.fetchMailDetailByUid(auth: AuthenticatedAccount, folderName: String, uid: Long): MailDetailDto? =
    withAccount(auth, { u, p -> fetchMailDetailByUid(u, p, folderName, uid) }, { s, u, p -> fetchMailDetailByUid(s, u, p, folderName, uid) })

fun MailClient.openAttachmentStream(auth: AuthenticatedAccount, folderName: String, uid: Long, targetIndex: Int): AttachmentStream? =
    withAccount(auth, { u, p -> openAttachmentStream(u, p, folderName, uid, targetIndex) }, { s, u, p -> openAttachmentStream(s, u, p, folderName, uid, targetIndex) })

fun MailClient.openEmlStream(auth: AuthenticatedAccount, folderName: String, uid: Long): AttachmentStream? =
    withAccount(auth, { u, p -> openEmlStream(u, p, folderName, uid) }, { s, u, p -> openEmlStream(s, u, p, folderName, uid) })

fun MailClient.setMessagesFlagged(auth: AuthenticatedAccount, folderName: String, uids: List<Long>, flagged: Boolean): Boolean =
    withAccount(auth, { u, p -> setMessagesFlagged(u, p, folderName, uids, flagged) }, { s, u, p -> setMessagesFlagged(s, u, p, folderName, uids, flagged) })

fun MailClient.setMessagesSeen(auth: AuthenticatedAccount, folderName: String, uids: List<Long>, seen: Boolean): Boolean =
    withAccount(auth, { u, p -> setMessagesSeen(u, p, folderName, uids, seen) }, { s, u, p -> setMessagesSeen(s, u, p, folderName, uids, seen) })

fun MailClient.setFolderMessagesSeen(auth: AuthenticatedAccount, folderName: String, seen: Boolean): Boolean =
    withAccount(auth, { u, p -> setFolderMessagesSeen(u, p, folderName, seen) }, { s, u, p -> setFolderMessagesSeen(s, u, p, folderName, seen) })

fun MailClient.deleteMessages(auth: AuthenticatedAccount, folderName: String, uids: List<Long>): Boolean =
    withAccount(auth, { u, p -> deleteMessages(u, p, folderName, uids) }, { s, u, p -> deleteMessages(s, u, p, folderName, uids) })

fun MailClient.moveMessagesWithResult(
    auth: AuthenticatedAccount,
    sourceFolderName: String,
    targetFolderName: String,
    uids: List<Long>
): MoveResultDto = withAccount(
    auth,
    { u, p -> moveMessagesWithResult(u, p, sourceFolderName, targetFolderName, uids) },
    { s, u, p -> moveMessagesWithResult(s, u, p, sourceFolderName, targetFolderName, uids) }
)

fun MailClient.dispatchMessages(auth: AuthenticatedAccount, sourceFolder: String, uids: List<Long>): DispatchResultDto =
    withAccount(auth, { u, p -> dispatchMessages(u, p, sourceFolder, uids) }, { s, u, p -> dispatchMessages(s, u, p, sourceFolder, uids) })

fun MailClient.fetchQuota(auth: AuthenticatedAccount): QuotaDto =
    withAccount(auth, { u, p -> fetchQuota(u, p) }, { s, u, p -> fetchQuota(s, u, p) })

fun MailClient.testSortRulesChunk(
    auth: AuthenticatedAccount,
    folderName: String,
    uids: List<Long>,
    rules: List<SortRuleDto>
): SortRuleTestChunkResponse = withAccount(
    auth,
    { u, p -> testSortRulesChunk(null, u, p, folderName, uids, rules) },
    { s, u, p -> testSortRulesChunk(s, u, p, folderName, uids, rules) }
)

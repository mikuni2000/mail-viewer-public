package com.example.mailapp.service.cache

import com.example.mailapp.service.ImapMailService.FolderSortCache
import java.time.Duration

/**
 * メール一覧のウィンドウソート結果（メッセージシーケンス番号配列）を管理するキャッシュ抽象インターフェース。
 * インメモリ実装と Redis 実装を cache.type 設定で切り替え可能とし、
 * マルチコンテナ構成時におけるローカルキャッシュ残存（不整合）を防止します。
 */
interface SortIndexCacheService {

    /**
     * キャッシュされたソート済みシーケンス番号配列を取得します。
     * メッセージ総数・UIDVALIDITY・UIDNEXT が一致し、かつ有効期限内の場合のみ配列を返し、それ以外は null を返します。
     */
    fun get(
        userKey: String?,
        folderName: String?,
        sort: String?,
        currentMessageCount: Int,
        uidValidity: Long,
        uidNext: Long
    ): IntArray?

    fun get(userKey: String?, folderName: String?, sort: String?, currentMessageCount: Int): IntArray? =
        get(userKey, folderName, sort, currentMessageCount, -1L, -1L)

    /**
     * ソート済みシーケンス番号配列をキャッシュに保存します。
     */
    fun put(
        userKey: String?,
        folderName: String?,
        sort: String?,
        messageCount: Int,
        uidValidity: Long,
        uidNext: Long,
        sortedSeqNumbers: IntArray?,
        ttl: Duration?
    )

    fun put(
        userKey: String?,
        folderName: String?,
        sort: String?,
        messageCount: Int,
        sortedSeqNumbers: IntArray?,
        ttl: Duration?
    ) {
        put(userKey, folderName, sort, messageCount, -1L, -1L, sortedSeqNumbers, ttl)
    }

    /**
     * 指定ユーザーの特定フォルダーに関する全ソート条件のキャッシュを破棄します。
     */
    fun evictFolder(userKey: String?, folderName: String?)

    /**
     * 全キャッシュをクリアします。
     */
    fun clear()

    companion object {
        /**
         * FolderSortCache エントリが有効かどうかを判定する共通ヘルパー
         */
        fun isValid(entry: FolderSortCache?, currentMessageCount: Int, ttl: Duration?, nowMillis: Long): Boolean =
            isValid(entry, currentMessageCount, -1L, -1L, ttl, nowMillis)

        fun isValid(
            entry: FolderSortCache?,
            currentMessageCount: Int,
            currentUidValidity: Long,
            currentUidNext: Long,
            ttl: Duration?,
            nowMillis: Long
        ): Boolean {
            if (entry == null || entry.sortedSeqNumbers == null) {
                return false
            }
            if (entry.messageCount != currentMessageCount) {
                return false
            }
            if (currentUidValidity > 0 && entry.uidValidity > 0 && entry.uidValidity != currentUidValidity) {
                return false
            }
            if (currentUidNext > 0 && entry.uidNext > 0 && entry.uidNext != currentUidNext) {
                return false
            }
            val ttlMillis = if (ttl != null && !ttl.isZero && !ttl.isNegative) ttl.toMillis() else 120_000L
            return (nowMillis - entry.timestamp) < ttlMillis
        }
    }
}

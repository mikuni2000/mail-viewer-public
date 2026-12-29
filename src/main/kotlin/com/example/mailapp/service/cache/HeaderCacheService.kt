package com.example.mailapp.service.cache

import com.example.mailapp.dto.CachedHeaderDto
import java.time.Duration

/**
 * メールヘッダー全体情報のキャッシュサービス。
 * 【最重要】必ず利用者（username）単位でデータが完全に分離されます。
 * RFC 3501 仕様に準拠し、フォルダー名、UIDVALIDITY（世代番号）、およびメールUIDをキーとして
 * 個々のヘッダー全体情報（CachedHeaderDto）を保持します。
 * スライディング有効期限（参照・取得時のTTL延長）に対応しています。
 */
interface HeaderCacheService {

    /**
     * 指定されたユーザー・フォルダー・UIDVALIDITY・UIDのキャッシュされたヘッダー情報を取得
     */
    fun get(username: String?, folderName: String?, uidValidity: Long, uid: Long): CachedHeaderDto?

    /**
     * 指定されたユーザー・フォルダー・UIDVALIDITY・UIDのキャッシュされたヘッダー情報を取得し、
     * 存在した場合は指定された有効期限（スライディング有効期限）で延長します。
     */
    fun get(username: String?, folderName: String?, uidValidity: Long, uid: Long, slidingTtl: Duration?): CachedHeaderDto?

    fun get(username: String?, folderName: String?, uid: Long): CachedHeaderDto? =
        get(username, folderName, 0L, uid)

    fun get(username: String?, folderName: String?, uid: Long, slidingTtl: Duration?): CachedHeaderDto? =
        get(username, folderName, 0L, uid, slidingTtl)

    fun getAndExpire(username: String?, folderName: String?, uidValidity: Long, uid: Long, slidingTtl: Duration?): CachedHeaderDto? =
        get(username, folderName, uidValidity, uid, slidingTtl)

    fun getAndExpire(username: String?, folderName: String?, uid: Long, slidingTtl: Duration?): CachedHeaderDto? =
        get(username, folderName, 0L, uid, slidingTtl)

    /**
     * 指定されたユーザー・フォルダー・UIDVALIDITY・複数UIDのキャッシュされたヘッダー情報を一括取得
     */
    fun getBatch(username: String?, folderName: String?, uidValidity: Long, uids: Collection<Long>?): Map<Long, CachedHeaderDto>

    /**
     * 指定されたユーザー・フォルダー・UIDVALIDITY・複数UIDのキャッシュされたヘッダー情報を一括取得し、
     * 存在したエントリの有効期限を指定されたスライディング有効期限で延長します。
     */
    fun getBatch(
        username: String?,
        folderName: String?,
        uidValidity: Long,
        uids: Collection<Long>?,
        slidingTtl: Duration?
    ): Map<Long, CachedHeaderDto>

    fun getBatch(username: String?, folderName: String?, uids: Collection<Long>?): Map<Long, CachedHeaderDto> =
        getBatch(username, folderName, 0L, uids)

    fun getBatch(username: String?, folderName: String?, uids: Collection<Long>?, slidingTtl: Duration?): Map<Long, CachedHeaderDto> =
        getBatch(username, folderName, 0L, uids, slidingTtl)

    fun getBatchAndExpire(
        username: String?,
        folderName: String?,
        uidValidity: Long,
        uids: Collection<Long>?,
        slidingTtl: Duration?
    ): Map<Long, CachedHeaderDto> = getBatch(username, folderName, uidValidity, uids, slidingTtl)

    fun getBatchAndExpire(username: String?, folderName: String?, uids: Collection<Long>?, slidingTtl: Duration?): Map<Long, CachedHeaderDto> =
        getBatch(username, folderName, 0L, uids, slidingTtl)

    /**
     * 指定されたユーザー・フォルダー・UIDVALIDITY・UIDのヘッダー情報を保存（デフォルトTTL）
     */
    fun put(username: String?, folderName: String?, uidValidity: Long, uid: Long, header: CachedHeaderDto?)

    /**
     * 指定されたユーザー・フォルダー・UIDVALIDITY・UIDのヘッダー情報を有効期限付きで保存
     */
    fun put(username: String?, folderName: String?, uidValidity: Long, uid: Long, header: CachedHeaderDto?, ttl: Duration?)

    fun put(username: String?, folderName: String?, uid: Long, header: CachedHeaderDto?) {
        put(username, folderName, 0L, uid, header)
    }

    fun put(username: String?, folderName: String?, uid: Long, header: CachedHeaderDto?, ttl: Duration?) {
        put(username, folderName, 0L, uid, header, ttl)
    }

    /**
     * 指定されたユーザー・フォルダー・UIDVALIDITYのヘッダー情報を一括保存（デフォルトTTL）
     */
    fun putBatch(username: String?, folderName: String?, uidValidity: Long, headers: Map<Long, CachedHeaderDto>?)

    /**
     * 指定されたユーザー・フォルダー・UIDVALIDITYのヘッダー情報を有効期限付きで一括保存
     */
    fun putBatch(username: String?, folderName: String?, uidValidity: Long, headers: Map<Long, CachedHeaderDto>?, ttl: Duration?)

    fun putBatch(username: String?, folderName: String?, headers: Map<Long, CachedHeaderDto>?) {
        putBatch(username, folderName, 0L, headers)
    }

    fun putBatch(username: String?, folderName: String?, headers: Map<Long, CachedHeaderDto>?, ttl: Duration?) {
        putBatch(username, folderName, 0L, headers, ttl)
    }

    /**
     * 指定されたユーザー・フォルダー・UIDVALIDITY・UIDのキャッシュを無効化
     */
    fun evict(username: String?, folderName: String?, uidValidity: Long, uid: Long)

    fun evict(username: String?, folderName: String?, uid: Long) {
        evict(username, folderName, 0L, uid)
    }

    /**
     * 指定されたユーザー・フォルダー・UIDVALIDITY・複数UIDのキャッシュを一括無効化
     */
    fun evictBatch(username: String?, folderName: String?, uidValidity: Long, uids: Collection<Long>?)

    fun evictBatch(username: String?, folderName: String?, uids: Collection<Long>?) {
        evictBatch(username, folderName, 0L, uids)
    }

    /**
     * 指定されたユーザーの特定フォルダーの全キャッシュを無効化
     */
    fun evictFolder(username: String?, folderName: String?)

    /**
     * 指定されたユーザーの全キャッシュを無効化
     */
    fun evictUser(username: String?)

    /**
     * 全キャッシュをクリア
     */
    fun clear()
}

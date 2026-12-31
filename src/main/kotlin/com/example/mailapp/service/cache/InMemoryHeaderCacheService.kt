package com.example.mailapp.service.cache

import com.example.mailapp.dto.CachedHeaderDto
import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Service
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * インメモリによる利用者別メールヘッダー全体キャッシュ実装。
 * 第一階層: username (利用者名)
 * 第二階層: folderKey (folderName:uidValidity)
 * 第三階層: uid (メールUID) -> CacheEntry (ヘッダー全体情報 + 有効期限)
 * RFC 3501 仕様に準拠し、UIDVALIDITY をキーに含めることでリネーム・再作成時の UID 衝突を防止します。
 */
@Service
@ConditionalOnProperty(name = ["cache.type"], havingValue = "in-memory", matchIfMissing = true)
class InMemoryHeaderCacheService : HeaderCacheService {

    private class CacheEntry(
        val header: CachedHeaderDto,
        ttlMillis: Long
    ) {
        @Volatile
        var expiresAt: Long = System.currentTimeMillis() + ttlMillis

        fun isExpired(): Boolean = System.currentTimeMillis() > expiresAt

        fun extend(slidingTtl: Duration?) {
            if (slidingTtl != null && !slidingTtl.isNegative && !slidingTtl.isZero) {
                this.expiresAt = System.currentTimeMillis() + slidingTtl.toMillis()
            }
        }
    }

    // 第一階層: username
    // 第二階層: folderKey (例: "INBOX:1000")
    // 第三階層: uid -> CacheEntry
    private val userStore = ConcurrentHashMap<String, ConcurrentHashMap<String, ConcurrentHashMap<Long, CacheEntry>>>()

    private val cleanupExecutor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "HeaderCache-Cleanup").apply { isDaemon = true }
    }

    init {
        // 5分ごとに期限切れエントリを掃除
        cleanupExecutor.scheduleAtFixedRate({ cleanupExpired() }, 5, 5, TimeUnit.MINUTES)
    }

    private fun buildFolderKey(folderName: String?, uidValidity: Long): String {
        val base = if (!folderName.isNullOrBlank()) folderName else "INBOX"
        return "$base:$uidValidity"
    }

    override fun get(username: String?, folderName: String?, uidValidity: Long, uid: Long): CachedHeaderDto? =
        get(username, folderName, uidValidity, uid, null)

    override fun get(
        username: String?,
        folderName: String?,
        uidValidity: Long,
        uid: Long,
        slidingTtl: Duration?
    ): CachedHeaderDto? {
        if (username.isNullOrBlank()) return null

        val userFolders = userStore[username] ?: return null
        val folderMap = userFolders[buildFolderKey(folderName, uidValidity)] ?: return null
        val entry = folderMap[uid] ?: return null

        if (entry.isExpired()) {
            folderMap.remove(uid, entry)
            return null
        }

        if (slidingTtl != null) {
            entry.extend(slidingTtl)
        }

        return entry.header
    }

    override fun getBatch(
        username: String?,
        folderName: String?,
        uidValidity: Long,
        uids: Collection<Long>?
    ): Map<Long, CachedHeaderDto> = getBatch(username, folderName, uidValidity, uids, null)

    override fun getBatch(
        username: String?,
        folderName: String?,
        uidValidity: Long,
        uids: Collection<Long>?,
        slidingTtl: Duration?
    ): Map<Long, CachedHeaderDto> {
        if (username.isNullOrBlank() || uids.isNullOrEmpty()) {
            return emptyMap()
        }

        val userFolders = userStore[username] ?: return emptyMap()
        val folderMap = userFolders[buildFolderKey(folderName, uidValidity)] ?: return emptyMap()

        val result = HashMap<Long, CachedHeaderDto>()
        for (uid in uids) {
            val entry = folderMap[uid]
            if (entry != null) {
                if (entry.isExpired()) {
                    folderMap.remove(uid, entry)
                } else {
                    if (slidingTtl != null) {
                        entry.extend(slidingTtl)
                    }
                    result[uid] = entry.header
                }
            }
        }
        return result
    }

    override fun put(username: String?, folderName: String?, uidValidity: Long, uid: Long, header: CachedHeaderDto?) {
        put(username, folderName, uidValidity, uid, header, DEFAULT_TTL)
    }

    override fun put(
        username: String?,
        folderName: String?,
        uidValidity: Long,
        uid: Long,
        header: CachedHeaderDto?,
        ttl: Duration?
    ) {
        if (username.isNullOrBlank() || header == null) return

        val userFolders = userStore.computeIfAbsent(username) { ConcurrentHashMap() }
        val folderMap = userFolders.computeIfAbsent(buildFolderKey(folderName, uidValidity)) { ConcurrentHashMap() }

        val ttlMillis = if (ttl != null && !ttl.isNegative && !ttl.isZero) ttl.toMillis() else DEFAULT_TTL_MILLIS
        folderMap[uid] = CacheEntry(header, ttlMillis)
        enforceCapacity(folderMap)
        enforceTotalCapacity()
    }

    override fun putBatch(
        username: String?,
        folderName: String?,
        uidValidity: Long,
        headers: Map<Long, CachedHeaderDto>?
    ) {
        putBatch(username, folderName, uidValidity, headers, DEFAULT_TTL)
    }

    override fun putBatch(
        username: String?,
        folderName: String?,
        uidValidity: Long,
        headers: Map<Long, CachedHeaderDto>?,
        ttl: Duration?
    ) {
        if (username.isNullOrBlank() || headers.isNullOrEmpty()) return

        val userFolders = userStore.computeIfAbsent(username) { ConcurrentHashMap() }
        val folderMap = userFolders.computeIfAbsent(buildFolderKey(folderName, uidValidity)) { ConcurrentHashMap() }

        val ttlMillis = if (ttl != null && !ttl.isNegative && !ttl.isZero) ttl.toMillis() else DEFAULT_TTL_MILLIS
        for ((key, value) in headers) {
            folderMap[key] = CacheEntry(value, ttlMillis)
        }
        enforceCapacity(folderMap)
        enforceTotalCapacity()

        log.debug(
            "HeaderCache putBatch for [{}] folder:{} validity:{} count:{} ttl:{}ms",
            username, folderName, uidValidity, headers.size, ttlMillis
        )
    }

    /**
     * フォルダー単位の最大エントリ数（MAX_ENTRIES_PER_FOLDER）を超過している場合、
     * まず期限切れエントリを削除し、それでも超過している場合は有効期限（expiresAt）が近い順（同一の場合はUID昇順）に間引きます。
     */
    private fun enforceCapacity(folderMap: ConcurrentHashMap<Long, CacheEntry>) {
        if (folderMap.size <= MAX_ENTRIES_PER_FOLDER) {
            return
        }
        folderMap.entries.removeIf { it.value.isExpired() }
        val excess = folderMap.size - MAX_ENTRIES_PER_FOLDER
        if (excess <= 0) {
            return
        }
        folderMap.entries
            .sortedWith(compareBy<Map.Entry<Long, CacheEntry>> { it.value.expiresAt }.thenBy { it.key })
            .take(excess)
            .map { it.key }
            .forEach { folderMap.remove(it) }
    }

    /**
     * 全ユーザー・全フォルダー合算の最大エントリ数（MAX_TOTAL_ENTRIES）を超過している場合、
     * まず期限切れエントリを削除し、それでも超過している場合は有効期限（expiresAt）が近い順に間引きます。
     */
    private fun enforceTotalCapacity() {
        var totalSize = 0
        for (folders in userStore.values) {
            for (folderMap in folders.values) {
                totalSize += folderMap.size
            }
        }
        if (totalSize <= MAX_TOTAL_ENTRIES) {
            return
        }

        cleanupExpired()

        val allEntries = ArrayList<Triple<ConcurrentHashMap<Long, CacheEntry>, Long, Long>>()
        for (folders in userStore.values) {
            for (folderMap in folders.values) {
                for ((uid, entry) in folderMap) {
                    allEntries.add(Triple(folderMap, uid, entry.expiresAt))
                }
            }
        }
        val excess = allEntries.size - MAX_TOTAL_ENTRIES
        if (excess <= 0) {
            return
        }
        allEntries.sortWith(compareBy<Triple<ConcurrentHashMap<Long, CacheEntry>, Long, Long>> { it.third }.thenBy { it.second })
        for (i in 0 until excess) {
            val (folderMap, uid, _) = allEntries[i]
            folderMap.remove(uid)
        }
    }

    override fun evict(username: String?, folderName: String?, uidValidity: Long, uid: Long) {
        if (username.isNullOrBlank()) return
        userStore[username]?.get(buildFolderKey(folderName, uidValidity))?.remove(uid)
    }

    override fun evictBatch(username: String?, folderName: String?, uidValidity: Long, uids: Collection<Long>?) {
        if (username.isNullOrBlank() || uids.isNullOrEmpty()) return
        val folderMap = userStore[username]?.get(buildFolderKey(folderName, uidValidity)) ?: return
        for (uid in uids) {
            folderMap.remove(uid)
        }
    }

    override fun evictFolder(username: String?, folderName: String?) {
        if (username.isNullOrBlank()) return

        val userFolders = userStore[username]
        if (userFolders != null) {
            val base = if (!folderName.isNullOrBlank()) folderName else "INBOX"
            val prefix = "$base:"
            userFolders.keys.removeIf { it == base || it.startsWith(prefix) }
            log.debug("HeaderCache EVICT folder for [{}] folder:{}", username, folderName)
        }
    }

    override fun evictUser(username: String?) {
        if (username.isNullOrBlank()) return

        userStore.remove(username)
        log.info("HeaderCache EVICT ALL for [{}]", username)
    }

    override fun clear() {
        userStore.clear()
        log.info("HeaderCache CLEAR ALL")
    }

    private fun cleanupExpired() {
        try {
            for ((userKey, folders) in userStore) {
                for ((_, uids) in folders) {
                    uids.entries.removeIf { it.value.isExpired() }
                }
                folders.entries.removeIf { it.value.isEmpty() }
                if (folders.isEmpty()) {
                    userStore.remove(userKey, folders)
                }
            }
        } catch (e: Exception) {
            log.warn("HeaderCache cleanup error", e)
        }
    }

    @PreDestroy
    fun destroy() {
        cleanupExecutor.shutdownNow()
    }

    companion object {
        private val log = LoggerFactory.getLogger(InMemoryHeaderCacheService::class.java)

        // デフォルトキャッシュ有効期間: 14日間 (2週間)
        val DEFAULT_TTL: Duration = Duration.ofDays(14)
        private val DEFAULT_TTL_MILLIS = DEFAULT_TTL.toMillis()

        // フォルダーごとの最大保持UID数 (メモリ保護)
        const val MAX_ENTRIES_PER_FOLDER = 1000

        // 全ユーザー・全フォルダー合算の最大保持UID数 (メモリ保護)
        const val MAX_TOTAL_ENTRIES = 10000
    }
}

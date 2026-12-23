package com.example.mailapp.service.cache

import com.example.mailapp.service.ImapMailService.FolderSortCache
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Service
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/**
 * インメモリによるソートインデックスキャッシュ実装（cache.type=in-memory 時）。
 */
@Service
@ConditionalOnProperty(name = ["cache.type"], havingValue = "in-memory", matchIfMissing = true)
class InMemorySortIndexCacheService @Autowired constructor(
    @Value("\${cache.sort.ttl:120s}") defaultTtl: Duration?
) : SortIndexCacheService {

    private val store = ConcurrentHashMap<String, FolderSortCache>()
    private val defaultTtl: Duration = if (defaultTtl != null && !defaultTtl.isZero && !defaultTtl.isNegative) {
        defaultTtl
    } else {
        Duration.ofSeconds(120)
    }

    constructor() : this(Duration.ofSeconds(120))

    private fun buildKey(userKey: String, folderName: String, sort: String?): String {
        val safeSort = if (!sort.isNullOrBlank()) sort.lowercase() else "default"
        return "$userKey\u0000${folderName.lowercase()}\u0000$safeSort"
    }

    override fun get(
        userKey: String?,
        folderName: String?,
        sort: String?,
        currentMessageCount: Int,
        uidValidity: Long,
        uidNext: Long
    ): IntArray? {
        if (userKey == null || folderName == null) {
            return null
        }
        val key = buildKey(userKey, folderName, sort)
        val cached = store[key] ?: return null
        if (!SortIndexCacheService.isValid(cached, currentMessageCount, uidValidity, uidNext, defaultTtl, System.currentTimeMillis())) {
            store.remove(key, cached)
            return null
        }
        return cached.sortedSeqNumbers
    }

    override fun put(
        userKey: String?,
        folderName: String?,
        sort: String?,
        messageCount: Int,
        uidValidity: Long,
        uidNext: Long,
        sortedSeqNumbers: IntArray?,
        ttl: Duration?
    ) {
        if (userKey == null || folderName == null || sortedSeqNumbers == null) {
            return
        }
        val key = buildKey(userKey, folderName, sort)
        val entry = FolderSortCache(System.currentTimeMillis(), messageCount, uidValidity, uidNext, sort, sortedSeqNumbers)
        store[key] = entry
        enforceCapacity()
    }

    private fun enforceCapacity() {
        if (store.size <= MAX_ENTRIES) {
            return
        }
        val now = System.currentTimeMillis()
        val ttlMillis = defaultTtl.toMillis()
        store.entries.removeIf { now - it.value.timestamp > ttlMillis }
        val excess = store.size - MAX_ENTRIES
        if (excess <= 0) {
            return
        }
        store.entries
            .sortedBy { it.value.timestamp }
            .take(excess)
            .map { it.key }
            .forEach { store.remove(it) }
    }

    override fun evictFolder(userKey: String?, folderName: String?) {
        if (userKey == null || folderName == null) {
            return
        }
        val prefix = "$userKey\u0000${folderName.lowercase()}\u0000"
        store.keys.removeIf { it.startsWith(prefix) }
    }

    override fun clear() {
        store.clear()
    }

    companion object {
        const val MAX_ENTRIES = 200
    }
}

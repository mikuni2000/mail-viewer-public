package com.example.mailapp.service.cache

import com.example.mailapp.dto.LoginHistoryEntry
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Service
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/**
 * インメモリによるログイン履歴保持実装（cache.type=in-memory 時）。
 */
@Service
@ConditionalOnProperty(name = ["cache.type"], havingValue = "in-memory", matchIfMissing = true)
class InMemoryLoginHistoryRepository @Autowired constructor(
    @Value("\${cache.login-history.ttl:90d}") defaultTtl: Duration? = null,
    @Value("\${cache.login-history.max-entries:100}") maxEntries: Int = DEFAULT_MAX_ENTRIES
) : LoginHistoryRepository {

    constructor() : this(Duration.ofDays(DEFAULT_TTL_DAYS), DEFAULT_MAX_ENTRIES)

    private val ttl: Duration = RedisCacheSupport.resolveTtl(defaultTtl, Duration.ofDays(DEFAULT_TTL_DAYS))
    private val maxEntries: Int = maxEntries.coerceAtLeast(1)
    private val store = ConcurrentHashMap<String, MutableList<LoginHistoryEntry>>()

    override fun record(accountKey: String, entry: LoginHistoryEntry) {
        if (accountKey.isBlank()) return
        val list = store.computeIfAbsent(accountKey) { mutableListOf() }
        synchronized(list) {
            list.add(entry)
            pruneLocked(list, entry.timestamp)
        }
    }

    override fun findRecent(accountKey: String, limit: Int): List<LoginHistoryEntry> {
        if (accountKey.isBlank()) return emptyList()
        val effectiveLimit = limit.coerceIn(1, maxEntries)
        val list = store[accountKey] ?: return emptyList()
        synchronized(list) {
            pruneLocked(list, System.currentTimeMillis())
            return list.sortedByDescending { it.timestamp }.take(effectiveLimit)
        }
    }

    private fun pruneLocked(list: MutableList<LoginHistoryEntry>, nowMs: Long) {
        val cutoff = nowMs - ttl.toMillis()
        list.removeIf { it.timestamp < cutoff }
        if (list.size > maxEntries) {
            list.sortByDescending { it.timestamp }
            while (list.size > maxEntries) {
                list.removeAt(list.lastIndex)
            }
        }
    }

    override fun ttlDays(): Long = ttl.toDays().coerceAtLeast(1L)

    override fun storageType(): String = "in-memory"

    companion object {
        private const val DEFAULT_TTL_DAYS = 90L
        private const val DEFAULT_MAX_ENTRIES = 100
    }
}

package com.example.mailapp.service.cache

import com.example.mailapp.dto.AiMailAnalysisResponse
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Service
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min

/**
 * インメモリによるメール AI 診断結果キャッシュ実装。
 */
@Service
@ConditionalOnProperty(name = ["cache.type"], havingValue = "in-memory", matchIfMissing = true)
class InMemoryAiAnalysisCacheService(
    @Value("\${cache.ai-analysis.ttl:14d}") defaultTtl: Duration? = Duration.ofDays(14)
) : AiAnalysisCacheService {

    private class CacheEntry(
        val value: AiMailAnalysisResponse,
        val expiresAt: Long
    ) {
        fun isExpired(): Boolean = System.currentTimeMillis() > expiresAt
    }

    private data class CacheKey(
        val userKey: String,
        val folder: String,
        val uid: Long
    )

    private val defaultTtl: Duration = RedisCacheSupport.resolveTtl(defaultTtl, Duration.ofDays(14))
    private val store = ConcurrentHashMap<CacheKey, CacheEntry>()

    override fun get(
        userKey: String,
        folder: String,
        uid: Long
    ): AiMailAnalysisResponse? {
        val key = CacheKey(userKey, folder, uid)
        val entry = store[key] ?: return null
        if (entry.isExpired()) {
            store.remove(key, entry)
            return null
        }
        return entry.value
    }

    override fun getBatch(
        userKey: String,
        folder: String,
        uids: Collection<Long>
    ): Map<Long, AiMailAnalysisResponse> {
        if (uids.isEmpty()) return emptyMap()
        val result = HashMap<Long, AiMailAnalysisResponse>()
        for (uid in uids) {
            val cached = get(userKey, folder, uid)
            if (cached != null) {
                result[uid] = cached
            }
        }
        return result
    }

    override fun put(
        userKey: String,
        folder: String,
        uid: Long,
        result: AiMailAnalysisResponse,
        ttl: Duration?
    ) {
        val effectiveTtl = RedisCacheSupport.resolveTtl(ttl, defaultTtl)
        if (store.size >= MAX_CACHE_ENTRIES) {
            store.entries.removeIf { it.value.isExpired() }
            if (store.size >= MAX_CACHE_ENTRIES) {
                val it = store.keys.iterator()
                if (it.hasNext()) {
                    store.remove(it.next())
                }
            }
        }
        val key = CacheKey(userKey, folder, uid)
        store[key] = CacheEntry(result, System.currentTimeMillis() + effectiveTtl.toMillis())
    }

    override fun evictBatch(userKey: String, folder: String, uids: Collection<Long>) {
        if (uids.isEmpty()) return
        for (uid in uids) {
            store.remove(CacheKey(userKey, folder, uid))
        }
    }

    override fun evictFolder(userKey: String, folder: String) {
        store.keys.removeIf { it.userKey == userKey && it.folder == folder }
    }

    override fun transferBatch(
        userKey: String,
        sourceFolder: String,
        targetFolder: String,
        sourceUids: List<Long>,
        destUids: List<Long>
    ) {
        val limit = min(sourceUids.size, destUids.size)
        if (limit <= 0) return
        for (i in 0 until limit) {
            val destUid = destUids[i]
            if (destUid <= 0) continue
            val oldKey = CacheKey(userKey, sourceFolder, sourceUids[i])
            val entry = store.remove(oldKey) ?: continue
            if (!entry.isExpired()) {
                store[CacheKey(userKey, targetFolder, destUid)] = entry
            }
        }
    }

    override fun clear() {
        store.clear()
    }

    companion object {
        private const val MAX_CACHE_ENTRIES = 1000
    }
}

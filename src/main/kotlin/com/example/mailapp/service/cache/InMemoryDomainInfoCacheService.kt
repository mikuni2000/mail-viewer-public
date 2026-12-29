package com.example.mailapp.service.cache

import com.example.mailapp.dto.DomainInfoDto
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Service
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/**
 * インメモリによるドメイン情報（RDAP/WHOIS）キャッシュ実装。
 * 上限1000件の保持およびTTL/スライディング有効期限によるキャッシュ管理を行います。
 */
@Service
@ConditionalOnProperty(name = ["cache.type"], havingValue = "in-memory", matchIfMissing = true)
class InMemoryDomainInfoCacheService : DomainInfoCacheService {

    private class CacheEntry(
        val info: DomainInfoDto,
        ttl: Duration?
    ) {
        @Volatile
        var expiresAt: Long

        init {
            val ttlMillis = if (ttl != null && !ttl.isNegative && !ttl.isZero) {
                ttl.toMillis()
            } else {
                DEFAULT_TTL.toMillis()
            }
            this.expiresAt = System.currentTimeMillis() + ttlMillis
        }

        fun isExpired(): Boolean = System.currentTimeMillis() > expiresAt

        fun extend(slidingTtl: Duration?) {
            if (slidingTtl != null && !slidingTtl.isNegative && !slidingTtl.isZero) {
                this.expiresAt = System.currentTimeMillis() + slidingTtl.toMillis()
            }
        }
    }

    private val cacheStore = ConcurrentHashMap<String, CacheEntry>()

    private fun normalizeKey(domain: String?): String? = domain?.trim()?.lowercase()

    override fun get(domain: String?): DomainInfoDto? = get(domain, null)

    override fun get(domain: String?, slidingTtl: Duration?): DomainInfoDto? {
        val key = normalizeKey(domain)
        if (key.isNullOrBlank()) {
            return null
        }

        val entry = cacheStore[key] ?: return null
        if (entry.isExpired()) {
            cacheStore.remove(key, entry)
            return null
        }

        if (slidingTtl != null) {
            entry.extend(slidingTtl)
        }

        return entry.info
    }

    override fun put(domain: String?, domainInfo: DomainInfoDto?) {
        put(domain, domainInfo, DEFAULT_TTL)
    }

    override fun put(domain: String?, domainInfo: DomainInfoDto?, ttl: Duration?) {
        val key = normalizeKey(domain)
        if (key.isNullOrBlank() || domainInfo == null) {
            return
        }

        // 上限到達時は期限切れエントリを掃除
        if (cacheStore.size >= MAX_CACHE_ENTRIES) {
            cacheStore.entries.removeIf { it.value.isExpired() }
            // それでも満杯の場合は任意のエントリを間引いてメモリ保護
            if (cacheStore.size >= MAX_CACHE_ENTRIES) {
                val it = cacheStore.keys.iterator()
                if (it.hasNext()) {
                    cacheStore.remove(it.next())
                }
            }
        }

        cacheStore[key] = CacheEntry(domainInfo, ttl)
    }

    override fun evict(domain: String?) {
        val key = normalizeKey(domain)
        if (!key.isNullOrBlank()) {
            cacheStore.remove(key)
        }
    }

    override fun clear() {
        cacheStore.clear()
    }

    /**
     * 現在のキャッシュ保持件数を取得（テスト・監視用）
     */
    fun size(): Int = cacheStore.size

    companion object {
        private val log = LoggerFactory.getLogger(InMemoryDomainInfoCacheService::class.java)

        // デフォルト有効期限: 6時間
        val DEFAULT_TTL: Duration = Duration.ofHours(6)

        // 最大保持エントリー数（メモリ保護）
        const val MAX_CACHE_ENTRIES = 1000
    }
}
